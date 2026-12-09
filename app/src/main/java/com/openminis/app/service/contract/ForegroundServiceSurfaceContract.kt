package com.openminis.app.service.contract

/**
 * Machine-readable capability contract for the BACKGROUND-SERVICE and
 * NOTIFICATION surface (user-sequence board 17 / board17-1).
 *
 * Boards 08..16 declared 17 / 18 / 19 / 20 / 21 / 22 / 23 / 24 / 25
 * capabilities (9..17 PROVIDED, 2 PARTIAL, 6 ABSENT). Board 17 declares
 * **26 (18/2/6)** — one more PROVIDED row. `requiredGates()` grows from 47 to
 * **48**.
 *
 * SCOPE LINE: board 16 is "scheduled tasks" and owns WHEN a task is armed,
 * permission recovery, recurrence grammar and post-fire reliability. Board 17
 * owns the Android FOREGROUND-SERVICE lifecycle that keeps a run alive, the
 * notification surface that makes it visible, and the platform restriction
 * matrix around both. Board 17 touches `offload/AlarmReceiver`, one manifest
 * receiver entry, `AgentForegroundService` and `ChatViewModel`; it does NOT
 * redefine `ScheduledTaskManager`, `ScheduledTask`, `ScheduledTaskAlarmReceiver`
 * or any of the board-16 run-history semantics.
 *
 * Numbering note: `docs/` has no `board 17` label at all (0 hits), so this
 * board adds no new collision — same as boards 14, 15 and 16. The historical
 * ones remain and are NOT renamed: `docs/roadmap.md` +
 * `docs/sandbox-execution.md` use `board 13` for sandbox runtime audit,
 * `docs/mcp.md` + `docs/security.md` use `board 12` for MCP isolation,
 * `docs/security.md` has four `(board 04)` sections, `docs/i18n.md` uses
 * board 15 for language behaviour, `docs/agent-loop.md` uses board 16 for
 * scheduled tasks, and the remote `main` commit message itself says
 * `(board 13)`.
 *
 * The 2 PARTIAL rows are exactly the two directions board 17 improves:
 *  - **FGS background-start exemption awareness** gains a real behaviour
 *    change: four clock / locale actions are declared on `AlarmReceiver` and
 *    `onReceive()` re-arms all alarms under a verdict. Still absent:
 *    LOCKED_BOOT_COMPLETED / NFC / Companion Device Manager, and the start
 *    verdict is ADVISORY so the 342 existing JVM tests keep their try/catch.
 *  - **Notification capability state** has a real spine (POST_NOTIFICATIONS,
 *    channels, trampoline-safe intents, promoted ongoing) but no FSI preflight,
 *    no block-state broadcasts, no typed promoted builder.
 *
 * The 6 ABSENT rows are repo-wide zero hits or documented limitations,
 * verified with `git grep` against HEAD (kt / xml / gradle, comments and
 * string literals excluded).
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object ForegroundServiceSurfaceContract {

    const val TAG = "fgs-notification-surface"
    const val POLICY_VERSION = "board17-1"
    const val SERVICE_COUNT = 3
    const val FGS_PERMISSIONS = 3
    const val EXISTING_SERVICE_TESTS = 342
    const val NOTIFIER_COUNT = 8
    const val PROVIDED_COUNT = 18
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        FGS_PERMISSION_AND_TYPE_DECLARATION,
        TYPED_START_FOREGROUND,
        SERVICECOMPAT_START_FOREGROUND,
        BACKGROUND_START_REFUSAL_CATCH,
        ANDROID15_ON_TIMEOUT,
        FGS_TIMEOUT_UNCAUGHT_BACKSTOP,
        POST_NOTIFICATIONS_RUNTIME_CHECK,
        NOTIFICATION_CHANNELS,
        TRAMPOLINE_SAFE_CONTENT_INTENT,
        NOTIFICATION_HYGIENE_FLAGS,
        PROMOTED_ONGOING_BUILD,
        PROMOTED_CAPABILITY_CACHE,
        WAKELOCK_WITH_DEADLINE,
        OVERLAY_PERMISSION_GUIDANCE,
        BOOT_AND_PACKAGE_REARM,
        TRIM_MEMORY_RELEASE,
        FGS_LIFECYCLE_STOP,
        ACCUMULATED_BOARD16_CONTRACT,
        FGS_BACKGROUND_START_EXEMPTIONS,
        NOTIFICATION_CAPABILITY_STATE,
        FSI_PERMISSION_AND_PREFLIGHT,
        BLOCK_STATE_BROADCASTS,
        LOCKED_BOOT_NFC_COMPANION,
        MISSING_TYPE_EXCEPTION_HANDLING,
        FGS_TASK_MANAGER_STOP_ORCHESTRATION,
        WORKMANAGER_EXPEDITED_ALTERNATIVE,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.FGS_PERMISSION_AND_TYPE_DECLARATION, Status.PROVIDED,
            "AndroidManifest.xml declares FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, FOREGROUND_SERVICE_DATA_SYNC, WAKE_LOCK, SYSTEM_ALERT_WINDOW, POST_NOTIFICATIONS and POST_PROMOTED_NOTIFICATIONS; all 3 services carry android:foregroundServiceType (specialUse, dataSync, dataSync). Android 14 requires a declared type and a type-specific permission or startForeground() throws MissingForegroundServiceTypeException [citation:2][citation:12][citation:22]"),
        GapFact(Gap.TYPED_START_FOREGROUND, Status.PROVIDED,
            "service/AgentForegroundService.enterForeground() calls the 3-arg typed startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) on API 34+, the 0-typed form on Q, the plain form below, and retries plain on a typed failure; contractStub() satisfies the FG contract before onStartCommand branches. ServiceCompat.startForeground is the documented best practice [citation:2][citation:22]"),
        GapFact(Gap.SERVICECOMPAT_START_FOREGROUND, Status.PROVIDED,
            "service/OAuthWaitService.goForeground() uses ServiceCompat.startForeground(this, id, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) and ServiceCompat.stopForeground(STOP_FOREGROUND_REMOVE)"),
        GapFact(Gap.BACKGROUND_START_REFUSAL_CATCH, Status.PROVIDED,
            "AgentForegroundService.startService() and OAuthWaitService.start() catch IllegalStateException / ForegroundServiceStartNotAllowedException (API 31+) and degrade to 'the run continues without the foreground service; retried when the app comes to the foreground'; SessionActivityTracker.startServiceIfNeeded() really retries, and FgsStartGuardTest pins the guarded shape [citation:1][citation:10][citation:21]"),
        GapFact(Gap.ANDROID15_ON_TIMEOUT, Status.PROVIDED,
            "BackupForegroundService.onTimeout(startId, fgsType) and OAuthWaitService.onTimeout(startId, fgsType) release locks, stopForeground and stopSelf(); the legacy onTimeout(Int) delegates with fgsType=0. Android 15 caps dataSync / mediaProcessing at 6h per 24h then calls Service.onTimeout(Int, Int) [citation:3][citation:13][citation:23]"),
        GapFact(Gap.FGS_TIMEOUT_UNCAUGHT_BACKSTOP, Status.PROVIDED,
            "MinisApp installs a default UncaughtExceptionHandler matching RemoteServiceException\$ForegroundServiceDidNotStopInTimeException / 'did not stop within its timeout' and stops AgentForegroundService before deferring to ACRA — the exact fatal exception Android 15 throws when onTimeout does not stopSelf [citation:3][citation:23]"),
        GapFact(Gap.POST_NOTIFICATIONS_RUNTIME_CHECK, Status.PROVIDED,
            "8 notifiers gate on NotificationManagerCompat.areNotificationsEnabled() and ContextCompat.checkSelfPermission(POST_NOTIFICATIONS) on API 33+, logging 'notify denied'; EnvironmentProbe exposes notificationsEnabled. Android 13 makes POST_NOTIFICATIONS a runtime permission and new installs default to denied [citation:4][citation:14][citation:15]"),
        GapFact(Gap.NOTIFICATION_CHANNELS, Status.PROVIDED,
            "BackgroundTaskNotifier / ConfigConfirmNotifier / CredentialStorageNotifier / UserAskNotifier / ScheduledRunNotification / AgentForegroundService / BackupForegroundService / OAuthWaitService each create their channel once with IMPORTANCE_DEFAULT or IMPORTANCE_HIGH; ScheduledTaskManager deletes an obsolete channel id once per process; CompatibilityScreen offers ACTION_APP_NOTIFICATION_SETTINGS"),
        GapFact(Gap.TRAMPOLINE_SAFE_CONTENT_INTENT, Status.PROVIDED,
            "All setContentIntent() calls use PendingIntent.getActivity(...) with FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE — a DIRECT activity launch. Android 12 forbids notification trampolines (Service / BroadcastReceiver hops), so this is already compliant [citation:4][citation:24]"),
        GapFact(Gap.NOTIFICATION_HYGIENE_FLAGS, Status.PROVIDED,
            "setOnlyAlertOnce(true), setOngoing(true), setSilent(...), setGroup(...), setAutoCancel(true), setPriority(PRIORITY_LOW/HIGH/DEFAULT), setCategory(CATEGORY_SERVICE/MESSAGE/ALARM/RECOMMENDATION), setForegroundServiceBehavior(FOREGROUND_SERVICE_IMMEDIATE) and setProgress(0,0,true) are all in use across the notifiers"),
        GapFact(Gap.PROMOTED_ONGOING_BUILD, Status.PROVIDED,
            "AgentForegroundService.buildPromotedNotification() (RequiresApi(BAKLAVA)) uses Notification.ProgressStyle, setShortCriticalText, setColorized(false), a raw EXTRA_REQUEST_PROMOTED_ONGOING extra and the platform hasPromotableCharacteristics() self-check with a full diagnostic line. Promoted notifications must be ongoing, titled, non-colorized, non-group-summary and not IMPORTANCE_MIN [citation:6][citation:16]"),
        GapFact(Gap.PROMOTED_CAPABILITY_CACHE, Status.PROVIDED,
            "service/DynamicIslandSupport caches NotificationManager.canPostPromotedNotifications() with a 5 s TTL, invalidates on demand and degrades to false on Throwable — the documented capability check for promoted notifications [citation:6][citation:16]"),
        GapFact(Gap.WAKELOCK_WITH_DEADLINE, Status.PROVIDED,
            "AgentForegroundService acquires a PARTIAL_WAKE_LOCK with WAKE_LOCK_TIMEOUT_MS = 10 min and renews it while work actually runs; BackupForegroundService holds wakeLock + wifiLock with a 6h cap and releases both in releaseLocks() / onDestroy(). A leaked wake lock is the classic 'phone hot and flat by morning' symptom"),
        GapFact(Gap.OVERLAY_PERMISSION_GUIDANCE, Status.PROVIDED,
            "ToolOverlayController and ui/settings/BackgroundSettingsScreen check Settings.canDrawOverlays() and launch ACTION_MANAGE_OVERLAY_PERMISSION; AgentForegroundService has a dedicated OVERLAY_NUDGE_CHANNEL_ID. SYSTEM_ALERT_WINDOW is one of the few Android 12 background-FGS-start exemptions, and Android 15 additionally requires a VISIBLE overlay [citation:20]"),
        GapFact(Gap.BOOT_AND_PACKAGE_REARM, Status.PROVIDED,
            "AndroidManifest.xml registers offload/AlarmReceiver for BOOT_COMPLETED + MY_PACKAGE_REPLACED (and after board 16 the exact-alarm permission broadcast); AlarmReceiver.onReceive() calls ScheduledTaskManager.rescheduleAll(); MinisApp cold-start also re-arms. BOOT_COMPLETED is a named FGS-start exemption [citation:1][citation:20]"),
        GapFact(Gap.TRIM_MEMORY_RELEASE, Status.PROVIDED,
            "MinisApp.onTrimMemory(level) handles TRIM_MEMORY_RUNNING_LOW / RUNNING_CRITICAL / BACKGROUND / MODERATE / COMPLETE and releases formula bitmap caches; Android 18 ties these callbacks to per-role memory soft limits for FGS and NotificationListenerService [citation:9]"),
        GapFact(Gap.FGS_LIFECYCLE_STOP, Status.PROVIDED,
            "leaveForeground() uses stopForeground(STOP_FOREGROUND_REMOVE) on N+ / stopForeground(true) below, then stopSelfResult(startId); onStartCommand returns START_NOT_STICKY, handles ACTION_STOP and the 'nothing to run' idle branch; FgsStartAfterStopTest and FgsIdleRevivalTest pin the stop / revival races"),
        GapFact(Gap.ACCUMULATED_BOARD16_CONTRACT, Status.PROVIDED,
            "scheduled/contract/ScheduledTaskSurfaceContract.kt still declares 25 capabilities (17 PROVIDED / 2 PARTIAL / 6 ABSENT) with 47 requiredGates(); boards 08-15 contracts keep their 17..24 counts and policy_version strings; ChatViewModel still emits all nine accumulated contract lines"),

        GapFact(Gap.FGS_BACKGROUND_START_EXEMPTIONS, Status.PARTIAL,
            "board 17 adds ForegroundServiceStartPolicy and REALLY wires SystemBroadcastRecoveryGuard: AndroidManifest.xml now declares TIME_SET / DATE_CHANGED / TIMEZONE_CHANGED / LOCALE_CHANGED on offload/AlarmReceiver (all four are named Android 12 background-FGS-start exemptions [citation:1][citation:11][citation:20]), and AlarmReceiver.onReceive() re-arms every alarm under a verdict then returns EARLY so no spurious 'Minis Alarm' notification is posted. This closes board 16's documented clock_change_rearm_gap",
            residual = "the start-path verdict from ForegroundServiceStartPolicy is ADVISORY (emitted as a log line) rather than a gate — the 342 existing service/notification JVM tests, especially FgsStartGuardTest, pin the try/catch shape, so a second gate would break them. ACTION_LOCKED_BOOT_COMPLETED / ACTION_TRANSACTION_DETECTED / REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND are still 0 hits. High-priority FCM is not used at all",
            mitigation = "ForegroundServiceStartPolicy.evaluate() models all 14 exemptions, the 3 API boundaries (31 / 34 / 35) and the dataSync 6h cap; onSystemBroadcast() maps each wired action to ALLOW + re-arm; audit() makes the matrix assertable"),
        GapFact(Gap.NOTIFICATION_CAPABILITY_STATE, Status.PARTIAL,
            "the spine is real: 8 notifiers, 342 existing @Test methods, POST_NOTIFICATIONS runtime checks, channel creation with importance, trampoline-safe PendingIntents, promoted ongoing with hasPromotableCharacteristics() and a TTL-cached canPostPromotedNotifications()",
            residual = "POST_PROMOTED_NOTIFICATIONS is declared but never checked at build time (the promoted path writes the raw extra string 'android.requestPromotedOngoing' instead of NotificationCompat.Builder.setRequestPromotedOngoing). ACTION_APP_BLOCK_STATE_CHANGED / ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED are 0 hits, so a user disabling the app or one channel is only discovered at post time. NotificationManager.canUseFullScreenIntent() is 0 hits",
            mitigation = "NotificationCapabilityGuard.inspect() returns READY / DEGRADED / BLOCKED with postable and a 9-item gap list; promotedRequirements() enumerates the 9 platform conditions; fsiPolicy() records the compliant-by-omission choice"),

        GapFact(Gap.FSI_PERMISSION_AND_PREFLIGHT, Status.ABSENT,
            "0 hits for USE_FULL_SCREEN_INTENT / setFullScreenIntent / canUseFullScreenIntent / ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT in kt + xml",
            residual = "Android 14 grants full-screen-intent permission by default only to calling and alarm apps, Play revokes it for everything else, and the app must call NotificationManager.canUseFullScreenIntent() before use [citation:7][citation:17]. The repo HAS alarm features (SET_ALARM, SCHEDULE_EXACT_ALARM, CATEGORY_ALARM, PRIORITY_HIGH) but uses heads-up notifications instead — compliant by omission, not by an asserted policy. There is no ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT settings route",
            mitigation = "NotificationCapabilityGuard.fsiPolicy() names the compliant-by-omission decision and FSI_RUNTIME_CHECK / FSI_SETTINGS_ROUTE are explicit gaps"),
        GapFact(Gap.BLOCK_STATE_BROADCASTS, Status.ABSENT,
            "0 hits for ACTION_APP_BLOCK_STATE_CHANGED / ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED; ACTION_APP_NOTIFICATION_SETTINGS has exactly 1 hit (CompatibilityScreen)",
            residual = "a user can turn off all app notifications or one channel at any time from system settings; the app only reads areNotificationsEnabled() at post time. With POST_NOTIFICATIONS denied, FGS notifications still appear in the task manager but NOT in the drawer [citation:4][citation:14]. No state-change listener means no proactive degradation or re-prompt",
            mitigation = "NotificationCapabilityGuard.blockStateActions() lists both unhandled protected broadcasts and inspect(channelEnabled = false) returns BLOCKED with reason 'notification-channel-blocked-by-user'"),
        GapFact(Gap.LOCKED_BOOT_NFC_COMPANION, Status.ABSENT,
            "0 hits for ACTION_LOCKED_BOOT_COMPLETED / ACTION_TRANSACTION_DETECTED / REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND / REQUEST_COMPANION_RUN_IN_BACKGROUND",
            residual = "the official Android 12 exemption list also names LOCKED_BOOT_COMPLETED, NFC ACTION_TRANSACTION_DETECTED and Companion Device Manager [citation:1][citation:11][citation:20]. They are arguably NOT applicable to an on-device AI agent (no companion hardware, no NFC payments), but the app has no record of that decision. Android 15 additionally forbids BOOT_COMPLETED receivers from starting dataSync / camera / mediaPlayback / phoneCall / mediaProjection / microphone FGS [citation:3][citation:13]",
            mitigation = "ForegroundServiceStartPolicy.broadcastExemptions() enumerates all 9 broadcast-shaped exemptions so the inapplicable ones are at least visible as a model rather than an unknown"),
        GapFact(Gap.MISSING_TYPE_EXCEPTION_HANDLING, Status.ABSENT,
            "0 hits for MissingForegroundServiceTypeException in kt",
            residual = "Android 14 throws it when startForeground() is called for a service with no declared type [citation:2][citation:22]. All 3 services DO declare a type, so this is a preventive gap, not a live crash: enterForeground() catches Throwable and retries plain, but the specific exception is neither named nor tested. Likewise ServiceCompat.startForeground appears in only 1 of 3 services",
            mitigation = "ForegroundServiceStartPolicy.TypeRisk.MISSING turns a missing declaration into a BLOCKED_BY_TYPE verdict with reason 'missing-or-denied-fgs-type'"),
        GapFact(Gap.FGS_TASK_MANAGER_STOP_ORCHESTRATION, Status.ABSENT,
            "0 hits for 'stop-app' / FGS_TASK_MANAGER / userStopped in the service layer; BackgroundTurnOutcome has a userStopped field and SessionActivityTracker disables scheduled tasks on 'user stopped from the notification'",
            residual = "since Android 13 a user can stop the app from the notification drawer's task manager: the whole process is removed, the activity back stack is cleared, media stops, the FGS notification disappears — yet scheduled jobs still run and alarms still fire [citation:5][citation:15]. FgsStartAfterStopTest / FgsIdleRevivalTest cover stop-then-start races, but there is no explicit 'user stopped from FGS task manager' state, no adb shell cmd activity stop-app regression case, and no resumption plan after such a stop",
            mitigation = "NotificationCapabilityGuard.inspect(userStoppedFromTaskManager = true) returns BLOCKED with reason 'fgs-task-manager-stopped-process-but-scheduled-jobs-still-fire'"),
        GapFact(Gap.WORKMANAGER_EXPEDITED_ALTERNATIVE, Status.ABSENT,
            "0 hits for androidx.work / WorkManager / Expedited / setForeground / setForegroundAsync in app/src/main (kt + xml + gradle) — same cross-board gap board 16 recorded",
            residual = "WorkManager is the recommended API for persistent background work, with expedited work for immediate tasks that can finish in minutes and long-running workers backed by a foreground notification [citation:8][citation:18][citation:21]. The repo hand-rolls all durability with 3 FGS + a JSON store + BOOT_COMPLETED. Adding a second scheduler without a migration plan would be worse than the documented gap; board 17 records the boundary rather than duplicating board 16's finding",
            mitigation = "board 17 deliberately does NOT introduce WorkManager; the contract keeps the single ABSENT row so the boundary is visible to the final tidy-up pass (phase A of the 24-board sequence)"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += listOf(
            "fgs_permission_and_type_declaration", "typed_start_foreground",
            "servicecompat_start_foreground", "background_start_refusal_catch",
            "android15_on_timeout", "fgs_timeout_uncaught_backstop",
            "post_notifications_runtime_check", "notification_channels",
            "trampoline_safe_content_intent", "notification_hygiene_flags",
            "promoted_ongoing_build", "promoted_capability_cache",
            "wakelock_with_deadline", "overlay_permission_guidance",
            "boot_and_package_rearm", "trim_memory_release",
            "fgs_lifecycle_stop", "accumulated_board16_contract",
        )
        if (status(Gap.FGS_BACKGROUND_START_EXEMPTIONS) != Status.PROVIDED) {
            gates += listOf("clock_change_actions_declared",
                "clock_change_receiver_rearm", "clock_change_early_return",
                "fgs_exemption_matrix", "api31_background_start_gate",
                "api34_type_required_gate", "api35_datasync_timeout_gate",
                "advisory_verdict_not_a_second_gate")
        }
        if (status(Gap.NOTIFICATION_CAPABILITY_STATE) != Status.PROVIDED) {
            gates += listOf("post_notifications_runtime_gate",
                "channel_importance_gate", "promoted_capability_ttl_cache",
                "promoted_characteristics_self_check",
                "raw_promoted_extra_gap", "typed_promoted_builder_gap",
                "block_state_listener_gap", "fsi_preflight_gap")
        }
        gates += listOf(
            "fsi_declaration_gap", "fsi_runtime_check_gap",
            "fsi_settings_route_gap", "app_block_broadcast_gap",
            "channel_block_broadcast_gap", "locked_boot_gap",
            "nfc_transaction_gap", "companion_device_gap",
            "missing_type_exception_gap", "fgs_task_manager_stop_gap",
            "workmanager_expedited_gap", "notification_slo_gap",
            "fgs_notification_surface_audit_line",
        )
        gates += "fgs_task_manager_resumption_gap"
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No label, prompt or preview. */
    fun line(modelId: String = ""): String = buildString(900) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(96))).append('"')
        }
        append(",\"services\":").append(SERVICE_COUNT)
        append(",\"fgs_permissions\":").append(FGS_PERMISSIONS)
        append(",\"existing_service_tests\":").append(EXISTING_SERVICE_TESTS)
        append(",\"notifiers\":").append(NOTIFIER_COUNT)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
