# Board 7 · Device control acceptance

Scoring rule, shared with the other boards: 0–10 per dimension; **without
reproducible automation a dimension is capped at 7.0**. 9.0+ needs a
repeatable test, a quantitative result and failure-path coverage. The scores
below come from the tests and source checks in this repository, not from a
review of how complete the code looks. The 12 dimensions and their weights are
executable data in `devicecontrol/DeviceControlRubric.kt`.

## Evidence that can be re-run

| Test | Cases | What it proves |
|---|---:|---|
| `DeviceControlCoreTest` | 23 | composite keys, clock-noise fingerprints, frame index expiry, health state machine, wait signals, observation redaction, goal DSL, journal replay, risk tiers, outcome lines, rubric weights |
| `DeviceControlBoard07WiringTest` | 5 | the objects are on the shipped service / CLI paths; Android 13 gate, event types and pure-JVM boundary |
| `RestrictedSettingsManagerTest` | 7 | install-source classification plus the Android 13 minimum-SDK wiring lock |
| `BrowserBoard06RecheckWiringTest` + existing board suites | — | neighbouring surfaces stay pinned while the device board changes |
| `scripts/audit-sources.py --strict` | — | strict source rules stay at zero |
| `check_kt.py` (local, this board) | 14 files | bracket balance, no trailing whitespace, no Android import in pure-JVM objects |

Kotlin compilation and the full JVM suite passed in `build` run
**#48752135600** on commit `7ce088c` (`unit-tests` success, full suite). A JVM
fake is not a real AccessibilityService: no score below claims a device
measurement.

## Scores

| # | Dimension | Score | Basis |
|---:|---|---:|---|
| 1 | Tree coverage | 7.0 | multi-window roots + `windowForest()` including the IME; no on-device Forest serialisation or split-screen measurement |
| 2 | Node identity | 9.2 | composite `NodeRef`, clock-noise normalisation, frame index with stale detection, `NodeRegistry.relocate`; deterministic tests |
| 3 | Semantic action share | 7.0 | click/text/id/scroll/IME actions are primary, coordinates are fallback; the ≥90% share needs a device task set |
| 4 | Text input robustness | 6.5 | `ACTION_SET_TEXT` → clipboard `PASTE`, password/OTP masking; no custom IME, no secure-keyboard device data |
| 5 | Wait and idempotency | 9.0 | event-driven settle, two stable frames, graded timeouts, idempotency key in the journal; tests on all failure paths |
| 6 | Failure detection and recovery | 9.0 | stuck loop / silent failure / interference / goal drift each map to a recovery; structured `ActionCode` |
| 7 | Terminal judgement | 9.0 | `GoalVerifier` DSL with DONE / CONTINUE / FAILED and `goal verify` CLI; no FFR / OER device baseline |
| 8 | Service liveness | 7.0 | heartbeat, restricted-settings detection, transient-unbind handling, queue freeze; OEM recovery needs real devices |
| 9 | Visual fallback | 7.0 | coordinate hit-test against the top interactive node, `visualFallback` flag; no template-matching device corpus |
| 10 | Safety and approval | 8.5 | deterministic `UiActionRisk`, observation sanitisation, existing `DeviceActionPolicy`, fail-closed confirmation; no device attack corpus |
| 11 | Observability and replay | 9.2 | bounded `ActionJournal`, NDJSON export, before-fingerprint replay, `outcomeLine`, health line |
| 12 | Compatibility and performance | 6.5 | API 26 floor / API 33 baseline, static guards; no PSS, P99 or ROM matrix |

Weighted total (weights in `DeviceControlRubric.kt`): **7.948**. The score
is rounded to three decimals so the diagnostic line is deterministic. Under the
"no evidence, no credit" rule the board does **not** claim the overall 9.0
bar. Six dimensions with only code-and-test evidence (2, 5, 6, 7, 10, 11)
average **8.98**; the remaining six are device-measurement work and are listed
in `EXCEPTIONS.md`.

## Comparison with leading implementations

- AndroidWorld Accessibility Forwarder: multi-window Forest and cross-frame
  uniqueIds are the reference for dimensions 1 and 2. This app has the forest
  and a composite key, but no on-device 100 ms sampling measurement.
- DroidRun Portal: indexed interactive elements and a custom IME are the
  reference for 2 and 4. This app has the index contract but not the IME.
- uiautomator2: wait / retry / session monitoring is the reference for 5. This
  app adds event-driven settling and a fingerprint stable window.
- MobileAgentBench / AutoDroid: terminal judgement and false-finish / over-
  execution rates are the reference for 7. This app has the DSL, not the
  measured rates.
- AndroidReality: the four perturbation failure classes are the reference for
  6. This app implements them as structured signals and recovery actions.

The differentiator available here is the combination of a deterministic health
gate, a replayable action journal and a device-side terminal judgement. Closing
the remaining gap is a device-and-corpus task, not a code-only task.
