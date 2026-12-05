# Roadmap and known gaps

Honest list of what a 2026 audit asked for, what landed, and what is still open.
Ordered by value per unit of risk.

## Landed in 2.1

| audit claim | status now |
|---|---|
| No license | Apache-2.0 + NOTICE |
| No evals at all | 21 deterministic checks + CI scorecard |
| CI tests cannot block a merge | `continue-on-error` removed, results summarised, evals job added |
| Fixed 1/2/4 s retry ladder, 429 collapsed to one label | `RetryPolicy` honours `Retry-After`/`retry-after-ms`/gRPC `retryDelay`, jittered back-off, 408/409/425/5xx/stream-interruption retried |
| No injection defence | `<external_content>` boundary on every tool result + system-prompt rule + marker detector |
| Compaction loses execution state | machine-readable `execution state` block, newest errors verbatim |
| MCP stuck on one protocol revision, no annotations | version negotiation (2026-07-28 → 2025-06-18/2024-11-05), capabilities + `instructions` kept, `readOnlyHint`/`destructiveHint` surfaced |
| Permission surface never reviewed | `docs/permissions.md` + `PermissionSurfaceTest` budget test |
| debug key shipped for releases | injected `MINIS_STORE_*` keystore, `OFFICIAL_SIGNING` flag |
| Runtime binary download (store policy risk) | disabled in the `store` flavour (`ALLOW_ENGINE_DOWNLOAD`) |
| No governance files | `SECURITY.md`, `CONTRIBUTING.md`, `CHANGELOG.md`, issue template, git tags, topics |

## Open, in order

1. **`ChatViewModel` split** — plan in [`architecture.md`](architecture.md). Highest
   risk file in the repo; do it incrementally, one extraction per release, tests first.
2. **R8 full mode + Baseline Profile** — release builds still disable shrinking; the
   dependency graph (reflection-heavy plugins) needs a keep-rule pass before this is safe.
3. **OpenTelemetry traces** — `observability/TraceLog` is in-process only; exporting
   spans (opt-in, local collector) would make long-turn debugging much cheaper.
4. **MCP `tasks`, `elicitation`, resource subscriptions** — the client negotiates the
   version now but only uses tools; sampling/elicitation need UI for mid-call questions.
5. **APK size** — rclone's `libgojni.so` is ~46 MB and dominates the download; a split
   APK (or on-demand module) is the obvious fix, but it changes install/update flows.
6. **Semantic memory** — retrieval is BM25 + hashed-vector + recency decay; a small
   on-device embedding model would improve recall for paraphrases.

## Explicitly not planned

- Cloud execution / hosted sandbox: the whole point is that the phone executes.
- A second agent framework layer: the loop stays a bare `while`, policies stay objects.
