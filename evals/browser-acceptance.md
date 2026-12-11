# Board 6 · Browser acceptance (2026-12-11 recheck)

Scoring rule (from `docs/research/browser-top-tier-research.md`): 0–10 per
dimension, **no reproducible automation caps a dimension at 7.0** (6.0 for
security/injection). 9.0+ needs a repeatable test, a quantitative result and
failure-path coverage. Total ≥9.0 with no dimension below 8.0 is the bar for
"top tier". Scores below are computed from the tests that exist in this
repository, not from a review of how complete the code looks.

## Evidence that can be re-run

| Test | Cases | What it proves |
|---|---:|---|
| `BrowserSurfaceRouterTest` | 10 | **28 capabilities** each have a backend; 84 capability×surface pairs produce honest reroute / unsupported decisions; dead-backend injection fails honestly |
| `BrowserCapabilityFactsTest` | 8 | Lightpanda 1.0.6 CAN return a PNG (layout boxes) but CANNOT do pixel grounding; mislabelling BOX_LAYOUT as PIXEL fails; dead layout backend degrades instead of being called dangerous |
| `BrowserBoard06RecheckWiringTest` | 6 | capability facts, CDP timeout-unknown, late acks, ledger terminal states and the headless tool's box-layout description are pinned to shipped source paths |
| `CdpInflightLedgerTest` | 7 | unacked commands become `UNKNOWN_OUTCOME`, replay is refused, late acks and orphan ids are reported; 1,000 deterministic interleavings |
| `CdpSessionScopeTest` | 10 | `(epoch, sessionId, id)` composite keys do not collide, session ids never leak, three-level retry table, `closeTarget.success` is a note not an unlock, source-level wiring |
| `BrowserActionLedgerTest` | 5 | 200-step bounded ring, replay catches 4 injected defect classes, unknown side effects are not replayable, gate records settle once |
| `BrowserActionPolicyTest` | 19 | all 30 actions explicitly classified, taint / handoff / sensitive-marker gate |
| `BrowserSurfaceContractTest` | 19 | three surfaces, 15 gaps with residuals, WebView baseline, derived gates |
| `BrowserOriginSetTest` | 22 | page content cannot widen the task origin set; handoff after three refusals |
| `tests/web_guard_test.py` | 54 | URL/IP vectors, DNS pinning, redirect re-validation, bounded reads, gzip bombs, robots, pacing, audit |

Three rounds added **46 JVM cases** in total (22 + 14 + 10). Source-level wiring
tests pin the router, both ledgers, the CDP client and the headless tool to
their production entry points. Kotlin compilation and the full JVM suite passed
in `build` run **#48764626554** on commit `2ecf031` (`unit-tests` success); the guest
protocol suite passed in `mcp-protocol` **#48764626794**, `web-toolchain` **#48764626565** and
`secret-scan` **#48764626485** also passed. Historical failures and their fixes are
recorded in `DELIVERY.md` board 6.

## Scores

| # | Dimension | Score | Basis |
|---:|---|---:|---|
| 1 | Coverage | 9.2 | 28-capability matrix with versioned, structured facts (`fidelity` / `source` / `engineVersion` / `probedAt`), reroute/unsupported contract, 84-pair table-driven test; gaps declared rather than hidden |
| 2 | Page representation | 6.5 | no AX `@refs`, no snapshot diff; `AX_TREE_REFS` still ABSENT in the contract; box-layout PNG is not an AX snapshot |
| 3 | Locator fallback | 6.5 | no four-level `ref → semantic → selector → point` chain, no `StaleRef` |
| 4 | Wait stabilisation | 7.0 | `WAIT_FOR_IDLE` / `WAIT_FOR_DOM_STABLE` and CDP `readyState` exist, but no unified WaitPlan or fixture coverage |
| 5 | State and tabs | 8.5 | in-flight ledger + disconnect/reconcile + 1,000 deterministic ops + composite epoch/session key; cookie isolation across sessions still ABSENT |
| 6 | Security boundary | 8.5 | four-layer outbound policy, 54 Python guard cases, 30-action deterministic gate, origin sets, redacted audit lines; no browser-specific 100-case attack corpus |
| 7 | Reliability and recovery | 8.5 | `UNKNOWN_OUTCOME` never auto-retried, three-level retry policy, gate terminal states settled exactly once; no 40-step task success baseline |
| 8 | Performance and resources | 6.5 | no on-device p95, PSS or orphan-process measurements |
| 9 | Extraction quality | 6.5 | no labelled extraction set; `main_region()` is still a regex over `main`/`article` |
| 10 | Injection and permission | 8.0 | taint/origin/action gates and 400-case repo injection suite exist; browser-derived byte coverage not measured at 100% |
| 11 | Observability and replay | 9.2 | bounded action ledger with offline replay verification, CDP in-flight/reconcile/composite-key lines, `browser-route` NDJSON with fidelity provenance, all wired at production entry points |
| 12 | On-device adaptation | 6.5 | static capability/degradation matrix only; no ROM, Doze or accessibility-failure measurements |

Total 91.4 / 12 = **7.62**. The board does **not** reach the 9.0 bar. This is
an honest score, not a completion claim. Dimensions 2, 3, 8, 9 and 12 need a
device, a labelled corpus or a fixture site; dimension 6 needs an attack
corpus; dimension 4 needs a WaitPlan plus fixtures. All are registered in
`EXCEPTIONS.md` H section.

## Comparison with leading implementations

- Playwright / MCP: 9+ on 1/2/3/4/11 (actionability, a11y refs, Trace Viewer);
  the app matches 1 and 11, trails on 2/3/4.
- Stagehand v4: 9+ on 3/7; the official migration guide says verbatim
  "NEVER retry act(): a failed act() may already have clicked or submitted".
  The app now matches the no-replay rule at the CDP transport, retry policy
  and action ledger layers.
- Lightpanda 1.0.6: strongest on 8/9 for a phone; the app uses it for that
  purpose, exposes its box-layout PNG as a low-fidelity structure capability,
  and still hard-routes pixel vision, coordinate clicks and print PDF to the
  on-device surface before dispatch.
- DroidRun / mobile agents: strongest on 12; the app has no equivalent
  on-device measurement.

The differentiator available to this app is the combination of a cheap
semantic engine, a versioned deterministic capability router and an auditable
action ledger. Closing the remaining gap is a device-and-corpus task, not a
code-only task. Full recheck report: `docs/research/browser-2026-12-recheck.md`.
