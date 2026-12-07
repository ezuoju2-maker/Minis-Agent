# Roadmap and known gaps

What is still worth doing, ordered by value per unit of risk.

1. **`ChatViewModel` split** — plan in [`architecture.md`](architecture.md). Highest
   risk file in the repo; do it incrementally, one extraction per release, tests first.
2. **Android lint is unusable on the current toolchain** — AGP 8.7.3 bundles a lint whose
   Compose detectors are compiled against an older Kotlin analysis API than the 2.1.0
   compiler ships, so `lintGithubDebug` aborts on the first composable file
   (`KaSimpleVariableAccessCall`, `RememberInCompositionDetector`). Disabling the detectors
   one by one is whack-a-mole; the fix is an AGP upgrade (8.9+ moves to a lint that matches
   Kotlin 2.1), which must be validated together with the Compose compiler plugin.
3. **R8 full mode + Baseline Profile** — release builds still disable shrinking; the
   dependency graph (reflection-heavy plugins) needs a keep-rule pass before this is safe.
4. **OpenTelemetry traces** — partly done: `docs/observability.md` defines a
   real span tree (`RunTrace`), W3C `TraceContext`, redaction, a parent-aware
   OTLP exporter and a `TraceLog.toRunTrace()` bridge. Board 11 wired live instrumentation
   at the 21 `TraceLog.record()` call sites through an
   `addSink()` observer chain that does not evict the JSONL file sink, added
   deterministic per-trace `SamplingPolicy`, a local in-memory opt-in
   `RunTraceCollector`, and token `CostAttribution` on MODEL spans. Still
   missing: an opt-in OTLP/HTTP receiver with background flush, cross-process
   W3C propagation, currency pricing and an eval dataset back-fill.
5. **MCP capability UI** — the CLI now negotiates both protocol eras, declares
   sampling / elicitation / roots / tasks and gates every method on what the
   server actually negotiated; see [`mcp.md`](mcp.md). Board 12 shipped the
   cross-server isolation policy (`McpIsolationPolicy`): provenance
   correlation, user-named trusted destinations, credential/root scoping and
   fail-closed registration, wired at `McpToolRegistry`, `executeMcpCall`,
   `beginUserTurn` and `ToolResultWrap.part`. Still missing: the dialogs for
   mid-call elicitation and sampling approval, live `tasks/*` and
   `subscriptions/listen` calls, and real-device validation of the modern
   HTTP path.
6. **APK size** — rclone's `libgojni.so` is ~46 MB and dominates the download; a split
   APK (or on-demand module) is the obvious fix, but it changes the install flow.
7. **Semantic memory** — retrieval is BM25 + hashed-vector + recency decay; a small
   on-device embedding model would improve recall for paraphrases.
8. **Translation gaps** — 15 locales are 20–25% behind English; the rest fall back to
   English at runtime. See [`i18n.md`](i18n.md) for the per-locale numbers.

## Sandbox execution (boards 8 and 13)

Done: [`sandbox-execution.md`](sandbox-execution.md) defines one budget, one
termination vocabulary, bounded capture and the redacted audit line. Board 13
made `ExecutionBudget` a real runtime clock (`SandboxBudgetClock`: queue wait
and a seccomp retry consume one deadline), bounded fresh stdout **while it is
read** with `BoundedOutputAccumulator`, and wired live audit emission
(`SandboxRunAudit` → `SandboxAuditLine` + a `sandbox` span in the live
`RunTrace`) at four `ExecutionCoordinator` paths. Still missing: a monotonic
clock, CPU/RSS/file-byte attribution, and a real `rlimit` pass.

## Sandbox runtime audit (board 13)

Done: `SandboxBudgetClock`, `SandboxRunAudit`, bounded stdout/stderr capture
with real `StreamStats`, four call-site paths, one redacted NDJSON line per
command, and CI surfacing of Kotlin compile errors. The remaining limits are in
[`sandbox-execution.md`](sandbox-execution.md#known-gaps): wall-clock jump, no
`rlimit` accounting.

## Live run tracing (board 11)

Done: observer chain, live span collection, sampling, token attribution and
opt-in local export. Remaining gaps are listed in
[`observability.md`](observability.md#known-gaps): no network receiver, no
background flush, turn-less `record()` sites, no cross-process propagation.

## Cross-server MCP isolation (board 12)

Done: `McpIsolationPolicy` with 3 JVM test classes, full call-site wiring and
a redacted NDJSON decision line. Remaining limits are in
[`mcp.md`](mcp.md#known-gaps): verbatim correlation only, no server-side
`roots` / audience enforcement.

## Web toolchain (board 10)

Partly done: [`web-toolchain.md`](web-toolchain.md) defines the three web
surfaces and the four-layer outbound policy. `minis-web` now goes through
`webguard.py` (SSRF, DNS rebinding, redirect re-validation, bounded reads,
RFC 9309 robots, pacing, redacted audit), and both agent-driven browser
navigation paths call `WebUrlPolicy` first. Still missing: JS rendering for the
static fetcher, a numbered accessibility-tree snapshot for the headless tool,
Trafilatura-class main-content extraction, a cross-surface isolation policy,
and real-device validation of pinned TLS + live robots behaviour. Shell
`curl` / `wget` deliberately stay outside the policy (loopback is a legitimate
in-sandbox target).

## Explicitly not planned

- Cloud execution / hosted sandbox: the phone is the execution environment.
- A second agent framework layer: the loop stays a bare `while`, policies stay objects.
- An in-app updater or an app-store listing: a new version is an APK the user installs.
