# Roadmap and known gaps

What is still worth doing, ordered by value per unit of risk.

1. **`ChatViewModel` split** — plan in [`architecture.md`](architecture.md). Highest
   risk file in the repo; do it incrementally, one extraction per release, tests first.
2. **R8 full mode + Baseline Profile** — release builds still disable shrinking; the
   dependency graph (reflection-heavy plugins) needs a keep-rule pass before this is safe.
3. **OpenTelemetry traces** — `observability/TraceLog` is in-process only; exporting
   spans (opt-in, local collector) would make long-turn debugging much cheaper.
4. **MCP `tasks`, `elicitation`, resource subscriptions** — the client negotiates the
   version now but only uses tools; sampling/elicitation need UI for mid-call questions.
5. **APK size** — rclone's `libgojni.so` is ~46 MB and dominates the download; a split
   APK (or on-demand module) is the obvious fix, but it changes the install flow.
6. **Semantic memory** — retrieval is BM25 + hashed-vector + recency decay; a small
   on-device embedding model would improve recall for paraphrases.
7. **Translation gaps** — 15 locales are 20–25% behind English; the rest fall back to
   English at runtime. See [`i18n.md`](i18n.md) for the per-locale numbers.

## Explicitly not planned

- Cloud execution / hosted sandbox: the phone is the execution environment.
- A second agent framework layer: the loop stays a bare `while`, policies stay objects.
- An in-app updater or an app-store listing: a new version is an APK the user installs.
