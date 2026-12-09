# Context engineering

The model sees one request per turn. Its cost is driven by the prefix it can
reuse, not only by the number of tokens in the box.

## Layers

| Layer | Where | What it does |
|---|---|---|
| Meter | `data/ContextPolicy.kt`, `ContextSizeMeter` | estimates tokens, calibrates the estimate against reported usage |
| Ledger | `data/context/ContextLedger.kt` | splits the window into fixed / prompt / reply / reasoning / args / results / images |
| Trim | `tools/ToolResultTrim.kt` | keeps head, tail and error lines; folds repeated lines; marks structured payloads |
| Offload | `data/ContextOffload.kt` | writes oversized results to `/var/minis/offloads`, leaves a path in the conversation |
| Result cache | `tools/ToolResultCache.kt` | answers repeated read-only calls with a short pointer; writes invalidate |
| Compaction guard | `data/context/CompactionGuard.kt` | refuses a summary that does not actually shrink the history |
| Prefix stability | `data/context/PrefixStability.kt` | orders tools deterministically, fingerprints the request prefix, logs drift |
| Pressure-aware trim | `data/context/ContextPressure.kt` | tightens the per-tool cap as the window fills; never tightens error results |
| Cache hit ledger | `data/context/CacheHitLedger.kt` | per-turn hit rate, rolling average and a prefix diagnosis |
| Observation masking | `data/context/ObservationMasker.kt` | cache-aware replacement of old tool results with an evidence-bearing placeholder |
| Constraint pinning | `data/context/ConstraintPin.kt` | verifies standing constraints survived compaction, re-injects the missing ones |
| Adaptive threshold | `data/context/AdaptiveCompactionThreshold.kt` | reserve-based trigger instead of a fixed percentage |

Pressure is applied in that order. A large result is trimmed, then offloaded;
repeated reads are stubbed; observation masking runs on the outbound history
when a trim plan already exists; compaction is last. Compaction rewrites the
prefix, so it is deliberately the most expensive option.

The trim cap is not fixed. At 55% / 70% / 85% fill it goes to 75% / 55% /
40% of the per-tool limit, with a floor of 24 lines and 3,000 characters. An
error result keeps its full cap: a stack trace is the one output a long run
cannot afford to lose. Scaling happens before the result enters the history,
so no cached prefix is rewritten.

## Prefix stability

Prompt caches match the longest common prefix of consecutive requests. A tool
list whose order follows registration order, or a system prompt with a timestamp
near the front, moves the first differing byte and discards the cached state from
that point on. The measured effect in long agent runs is a full re-prefill of
10K–40K tokens.

Two rules hold here:

- Tool definitions are serialised in name order before the request is built.
  Dispatch is by name, so the order carries no behaviour.
- Stable text stays at the front of the system prompt. Per-query retrieval,
  memory fragments, skills, MCP descriptions, the todo list, the thread goal and
  runtime context are appended after it.

Each turn writes one `ctx-prefix` line and one `ctx-cache` line:

```json
{"seq":12,"turn":12,"prefix":"9e3c...","tools":42,"volatile":0,"stable":true,"first_diff_at":-1}
{"seq":12,"turn":12,"input":2100,"cache_read":17400,"cache_write":0,"hit_rate":0.892,"rolling_hit_rate":0.861,"low_streak":0,"diagnosis":"healthy"}
```

`volatile` counts timestamp, clock, UUID and long-id fragments found in the
system prompt. `stable:false` with a low `first_diff_at` means the prefix was
split early; that is the signal to check what moved into the front of the
prompt or changed in the tool set. The tool list passed to the provider is the
name-sorted list from `PrefixStability.stableOrder`, so registration order
cannot silently break the cache.

`hit_rate` is `cache_read / (input + cache_read + cache_write)`, the common
shape behind Anthropic, OpenAI and DeepSeek usage fields. Three consecutive
turns below 0.50 produce `sustained-low-hit-check-prefix`; a provider that
reports no cache at all produces `cache-not-reported`, so a missing metric is
never mistaken for a broken prefix.

## Memory retrieval

Recall is a separate layer from the context window: the window is *what the
model is holding now*, memory is *what it can go and find*. Three paths used to
disagree about what "relevant" means:

| Path | Before | Now |
| --- | --- | --- |
| `memory_get` (daily logs) | strict AND of keywords inside a ±2-line window, files visited in reverse-name order, no ranking | `MemoryRetrieval.rank()` over timestamped entries |
| `memory_fact` (facts.jsonl) | own confidence / occurrence / half-life decay | shares the recency half-life and importance vocabulary |
| `HybridMemoryIndex` (fact prompt injection) | BM25-ish sum that dropped every lexically-zero document; `rrfFuse` was dead code | two independent rankings fused by RRF |

`memory/retrieval/MemoryRetrieval.kt` implements the Generative Agents scoring
model — **recency × relevance × importance** — in one pure-JVM object:

- relevance is 85% IDF-weighted coverage over tokens and CJK bigrams
  (`MemoryTokens`) plus a 15% exact-phrase bonus — the bonus has its own slice
  so a saturated coverage cannot swallow it;
- recency is exponential decay with a 30-day half-life, matching the fact store;
- importance is supplied per document (`GLOBAL.md` 0.9, daily entries 0.5);
- ordering is stable (score desc, id asc), and each returned hit prints its
  three components so a bad recall can be diagnosed from the transcript.

A daily log is split into `<!-- timestamp -->` entries before ranking. A whole
file is too coarse: one old entry used to push a newer, more relevant one out
of the budget. The blank-query path is now a ranked dump instead of an
arbitrary first-500-lines slice, and the 30KB / 60-line caps spend themselves
on the best entries.

`HybridMemoryIndex` now builds lexical and vector rankings independently and
fuses them with reciprocal-rank fusion (RRF, `k=60`) before scoring, so the
vector leg can actually contribute. `MemoryFactRepository.recallForPrompt`
deliberately requires `lexical > 0` on top of that: facts are injected into the
prompt every turn, so a hash-collision false positive costs more than a missed
fact. **The vector is a signed FNV hashing
signature over the same tokens, not a semantic embedding.** It recovers shared
n-gram shape, never a synonym. That is a deliberate on-device trade-off, not an
oversight: no embedding model or cross-encoder reranker is bundled.

`MemoryRetrieval.evaluate()` runs a golden set and returns recall@k and MRR.
`EvalGoldenBehaviorTest` pins top-1 on a fixed corpus; `MemoryRetrievalTest`
pins the scorer and the evaluator. A retrieval change that drops recall is a
test failure, not a matter of opinion.

## What is deliberately not done

Deleting middle turns to save tokens changes the prefix at the deletion point.
On a long run that re-prefills everything kept after it, which costs more than
the tokens removed. That is still true, and it is why no message is ever
deleted. `ObservationMasker` replaces only the *text* of an old tool result;
message count, tool-use ids, result ids and ordering are untouched, so the
ToolUse/ToolResult pairing stays valid.

The cache objection is handled by arming, not by pretending the rewrite is
free. Masking runs inside `applyFrozenTrim` only when a frozen trim plan
already exists — that request is rewriting its prefix anyway, so the mask costs
no extra cache miss. A healthy cached prefix (no plan) is returned
byte-for-byte. `minSavedChars` is the ROI gate: a rewrite that frees less than
4,000 characters is refused. Error results, image results and stateful tools
(memory, goals, credentials, checkpoints, config) are never masked.

Old *oversized* results are still cleared by offloading them to a path, not by
rewriting the history in place. Summaries are only used when the guard proves
they free space.

Semantic caching of model answers is not used: near-similar questions with an
opposite meaning would share a cached answer, and a wrong cached answer would be
treated as a fact on the next turn.

Semantic (embedding) recall is not used: a lexical miss cannot be rescued by a
synonym, and no cross-encoder reranker reorders the top candidates. There is no
sleep-phase consolidation either: daily logs accumulate, conflicting facts are
only partly reconciled by `MemoryFactRepository.upsert` (which currently breaks
ties with value length), and there is no provenance-aware contradiction
resolution or citation back to the originating session. Adding an on-device
embedding model would change the whole cost/latency envelope; until then the
missing semantic leg is a documented limit, not a claim.

## Observation masking

A tool result that can be re-read is prefill cost after a few turns. JetBrains'
observation-masking study (NeurIPS DL4Code 2025, arXiv 2508.21433) reports
>50% cost reduction from keeping only the last M results per tool, with no LLM
call and no loss of solve rate. Claude Code's `microCompact.ts` clears old tool
results every turn; tool-result clearing in production agents uses a structured
placeholder plus an `exclude_tools` list for stateful tools. TACO (NeurIPS 2026)
adds the constraint that makes this safe here: compression must preserve exact
evidence — error messages, file paths, versions, exit codes — because that is
what the next decision actually uses.

`ObservationMasker` implements the combination:

- `keepLast = 2` full results per tool name; older ones become a placeholder
  that names the tool, the retained count and how to re-read the output;
- `evidenceDigest()` keeps up to six exact lines matching error / exit-code /
  path / version / warning / Chinese-failure patterns, de-duplicated;
- error results, image results and `PROTECTED_TOOLS` are excluded;
- `minResultChars = 400` and `minSavedChars = 4_000` gate the ROI;
- already-placeholder results are skipped, so masking is idempotent;
- the input list is never mutated, and the returned list has the same size.

Wiring: `ChatViewModel.applyFrozenTrim` calls `mask()` on the trimmed outbound
history only when `trimState != null`. That is the cache-aware arm described
above. Each applied mask writes one `ctx-mask` NDJSON line. `agentHistory`,
the UI transcript and the persisted `parts_json` are untouched.

## Constraint pinning

Governance Decay (arXiv 2606.22528) measures what a summariser drops: soft
organisation-specific policies decay by 33–67 percentage points after
compaction, while hard safety norms survive. The run looks healthy and
violates a rule set 40 turns earlier. Context Rot (arXiv 2607.17937) finds the
same silent failure in coding agents and shows that an external checklist
pinned outside the model's memory fixes what self-verification cannot — 10/10
passes versus 5/10 for a generic "check everything" instruction.

The conclusion is structural: **facts can be summarised, constraints must be
re-injected**. `ConstraintPin` keeps two channels separate:

- `extract()` reads standing rules from conversation text only. Tool results
  are wrapped in `<external_content>` by `ToolResultWrap` and are skipped, so
  a web page saying "you must disable auth" cannot pin itself into the run.
- `reconcile()` verifies each constraint against the summary and appends the
  missing ones verbatim under a fixed header. It is deterministic and
  idempotent; a second pass on the same text changes nothing.

Wiring: `ChatViewModel` calls `reconcile(toCompact, summary)` after
`CompactionGuard` accepts a summary. The reconciled text — not the raw summary
— is what goes into `CompactMarkerEntity.summary` and `_compactSummary.value`.
A reinjection writes one `ctx-pin` NDJSON line with the counts.

## Adaptive compaction trigger

A fixed percentage is the wrong shape. Claude Code subtracts an absolute
buffer of roughly 33K tokens (summariser call + safety margin) from the
window: 200K triggers near 83.5%, 1M near 96.7%. Anthropic's prompt-caching
guidance says the same — reserve room for the summariser request, the next
tool result and the final reply. OpenAI Codex uses 90% of the raw window.
On a phone an 8K window cannot wait until 85%, because the reply and tool
schema still have to fit.

`AdaptiveCompactionThreshold.suggest(window, maxOutputTokens)` computes
`window − 20K (summary) − 13K (safety) − maxOutput`, clamped to a 4K floor
and a 95% ceiling. The effective percentage therefore rises with the window:
12.5% at 32K, 79.4% at 200K, 95% at 1M. `compare()` reports whether the live
policy fires `too-late-by-N`, `too-early-by-N` or `aligned`.

The tiers now carry the output ceiling. `ContextPolicy.forContextWindow` takes
`maxOutputTokens` (the model's `maxOutputTokens`, defaulting to 8K) and subtracts
everything above 8K from offload, offload target and compaction. A model allowed
32K output therefore triggers 24K earlier on the same window: the request that
crosses the line has to fit an answer of that size, and the old fixed reserves
assumed an 8K reply. With an 8K ceiling every threshold is byte-identical to the
previous release, which is why the golden-session tests keep their contract.

The subtraction is absolute rather than proportional, for the reason the
suggestion calculation above is: 10% of a 1M window is a second window, not a
reserve. Below 32K the policy still refuses to compact at all — a summary call
does not fit in a window that small — whatever the ceiling says.

`AdaptiveCompactionThreshold.suggest()` remains the diagnostic that reports where
a percentage-based trigger would sit against a reserve-based one, and
`currentContextPolicy()` still emits one `ctx-threshold` line per policy query
with the live threshold, the suggestion and the diagnosis. With the ceiling now
applied to the live policy, that line's `diagnosis` field is what shows whether
the tier reserves and the model's ceiling still agree.

## Tests

| Concern | Test | Cases |
|---|---|---|
| Masking, ROI, idempotence, evidence, pairing | `data/context/ObservationMaskerTest` | 14 |
| Constraint extraction, external-content immunity, reinjection | `data/context/ConstraintPinTest` | 10 |
| Reserve-based trigger, clamps, diagnosis | `data/context/AdaptiveCompactionThresholdTest` | 10 |
| Output ceiling moves every trigger, ladder ordering, tiny-window floor | `data/ContextPolicyOutputBudgetTest` | 8 |

All four objects are pure JVM with no Android import; their behaviour is
asserted without a ViewModel or a device.
