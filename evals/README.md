# Evals

Numbers, not vibes. This directory holds the agent-behaviour evaluations that every
change has to keep green, and it is what the scorecard in the release notes is
generated from.

## What is measured

| suite | what it protects | where it lives |
|---|---|---|
| `agent-behaviour` | retry/back-off decisions, prompt-injection boundary, dangerous-command blocking, MCP hint parsing, secret redaction | `app/src/test/java/com/openminis/app/evals/AgentEvalSuiteTest.kt` |
| `security-boundary` | real bypasses from the 2026-12-06 audit, pinned: no-space redirection, recursive protected roots, newline fork bomb, structural secret placeholders, tag-variant injection, approval scope isolation, quote-aware timeout split | `app/src/test/java/com/openminis/app/evals/SecurityBoundaryEvalSuiteTest.kt` |
| `provider-errors` | HTTP status → retryable/terminal classification, Retry-After parsing | `app/src/test/java/com/openminis/app/provider/RetryPolicyTest.kt` |
| `loop-invariants` | what one turn owes the user: an empty or truncated turn is never silent, recovery nudges once then gives up, an interrupted turn is recognised | `app/src/test/java/com/openminis/app/evals/LoopInvariantEvalSuiteTest.kt` |
| `tool-output-budget` | huge tool output keeps head, tail and error lines, and tells the model where the full text went | same file |
| `loop-control` | repeating a no-progress call escalates, different arguments do not, reads wait for the writes they depend on | same file |
| `tool-argument-repair` | a truncated argument tail or near-miss field name is repaired instead of dropped | same file |
| `context-pressure` | offload/compact/exhaust thresholds and the in-loop stop decision | same file |
| `context` | token estimation, compaction boundaries | existing tests under `app/src/test/java/com/openminis/app/data` |

Every case is deterministic and offline: no API keys, no network, no model calls.
That is deliberate — an eval that needs a live provider cannot gate a pull request.

## Run

```bash
./gradlew testDebugUnitTest --tests "com.openminis.app.evals.*"
```

Results land in `app/build/reports/evals/<suite>.json` and `<suite>.md`; CI attaches
them to the run and prints the summary in the job's step summary.

## Adding a case

1. Add a `card.check("what must stay true") { ... }` line to a suite.
2. Keep the check cheap (< 50 ms) and independent of the others.
3. Fix the behaviour rather than the assertion when it fails.

A failing case is a release blocker: the `evals` job in
`.github/workflows/android.yml` is not allowed to fail silently.
