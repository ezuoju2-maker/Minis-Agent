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
