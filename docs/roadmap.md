# Known gaps

Parts of the app that work but are not finished, roughly by value per unit of risk.
Each item names the limit and what closing it would take.

## Code health

1. **`ChatViewModel` is too large.** Session orchestration, streaming, tool dispatch and
   UI state live in one 13k-line class. Extract one responsibility per release, with
   tests before each move; see [`architecture.md`](architecture.md).
2. **Android lint does not run on this toolchain.** AGP 8.7.3 bundles a lint whose Compose
   detectors are built against an older Kotlin analysis API than the 2.1 compiler, so
   `lintGithubDebug` aborts on the first composable file. The fix is an AGP upgrade
   (8.9+) validated together with the Compose compiler plugin.
3. **Release builds are not shrunk.** R8 full mode needs a keep-rule pass for the
   reflection-heavy plugins before it is safe.

## Observability

See [`observability.md`](observability.md). Run spans, W3C context, redaction, a
parent-aware OTLP exporter and a `TraceLog.toRunTrace()` bridge exist, with live instrumentation wired at every `TraceLog.record()` site through an observer chain that keeps the JSONL sink. Sampling and per-trace token cost attribution are local and
opt-in. Still missing: a network OTLP receiver with background flush, cross-process
propagation, currency pricing, and turn-less `record()` sites.

## Sandbox

See [`sandbox-execution.md`](sandbox-execution.md). One budget, one termination
vocabulary, bounded capture and a redacted `SandboxAuditLine` are in place, and the
budget is a real runtime clock (`SandboxBudgetClock`, monotonic, survives wall-clock
changes). Still missing: CPU/RSS/file-byte attribution and an `rlimit` pass.

## MCP

See [`mcp.md`](mcp.md). Both protocol eras negotiate, capabilities gate every method, and
`McpIsolationPolicy` correlates provenance, honours user-named destinations and fails
closed. Still missing: dialogs for mid-call elicitation and sampling approval, live
`tasks/*` and `subscriptions/listen` calls, and real-device validation of the modern
HTTP path.

## Web

Three web surfaces share one four-layer outbound policy: SSRF and DNS-rebinding checks,
redirect re-validation, bounded reads, RFC 9309 robots, pacing and a redacted audit line.
The headless tool already drops chrome nodes and extracts `main` / `article` text; the
visible browser exposes a numbered accessibility snapshot. Still missing: JS rendering for
the static fetcher, cross-surface isolation, and real-device validation of pinned TLS. Shell `curl` / `wget` deliberately stay outside the policy,
because loopback is a legitimate in-sandbox target.

## Distribution and reach

- **APK size:** rclone's `libgojni.so` is ~46 MB and dominates the download; a split APK
  or on-demand module is the fix, at the cost of a different install flow.
- **Translations:** 15 locales are 20–25% behind English and fall back at runtime; see
  [`i18n.md`](i18n.md) for numbers.

## Explicitly not planned

- Cloud execution: the phone is the execution environment.
- A second agent framework layer: the loop stays a `while`, policies stay objects.
- An in-app updater or app-store listing: a new version is an APK the user installs.
