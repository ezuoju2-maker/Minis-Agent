# Agent loop

One user message becomes one run. A run is a `while` over turns; a turn is one model
call plus the tool calls it asked for. Everything below is about the edges of that
loop: when it continues, when it stops, how it knows it is stuck, and how much room
it has left.

The loop body still lives in `ui/chat/ChatViewModel.kt` (`runAgentLoopBody`). That is
known debt, not a design choice — see `architecture.md`. What this document pins down
is the **contract** the body must satisfy, and the pieces that have already been
lifted out so they can be tested without a ViewModel.

---

## 1. One turn, in order

```
turn start
  ├── budget check        agent/loop/TurnBudget        → note | hard stop
  ├── model switch        (already resolved before the request)
  ├── inject wrap-up/steer/scheduled nudges
  ├── context check       data/ContextPolicy           → compact and retry, or stop
  ├── stream the response (retries via provider/RetryPolicy, model fallback)
  ├── no tool calls?      → exit ladder (section 3)
  └── tool calls          → approval → execute → record → next turn
```

Two rules the body must never break:

- **A tool result is never dropped silently.** It is trimmed, spilled to disk, or
  wrapped in `<external_content>`, but it reaches the model or the UI.
- **A turn that produced text is persisted before the loop decides to stop.** The
  exit ladder may only decide after `persistAssistantTurn`, otherwise a restart loses
  the answer the user already saw.

---

## 2. Budget: four brakes, one ladder

`agent/loop/TurnBudget` owns the allowance for one run. It is created per run, not per
session, and it counts what the loop can actually waste:

| Dimension | Main agent | Sub-agent | Why |
|---|---|---|---|
| Turns | `MAX_AGENT_TURNS` (500) | 8–200, from the job | existing cap |
| Tool calls | 400 | 160 | a turn can issue dozens of calls |
| Wall clock | 60 min | 20 min | battery and heat on a phone |
| Tokens | 5M | 1M | prompt + completion are billed every turn |
| Consecutive failures | 6 | 6 | a failing tool usually fails again |

Pressure is one scalar — the maximum utilisation across turns, tool calls, time and
tokens. Taking the maximum rather than the average matters: a run at 99% of its token
allowance and 1% of its time allowance must not report itself comfortable. The ladder is
advisory first, hard stop last:

| Pressure | When | Effect |
|---|---|---|
| `WRAP_UP` | any dimension ≥ 70% (turns: 80%), or 3 failures in a row | one note injected into the conversation |
| `CRITICAL` | ≤2 turns left, or any dimension ≥ 90%, or 5 failures in a row | one stronger note |
| `EXHAUSTED` | any cap reached | loop breaks, run is finalised as **resumable** |

- Notices escalate at most once per level per run (`takeNotice`), so a long run is not
  nagged on every turn.
- Notes are injected by extending the last user message, never by inserting a second
  user turn — some providers dislike consecutive user turns.
- Sub-agents skip the turn ladder because `HelperRunner` already warns them; they still
  get the wall-clock and tool-volume brakes.
- `EXHAUSTED` reuses the existing turn-limit finalizer, which sets `_canResume` and
  writes the interrupted marker. A budget stop is not a lost run.

---

## 3. Exit ladder (no tool calls)

Precedence is fixed; changing it changes user-visible behaviour. `LoopExitBranchOrderTest`
pins the order today (as a source contract, because the body is still inline).

| # | Condition | Outcome |
|---|---|---|
| 1 | DeepSeek-style tool-call markup leaked into text | retry the same request up to `DsmlLeak.MAX_RETRIES`, then stop with a notice + Resume |
| 2 | Stream ended with no finish reason but has text | interrupted reply: inline error, `_canResume = true` |
| 3 | `stop_reason` is a refusal | refusal message, **no** automatic nudge |
| 4 | `stop_reason` is max tokens and no closing request due | truncation notice, `_canResume = true` |
| 5 | Empty turn | nudge tail → retry once → switch model member → give up with a hint |
| 6 | Sub-agent closing request due | one-shot closing nudge, tools withdrawn, continue |
| 7 | Scheduled fire owed a resume | resume nudge, continue |
| 8 | Steer arrived at loop end | continue for another turn |
| 9 | Completion contract pending (active goal, or success claimed over failed tools) | one verification turn, tools still available |
| 10 | Otherwise | normal completion |

Notes:

- A refusal is a **content** stop, not a transport failure. Retrying it spends money to
  be refused again.
- Max tokens is resumable, because the truncated text is already persisted.
- The empty-turn branch is the only one that can *fall through*: after giving up it
  still runs 6–10, which is deliberate so a sub-agent can still receive its closing
  request.
- Branch 9 is a completion contract, not a model judgement. It fires at most once
  per run (`completionVerificationSent`): the thread goal from `SessionGoals` must be
  cleared, or a success claim over failed tool results must be checked, before the
  answer is accepted.

---

## 4. Stalls: what "no progress" means

`agent/ToolLoopDetector` is fed every tool result. It already blocked identical repeats;
this round adds three stalls that have no identical back-to-back call:

| Signal | Shape | Threshold | Message |
|---|---|---|---|
| Failure run | `err, err, err, …` regardless of arguments | 5 (again at 10) | "Do not repeat the same approach…" |
| Oscillation | `A, B, A, B` with identical args **and** results | 2 full cycles (period 2 or 3) | "You are alternating between A and B…" |
| Same result | same tool, 4 different arguments, byte-identical output | 4 attempts | "4 different calls produced identical output…" |

All three are **WARNING**: the message is appended to the tool result the model sees,
and the next call is still allowed. Only the existing per-call counters can escalate to
a hard `BLOCK` (unknown-tool streak, poll streaks, global circuit breaker), because a
hard block on a heuristic is how a run gets trapped.

Why these thresholds: 5 failures is past the point where a transient error would have
recovered; 2 cycles is the first unambiguous alternation; 4 identical results is more
than coincidence for a deterministic command.

---

## 5. Trace

Every turn writes one line under the `loop-trace` tag:

```json
{"seq":12,"turn":12,"max_turns":500,"finish":"tool_use","tools":"shell_execute,file_read","outcome":"continue","pressure":"NORMAL","elapsed_ms":84512,"ctx_tokens":34122}
```

- `outcome` is `continue`, `stop:no-tool-calls`, `stop:empty-turn`, or a budget reason
  (`budget-tool-call-cap`, `budget-wall-clock-cap`, `budget-token-cap`, `budget-failure-cap`, `budget-turn-cap`).
- One object per line means the existing NDJSON export already works as an agent trace.
- `LoopTurnRecord.line()` is dependency-free, so the format is asserted in a JVM test
  rather than discovered in production.

The trace answers "why did this run stop" without replaying the conversation, which is
the question that used to require reading 13k lines of ViewModel logs.

---

## 6. What is tested, and how

| Concern | Test | Kind |
|---|---|---|
| Budget ladder, notice-once, failure reset | `agent/loop/TurnBudgetTest` | behavioural, fake clock |
| Trace is one parseable line, escaping | `agent/loop/LoopTraceTest` | behavioural |
| Failure run / oscillation / same-result | `agent/ToolLoopDetectorStallTest` | behavioural |
| Pre-existing detector contracts | `ToolLoopDetectorTest`, `…ConcurrencyTest`, `…ProgressDetectionTest` | behavioural |
| Exit precedence | `agent/loop/TurnDecisionEngineTest` | behavioural |
| Completion contract | `agent/loop/CompletionContractTest` | behavioural |
| Source order guard | `ui/chat/LoopExitBranchOrderTest` | source contract |

The exit ladder is now a pure object (`agent/loop/TurnDecision`) with behavioural
tests; the source-order guard stays as a second check. The loop body is still inline
in `ChatViewModel` — extracting it into `agent/loop/TurnRunner` remains the next step
in `architecture.md`.

---

## 7. How to add a branch

1. Decide whether it is a **continue** or a **stop**. If it continues, it must not
   consume a tool call.
2. Put the predicate in `TurnDecisionEngine` and add its case to
   `TurnDecisionEngineTest` — not another `if` in the body.
3. Add the case to the exit ladder table above and to `LoopExitBranchOrderTest` (today)
   or to the decision-engine test (after the extraction).
4. If it can stop a run, set `_canResume` if the work is resumable, and make sure the
   partial answer is persisted first.
5. Emit a `stopDiagExit` reason; the trace and the exit log both read it.
