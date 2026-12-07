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

## Live instrumentation (board 11)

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

### Cost attribution (board 11)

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

## Wiring matrix (boards 1–6, live board 11)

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
| 5 | `MemoryRetrieval` / `HybridMemoryIndex` | RETRIEVAL, index version, recalled ids |
| 6 | `HttpErrorClassifier` / `RetryPolicy` | RETRY, FALLBACK, `wire`, `http_status`, `retry_after_ms` |
| 11 | `RunTraceCollector` / `SamplingPolicy` / `CostAttribution` | live TURN/TOOL/GUARD/MODEL spans, token attributes |
| 13 | `SandboxRunAudit` / `SandboxAuditLine` | one SANDBOX span + one redacted `sandbox_exec` line per execution |

Board 13 (sandbox) added the first non-`ChatViewModel` producer: `ExecutionCoordinator`
calls `SandboxRunAudit.emit()`, which records a `kind = "sandbox"` event carrying
the termination reason. The full redacted `SandboxAuditLine` is written to
`AppLogger` and shares the collector's `traceId`.

See board 13 in `docs/sandbox-execution.md` for the full audit contract.

`HttpErrorClassifier.line()` already emits one NDJSON classification line;
`RunTrace` is where those lines get a parent. Board 11 wires the 21
`TraceLog.record()` sites through the observer chain without touching a
single call site.

## Known gaps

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
