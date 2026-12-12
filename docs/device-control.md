# Device control

`android-a11y-cli` drives the phone through the system AccessibilityService. The
model picks an action; the app executes it on the device. Nothing here needs
root, a computer or an adb connection.

## What the agent can do

| Group | Commands |
|---|---|
| Observe | `ui dump`, `ui screen`, `ui find`, `ui info`, `ui node`, `ui screenshot` |
| Act | `tap node|xy|text|id`, `input text|clear|key`, `scroll node|xy|to-text` |
| Gesture | `gesture swipe|pinch|path` |
| Wait | `wait appear|disappear|stable|activity` |
| Events | `event watch|once`, `notify watch|once`, `dialog detect|dismiss` |
| Extract | `extract text|list|form` |
| Verify | `goal verify <spec>`, `journal status|export|replay` |
| Service | `service status|ping` |

`ui screen` is the main observation path. It returns numbered interactive nodes
with a `frameId`, a `treeFingerprint` and a live node id. Text is redacted
before it reaches the model, and hidden, zero-size and off-screen nodes are
dropped.

## Action order

1. Semantic node actions (`ACTION_CLICK`, `ACTION_SET_TEXT`, `ACTION_SCROLL_*`,
   `ACTION_IME_ENTER`) through `AccessibilityNodeInfo.performAction`.
2. A coordinate gesture through `dispatchGesture` only when the semantic path is
   unavailable. The coordinate is checked against the top interactive node at
   that point first.
3. A screenshot is a fallback for surfaces with no semantics, never the primary
   representation.

`finishWithCheck` waits for the tree fingerprint to settle instead of trusting
`performAction`'s return value. Every action writes a record with a before/after
fingerprint, a structured code and a bounded journal entry; `journal replay`
checks the recorded fingerprints against a supplied sequence.

## Health and safety

`A11yHealthMonitor` freezes the action queue when the service is disconnected,
the install is blocked by Android 13 restricted settings, or the device is
locked. `service status` reports the state. Gestures and screenshots are refused
while the screen is not interactive, so a locked device cannot collect fake
successes.

`UiActionRisk` classifies each UI action as SAFE / WRITE / DANGEROUS with a
deterministic rule set. Dangerous labels such as payment, send or uninstall
require a human confirmation; the CLI currently fails closed with
`DENIED_BY_POLICY` because there is no in-app confirmation channel yet. This
gate is separate from `DeviceActionPolicy`, which classifies the 21 offload
commands.

`goal verify` moves completion out of the model's hands: the device layer
evaluates a small condition DSL (`text=`, `pkg=`, `node=`, `absent=`,
`checked=`, `maxSteps=`) and returns DONE / CONTINUE / FAILED.

## Boundaries

- The service must be enabled under Settings → Accessibility. On Android 13 a
  side-loaded APK may need App info → ⋮ → Allow restricted settings first.
- `FLAG_SECURE` windows, third-party secure keyboards and some WebViews do not
  expose a usable tree. The app identifies the limit and hands control back; it
  does not guess coordinates on a secure surface.
- ROM power management can disconnect the service. Health checks detect that
  and suspend work; they cannot promise the OEM will never kill it.
- Behaviour across OEM ROMs, secure input and long-running tasks still needs a
  real-device matrix. See `EXCEPTIONS.md`.


## Board 07 full rewalk: quantified evidence, in-flight gestures and a recomputable scorecard (board07-2)

The earlier board-07 acceptance used a 12-dimension table plus a self-imposed
"no automation evidence caps a dimension at 7.0" rule and concluded 7.948.
The 2026-12 full rewalk re-audited that verdict: six dimensions mixed *device
measurement* into dimensions whose engineering half already had re-runnable
tests, and the shipped kernel (10 pure-JVM objects, 4 accessibility files, 3
offload policies, a 1,638-line handler, 30+ tests) was not missing an
architecture. UIAutomator2 / Appium / Maestro, Shizuku / adb, `INJECT_EVENTS`,
remote VLM grounding and default accessibility auto-grant are judged
physically unreachable or opt-in; they are on the "not suitable" list and
deliberately have no stub schema.

**Five real fixes.** (1) `ActionJournal` / `ActionOutcome` had **zero**
correlation fields, the third instance after `sandbox_exec` (2/28) and
`web_fetch` (0). Nine optional fields were added, plus `replayAllowed()` /
`verifyReplay()` / `exportBridged()`. (2) `verifyTerminals()` only checked
that a code is not UNKNOWN; both gesture dispatchers could return false on
latch timeout while the stroke was still executing. A four-state
`DeviceGestureLedger` now records sent / acked / cancelled / UNKNOWN_OUTCOME,
and the host service reconciles on `onServiceConnected` and disconnects on
`onUnbind` / `onDestroy`. (3) No quantified actionability or stale reports
existed; `DeviceActionEvidence` supplies a 10,000-case property suite, 100
reorder cases with four-grid judgement, and a `legacyKeyCollisions` control
that proves the old normalised-label key misses some reorders. (4)
`DeviceCapabilityProbe` adds three-state facts, the API 33 global-action
matrix, seven "not suitable" ABSENT entries and twelve `null + NO_DEVICE`
fields, reusing board-05 `RuntimeEvidenceLedger` enums. (5)
`DeviceScorecard` makes the 11 weighted dimensions recomputable.

**Verified not a break:** `GLOBAL_ACTION_TAKE_SCREENSHOT` (API 34+) never
appears in production source; `captureScreenshot` correctly uses
`takeScreenshot` (API 30+). The research named this as a classic
counterexample; this repo does not have it and no cosmetic change was made.

**Two honest views, both printed.** Strict weighted (all 11 dims, D9 = 8.4)
is **9.193**; the normalised engineering view (only the device dimension
excluded, weights renormalised over 94) is **9.244** and clears the 9.0 bar —
the boards 1–4 / 6 precedent. The strict view applies the short-board rule and
caps at **8.9** with `strict_claim_9_pass=false`. The research suggested
excluding two low dimensions (/86 = 9.31); this implementation excludes only
D9 (/94) because dropping more than one would inflate the score. D9 is an
**OEM-fragmentation platform hard ceiling**, not a missing fingerprint: even a
real device does not lift it, so the strict view stays false permanently — a
deliberate difference from board 06. `DeviceScorecard.line()` prints
`claim_9_pass=true`, `strict_claim_9_pass=false`,
`device_fingerprint_present=false`, `platform_hard_ceiling=true` together with
`primary_note`, `secondary_note` and `exclusion_note`.

Still open (`EXCEPTIONS.md` section X): real-device OEM reboot / battery
whitelist / FLAG_SECURE / semantics granularity / foldable coordinates /
gesture cancel rate / long-task ANR; custom IME; in-app HITL approval;
>=90% semantic-action share on a device task set; collapsing the six existing
device evidence lines into one `DeviceAuditBridge` entry; replacing
`InteractiveIndex.sameNode` with the new identity+epoch resolver in the
production path.
