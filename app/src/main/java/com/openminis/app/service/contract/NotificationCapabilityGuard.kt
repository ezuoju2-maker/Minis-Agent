package com.openminis.app.service.contract

/**
 * Notification capability policy (user-sequence board 17).
 *
 * The repo ALREADY ships a wide notification surface — 8 notifier objects,
 * 37 service/notification test files and **342 existing `@Test` methods**:
 *
 *  - `POST_NOTIFICATIONS` is declared in the manifest, checked at runtime via
 *    `NotificationManagerCompat.areNotificationsEnabled()` and
 *    `ContextCompat.checkSelfPermission(...)`, and every notifier logs
 *    "notify denied (POST_NOTIFICATIONS not granted)" before returning.
 *  - Channels are created once per id with `IMPORTANCE_DEFAULT` /
 *    `IMPORTANCE_HIGH`; `ScheduledTaskManager` even deletes an obsolete
 *    channel once per process.
 *  - All `setContentIntent()` calls use `PendingIntent.getActivity(...)` with
 *    `FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE`, i.e. a DIRECT activity launch —
 *    the Android 12 notification-trampoline restriction is already satisfied
 *    (no Service / BroadcastReceiver hop) [citation:4][citation:14][citation:24].
 *  - `setOnlyAlertOnce(true)`, `setSilent(...)`, `setGroup(...)`,
 *    `setAutoCancel(true)`, `setPriority(...)`, `setCategory(...)` and
 *    `setForegroundServiceBehavior(FOREGROUND_SERVICE_IMMEDIATE)` are all in
 *    use; `setOngoing(true)` pins the FGS notification.
 *  - `AgentForegroundService.buildPromotedNotification()` uses
 *    `Notification.ProgressStyle`, `setShortCriticalText`, a raw
 *    `EXTRA_REQUEST_PROMOTED_ONGOING` extra and the platform
 *    `hasPromotableCharacteristics()` self-check; `DynamicIslandSupport`
 *    caches `canPostPromotedNotifications()` with a 5 s TTL
 *    [citation:6][citation:16].
 *  - `MinisNotificationListenerService` (exported, protected by
 *    `BIND_NOTIFICATION_LISTENER_SERVICE`) and `UserAskNotificationReceiver`
 *    cover the listener / reply side.
 *
 * What is MISSING is the capability matrix itself, plus three specific
 * pre-flight checks that are **0 hits** in kt + xml:
 *
 *  - `USE_FULL_SCREEN_INTENT` / `setFullScreenIntent` /
 *    `canUseFullScreenIntent()` / `ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT`
 *    — Android 14 only grants full-screen intents by default to calling and
 *    alarm apps; Play revokes it for everything else, and an app must CHECK
 *    `canUseFullScreenIntent()` before using it [citation:7][citation:17].
 *    The repo does have alarm features (`SET_ALARM`, `SCHEDULE_EXACT_ALARM`,
 *    `CATEGORY_ALARM`, `PRIORITY_HIGH`) but deliberately uses heads-up
 *    notifications instead of an FSI — compliant, yet unasserted.
 *  - `ACTION_APP_BLOCK_STATE_CHANGED` /
 *    `ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED` — a user can turn off
 *    the whole app's notifications or one channel at any time; the app only
 *    reads `areNotificationsEnabled()` at post time and offers
 *    `ACTION_APP_NOTIFICATION_SETTINGS` in `CompatibilityScreen`, with no
 *    state-change listener [citation:4][citation:14].
 *  - `NotificationCompat.Builder.setRequestPromotedOngoing()` — the promoted
 *    path writes the raw extra string `"android.requestPromotedOngoing"`
 *    instead of the typed builder API, and `POST_PROMOTED_NOTIFICATIONS`
 *    appears in the manifest but is never checked at build time
 *    [citation:6][citation:16].
 *
 * Also relevant: Android 13's FGS task manager lets a user stop the whole app
 * from the notification drawer — the process is removed, the back stack is
 * cleared and the FGS notification disappears, yet scheduled jobs and alarms
 * STILL fire [citation:5][citation:15]. The repo has `FgsStartAfterStopTest`
 * and `FgsIdleRevivalTest` for stop/revival races, but `stop-app` is 0 hits.
 *
 * Pure JVM, state-free, advisory. Every line is redacted NDJSON with
 * `security_boundary: false`; no notification text, label or session id.
 */
object NotificationCapabilityGuard {

    const val TAG = "notification-capability"
    const val POLICY_VERSION = "board17-1"

    const val MIN_API_POST_NOTIFICATIONS = 33
    const val MIN_API_FSI_CHECK = 34
    const val MIN_API_PROMOTED = 36
    const val PROMOTED_CACHE_TTL_MS = 5_000L

    const val ACTION_APP_BLOCK = "android.app.action.APP_BLOCK_STATE_CHANGED"
    const val ACTION_CHANNEL_BLOCK =
        "android.app.action.NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED"
    const val ACTION_APP_SETTINGS = "android.settings.APP_NOTIFICATION_SETTINGS"
    const val ACTION_FSI_SETTINGS =
        "android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT"
    const val ACTION_PROMOTED_SETTINGS =
        "android.settings.MANAGE_APP_PROMOTED_NOTIFICATIONS"
    const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

    enum class Capability {
        POST_NOTIFICATIONS_DECLARED, RUNTIME_NOTIFICATION_CHECK,
        CHANNEL_CREATION, CHANNEL_IMPORTANCE, DIRECT_ACTIVITY_INTENT,
        IMMUTABLE_PENDING_INTENT, ONGOING_FGS_NOTIFICATION, ONLY_ALERT_ONCE,
        SILENT_AND_GROUP, PRIORITY_AND_CATEGORY, FGS_IMMEDIATE_BEHAVIOR,
        PROMOTED_ONGOING_REQUEST, PROMOTED_CHARACTERISTICS_CHECK,
        PROMOTED_CAPABILITY_CACHE, LISTENER_SERVICE, USER_ASK_RECEIVER,
        STOP_ACTION_PENDING_INTENT, OBSOLETE_CHANNEL_CLEANUP,
    }

    enum class Gap {
        FSI_DECLARATION, FSI_RUNTIME_CHECK, FSI_SETTINGS_ROUTE,
        APP_BLOCK_BROADCAST, CHANNEL_BLOCK_BROADCAST,
        TYPED_PROMOTED_BUILDER, PROMOTED_PERMISSION_CHECK_AT_BUILD,
        FGS_TASK_MANAGER_STOP_ORCHESTRATION, NOTIFICATION_SLO,
    }

    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }

    data class Verdict(
        val capability: Capability?,
        val notificationsEnabled: Boolean,
        val channelEnabled: Boolean,
        val promotedCapable: Boolean,
        val fsiCapable: Boolean,
        val promotedRequested: Boolean,
        val risk: Risk,
        val gaps: List<Gap>,
        val reason: String,
    ) {
        val postable: Boolean get() = notificationsEnabled && channelEnabled &&
            risk != Risk.BLOCKED
    }

    fun capabilities(): List<Capability> = Capability.values().toList()
    fun gaps(): List<Gap> = Gap.values().toList()

    fun inspect(
        capability: Capability = Capability.RUNTIME_NOTIFICATION_CHECK,
        notificationsEnabled: Boolean = true,
        channelEnabled: Boolean = true,
        promotedCapable: Boolean = false,
        fsiCapable: Boolean = false,
        promotedRequested: Boolean = false,
        userStoppedFromTaskManager: Boolean = false,
    ): Verdict {
        val risk = when {
            userStoppedFromTaskManager || !notificationsEnabled -> Risk.BLOCKED
            !channelEnabled -> Risk.BLOCKED
            promotedRequested && !promotedCapable -> Risk.DEGRADED
            else -> Risk.READY
        }
        val gaps = mutableListOf(
            Gap.FSI_DECLARATION, Gap.FSI_RUNTIME_CHECK, Gap.FSI_SETTINGS_ROUTE,
            Gap.APP_BLOCK_BROADCAST, Gap.CHANNEL_BLOCK_BROADCAST,
            Gap.TYPED_PROMOTED_BUILDER,
            Gap.PROMOTED_PERMISSION_CHECK_AT_BUILD,
            Gap.FGS_TASK_MANAGER_STOP_ORCHESTRATION, Gap.NOTIFICATION_SLO,
        )
        val reason = when (risk) {
            Risk.READY -> "permissions-and-channel-allow-posting"
            Risk.DEGRADED -> "promoted-requested-without-capability-fall-back-to-standard"
            Risk.BLOCKED -> when {
                userStoppedFromTaskManager ->
                    "fgs-task-manager-stopped-process-but-scheduled-jobs-still-fire"
                !notificationsEnabled -> "post_notifications-denied"
                else -> "notification-channel-blocked-by-user"
            }
            Risk.UNKNOWN -> "insufficient-signals"
        }
        return Verdict(capability, notificationsEnabled, channelEnabled,
            promotedCapable, fsiCapable, promotedRequested, risk, gaps, reason)
    }

    /**
     * Full-screen intents are NOT used by this app. Keep the verdict honest:
     * the permission is not declared, the runtime check is absent, and the
     * settings route is absent. Android 14 Play policy would revoke it anyway
     * for a non-calling / non-alarm app [citation:7][citation:17].
     */
    fun fsiPolicy(): String = "not-used-compliant-by-omission"

    fun blockStateActions(): List<String> = listOf(ACTION_APP_BLOCK,
        ACTION_CHANNEL_BLOCK)

    fun promotedRequirements(): List<String> = listOf(
        "FLAG_ONGOING_EVENT set", "contentTitle set", "standard/ProgressStyle",
        "no customContentView (no RemoteViews)", "not a group summary",
        "not colorized", "channel importance != IMPORTANCE_MIN",
        "POST_PROMOTED_NOTIFICATIONS declared",
        "EXTRA_REQUEST_PROMOTED_ONGOING or setRequestPromotedOngoing",
    )

    fun line(v: Verdict): String = buildString(500) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"capability\":\"")
            .append(v.capability?.name?.lowercase() ?: "none").append('"')
        append(",\"notifications_enabled\":").append(v.notificationsEnabled)
        append(",\"channel_enabled\":").append(v.channelEnabled)
        append(",\"promoted_capable\":").append(v.promotedCapable)
        append(",\"fsi_capable\":").append(v.fsiCapable)
        append(",\"promoted_requested\":").append(v.promotedRequested)
        append(",\"risk\":\"").append(v.risk.name.lowercase()).append('"')
        append(",\"gaps\":").append(v.gaps.size)
        append(",\"gap_names\":\"").append(esc(
            v.gaps.joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"postable\":").append(v.postable)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(300) {
        append("{\"capabilities\":").append(Capability.values().size)
        append(",\"gaps\":").append(Gap.values().size)
        append(",\"risks\":").append(Risk.values().size)
        append(",\"min_api_post_notifications\":").append(MIN_API_POST_NOTIFICATIONS)
        append(",\"min_api_fsi_check\":").append(MIN_API_FSI_CHECK)
        append(",\"promoted_cache_ttl_ms\":").append(PROMOTED_CACHE_TTL_MS)
        append(",\"block_state_actions_unhandled\":")
            .append(blockStateActions().size)
        append(",\"promoted_requirements\":")
            .append(promotedRequirements().size)
        append(",\"fsi_policy\":\"").append(fsiPolicy()).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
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
