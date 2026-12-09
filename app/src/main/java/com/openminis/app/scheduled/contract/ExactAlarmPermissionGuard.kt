package com.openminis.app.scheduled.contract

/**
 * Exact-alarm permission state machine (user-sequence board 16, "scheduled tasks").
 *
 * The repo ALREADY implements most of the Android 14 exact-alarm story:
 *
 *  - `AndroidManifest.xml` declares `SCHEDULE_EXACT_ALARM`,
 *    `RECEIVE_BOOT_COMPLETED`, `POST_NOTIFICATIONS` and
 *    `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
 *  - `scheduled/ScheduledTaskManager.registerAlarm()` calls
 *    `canScheduleExactAlarms()` on API 31+, uses
 *    `setExactAndAllowWhileIdle(RTC_WAKEUP, …)`, degrades to
 *    `setAndAllowWhileIdle` when the permission is missing, and catches a
 *    `SecurityException` to retry the inexact path.
 *  - `ui/scheduled/ScheduledTasksScreen.kt` re-checks the permission in
 *    `LaunchedEffect` and sends the user to
 *    `Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM`.
 *  - `offload/AlarmReceiver` re-registers every alarm on BOOT_COMPLETED and
 *    MY_PACKAGE_REPLACED via `ScheduledTaskManager.rescheduleAll()`.
 *
 * What was MISSING is the recovery path between those two: official guidance
 * says to listen for `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`
 * and reschedule every necessary alarm when it arrives [citation:1][citation:11]
 * [citation:29][citation:32]. Before board 16 the action string was **0 hits**
 * in kt + xml + gradle. So a task that had already degraded to
 * `setAndAllowWhileIdle` stayed inexact forever after the user granted the
 * permission — until that user happened to edit the task or reboot the
 * device. Board 16 adds the action to the manifest receiver and a real
 * `rescheduleAll()` branch in `AlarmReceiver`.
 *
 * Two subtleties are modelled here, both straight from the platform docs
 * [citation:34]:
 *  1. the broadcast is delivered to BOTH runtime and manifest receivers, as a
 *     foreground broadcast, and it is the one case where an app may start a
 *     foreground service from the background [citation:6][citation:16];
 *  2. the app must STILL call `canScheduleExactAlarms()` after receiving it,
 *     because the permission may have been revoked again by delivery time;
 *  3. when the user REVOKES the permission, NO broadcast is sent — the system
 *     simply deletes every alarm scheduled with `setExact*` / `setAlarmClock`.
 *     That silent state has no in-band notification at all.
 *
 * Pure JVM, state-free. Every line is redacted NDJSON with
 * `security_boundary: false`; no task label or prompt is logged.
 */
object ExactAlarmPermissionGuard {

    const val TAG = "exact-alarm-permission"
    const val POLICY_VERSION = "board16-1"

    /** Platform constant value, API 31+. Manifest receivers get this too. */
    const val ACTION = "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
    const val BOOT_ACTION = "android.intent.action.BOOT_COMPLETED"
    const val PACKAGE_REPLACED_ACTION = "android.intent.action.MY_PACKAGE_REPLACED"

    /** `AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` is API 31+. */
    const val MIN_API = 31

    enum class State { GRANTED, DENIED, UNKNOWN, REVOKED_UNANNOUNCED }
    enum class AlarmMode { EXACT, INEXACT_FALLBACK, SECURITY_EXCEPTION_FALLBACK }
    enum class Trigger {
        PERMISSION_GRANTED_BROADCAST, BOOT_COMPLETED, MY_PACKAGE_REPLACED,
        MANUAL_REARM, REVOCATION_DETECTED, NO_MATCH,
    }
    enum class Action { RESCHEDULE_ALL, RESCHEDULE_INEXACT, NOOP }

    data class Verdict(
        val trigger: Trigger,
        val state: State,
        val mode: AlarmMode,
        val action: Action,
        val shouldReschedule: Boolean,
        val alarmApi: String,
        val recheckRequired: Boolean,
        val reason: String,
    ) {
        val exact: Boolean get() = mode == AlarmMode.EXACT
    }

    /** Which AlarmManager call `registerAlarm()` should make. */
    fun mode(canScheduleExactAlarms: Boolean, securityExceptionThrown: Boolean = false): AlarmMode =
        when {
            securityExceptionThrown -> AlarmMode.SECURITY_EXCEPTION_FALLBACK
            canScheduleExactAlarms -> AlarmMode.EXACT
            else -> AlarmMode.INEXACT_FALLBACK
        }

    fun apiFor(mode: AlarmMode): String = when (mode) {
        AlarmMode.EXACT -> "setExactAndAllowWhileIdle"
        AlarmMode.INEXACT_FALLBACK -> "setAndAllowWhileIdle"
        AlarmMode.SECURITY_EXCEPTION_FALLBACK -> "setAndAllowWhileIdle(after SecurityException)"
    }

    /**
     * Handle a manifest-receiver delivery. `canScheduleNow` MUST be a fresh
     * `canScheduleExactAlarms()` read, not a cached value — the permission can
     * be revoked again between the system sending the broadcast and delivery.
     */
    fun onBroadcast(action: String?, canScheduleNow: Boolean): Verdict {
        val state = if (canScheduleNow) State.GRANTED else State.DENIED
        val mode = mode(canScheduleNow)
        return when (action) {
            ACTION -> Verdict(
                Trigger.PERMISSION_GRANTED_BROADCAST, state, mode,
                Action.RESCHEDULE_ALL, true, apiFor(mode), true,
                if (canScheduleNow) "permission-granted-reschedule-exact"
                else "permission-revoked-again-before-delivery-reschedule-inexact",
            )
            BOOT_ACTION -> Verdict(
                Trigger.BOOT_COMPLETED, state, mode,
                Action.RESCHEDULE_ALL, true, apiFor(mode), true,
                "boot-completed-rearm-all",
            )
            PACKAGE_REPLACED_ACTION -> Verdict(
                Trigger.MY_PACKAGE_REPLACED, state, mode,
                Action.RESCHEDULE_ALL, true, apiFor(mode), true,
                "package-replaced-rearm-all",
            )
            else -> Verdict(
                Trigger.NO_MATCH, State.UNKNOWN, AlarmMode.INEXACT_FALLBACK,
                Action.NOOP, false, "", false, "unrelated-broadcast-ignored",
            )
        }
    }

    /**
     * Revocation has NO broadcast: the system deletes every exact alarm
     * silently. The only recovery is a cold start, a package update, a manual
     * re-arm, or the user re-granting (which DOES broadcast).
     */
    fun onRevocationDetected(): Verdict = Verdict(
        Trigger.REVOCATION_DETECTED, State.REVOKED_UNANNOUNCED,
        AlarmMode.INEXACT_FALLBACK, Action.RESCHEDULE_INEXACT, true,
        apiFor(AlarmMode.INEXACT_FALLBACK), true,
        "revocation-has-no-broadcast-exact-alarms-were-deleted",
    )

    fun isPermissionAction(action: String?): Boolean = action == ACTION

    fun isRecoveryAction(action: String?): Boolean =
        action == ACTION || action == BOOT_ACTION || action == PACKAGE_REPLACED_ACTION

    fun line(v: Verdict): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"trigger\":\"").append(v.trigger.name.lowercase()).append('"')
        append(",\"state\":\"").append(v.state.name.lowercase()).append('"')
        append(",\"mode\":\"").append(v.mode.name.lowercase()).append('"')
        append(",\"action\":\"").append(v.action.name.lowercase()).append('"')
        append(",\"should_reschedule\":").append(v.shouldReschedule)
        append(",\"alarm_api\":\"").append(esc(v.alarmApi)).append('"')
        append(",\"recheck_required\":").append(v.recheckRequired)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(240) {
        append("{\"action\":\"").append(ACTION).append('"')
        append(",\"min_api\":").append(MIN_API)
        append(",\"states\":").append(State.values().size)
        append(",\"modes\":").append(AlarmMode.values().size)
        append(",\"triggers\":").append(Trigger.values().size)
        append(",\"actions\":").append(Action.values().size)
        append(",\"revocation_has_broadcast\":false")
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
