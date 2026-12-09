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
| 9 | Completion contract pending (active goal, success claimed over failed tools, or the model's todo plan still has unfinished items) | one verification turn, tools still available |
| 10 | Verification turn already spent, goal still active and unsatisfied | resumable stop, reason `verification-unresolved` |
| 11 | Otherwise | normal completion |

Notes:

- A refusal is a **content** stop, not a transport failure. Retrying it spends money to
  be refused again.
- Max tokens is resumable, because the truncated text is already persisted.
- The empty-turn branch is the only one that can *fall through*: after giving up it
  still runs 6–10, which is deliberate so a sub-agent can still receive its closing
  request.
- Branch 9 is a completion contract, not a model judgement. It fires at most once
  per run (`completionVerificationSent`): the thread goal from `SessionGoals` must be
  cleared, a success claim over failed tool results must be checked, or a `todo_write`
  plan with pending / in_progress items must be closed out, before the answer is
  accepted. `PlanGuard` reads the plan counts; the nudge tells the model to finish the
  steps or say plainly what is left.
- Branch 10 caps that verification. If the goal is still open after the one
  verification turn, the run ends resumably with reason `verification-unresolved`
  instead of being recorded as a clean completion.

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
| Unfinished todo plan → one nudge | `agent/loop/PlanGuardTest` | behavioural |
| Source order guard | `ui/chat/LoopExitBranchOrderTest` | source contract |
| Run-level stall watchdog, noise-normalised evidence, notice-once | `agent/loop/RunProgressWatchdogTest` | behavioural |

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

---

## 8. Run-level progress watchdog

`ToolLoopDetector` counts repeats per `(tool, arguments)`. A run can still go
nowhere while never repeating a call: new tools, new arguments, the same
normalised evidence every turn. `agent/loop/RunProgressWatchdog` watches the
whole turn instead.

At the end of each turn the loop feeds one `Evidence` per tool result: whether
it succeeded and the `ToolProgressSignature.signature()` of its output, so
timestamps, UUIDs, percentages and durations are normalised away. A digest the
run has not produced before is new evidence — failures included, because a new
error changes what the model should do next. Repeated digests increment a stall
counter; a thinking-only turn neither increments nor clears it. Both digest sets
live for the whole run: `TurnBudget` caps one run at 400 tool calls (160 for
sub-agents), so they stay bounded without eviction and an old digest cannot be
replayed as new evidence.

Wiring in `runAgentLoopBody`:

- one instance per run, next to `TurnBudget`;
- `onTurn(turn, evidence)` at the tool-result accounting point;
- `takeNotice(turn)` at the next turn's start, merged into the same user message
  as the budget note — never a second consecutive user turn.

`WARN` at 3 stalled turns, `ESCALATE` at 6, one note per level, ESCALATE
repeats at most every 4 turns. Progress resets the ladder so a later stall gets
its own warning. `onUserSteer()` clears it. The watchdog never stops the run:
that stays with `TurnBudget` and `ToolLoopDetector`.

The `[loop-progress]` log line carries `turn`, `stalled` and `lastProgressTurn`,
so a run that went nowhere can be read off the trace without replaying the
conversation.

---

## 9. Scheduled tasks (user-sequence board 16 / board16-1)

**Numbering note.** Like boards 14 and 15, `docs/` has **no `board 16` label**
(0 hits), so this round adds no new collision. The historical ones remain and
are NOT renamed: `docs/roadmap.md` + `docs/sandbox-execution.md` use `board 13`
for sandbox runtime audit, `docs/mcp.md` + `docs/security.md` use `board 12`
for MCP isolation, `docs/security.md` has four `(board 04)` sections,
`docs/i18n.md` uses board 15 for language behaviour, and the remote `main`
commit message itself says `(board 13)`. This section uses `board16-1`.

**Document-baseline note (the fifth direction).** Boards 11–15 hit four
different baselines: HEAD-only → export then edit (11, 13, 15), local already
accumulated → append only (12, 14). Board 16 finds `docs/agent-loop.md`
**already accumulated locally** (208 lines, ending with `## 8. Run-level
progress watchdog`, versus 172 lines in HEAD). It is therefore appended in
place; HEAD is never used to overwrite it. The 172-line HEAD prefix is
asserted line-by-line by the verification script.

**Scope line.** Board 17 is "background services and notifications", which owns
`AgentForegroundService`, notification channels, `POST_NOTIFICATIONS` and FGS
start restrictions. Board 16 is "scheduled tasks" and owns WHEN a task is
armed, how its permission is recovered, what recurrence grammar it can
express, and what happens after a fire succeeds or fails. Board 16 touches
one manifest receiver entry and `offload/AlarmReceiver`; it does NOT redefine
or remove the notification stack.

### 17 capabilities already shipped (acknowledge first)

The scheduled surface is the thickest one audited so far: 34 `.kt` files and
**145 existing `@Test` methods** in the scheduled package. Before listing
gaps, here is what is already there.

`AndroidManifest.xml` declares `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED`,
`POST_NOTIFICATIONS`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `WAKE_LOCK` and
`FOREGROUND_SERVICE_SPECIAL_USE` / `DATA_SYNC`. `USE_EXACT_ALARM` is
deliberately absent — Google Play restricts it to alarm / timer / calendar
apps and requires a Play Console declaration [citation:1][citation:9][citation:19].
`scheduled/ScheduledTaskManager.registerAlarm()` calls
`canScheduleExactAlarms()` on API 31+, arms with
`setExactAndAllowWhileIdle(RTC_WAKEUP, …)`, degrades to
`setAndAllowWhileIdle` when the permission is missing, and catches a
`SecurityException` to retry the inexact path — exactly the official pre-flight
check plus graceful degradation, rather than a try/catch guess
[citation:1][citation:11][citation:21][citation:33].
`buildPendingIntent()` uses a stable `taskId.hashCode()` request code with
`FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE` and carries `EXTRA_TRIGGER_AT`;
`cancelAlarm()` cancels both the alarm and the PendingIntent [citation:31].

Reboot recovery is already the canonical shape: the manifest registers
`offload/AlarmReceiver` for `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`,
`MinisApp.kt:199` also calls `rescheduleAll()` on cold start, and
`ScheduledTaskManager.rescheduleAll()` re-arms every enabled task plus
`ON_COMPLETION` listening [citation:5][citation:15].
`scheduled/ScheduledTask.kt` declares 4 `ScheduledTriggerKind`
(CALENDAR / AFTER / INTERVAL / ON_COMPLETION) and 4 `ScheduledRepeatMode`
(ONCE / DAILY / WEEKDAYS / CUSTOM), with `customDays`, `anchorMs`,
`delaySec`, `intervalSec`, `maxFires`, `startDateMs`, `endDateMs` and
`triggeredCount`; `nextTriggerMs()` computes a `Calendar` candidate at
`hour:minute`, applies a `floor = maxOf(now, startDateMs, runNowSlotMs+1)`,
skips weekends, walks at most 8 days for CUSTOM, and honours an end-of-day
cutoff. `ScheduledTargetMode` has 4 encoded forms, `runHistory` is bounded to
50, and `ScheduledRun` records `(firedAt, sessionId, preview, ok)`.

Idempotency is genuinely strong: `claimOneShotFire()` atomically flips
`triggeredCount` to 1; `rescheduleNext()` uses
`calendarSlotTakenByRunNow()` with `ALARM_EARLY_SLACK_MS = 5_000` and
`RUN_NOW_LATE_WINDOW_MS = 30 min`; `claimRunNow()` rejects a stale
`pendingRunKey` (`run:<count>` / `slot:<ms>`) and refuses while `isRunning`;
`ScheduledTaskAlarmReceiver` uses `goAsync()` + an 8 s `withTimeout` +
`ScheduledSessionHold.beginRun/endRun` against re-entrant fires. Idempotency
is the first principle of reliable scheduling [citation:8][citation:18].
`ScheduledCompletionTriggers`, `ScheduledWait`, `ScheduledTargetDelivery` and
`ScheduledTask.RESULT_PLACEHOLDER` own chaining; `ScheduledRunNotification`,
`ScheduledNotificationReceiver` and `ScheduledNotificationStore` own the run
notification with a `POST_NOTIFICATIONS` guard; `PowerOptimizationManager`,
`EnvironmentProbe` and `BackgroundSettingsScreen` expose the battery-opt-out
route (Doze defers standard alarms [citation:3][citation:13][citation:23]);
`ScheduledTasksScreen.kt:129` launches
`Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM` and re-checks in
`LaunchedEffect`, matching the special-permission `onResume` flow
[citation:32]. Finally `LanguageSurfaceContract` still declares 24
capabilities (16/2/6) with 46 gates, and `ChatViewModel` still emits all
eight accumulated contract lines.

### Three real gaps (all reproducible zero hits, none denies the above)

1. **The permission grant had a dead recovery path.**
   `canScheduleExactAlarms()` was checked, `setAndAllowWhileIdle` was the
   fallback, and the settings UI was wired — but
   `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` was **0 hits** in
   kt + xml + gradle. Official guidance says to listen for that broadcast and
   reschedule every necessary alarm when it arrives
   [citation:1][citation:11][citation:29][citation:32]. So a task degraded to
   inexact stayed inexact **forever** after the user granted the permission,
   until they happened to edit the task or reboot. Two platform subtleties
   matter: the broadcast goes to BOTH runtime and manifest receivers as a
   foreground broadcast (one of the few background FGS-start exemptions
   [citation:6][citation:16][citation:34][citation:35]), and the app must
   STILL call `canScheduleExactAlarms()` on delivery because the permission
   may have been revoked again [citation:34]. Conversely **revocation sends
   no broadcast at all** — the system simply deletes every `setExact*` /
   `setAlarmClock` alarm [citation:34].
2. **No explicit timezone and no standard recurrence grammar.** `TZID`,
   `zoneId`, `cron`, `BYMONTHDAY`, `BYSETPOS`, `COUNT`, `UNTIL`, `EXDATE`,
   `MONTHLY`, `YEARLY` are **0 hits** in the app's own scheduler; the only two
   `RRULE` hits are `CalendarContract.Events.RRULE` in calendar offload, i.e.
   reading the SYSTEM calendar. `nextTriggerMs()` calls
   `Calendar.getInstance()` with no zone argument and `ScheduledTask` stores
   no timezone, so a 09:00 task created in Tokyo silently becomes 09:00 in
   New York after travel. Cron has no timezone concept and shifts silently at
   DST; an RRULE paired with an explicit TZID keeps local 09:00 while UTC
   offsets shift at the boundary, and is a pure function that can be
   simulated and audited without a clock [citation:4][citation:14]. Calendar
   rules follow the local clock (an autumn overlap selects the first passage
   of 02:30); elapsed cadences keep their phase [citation:14]. Also
   `ACTION_TIME_SET` / `TIME_CHANGED` / `DATE_CHANGED` are 0 hits, and the
   single `TIMEZONE_CHANGED` listener (`MinisApp.kt:537`) forwards to
   `ExecutionCoordinator.broadcastTimezoneChange()` for the SANDBOX, never
   re-arming the app's own alarms — so a manual wall-clock jump drifts an
   already-armed `RTC_WAKEUP` absolute trigger.
3. **Nothing happens after a run fails.** `ScheduledRun.ok` is a Boolean.
   `BackoffPolicy`, `deadLetter`, `consecutiveFail`, `exponentialBackoff`,
   `misfire`, `catchUp` and `expectedAt` are **0 real hits** in the scheduler
   (the `durationMs` / `errorKind` hits elsewhere belong to gesture dispatch
   and `HelperRunner`). Production guidance calls for transient-error retry
   with exponential backoff, a maximum retry count, a dead-letter queue,
   per-run start/end/duration/status logging and alerting on consecutive
   failures [citation:8][citation:18]; a comparable agent scheduler retries
   transient launch failures three times, pauses a recurring schedule after
   five consecutive failures, and **coalesces** missed recurring occurrences
   rather than launching a backlog all at once [citation:17].
   `nextTriggerMs()` already coalesces implicitly via `floor = maxOf(now, …)`
   — the RIGHT behaviour — but `runHistory` cannot tell a 3-hour-late single
   fire that swallowed 4 missed occurrences from an on-time one.

A fourth, deliberately NOT-fixed gap: `androidx.work` / `WorkManager` /
`PeriodicWorkRequest` / `JobScheduler` and `setAlarmClock()` are all **0
hits**. WorkManager is the recommended API for work that survives app and
device restarts, with constraints, chains and configurable backoff, while
AlarmManager is officially reserved for exact alarms / calendar-style
notifications, NOT periodic background work [citation:10][citation:20]
[citation:22]. But `PeriodicWorkRequest` has a 15-minute minimum and cannot
promise a specific daily time — results drift a little each day
[citation:2][citation:12] — so it would NOT replace these user-timed
reminders. Board 16 records the boundary for board 17 rather than
introducing a second scheduler with no migration plan.

### Four new pure-JVM objects (`scheduled/contract/`)

Zero `android.*`, zero `androidx.*`, zero `org.json` imports.

- **`ExactAlarmPermissionGuard.kt`** — `ACTION` is the exact platform value
  `android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` (API 31+).
  `onBroadcast(action, canScheduleNow)` returns a verdict that FORCES a fresh
  permission read, maps BOOT / MY_PACKAGE_REPLACED / grant to
  `rescheduleAll()`, names `REVOKED_UNANNOUNCED` for the silent revocation
  case, and selects `setExactAndAllowWhileIdle` vs `setAndAllowWhileIdle` vs
  the post-`SecurityException` retry.
- **`RecurrenceGuard.kt`** — 7 supported `Kind`s vs 12 `MissingFeature`s,
  `basis()` classifying CALENDAR as `WALL_CLOCK` and AFTER/INTERVAL as
  `ELAPSED`, `inspect()` returning `PINNED` / `FOLLOWS_DEVICE` /
  `CLOCK_CHANGED` / `UNKNOWN`, `nextDailySlot()` computing a wall-clock
  occurrence with an explicit offset, and `dstUtcInstants()` /
  `wallClockStable()` making the "local 09:00, UTC 14:00 → 13:00" invariant
  executable.
- **`ScheduledRunReliabilityGuard.kt`** — `backoffMs()` = 30s → 60s → 120s
  capped at 1h with 3 retries, `onFailure()` = RETRY / PAUSE (after 5
  consecutive failures) / DEAD_LETTER, `claim()` matching `pendingRunKey`,
  `coalesce()` recording `expectedAtMs / delayMs / missedCount`, plus
  `missingFields()` (8) and `sloSignals()` (6).
- **`ScheduledTaskSurfaceContract.kt`** — **25 capabilities: 17 PROVIDED / 2 PARTIAL / 6 ABSENT**, continuing boards 8–15's 17→18→…→24;
  `requiredGates()` grows from 46 to **47**; `line()` carries
  `trigger_kinds:4` / `repeat_modes:4` / `target_modes:4` /
  `existing_scheduled_tests:145` / `max_run_history:50`.

### Wiring (1 real behaviour change + 3 verdict lines)

- **`AndroidManifest.xml` + `offload/AlarmReceiver.kt` (the real change).**
  The `AlarmReceiver` intent-filter now declares the permission-state action,
  and `onReceive()` re-reads `canScheduleExactAlarms()` guarded by
  `MIN_API = 31`, emits `ExactAlarmPermissionGuard.line(verdict)`, then calls
  `ScheduledTaskManager.rescheduleAll()` when the verdict says so. This is the
  first board since 15 to change runtime behaviour, and it closes a path that
  was previously invisible: a user could grant exact alarms in Settings and
  nothing would happen to already-armed tasks.
- **`ui/chat/ChatViewModel.kt`** — the send path appends
  `ScheduledTaskSurfaceContract.line()`, a `RecurrenceGuard` verdict for a
  DAILY task (no stored TZID), and `ScheduledRunReliabilityGuard.audit()`.
  All eight earlier contract lines remain.
- **`scheduled/ScheduledTaskManager.kt`, `ScheduledTask.kt`,
  `ScheduledTaskAlarmReceiver.kt`, `ScheduledRunNotification.kt` stay
  byte-identical to HEAD.** They are pure-JVM unit-test targets (145 existing
  `@Test` methods); adding Android logging there would break the JVM suite on
  an Android stub. Verdict lines live in the Android layer instead — the same
  boundary board 15 established for `TtsLocaleResolver`.

Every audit line is redacted NDJSON with `security_boundary: false`; no task
label, prompt, preview or session id is logged, only counts, tags, modes and
verdict names.

### Known gaps after this round

- Revocation still has **no broadcast**, so silent revocation is only
  recovered on the next cold start, package update, user re-grant or manual
  re-arm; the UI re-checks in `LaunchedEffect(Unit)`, not on a live callback.
  `setAlarmClock()` (never deferred even in Doze [citation:3][citation:13]
  [citation:21]) is still unused.
- No TZID, no RRULE/cron, no `BYSETPOS` / `COUNT` / `UNTIL` / `EXDATE`, no
  `ACTION_TIME_SET` re-arm; `ACTION_TIMEZONE_CHANGED` still only reaches the
  sandbox. A 09:00 task still follows the device zone.
- No installed retry / backoff / dead-letter / consecutive-failure pause,
  no `expectedAt` / `durationMs` / `errorKind` / `missedCount`, no run SLO or
  alerting. `ScheduledRunReliabilityGuard` is a fully specified verdict, not
  a pipeline.
- No WorkManager / JobScheduler / `setAlarmClock`; all durability is the
  hand-rolled JSON store + BOOT_COMPLETED + `rescheduleAll()` spine.
- **No real Kotlin build locally.** Only JRE 11 is available — no kotlinc,
  gradle or Android SDK. The four new objects get lexical delimiter balance,
  a pure-JVM dependency scan and manual semantic review; the permission state
  machine, backoff arithmetic, consecutive-failure pause, misfire coalescing,
  run-key idempotency and DST wall-clock invariant are **really compiled and
  run on a JVM** and checked line-by-line against an independent Python
  replica. Kotlin compilation, the JVM unit-test suite, manifest merge and
  on-device alarm behaviour are left to the account-side Actions run after
  the final atomic commit. These two claims must not be conflated.

