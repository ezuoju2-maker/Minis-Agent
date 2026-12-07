# Architecture notes

## Layers

```
ui/            Compose screens + ChatViewModel (orchestration, UI state)
agent/         loop limits, approvals, loop detector, guards, sub-agent jobs
agent/loop/    per-run budget, exit ladder, completion contract + one-line turn trace
data/context/  context ledger, compaction guard, deterministic tool ordering + prefix trace
provider/      one adapter per wire protocol (Anthropic, OpenAI-compatible, Gemini, Qoder)
               + HttpErrorClassifier (shared HTTP taxonomy) and RetryPolicy
observability/ TraceLog (flat event ring + observer chain), RunTrace (span tree),
               live RunTraceCollector, SamplingPolicy, CostAttribution,
               TraceContext (W3C propagation), TraceRedaction, OtlpTrace exporter
mcp/          protocol eras, capability set + gate, elicitation/sampling guards,
              cross-server isolation policy (board 12),
              task ledger, resource watcher (mirrors the guest Python layer)
web/          outbound URL policy, redacted fetch audit line, content boundary
              (mirrors the guest webguard.py layer)
tools/         tool implementations, registry, deferred search, health rollup + MCP bridge
sandbox/       PRoot kernel, rootfs, mounts, checkpoints, execution budget
               (ExecutionBudget), bounded stdout/stderr capture (board 13),
               ShellTermination, live SandboxRunAudit + SandboxBudgetClock
data/          repositories, models, ContextPolicy (token estimation & compaction)
memory/        retrieval: three-way recall scoring, hybrid index, golden-set eval
docs/context-engineering.md describes the pressure ladder, cache-prefix rules and memory recall
docs/providers.md describes the four wire dialects, usage normalisation and the error taxonomy
docs/observability.md describes the run span tree, live instrumentation (board 11),
              redaction boundary and OTLP export
docs/sandbox-execution.md describes the execution budget, termination taxonomy,
               bounded capture, live audit emission, the runtime clock (board 13)
               and PRoot limits
docs/mcp.md describes the two MCP eras, capability negotiation, the feature
              gates and cross-server isolation
docs/web-toolchain.md describes the three web surfaces, the four-layer SSRF
              policy, robots/pacing and the remaining gaps
docs/tools.md describes the registry, deferred search and per-tool health rollup
```

The rule that keeps this maintainable: **policy lives in small objects, the
ViewModel only wires them together**. `RetryPolicy`, `UntrustedContent`,
`CommandRiskPolicy`, `PathAccessPolicy`, `ToolLoopDetector`, `ContextPolicy`,
`McpToolCatalog`, `MemoryRetrieval`, `HybridMemoryIndex`,
`HttpErrorClassifier`, `RunTrace`, `TraceContext`, `TraceRedaction`,
`ExecutionBudget`, `SandboxBudgetClock`, `SandboxRunAudit`,
              `BoundedOutputAccumulator`, `ShellTermination` and
`SandboxAuditLine`, `SamplingPolicy`, `CostAttribution`, `RunTraceCollector`,
`McpCapabilitySet`, `McpFeatureGate`, `McpIsolationPolicy`, `McpElicitation`,
`McpSamplingGuard`, `McpTaskLedger` and `McpResourceWatcher`, `WebUrlPolicy`,
`WebFetchAuditLine` and `WebContentBoundary` are all pure enough to unit-test
without Android.

## Known debt: `ChatViewModel`

`ui/chat/ChatViewModel.kt` is ~13k lines and `runAgentLoopBody` is a single
~3k-line function. It works, and it is the highest-risk file in the repo. The
extraction plan, in order of value per unit of risk:

1. **Retry decisions** — done: `provider/RetryPolicy` owns classification, hints and
   back-off; the ViewModel only renders the countdown.
2. **Loop engine** — partly done: `agent/loop/TurnDecision` owns the exit ladder and
   `CompletionContract` owns the completion gate, both behavioural-tested and wired into
   the no-tool-call exit. Still to do: move the turn loop itself into
   `agent/loop/TurnRunner` with an explicit `TurnState` (history, pending tool calls,
   accumulated text, budget). The loop stays a bare `while` — no framework — but becomes
   testable without a ViewModel.
3. **Tool dispatch** — `executeTool`'s `when(name)` becomes a registry of
   `ToolHandler`s; each handler gets its own file and its own test.
4. **Persistence glue** — `persistAssistantTurn` / `persistToolResultMessage` move to a
   `ChatTranscriber` that owns parts JSON.

Until then: new logic goes into `agent/`, `provider/`, `tools/`, or `data/` — not into
another `private fun` on the ViewModel. `CONTRIBUTING.md` makes this a review rule.

## Request path, once

```
user message
  → ContextPolicy (estimate tokens, compact if needed, spill large parts)
  → provider.buildRequest (prompt caching, tool schemas, external_content wrapper)
  → streaming response
  → tool calls → approval → sandbox/browser/MCP → trimmed result
  → ToolResultWrap.part (wraps untrusted content) → next turn
```

Failure handling at each hop: providers call `HttpErrorClassifier` (the single
HTTP taxonomy) to map status into `LLMError`, the loop asks `RetryPolicy`
whether to wait (and how long), then falls back to the next model in the group
if the failure is terminal for that model. Qoder is the one exception — see
`docs/providers.md`. Every decision is a candidate span; see
`docs/observability.md` for the run trace contract, the live collector
and the wiring matrix.
Shell execution adds one structured audit line per command; see
`docs/sandbox-execution.md`.
