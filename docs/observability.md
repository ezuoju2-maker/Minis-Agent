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

## Wiring matrix (boards 1–6)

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

`HttpErrorClassifier.line()` already emits one NDJSON classification line;
`RunTrace` is where those lines get a parent.

## Known gaps

- **Call sites are not yet wired.** `ChatViewModel` still calls
  `TraceLog.record()` (20 sites) and `ApplyPatchTool` one. The span tree is
  produced by the bridge, not by live instrumentation.
- **No local collector.** Export is an explicit JSON blob from the log screen;
  there is no opt-in OTLP/HTTP receiver, sampling policy or background flush.
- **No cost attribution.** `LLMUsage` is normalised in `usage/ProviderUsage.kt`
  but not yet attached to MODEL spans as `input_tokens` / `output_tokens` /
  `cache_read_tokens`.
- **No eval dataset back-fill.** Redacted traces are ready to be turned into golden /
  negative / edge-case sets, but no pipeline does it yet.
- **Legacy exporter remains.** `OtlpTrace.toOtlpJson(events, ...)` still has
  synthetic parents; it is kept for compatibility, not for new integrations.
