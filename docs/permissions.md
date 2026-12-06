# Permission budget

Every `uses-permission` in `app/src/main/AndroidManifest.xml` is listed here with the
reason it exists and who triggers it. The count is capped: `PermissionSurfaceTest`
fails the build when a permission is added without an entry here, so the surface can
only grow deliberately.

| permission | why | triggered by |
|---|---|---|
| INTERNET | model API calls, package installs, web fetch | always |
| ACCESS_NETWORK_STATE | pick a route / detect offline | always |
| FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, FOREGROUND_SERVICE_DATA_SYNC | keep a user-started agent session or a backup alive (no media playback) | when a task runs |
| WAKE_LOCK | finish a turn instead of the CPU sleeping mid-tool | when a task runs |
| POST_NOTIFICATIONS, POST_PROMOTED_NOTIFICATIONS | tell the user a long task finished | user grants at runtime |
| SCHEDULE_EXACT_ALARM, RECEIVE_BOOT_COMPLETED | scheduled tasks fire on time and survive reboot | user creates a schedule |
| REQUEST_IGNORE_BATTERY_OPTIMIZATIONS | long tasks are not killed by Doze | user taps the prompt |
| SYSTEM_ALERT_WINDOW | floating agent bubble / overlay during automation | user enables the overlay |
| REQUEST_INSTALL_PACKAGES | in-app update of the GitHub build | user taps "update" |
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
