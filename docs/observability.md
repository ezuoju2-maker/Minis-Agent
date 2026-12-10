# Observability and the run trace

`observability/` owns the evidence of what an agent run actually did. The rule
from `docs/architecture.md` applies: policy lives in small, pure objects; the
ViewModel only wires them. Tracing is no exception.

## What was wrong with the flat log

`TraceLog` is a bounded ring of 2,000 flat `TraceEvent`s. It answers "what
happened" but not "which model call did this retry belong to", "how many times
was this tool retried before the group switched model", or "what did this turn
cost". `OtlpTrace.toOtlpJson(events, ...)` exported one span per event with a
**synthetic** `parentSpanId = hex(16, "turn:<n>")` that no span actually had,
and it invented start/end timestamps by walking a cursor. Nothing was
correlated by a real trace id, no retry had a parent, and free-text summaries
were exported without redaction.

The GenAI span model fixes this at the model layer without touching a single
existing event or caller.

## The model

| Object | Responsibility |
|---|---|
| `TraceIds` | 32/16-hex ids, W3C width validation, deterministic session trace id |
| `TraceContext` | `traceparent` (`00-<32>-<16>-<flags>`) parse/format, child context, sampling bit |
| `TraceRedaction` | PII/secret redaction, sensitive-key drop, bounded attribute maps |
| `RunTrace` | span tree, retry semantics, status/error type, bounded NDJSON |
| `OtlpTrace.toOtlpJson(List<RunSpan>)` | OTLP JSON with real parents and real timestamps |
| `TraceLog.toRunTrace()` | migration bridge: flat events → turn → event span tree |
| `SamplingPolicy` | deterministic per-trace sampling with a stable FNV-1a + splitmix64 hash |
| `CostAttribution` | `LLMUsage` → redaction-safe token attributes; caller-supplied pricing |
| `RunTraceCollector` | live event → span tree, in-memory, bounded, opt-in export |

A run is one `traceId`. The root is a TURN span; model calls, tool calls,
retrieval, sandbox executions, guards, approvals and compactions are children.
**A retry is a child of the span that was retried, never a sibling.** The parent
carries `retry_count`, so "how many retries" is a field, not a log grep. A
fallback gets its own FALLBACK child with the target model as an attribute.

`RunTrace.SpanHandle` is the API: `startSpan` / `child` / `succeed` / `fail` /
`note` / `retry`. Every method is a no-op when the span budget is exhausted —
tracing must never be able to break a turn.

## W3C context and GenAI attributes

`TraceContext` implements Level 1 `00` propagation: version `00`, 32-hex trace
id, 16-hex parent id, 2-hex flags whose low bit is `sampled`. It rejects `ff`,
all-zero ids, wrong widths and non-hex. `trace_id` is a correlation pointer
only — never an account or session identity.

The OTLP exporter emits the stable GenAI subset:

| Attribute | Source |
|---|---|
| `gen_ai.operation.name` | `SpanKind` → `chat` / `execute_tool` / `retrieve` / `retry` / `fallback` / `compact_context` / `agent_turn` |
| `gen_ai.tool.name` | `tool_name` attribute (legacy bridge: the event name) |
| `gen_ai.provider.name` | `provider` attribute |
| `gen_ai.request.model` | `model` attribute |
| `error.type` | whitelisted error category, never the raw provider message |
| `minis.*` | bounded, redacted application metadata |

Unbounded messages and system instructions are **not** exported by default.
Pin the semantic-convention version when upgrading: the GenAI conventions are
still evolving and a mapping is versioned application code, not a library
guarantee.

## Redaction and bounds

Production traces are the natural source of an eval dataset, so the export
boundary is where privacy is enforced:

- `SENSITIVE_KEYS` (`api_key`, `authorization`, `token`, `password`,
  `gen_ai.input.messages`, …) are dropped entirely — a masked value still
  reveals that the key exists.
- Free text passes through `redact`: bearer tokens, `sk-*` / `ghp_*` /
  `github_pat_*` / AWS keys, `key=value` secrets, emails, phone numbers and
  96+ character blobs are replaced.
- `SAFE_KEYS` (ids, turn, retry count, token counts, http status, model,
  provider, status, error type) keep their value unchanged.
- Attribute maps are capped at 32 entries, keys at 64 chars, values at 512.
  `RunTrace` caps spans at 4,096 and counts drops instead of throwing.

## The migration bridge

`TraceLog.toRunTrace(sessionId, baseEpochMs)` lifts the existing ring into a
real tree: one TURN span per turn, every event as a child, with the recorded
`durationMs` converted into non-overlapping start/end timestamps. Failed
events become `ERROR` spans with a whitelisted `error_type` (`tool_error`,
`guard_denied`, `sandbox_error`, …) and an `exception` note carrying the
redacted summary.

`TraceLog.exportOtlpRunJson(sessionId)` uses that tree. The original
`exportOtlpJson(sessionId, baseEpochMs)` and `toNdjson()` are unchanged, so
`LogManagementScreen` and all existing tests keep working while exporters
move to parent-aware traces.

## Live instrumentation

`TraceLog.setSink()` was already taken by `ChatViewModel.installEventSink()`
for `events.jsonl`, so a live observer would have evicted the file sink.
`TraceLog.addSink()` adds independent observers that survive a later
`setSink()` — important because a second session's ViewModel reinstalls that
slot. `installEventSink()` now chains `installLiveCollector()` after the file
sink; the observer is added to `TraceLog.shared` exactly once and the session
collector reference can be replaced without re-adding it.

`RunTraceCollector` turns each completed `TraceEvent` into a child of a TURN
root immediately (no open-span bookkeeping, nothing to leak). Failed events
become `ERROR` spans with `TraceLog.errorTypeOf()`. Every attribute goes
through `TraceRedaction.attributes()`, the tree is capped at 4,096 spans, and
`flush()` / `TraceLog.exportLiveOtlpJson()` produce the OTLP blob **only when
asked**. Nothing opens a socket: collection is local, export is opt-in.

`SamplingPolicy` decides once per `traceId`, not per event, so a sampled run
never loses its parent. FNV-1a alone avalanches poorly for short sequential
ids (`trace-0`, `trace-1`…), so a splitmix64 finalizer is applied before the
top 53 bits are mapped to `[0, 1)`; a 25% ratio really keeps ~25% of sessions.
`sampledFlag` feeds the W3C flag from the same policy.

### Cost attribution

`LLMStreamChunk.Usage` now calls `TraceLog.noteLiveUsage(CostAttribution.from(…))`.
The merged token counts become a `MODEL` span with `input_tokens`,
`output_tokens`, `cache_read_tokens`, `cache_write_tokens`, `reasoning_tokens`,
`context_tokens` and `total_tokens`. Repeated streaming chunks that carry the
same merged total collapse into one span. There is deliberately **no built-in
price table**: `TokenPricing` computes micros only when a caller supplies
current rates, because a stale dollar figure is worse than none.

`TraceLog.record()` sites do not carry a turn number (they all emit `turn=0`),
so live events from those sites share one TURN root; the instance-level
`emit(turn, …)` path still groups by turn. This is recorded as a limitation,
not hidden.

## Wiring matrix

These policy objects now exist and each should emit a span when a decision is
made. This board ships the contract and the bridge; wiring the call sites is
the next increment, one object at a time, so the 13k-line `ChatViewModel` is
never edited in bulk.

| Board | Object | Span |
|---|---|---|
| 1 | `TurnDecision` / `CompletionContract` | TURN root, `finish_reason`, `stop_reason` |
| 2 | `ContextPolicy` / `CacheHitLedger` / `PrefixStability` | COMPACTION, `input_tokens`, `cache_read_tokens` |
| 3 | `CommandRiskPolicy` / `ToolHealthRollup` / `McpToolCatalog` | TOOL, `tool_name`, `http_status` |
| 4 | `DataFlowCapabilityAudit` | GUARD, `error_type=untrusted_content` |
| 04 (audit boundary pass) | `AuditChain` / `ExecutionGate` / `SecurityNoiseRollup` | chained wide event, pre-execution coverage receipt, `security-noise` rollup |
| 5 | `MemoryRetrieval` / `HybridMemoryIndex` | RETRIEVAL, index version, recalled ids |
| 6 | `HttpErrorClassifier` / `RetryPolicy` | RETRY, FALLBACK, `wire`, `http_status`, `retry_after_ms` |
| 11 | `RunTraceCollector` / `SamplingPolicy` / `CostAttribution` | live TURN/TOOL/GUARD/MODEL spans, token attributes |
| 13 | `SandboxRunAudit` / `SandboxAuditLine` | one SANDBOX span + one redacted `sandbox_exec` line per execution |

The sandbox layer added the first non-`ChatViewModel` producer: `ExecutionCoordinator`
calls `SandboxRunAudit.emit()`, which records a `kind = "sandbox"` event carrying
the termination reason. The full redacted `SandboxAuditLine` is written to
`AppLogger` and shares the collector's `traceId`.

See `docs/sandbox-execution.md` for the full audit contract.

`HttpErrorClassifier.line()` already emits one NDJSON classification line;
`RunTrace` is where those lines get a parent. The live layer wires the 21
`TraceLog.record()` sites through the observer chain without touching a
single call site.

## Audit chain (board 04)

The live span tree is an *operational* view: it is a bounded in-memory ring,
its `events.jsonl` sink rotates at 2 MB, and `TraceLog.clear()` empties it.
None of that can answer "was this record changed afterwards?". A credible
audit log needs hash chaining, sequence continuity and a verifier that works
from any copy without trusting the producer.

`AuditChain` is the integrity credential, written by `installEventSink()`
alongside (not instead of) `events.jsonl`:

- one chained **wide event** per `TraceEvent`: trace id, tool, `args_hash`
  (never the arguments), irreversibility, decision inputs, guardrail
  policy/verdict, coverage, outcome, `result_hash`, `prev_hash`, `ts`;
- `hash = sha256(canonical(payload))`; the NDJSON line IS the canonical
  payload plus a trailing `hash` field, so `verify(lines)` needs no JSON
  parser and any byte edit breaks the chain;
- `verify()` reports `hash-mismatch`, `prev-hash-mismatch`, `seq-gap`,
  `missing-hash` / `malformed-hash` and the first broken index. Sequence
  continuity is relative to the first line, so a file resumed after a process
  restart may legitimately start above `seq=1`;
- `resume(lastLine)` restores `prev_hash` / `seq` from the persisted tail on
  the first write of a new process. An unparseable tail is a recorded
  `failures_to_log`, not a silent genesis;
- `heartbeat()` covers quiet periods, `noteFailureToLog()` counts the
  "could not record" condition, and the file is **append-only and never
  rotated** — rotation would break the chain it exists to prove.

`ExecutionGate` adds a pre-execution `execution-gate` receipt with explicit
`coverage` (`evaluated` / `not_applicable` / `did_not_run`), so an auditor can
distinguish "the control ran and found nothing" from "the control never ran".
`SecurityNoiseRollup` aggregates the existing `rule` ids into one
`security-noise` line every 20 observations and flags false-positive
candidates. See [`security.md`](security.md) sections 七/八/十.

These objects do not change `TraceEvent`, `TraceLog.toNdjson()`, the
`events.jsonl` line format or any existing exporter — the migration bridge,
W3C context, live collector and OTLP export are untouched.

## Known gaps

- **External head anchor is a file, not a trust root.** `installEventSink()`
  now writes `audit-head.json` (pinned `head_seq` / `head_hash` /
  `event_count` / `chain_digest`) every 100 chained events and verifies the
  pinned segment on cold start, so a truncated tail is detectable. The anchor
  is still written by the same process: an operator who can rewrite both the
  chain and this file can recompute it. A Keystore / Ed25519 signature verified
  without trusting the producer is the remaining control.
- **Config audit is not chained.** `ConfigAuditLog` remains a SQLite table
  with `clearAll()` / `markReverted()`; it answers "who changed a setting",
  not "was this record edited afterwards".
- **No OTLP/HTTP receiver.** The collector is local and in-memory; there is no
  opt-in network receiver, background flush or retry queue. Export is an
  explicit JSON blob from the log screen / debug RPC.
- **No currency cost.** Token counts are attributed to MODEL spans, but no
  price table ships. `TokenPricing` needs caller-supplied current rates.
- **`record()` sites are turn-less.** All 21 `TraceLog.record()` calls emit
  `turn=0`, so their live spans share one TURN root. Giving each site a real
  turn number is a separate increment.
- **No cross-process W3C propagation.** `TraceContext` parses/format
  `traceparent` but the sandbox guest and MCP servers do not receive it yet.
- **No eval dataset back-fill.** Redacted traces could become golden / negative
  / edge-case sets, but no pipeline does it yet.
- **Legacy exporter remains.** `OtlpTrace.toOtlpJson(events, ...)` still has
  synthetic parents; kept for compatibility, not for new integrations.

---

## Diagnostics and observability boundary (user-sequence board 20 / board20-1)

**Numbering note.** Like boards 14–19, `docs/` has no `board 20` label (0 hits), so this round adds no new collision. The historical ones remain and are NOT renamed: `docs/roadmap.md` + `docs/sandbox-execution.md` use `board 13` for sandbox runtime audit, `docs/mcp.md` + `docs/security.md` use `board 12` for MCP isolation, `docs/security.md` has four `(board 04)` sections, this very file has an "Audit chain (board 04)" section, `docs/i18n.md` uses board 15, `docs/agent-loop.md` uses board 16, `docs/permissions.md` uses `board17-1`, `docs/architecture.md` carries the board 13 / 14 / 18 sections, the remote `main` commit message says `(board 13)`, and board 19 used `board19-1` in `docs/distribution.md`. This section uses `board20-1`.

**Document-baseline note (the ninth direction, MIXED WITH THREE FILE KINDS).** Board 18 hit a combination of a locally accumulated `architecture.md` plus two HEAD-only `res/xml` rule files. Board 19 hit three baselines at once (HEAD-only docs/test/resources, local == HEAD, locally accumulated). Board 20 repeats that shape with a twist:

- `docs/observability.md` is **locally accumulated**: HEAD has 181 lines, local has 229. The board-04 audit pass inserted a wiring row, added the `Audit chain (board 04)` section and rewrote the Known-gaps block. **Never re-export HEAD over it** — this section is appended to the local file.
- `app/src/test/java/com/openminis/app/crash/ExitInfoCollectorTest.kt` is **HEAD-only in the sparse checkout** (12 `@Test`) → export from HEAD, then extend in place.
- `crash/CrashLogRedactor.kt`, `crash/ExitInfoCollector.kt`, `logging/AppLogger.kt`, `diagnostics/EnvironmentCheck.kt`, `observability/TraceRedaction.kt` are **already on disk and byte-identical to HEAD** → edit in place.
- `CHANGELOG.md`, `AndroidManifest.xml` and `ChatViewModel.kt` carry all earlier accumulated edits → only appended to / wired.

The verification script asserts the local 229-line prefix survives, the board-04 wiring row and Known-gaps block are still present, the original 12 `ExitInfoCollectorTest` method names survive, and no HEAD-only file is accidentally dropped from the final blob upload.

**Scope line.** Board 19 owns the shape of a release. Board 20 owns *the evidence a running app leaves behind*: structured logs, bounded reads, correlation ids, span trees, crash / ANR / native-tombstone reports, pure-function environment self-checks, performance probes, and — this round's concrete finding — whether every one of those writers passes through the same redaction rules before a user can share the file. Board 20 adds **no** metrics pipeline, OTLP receiver, SLO, new probe or remote uploader.

### What is already here (21 PROVIDED, do not rebuild it)

`logging/AppLogger.kt` is opt-in and default-off, caps each day's file at 64 MB (keeping the newest half on truncation), checks size every 1 MB, prunes after 15 days, gates DEBUG on `verbose`, and exposes `drainStats()` with main-thread write-cost counters. `logging/LogcatTailer.kt` captures stdout / stderr plus a priority-filtered logcat tail with an echo filter. `util/TextFiles.kt` stops reading at 2 MB instead of allocating a 200 MB file first. Three tests pin levels, retention and the hot path [citation:1][citation:3][citation:4][citation:13][citation:15][citation:16][citation:17].

`diagnostics/` holds 14 objects: `EnvironmentCheck.evaluate()` is 8 pure `Snapshot → CheckItem` rules (SDK, arm64 ABI, 2/3 GB storage thresholds, notifications, battery optimisation, WebView, rootfs, low RAM) with 10 JVM tests and a `CompatibilityScreen` consumer [citation:10]; `HangDetector` (3 tests), `JankDiag` + `JankDiagStats` (2 tests), `StreamPerfMonitor`, `ResourceWatermark`, `LaunchCycleBeacon`, `MemorySnapshot`, `ContentDiag`, `LargeAllocProbe`, `PerfLongCtx`, `StreamJitterProbe`, `EnvironmentProbe/Banner` cover frame, stream, memory and launch signals [citation:6][citation:18].

`observability/` holds 11 objects (9 at HEAD + board-04 `AuditChain` / `SecurityNoiseRollup`, plus `otlp/OtlpTrace`): W3C-width `TraceIds` / `TraceContext`, `RunTrace` span trees where a retry is a **child**, `SamplingPolicy` decided once per `traceId`, `CostAttribution` with no stale price table, `TraceLog`'s 2 000-event ring and migration bridge, and `TraceRedaction`'s 21 sensitive keys / 27 safe keys / 32-64-512 attribute caps [citation:7][citation:11]. `docs/observability.md` already documents the model, the wiring matrix and an honest Known-gaps list.

`crash/` holds 6 objects: `CrashFileWriter` writes a **redacted** stack trace to `crash-*.log` via `CrashLogRedactor` (11 rules + 400-char line / 24 000-char total caps), `ExitInfoCollector` reads `ApplicationExitInfo` on API 31+ with a persisted high-water mark, 16 records and a 256 kB tombstone head [citation:8], `TombstoneSummary` parses proto and text tombstones under a 64 MB global cap, and `CrashFrequencyDetector` / `NativeCrashHandler` complete the chain. `ui/settings/LogManagementScreen` lists, opens, shares and clears those files and exports OTLP / NDJSON.

### The finding: one directory, two crash writers, one redacted

`CrashFileWriter.write()` does `CrashLogRedactor.redact(stack)`. `ExitInfoCollector.writeReport()` wrote `out.writeText(body)` — the same `filesDir/logs/` directory, the same `.log` extension the log UI shares — with:

- the platform `ApplicationExitInfo.description` (the abort message the collector exists to capture),
- `TombstoneSummary.Result.summary`,
- up to 256 kB of **raw** tombstone head, and
- the `ResourceWatermark` sample.

None of it passed any redactor. A tombstone routinely carries argv, paths and memory-map names, and a pasted credential in an abort message would leave the device through the log screen's share action. This is not a theoretical gap: it is the exact class Android calls "log information disclosure" — sensitive data crossing a trust boundary because an error message or an external component produced it [citation:4][citation:16].

### What board 20 really changes

- **`crash/CrashLogRedactor.kt`**: new `redactUnbounded(text)` exposes the **same 11 rules** without the 24 kB truncation; `redact()` now delegates to it and then applies its 400-char line / 24 000-char total caps, so behaviour is byte-for-byte unchanged for existing callers and the two entry points cannot drift.
- **`crash/ExitInfoCollector.kt`**: writes `CrashLogRedactor.redactUnbounded(body)` instead of `body`. The **unbounded** variant is deliberate: this report already caps its tombstone at `MAX_TRACE_BYTES = 256 kB`, and applying the 24 kB crash-file cap would silently destroy the evidence the report exists to keep. "Bounded" therefore means the composite path is bounded, not that every function truncates.
- **`crash/ExitInfoCollectorTest.kt`**: exported from HEAD (12 `@Test`) and extended with 4 assertions — the write path calls `redactUnbounded`, `redact()` delegates to it, the 256 kB cap is untouched, and the original `description` / `traceInputStream` reads remain.
- **`docs/observability.md`**: this section appended to the local 229-line file.
- **`ChatViewModel.kt`**: one contract line plus three guard verdict/audit lines appended to the send path. All twelve earlier accumulated contract lines remain.
- **7 new Kotlin files** under `diagnostics/contract/` and its test mirror; 3 new test files, 76 new `@Test` (plus 4 new `@Test` in the extended `ExitInfoCollectorTest`).

### Four new pure-JVM objects (`diagnostics/contract/`)

Zero `android.*`, zero `androidx.*`, zero `org.json` imports.

- **`RedactionBoundaryGuard.kt`** — 4 redactors / 5 evidence exits / 11 crash rules / 21+27 trace keys / 13 OAuth params / 6 free-text patterns; `shipped()` returns `BOUNDARY_PARTIAL` (DEGRADED, shippable: the leak path is closed but the four rule tables remain independent), `beforeFix()` returns `LEAK_PATH_DETECTED` (BLOCKED, not shippable).
- **`DiagnosticSignalGuard.kt`** — three pillars, 5 evidence kinds, 14 probes, 8 environment rules / 10 tests, 6 crash objects, 11 observability objects, 2 logging objects; `shipped()` returns `METRICS_DEGRADED`, `withMetrics()` `SIGNALS_READY`, `signalLost()` `SIGNAL_LOST` [citation:7][citation:19].
- **`LogRetentionGuard.kt`** — pins all 17 explicit bounds (64 MB log, 15 days, 2 MB head, 400 / 24 000 crash chars, 16 exit records, 256 kB tombstone head, 64 MB parser cap, 2 000 events, 4 096 spans, 32/64/512 attributes, 2 MB audit-chain rotation) and computes the composite exit-info worst case; `redactUnbounded` correctly has **no** own cap [citation:9].
- **`DiagnosticsSurfaceContract.kt`** — **29 capabilities: 21 PROVIDED / 2 PARTIAL / 6 ABSENT**, continuing boards 8–19's 17→…→28; `requiredGates()` grows from 50 to **51** (the new gate is `shared_crash_redaction_rules`); `line()` carries `observability_doc_lines:229` / `observability_doc_lines_at_head:181` / `redactors:4` / `evidence_exits:5` / `crash_rules:11` / `diagnostic_probes:14`.

Every audit line is redacted NDJSON with `security_boundary: false`; no secret, token, path, id, message or user value is logged, only counts, classes, versions and verdict names.

### Known gaps after this round

- The 2 PARTIAL rows stay partial. The four redactors still keep **independent rule tables**: `TraceRedaction` has no rule for the OAuth `code_verifier` / `device_code` / `user_code` family, `CrashLogRedactor` has no email / phone pattern, and `OAuthLogRedaction` deliberately keeps a 4-char prefix where `TraceRedaction` drops sensitive keys entirely. There is still no aggregate RED/USE metrics layer, no percentile dashboard, no SLO / error budget, no symptom-based alerting, and `AppLogger.drainStats()` still has exactly one consumer (`JankDiag.summarize()`) with no log-screen display [citation:7][citation:19].
- The 6 ABSENT rows are repo-wide zero hits: OTLP/HTTP receiver, remote crash upload with consent, a unified redaction CI gate, cross-process W3C propagation into the sandbox guest / MCP servers, a real-device log regression, and **native-crash redaction** — `NativeCrashHandler` only loads `libminis_crash_handler` and calls `nativeInstall(logsDir)`; the C++ writer bypasses the Kotlin redactor entirely. The first four are already in the existing Known-gaps list; the last two are new to this section.
- Docs/observability.md's pre-existing gaps remain: no currency cost, `record()` sites all emit `turn=0`, the legacy OTLP exporter still has synthetic parents, and no eval dataset back-fill [citation:7][citation:11].
- **No real Kotlin build locally.** Only JRE 11 is available — no kotlinc, gradle or Android SDK. The seven new Kotlin files get lexical delimiter balance, a pure-JVM dependency scan and manual semantic review; the redaction-boundary matrix, signal-pillar decisions, retention arithmetic and 29/51 contract arithmetic are **really compiled and run on a JVM** and checked line-by-line against an independent Python replica. `CrashLogRedactor` is additionally exercised as a real JVM object (rule substitution, no truncation, delegation). Kotlin compilation, the JVM unit-test suite, manifest merge, a Gradle build and real-device log / share behaviour are left to the account-side Actions run after the final atomic commit. These claims must not be conflated.
