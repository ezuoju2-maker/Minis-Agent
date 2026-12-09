# Permission budget

Every `uses-permission` in `app/src/main/AndroidManifest.xml` is listed here with the
reason it exists and who triggers it. The count is capped: `PermissionSurfaceTest`
fails the build when a permission is added without an entry here, so the surface can
only grow deliberately.

| permission | why | triggered by |
|---|---|---|
| INTERNET | model API calls, web fetch, engine download | always |
| ACCESS_NETWORK_STATE | pick a route / detect offline | always |
| FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, FOREGROUND_SERVICE_DATA_SYNC | keep a user-started agent session or a backup alive (no media playback) | when a task runs |
| WAKE_LOCK | finish a turn instead of the CPU sleeping mid-tool | when a task runs |
| POST_NOTIFICATIONS, POST_PROMOTED_NOTIFICATIONS | tell the user a long task finished | user grants at runtime |
| SCHEDULE_EXACT_ALARM, RECEIVE_BOOT_COMPLETED | scheduled tasks fire on time and survive reboot | user creates a schedule |
| REQUEST_IGNORE_BATTERY_OPTIMIZATIONS | long tasks are not killed by Doze | user taps the prompt |
| SYSTEM_ALERT_WINDOW | floating agent bubble / overlay during automation | user enables the overlay |
| RECORD_AUDIO | voice input, recording transcription | user starts recording |
| CAMERA | scan a QR code / photo capture for the agent | user takes a photo |
| READ_MEDIA_IMAGES, READ_MEDIA_VISUAL_USER_SELECTED, ACCESS_MEDIA_LOCATION | attach photos; read EXIF location only for a chosen photo | user attaches an image |
| READ_EXTERNAL_STORAGE (≤ API 32), WRITE_EXTERNAL_STORAGE (≤ API 29) | legacy storage for older Android | only on old devices |
| MANAGE_EXTERNAL_STORAGE | mount the user's folders into the Linux sandbox | user enables "all files access" in Settings |
| READ_CALENDAR, WRITE_CALENDAR | `android-calendar` CLI | user asks for a calendar action |
| READ_CONTACTS, WRITE_CONTACTS | `android-contacts` CLI | user asks for a contact action |
| ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION | `android-location`, weather, nearby search | user asks for a location action |
| SET_ALARM | create alarms in the Clock app | user asks for an alarm |
| moe.shizuku.manager.permission.API_V23 | privileged actions through Shizuku | user installs and authorises Shizuku |

## Rules

- A permission may exist only for a feature a user can actually reach.
- Anything not needed on modern Android must carry `maxSdkVersion`.
- Runtime permissions are requested at the moment of use, never on first launch.
- Removing a permission is always welcome; adding one needs a line in this table.

## Device action budget (board 07)

The table above bounds what the app can **ask Android for**. It does not bound
what an agent may **do** with those permissions. That is a second budget, and
before board 07 it did not exist in machine-readable form.

`MinisApp` registers **21** `NativeOffloadServer` commands. Each is a CLI the
agent reaches through `shell_execute`. `OffloadPermissionManager` gives a *tool*
one of three levels (`BYPASS` / `ASK_ONCE` / `NOT_ALLOWED`); 12 of the 14 rows in
`toolRegistry` default to `BYPASS`, and `getLevel()` returns `BYPASS` for an
unregistered name. `OffloadGate.enforce/allow` is called inside only **7 of 21**
handlers. So `android-calendar list` and `android-calendar delete` were the same
decision, and `android-open`, `android-notification`, `android-alarm`,
`minis-config`, `minis-scheduled` and eight others had no handler-level gate at
all.

This granularity is what the device-agent literature calls unsafe. An
AccessibilityService is a system-wide capability: once enabled it can read any
app's screen (including OTP fields), observe text changes and inject clicks. A
2025 phone assistant with `INJECT_EVENTS` read a bank balance with no user
intervention and withdrew financial-app operation five days after launch;
commentators describe the same capability as dissolving the app sandbox, with
verification codes capturable before the user sees them. CSA's 2026
computer-use note recommends explicit trust boundaries between privilege levels
and behavioural instrumentation of the action sequence, because CUA collapses
the data/instruction boundary at the visual layer and prompt engineering cannot
fix that structurally. Cambridge/ETH's CaMeLs planner-executor split keeps a
privileged planner away from untrusted environmental content entirely.

### The executor-side gate

`DeviceActionPolicy` is an explicit, pure-JVM table of all **21** commands with
subcommand overrides. It classifies each call as `READ`, `PRIVATE_READ`,
`SIDE_EFFECT`, `IRREVERSIBLE`, `EXTERNAL`, `PRIVILEGED` or `UNREGISTERED`:

- an unregistered command is **DENY**, not `BYPASS`; an unknown subcommand on a
  read-classified command is upgraded to `SIDE_EFFECT` rather than inheriting a
  free pass. `unmapped()` is asserted in CI, so a new command cannot quietly
  acquire a capability;
- a **tainted run** may not read private data (clipboard, notifications,
  contacts, location, photos, sessions), may not reach an AccessibilityService
  or Shizuku action, and may not dial, send or delete. This is the "OTP captured
  before the user sees it" scenario turned into a deterministic rule;
- **irreversible writes** (`delete` / `clear` / `rm` / `disable` / `force-stop`)
  and **outbound communications** (`tel:` / `sms:` / `mailto:` / IM) require an
  explicit human confirmation, clean run or not — the one-minute-undo test.
  Three consecutive refusals hand control back to the user.

The gate is wired at `NativeOffloadServer.handleClient`, the **single** dispatch
point every one of the 21 commands passes through. This is deliberate: a model
that says "I'll pause and check first" cannot be trusted to stop, and if the
real Intent or write is reachable from a retry, a fallback or a debug RPC, a
gate at any other layer is decorative. `DebugMethodRegistry` does expose a
DEBUG-only RPC that invokes offload handlers directly and explicitly "bypasses
the agent loop", so `android-open` carries a second, handler-local scheme check.

The gate is **ADDITIVE**. A verdict of `ALLOW` only permits the call to continue
to the handler, where the existing `OffloadGate` still applies its own
`NOT_ALLOWED` / `ASK_ONCE` decision. `DeviceActionPolicy` can only make the
system stricter; it does not replace or widen user-level permission settings.
`minis-browser-use` is classified `READ` because board 06 already gates that
surface in `BrowserTabPool.execute`, and a second refusal there would be noise.
`--help` / `-h` stays reachable so the agent can still read a command's own
documentation.

### Intent scheme allowlist

`OpenOffloadHandler` used to pass any string to `Intent.ACTION_VIEW`, or to
`Intent.parseUri` for `intent:` / `android-app:` — the classic
Intent-redirection entry point. `DeviceIntentPolicy` replaces that with an
explicit **allowlist**, mirroring `BrowserExternalSchemeHandler` on the WebView
side and Android's own `IntentSanitizer` guidance:

- `http` / `https` / `about` → navigation;
- `geo` / `market` → system viewer;
- `tel` / `sms` / `smsto` / `mms` / `mmsto` / `mailto` / `whatsapp` / `tg` /
  `weixin` → outbound communication, confirmation required;
- `intent` / `android-app` / `file` / `content` / `javascript` / `data` /
  `chrome`, URI permission-grant flags, path traversal, control characters and
  **any unknown scheme** → refused.

The check runs both at the dispatcher and inside `tryOpen`. Error bodies never
echo the URL: it can carry a phone number, a contact name or a token.

### Capability contract

`DeviceCapabilityContract` declares **17** capabilities in the same
PROVIDED / PARTIAL / ABSENT vocabulary as boards 05 and 06: **7 provided,
2 partial, 8 absent**. `requiredGates()` derives the compensating controls from
the missing set alone, and one `device-capability` NDJSON line per task states
the registered/gated/ungated command counts, the absent capability names and
`security_boundary: false`. The audit lines for `device-action`,
`device-intent` and `device-capability` carry only command names, classes,
schemes and rule ids — never the argv values.

## Known gaps

The known gaps below are deliberately not claimed as done:

- **`OffloadGate` still covers only 7 of 21 handlers.** The unified dispatch
  gate covers all 21, but handler-level gates remain additive defence in depth
  for direct-invocation paths.
- **No device-action confirmation UI.** `ApprovalCoordinator` handles *shell*
  commands in `ChatViewModel`; the offload socket handler has no human
  confirmation channel. A `CONFIRM` verdict is therefore implemented as a
  fail-closed `DENY` (exit 126). This is the safe side, but a structured
  per-item preview with the exact recipient / amount / file still needs building.
- **No `ClipDescription.EXTRA_IS_SENSITIVE` / `IS_SENSITIVE`.** A repository
  scan finds zero occurrences. Text copied through `android-clipboard set` is
  shown in plaintext in the keyboard preview; Android explicitly recommends the
  flag for 2FA and payment data. The taint gate and the foreground check are
  mitigations, not the flag.
- **No overlay / tapjacking protection.** Zero occurrences of
  `filterTouchesWhenObscured`, `setHideOverlayWindows`, `HIDE_OVERLAY_WINDOWS`
  or `FLAG_SECURE`, although the app itself draws a `SYSTEM_ALERT_WINDOW`
  overlay. OWASP MASTG-TEST-0340 treats missing obscuration checks on sensitive
  interactions as a failure.
- **No `IntentSanitizer` or explicit component pinning.** Zero occurrences.
  `android-open` now blocks the dangerous schemes, but allowed `https:`/geo:/
  `market:` URIs are still implicit `ACTION_VIEW` intents, and 34 other sites in
  the app add `FLAG_GRANT_READ_URI_PERMISSION`.
- **A11y / notification-listener capabilities are not kernel-isolated.**
  `BIND_ACCESSIBILITY_SERVICE` and `MinisNotificationListenerService` are
  process-wide: an enabled service can read OTP fields and inject clicks across
  the app sandbox. `a11y_cli` / `shizuku_cli` default to `NOT_ALLOWED` and board
  07 denies privileged and private-read actions in a tainted run; neither is an
  isolation boundary.
- **No structured preview, human restatement, 4-eyes, recipient allowlist,
  per-action quota, dry-run or soft-delete / delayed-send window for device
  actions.** `CommandRiskPolicy` recognises `--dry-run` for shell commands only.
- **No full cross-surface information-flow control.** `DataFlowGuard` correlates
  markers, `BrowserOriginSet` confines origins and `DeviceActionPolicy` confines
  actions, but a compromised page can still influence a later tool call on
  another surface through content the model was legitimately allowed to read.
- **No external anchoring for board-07 records.** `device-action`,
  `device-intent` and `device-capability` go to `android.util.Log` /
  `AppLogger`, not to board 04's `audit-chain`. They are evidence in a run
  report, not tamper-evident credentials.
- **No real-device validation.** The gate, the A11y behaviour, OEM clipboard
  privacy panels and overlay obscuration all need an Android 13+ device.
- **`getLevel()` still returns `BYPASS` for an unregistered tool name.** The
  unified dispatch gate now refuses unregistered *commands* before a handler is
  reached, but the permission manager's own fail-open default is unchanged;
  fixing it belongs to a separate change with its own settings migration.

## Verification

- `PermissionSurfaceTest` keeps the Manifest budget at ≤ 29 declared
  permissions and asserts every one appears in this document.
- `DeviceActionPolicyTest`, `DeviceIntentPolicyTest` and
  `DeviceCapabilityContractTest` cover the three pure-JVM objects and pin the
  source-level wiring with `ProductionSources`.
- `audit-sources.py --strict` runs on the synced worktree in the final CI pass;
  build artefacts and on-device behaviour are not claimed by this document.

---

## Background services and notifications (user-sequence board 17 / board17-1)

**Numbering note.** Like boards 14, 15 and 16, `docs/` has no `board 17` label (0 hits), so this round adds no new collision. The historical ones
remain and are NOT renamed: `docs/roadmap.md` + `docs/sandbox-execution.md`
use `board 13` for sandbox runtime audit, `docs/mcp.md` + `docs/security.md`
use `board 12` for MCP isolation, `docs/security.md` has four `(board 04)`
sections, `docs/i18n.md` uses board 15 for language behaviour,
`docs/agent-loop.md` uses board 16 for scheduled tasks, and the remote `main`
commit message itself says `(board 13)`. This section uses `board17-1`.

**Document-baseline note (the sixth direction).** Boards 11–16 hit five
different baselines: HEAD-only → export then edit (11, 13, 15), local already
accumulated → append only (12, 14, 16). Board 17 finds `docs/permissions.md`
**already accumulated by board 07** (189 lines locally, with
`## Device action budget (board 07)`, versus 34 lines in HEAD). It is
therefore appended in place to a DIFFERENT accumulated document; HEAD is never
used to overwrite it. The 34-line HEAD prefix is asserted line-by-line by the
verification script, and board 07's `## Verification` section above is left
byte-identical.

**Scope line.** Board 16 is "scheduled tasks" and owns WHEN a task is armed,
permission recovery, recurrence grammar and post-fire reliability. Board 17
owns the Android FOREGROUND-SERVICE lifecycle that keeps a run alive, the
notification surface that makes it visible, and the platform restriction
matrix around both. Board 17 touches `offload/AlarmReceiver`, one manifest
receiver entry, `AgentForegroundService` and `ChatViewModel`; it does NOT
redefine `ScheduledTaskManager`, `ScheduledTask`,
`ScheduledTaskAlarmReceiver` or any board-16 run-history semantics.

### 18 capabilities already shipped (acknowledge first)

This is the thickest surface audited so far: 3 FGS classes, 8 notifier
objects, 37 service/notification test files and **342 existing `@Test`
methods**. Before listing gaps, here is what is already there.

`AndroidManifest.xml` declares `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_SPECIAL_USE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`,
`SYSTEM_ALERT_WINDOW`, `POST_NOTIFICATIONS` and
`POST_PROMOTED_NOTIFICATIONS`, and gives EACH of the three services an
`android:foregroundServiceType` (`specialUse`, `dataSync`, `dataSync`) —
exactly what Android 14 requires, otherwise `startForeground()` raises
`MissingForegroundServiceTypeException` [citation:2][citation:12][citation:22].
`AgentForegroundService.enterForeground()` calls the typed 3-arg
`startForeground(id, n, FOREGROUND_SERVICE_TYPE_SPECIAL_USE)` on API 34+, the
`0`-typed form on Q, the plain form below, and retries plain on a typed
failure; `OAuthWaitService` uses `ServiceCompat.startForeground(...,
FOREGROUND_SERVICE_TYPE_DATA_SYNC)` [citation:2][citation:22].

Both `AgentForegroundService.startService()` and `OAuthWaitService.start()`
catch `ForegroundServiceStartNotAllowedException` (API 31+) and degrade to
"the run continues without the foreground service; retried when the app comes
to the foreground"; `SessionActivityTracker.startServiceIfNeeded()` really
does retry, and `FgsStartGuardTest` pins the guarded shape
[citation:1][citation:10][citation:21]. `BackupForegroundService.onTimeout(Int,
Int)` and `OAuthWaitService.onTimeout(Int, Int)` release locks,
`stopForeground` and `stopSelf()` for the Android 15 dataSync 6-hour limit;
`MinisApp` installs an uncaught-exception handler matching
`RemoteServiceException$ForegroundServiceDidNotStopInTimeException` and stops
the service before deferring to ACRA [citation:3][citation:13][citation:23].

On the notification side, 8 notifiers gate on
`NotificationManagerCompat.areNotificationsEnabled()` and
`ContextCompat.checkSelfPermission(POST_NOTIFICATIONS)` on API 33+ — Android
13 makes it a runtime permission and new installs default to denied
[citation:4][citation:14][citation:15]. Channels are created once per id with
`IMPORTANCE_DEFAULT` / `IMPORTANCE_HIGH`; `ScheduledTaskManager` deletes an
obsolete channel once per process. All `setContentIntent()` calls use
`PendingIntent.getActivity(...)` with `FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE`,
i.e. a DIRECT activity launch — the Android 12 notification-trampoline
restriction is already satisfied [citation:4][citation:24].
`setOnlyAlertOnce`, `setOngoing`, `setSilent`, `setGroup`, `setAutoCancel`,
`setPriority`, `setCategory`, `setProgress` and
`setForegroundServiceBehavior(FOREGROUND_SERVICE_IMMEDIATE)` are all in use.

`AgentForegroundService.buildPromotedNotification()` (`RequiresApi(BAKLAVA)`)
uses `Notification.ProgressStyle`, `setShortCriticalText`, a raw
`EXTRA_REQUEST_PROMOTED_ONGOING` extra and the platform
`hasPromotableCharacteristics()` self-check with a full diagnostic line;
`DynamicIslandSupport` TTL-caches `canPostPromotedNotifications()` with a 5 s
window [citation:6][citation:16]. Wake locks are always acquired with a
deadline (10 min in the agent FGS, 6h cap in the backup FGS) and released in
`releaseLocks()` / `onDestroy()`; `ToolOverlayController` and
`BackgroundSettingsScreen` check `Settings.canDrawOverlays()` and launch
`ACTION_MANAGE_OVERLAY_PERMISSION` — `SYSTEM_ALERT_WINDOW` is one of the few
Android 12 background-FGS-start exemptions, and Android 15 additionally
requires a VISIBLE overlay [citation:20]. `MinisApp.onTrimMemory()` handles
five trim levels and releases bitmap caches [citation:9]. Finally
`leaveForeground()` uses `STOP_FOREGROUND_REMOVE` + `stopSelfResult(startId)`,
`onStartCommand` returns `START_NOT_STICKY`, and `FgsStartAfterStopTest` /
`FgsIdleRevivalTest` pin the stop / revival races. Board 16's 25-capability
(17/2/6) contract with 47 gates is untouched.

### Three real gaps (all reproducible zero hits, none denies the above)

1. **The platform's FGS-start exemption list was invisible.**
   `ACTION_TIME_SET` (the value `android.intent.action.TIME_SET`, i.e.
   `Intent.ACTION_TIME_CHANGED`), `DATE_CHANGED`,
   `LOCALE_CHANGED`, `LOCKED_BOOT_COMPLETED`, `TRANSACTION_DETECTED` and
   `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND` were **0
   hits** in kt + xml; `TIMEZONE_CHANGED` had exactly 2 hits, both in
   `MinisApp.kt`'s dynamic `sandboxSystemReceiver`, which forwards to
   `ExecutionCoordinator.broadcastTimezoneChange()` for the SANDBOX only
   [citation:1][citation:11][citation:20]. The official Android 12 exemption
   list names `ACTION_TIMEZONE_CHANGED`, `ACTION_TIME_CHANGED` and
   `ACTION_LOCALE_CHANGED` explicitly. Worse, `AlarmReceiver.onReceive()` had
   no branch for them: any one of these broadcasts would have fallen through
   to the alarm-notification branch, read `EXTRA_ALARM_ID` (default
   `"unknown"` / `"Alarm"`) and posted a **spurious "Minis Alarm"
   notification**. This also closes board 16's documented
   `clock_change_rearm_gap`: `registerAlarm()` arms `RTC_WAKEUP` with an
   ABSOLUTE wall-clock `triggerAt`, so a clock jump fires a task early, late
   or not at all until something else calls `rescheduleAll()`.
2. **Notification capability state is only read at post time.**
   `USE_FULL_SCREEN_INTENT` / `setFullScreenIntent` /
   `canUseFullScreenIntent()` / `ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT` are
   **0 hits**. Android 14 grants FSI by default only to calling and alarm
   apps, Play revokes it for everything else, and the app must call
   `canUseFullScreenIntent()` before use [citation:7][citation:17]. The repo
   HAS alarm features but uses heads-up notifications instead — compliant by
   omission, not by an asserted policy.
   `ACTION_APP_BLOCK_STATE_CHANGED` /
   `ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED` are also **0 hits**, so a
   user disabling the app or one channel is only discovered at post time
   [citation:4][citation:14]. `POST_PROMOTED_NOTIFICATIONS` is declared but
   never checked at build time; the promoted path writes the raw extra string
   `"android.requestPromotedOngoing"` rather than the typed
   `setRequestPromotedOngoing()` builder API [citation:6][citation:16].
3. **No FGS task-manager stop state, no unified durable scheduler.**
   `stop-app` / `FGS_TASK_MANAGER` / an explicit "user stopped from task
   manager" state are **0 hits** in the service layer. Since Android 13 a
   user can stop the app from the notification drawer: the whole process is
   removed, the back stack is cleared, media stops, the FGS notification
   disappears — yet scheduled jobs still run and alarms still fire
   [citation:5][citation:15]. `androidx.work` / `WorkManager` / `Expedited` /
   `setForeground` are also **0 hits** (the same cross-board gap board 16
   recorded); WorkManager is the recommended API for persistent background
   work with expedited jobs and long-running workers backed by a foreground
   notification [citation:8][citation:18][citation:21]. Board 17 records the
   boundary rather than introducing a second scheduler with no migration
   plan, and does NOT duplicate board 16's row.

A fourth, preventive gap: `MissingForegroundServiceTypeException` is **0
hits**. All 3 services DO declare a type, so this is not a live crash —
`enterForeground()` catches `Throwable` and retries plain — but the specific
exception is neither named nor tested.

### Four new pure-JVM objects (`service/contract/`)

Zero `android.*`, zero `androidx.*`, zero `org.json` imports.

- **`ForegroundServiceStartPolicy.kt`** — models all **14** Android 12
  background-start exemptions, the three API boundaries (31 background-start /
  34 type-required / 35 dataSync timeout), the 6h dataSync cap, and
  `ALLOW` / `DEFER_TO_FOREGROUND` / `BLOCKED_BY_TYPE` / `NOOP` verdicts.
  `onSystemBroadcast()` maps each wired action to ALLOW + re-arm;
  `clockActions()` and `broadcastExemptions()` make the matrix assertable.
- **`SystemBroadcastRecoveryGuard.kt`** — the four wired action VALUES
  (`TIME_SET`, `DATE_CHANGED`, `TIMEZONE_CHANGED`, `LOCALE_CHANGED`),
  `onBroadcast()` returning `REARM_ALL_ALARMS` + `is_fgs_start_exemption` +
  `rtc_trigger_drifts` + `must_return_early`, and `basisFor()` classifying
  CALENDAR as `WALL_CLOCK` and AFTER/INTERVAL as `ELAPSED`, exactly as board
  16's `RecurrenceGuard` did. `audit()` names the board-16 gap it closes.
- **`NotificationCapabilityGuard.kt`** — **18** shipped capabilities vs **9**
  missing features, `inspect()` returning `READY` / `DEGRADED` / `BLOCKED` /
  `UNKNOWN` with a `postable` boolean, `promotedRequirements()` listing the 9
  platform conditions for a promoted ongoing notification, and
  `fsiPolicy()` naming the compliant-by-omission decision.
- **`ForegroundServiceSurfaceContract.kt`** — **26 capabilities: 18 PROVIDED /
  2 PARTIAL / 6 ABSENT**, continuing boards 8–16's 17→18→…→25;
  `requiredGates()` grows from 47 to **48**; `line()` carries
  `services:3` / `fgs_permissions:3` / `existing_service_tests:342` /
  `notifiers:8`.

### Wiring (2 real behaviour changes + 3 verdict lines)

- **`AndroidManifest.xml` + `offload/AlarmReceiver.kt` (the real change).**
  The `AlarmReceiver` intent-filter now declares the four clock / locale
  actions, and `onReceive()` emits a `SystemBroadcastRecoveryGuard` verdict
  plus a `ForegroundServiceStartPolicy` exemption verdict, calls
  `ScheduledTaskManager.rescheduleAll()`, then returns EARLY. That early
  return is what prevents the spurious alarm notification; the re-arm is what
  closes board 16's `clock_change_rearm_gap` and honours the platform's own
  FGS-start exemption list. Board 16's exact-alarm permission branch, the
  BOOT / MY_PACKAGE_REPLACED branch and the alarm-notification fall-through
  are all preserved verbatim.
- **`service/AgentForegroundService.kt`** — `startService()` emits an
  ADVISORY `ForegroundServiceStartPolicy.line(...)` before the call. It is a
  LOG, NOT a gate: the `return try { ... } catch (e: IllegalStateException)`
  shape stays byte-identical in spirit so the 342 existing JVM tests,
  especially `FgsStartGuardTest`'s source assertions, are untouched. A second
  gate here would have broken them.
- **`ui/chat/ChatViewModel.kt`** — the send path appends
  `ForegroundServiceSurfaceContract.line()`, a
  `NotificationCapabilityGuard.inspect()` verdict,
  `ForegroundServiceStartPolicy.audit()` and
  `SystemBroadcastRecoveryGuard.audit()`. All nine earlier accumulated
  contract lines remain.
- **`scheduled/ScheduledTaskManager.kt`, `ScheduledTask.kt`,
  `ScheduledTaskAlarmReceiver.kt`, `BackupForegroundService.kt`,
  `OAuthWaitService.kt`, `DynamicIslandSupport.kt` stay byte-identical to HEAD.** They are pure-JVM unit-test targets (342 existing `@Test` methods);
  verdict lines live in the Android layer instead — the same boundary boards
  15 and 16 established.

Every audit line is redacted NDJSON with `security_boundary: false`; no
notification text, task label, prompt, preview or session id is logged, only
counts, tags, modes and verdict names.

### Known gaps after this round

- The start-path verdict is advisory, not a gate. `LOCKED_BOOT_COMPLETED`,
  `TRANSACTION_DETECTED`, Companion Device Manager and high-priority FCM are
  still 0 hits (arguably inapplicable to an on-device agent, but recorded).
- `USE_FULL_SCREEN_INTENT`, `canUseFullScreenIntent()`, the FSI settings route,
  both block-state broadcasts and the typed `setRequestPromotedOngoing()`
  builder are still absent. A user disabling notifications or a channel is
  still only discovered at post time.
- No `MissingForegroundServiceTypeException` handling, no FGS task-manager
  `stop-app` regression case, no WorkManager / expedited alternative, no
  notification SLO or run-level monitoring.
- **No real Kotlin build locally.** Only JRE 11 is available — no kotlinc,
  gradle or Android SDK. The four new objects get lexical delimiter balance,
  a pure-JVM dependency scan and manual semantic review; the exemption matrix,
  clock-broadcast recovery verdicts, notification capability ladder and DST /
  FGS API boundary arithmetic are **really compiled and run on a JVM** and
  checked line-by-line against an independent Python replica. Kotlin
  compilation, the JVM unit-test suite, manifest merge and on-device FGS /
  notification behaviour are left to the account-side Actions run after the
  final atomic commit. These two claims must not be conflated.

