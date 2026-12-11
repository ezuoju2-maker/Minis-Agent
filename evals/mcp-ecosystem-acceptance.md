# Board 08 · MCP ecosystem acceptance

Evidence date: 2026-12-11. Repository: `ezuoju2-maker/Minis-Agent`, branch `main`.
Scoring discipline is identical to boards 1–7: a dimension with **no automated
evidence is capped at 7.0**, the six security-critical dimensions (1–6) cap the
whole board at 6.0 when evidence is missing, and a JVM contract test is never
reported as a real-device measurement.

## Evidence classes

- **A** — pure JVM unit test, reproducible locally and in the `build` workflow.
- **B** — guest-side stdlib protocol contract test, run by `mcp-protocol.yml`.
- **C** — production wiring locked by a source-level assertion.
- **D** — real device / real third-party MCP server measurement. **None this board.**

## The 12 dimensions

| # | Dimension | Weight | Score | Evidence | Cap applied |
|---:|---|---:|---:|---|---|
| 1 | Protocol version coverage and negotiation | 12% | 9.0 | A+B: five final revisions, 2025-03-26 added on both sides, `chooseVersion` from `data.supported`, dual-era `negotiate` | no D evidence → capped below 9.0 ceiling is not claimed as device-verified |
| 2 | Transport robustness | 10% | 7.0 | B: `Mcp-Method` / `Mcp-Name` and header/body consistency; existing 404 session rebuild | Doze, network switch, SSE retry not measured → capped 7.0 |
| 3 | Authorization completeness | 12% | 7.0 | Existing PKCE / RFC 9728 / RFC 8707 unit tests | App Link callback, enterprise SSO, CIMD not device-tested → capped 7.0 |
| 4 | Token and secret safety | 10% | 6.5 | Static checks and redaction tests; no token in audit lines | root-device extraction and backup leakage untested |
| 5 | Tool definition integrity and drift | 10% | 8.5 | A+C: `McpReapprovalGate` fail-closed stale state, changed hash demands re-approval, wired to `McpToolRegistry` | notification subscription and full-description approval UI still ABSENT |
| 6 | Risk grading and human in the loop | 12% | 8.0 | A: untrusted annotations, MRTR approval gate, credential refusal, URL-mode host display | approval UI usability and false-refusal rate unmeasured |
| 7 | Output validation and context isolation | 8% | 6.5 | Existing `ToolDefinitionGuard` scanning and truncation | `outputSchema` / `structuredContent` validation not implemented this board |
| 8 | Async and task ledger | 8% | 8.5 | A+B: Tasks state machine, terminal states, bounded backoff; MRTR `resultType` parsing | long task killed across process unmeasured |
| 9 | Resources, subscriptions and caching | 5% | 6.5 | Existing `McpResourceWatcher` de-duplication; modern removed-method table | `subscriptions/listen` single stream and `ttlMs` / `cacheScope` not implemented |
| 10 | Discovery and lazy tool loading | 5% | 6.0 | Existing catalogue and manifest qualification | no first-turn latency or traffic measurement |
| 11 | Audit and replay | 5% | 7.0 | A+B: NDJSON lines without descriptions, tokens or opaque state | external anchoring (`AuditChain`) still ABSENT |
| 12 | Interop and ecosystem access | 3% | 6.0 | Dual-stack contract tests; no public leaderboard exists | no real third-party server or Registry pull measured |

Weights sum to 100%. Weighted total: **7.435** (sum rounded to three decimals so
the diagnostic line is deterministic). The four dimensions closed purely by
code and automated tests (1, 5, 6, 8) average **8.50**.

**This board does not claim a 9.0+ top-tier result.** The six security-critical
dimensions all have automated evidence, so the 6.0 whole-board cap is not
triggered; the shortfall is entirely in dimensions that require a real device,
a real remote server, or an approval UI. Those are itemised in `EXCEPTIONS.md`
section N, not folded into the score.

## What is reproducible right now

Run locally (no Android toolchain needed):

```
python3 -m unittest discover -s tests -p '*_test.py'   # guest protocol contracts
python3 scripts/audit-sources.py --strict               # strict rules failing: none
```

The Kotlin suite runs in the `build` workflow's `unit-tests` job. This board
adds 23 JVM cases (`McpMethodPolicyTest` 6, `McpRoundTripTest` 9,
`McpReapprovalGateTest` 8) and updates two existing version/capability
assertions that contradicted the 2026-07-28 changelog. The guest contract suite
adds version-enumeration parity, modern removed-method refusal, MRTR result
classification and standard-header consistency cases.

## What is explicitly not claimed

- No real MCP server from the public ecosystem was connected; interop is
  inferred from contract tests against scripted JSON-RPC frames.
- No OAuth round trip on a device, no App Link callback, no CIMD exchange.
- No `tools/list_changed` notification was delivered over a live transport;
  `McpReapprovalGate` is a policy object with unit tests, not a full
  subscription loop. `McpSurfaceContract` therefore still marks
  `TOOLS_LIST_CHANGED_REAPPROVAL`, `FULL_DESCRIPTION_UI`,
  `BOARD08_RECEIPT_EXTERNAL_ANCHOR` and `KERNEL_MCP_ISOLATION` as ABSENT.
- No public benchmark score is quoted: there is no comparable leaderboard for
  client-side MCP ecosystem maturity.

## CI

Kotlin compilation and the full JVM suite passed in `build` run
**#48759016705** on commit `ad62c86` (`assemble` and `unit-tests` success, full
suite). The guest protocol contract suite passed in `mcp-protocol` run
**#48759016748** (108 tests, including 8 new board-08 cases). Independent
`web-toolchain` **#48759016658** and `secret-scan` **#48759016776** also passed.
Run ids are recorded in `DELIVERY.md` board 8. Unfinished runs are never
written as passed; there were no failed runs for this board.
