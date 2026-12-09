package com.openminis.app.service.contract

/**
 * Clock / locale broadcast recovery (user-sequence board 17).
 *
 * This object closes a gap board 16 explicitly recorded as ABSENT:
 * `RecurrenceGuard.clockChangeActions()` listed the three unhandled actions
 * and `inspect(wallClockChanged = true)` returned
 * `CLOCK_CHANGED / system-clock-jump-absolute-rtc-trigger-drifts`. The reason
 * it matters is that `ScheduledTaskManager.registerAlarm()` arms
 * `AlarmManager.RTC_WAKEUP` with an ABSOLUTE wall-clock `triggerAt`; if the
 * user or carrier changes the system clock, an already-armed trigger does not
 * move with it and the task fires early, late, or not at all until something
 * else calls `rescheduleAll()` [citation:1][citation:11].
 *
 * Before board 17 these action values were **0 hits** in kt + xml:
 * `android.intent.action.TIME_SET` (`Intent.ACTION_TIME_CHANGED`),
 * `android.intent.action.DATE_CHANGED`,
 * `android.intent.action.LOCALE_CHANGED`. `TIMEZONE_CHANGED` had exactly 2
 * hits, both in `MinisApp.kt`'s dynamic `sandboxSystemReceiver`, which forwards
 * to `ExecutionCoordinator.broadcastTimezoneChange()` for the SANDBOX only.
 * The manifest `AlarmReceiver` handled just BOOT_COMPLETED,
 * MY_PACKAGE_REPLACED and (after board 16) the exact-alarm permission state.
 *
 * These four broadcasts are ALSO Android 12 background-FGS-start exemptions:
 * the official list names `ACTION_TIMEZONE_CHANGED`, `ACTION_TIME_CHANGED` and
 * `ACTION_LOCALE_CHANGED` explicitly [citation:1][citation:11][citation:20].
 * So wiring them into a manifest receiver is a two-for-one: re-arm the app's
 * own alarms AND mark the window in which a background FGS start is legal.
 *
 * Board 17 REALLY wires it: `AndroidManifest.xml` declares the four actions on
 * `offload/AlarmReceiver`, and `AlarmReceiver.onReceive()` calls
 * `ScheduledTaskManager.rescheduleAll()` under this guard's verdict, then
 * returns EARLY. That early return is important — the receiver's fall-through
 * branch reads `EXTRA_ALARM_ID` (default `"unknown"` / `"Alarm"`) and posts a
 * "Minis Alarm" notification, so an unhandled system broadcast would have
 * produced a spurious alarm notification.
 *
 * Pure JVM, state-free. Every line is redacted NDJSON with
 * `security_boundary: false`; no task label, prompt or alarm text.
 */
object SystemBroadcastRecoveryGuard {

    const val TAG = "system-broadcast-recovery"
    const val POLICY_VERSION = "board17-1"

    const val ACTION_TIME_SET = "android.intent.action.TIME_SET"
    const val ACTION_DATE_CHANGED = "android.intent.action.DATE_CHANGED"
    const val ACTION_TIMEZONE_CHANGED = "android.intent.action.TIMEZONE_CHANGED"
    const val ACTION_LOCALE_CHANGED = "android.intent.action.LOCALE_CHANGED"

    /** Where TIMEZONE_CHANGED already went BEFORE board 17 (sandbox only). */
    const val SANDBOX_CONSUMER = "ExecutionCoordinator.broadcastTimezoneChange()"

    enum class Action { REARM_ALL_ALARMS, REARM_AND_RETRY_FGS, NOOP }
    enum class ClockBasis { WALL_CLOCK, ELAPSED }
    enum class Broadcast { TIME_SET, DATE_CHANGED, TIMEZONE_CHANGED, LOCALE_CHANGED, UNKNOWN }

    data class Verdict(
        val broadcast: Broadcast,
        val action: Action,
        val shouldReschedule: Boolean,
        val isFgsStartExemption: Boolean,
        val rtcTriggerDrifts: Boolean,
        val sandboxAlsoNotified: Boolean,
        val mustReturnEarly: Boolean,
        val reason: String,
    )

    fun actions(): List<String> = listOf(ACTION_TIME_SET, ACTION_DATE_CHANGED,
        ACTION_TIMEZONE_CHANGED, ACTION_LOCALE_CHANGED)

    fun broadcastOf(action: String?): Broadcast = when (action) {
        ACTION_TIME_SET -> Broadcast.TIME_SET
        ACTION_DATE_CHANGED -> Broadcast.DATE_CHANGED
        ACTION_TIMEZONE_CHANGED -> Broadcast.TIMEZONE_CHANGED
        ACTION_LOCALE_CHANGED -> Broadcast.LOCALE_CHANGED
        else -> Broadcast.UNKNOWN
    }

    fun isRecoveryAction(action: String?): Boolean =
        broadcastOf(action) != Broadcast.UNKNOWN

    fun onBroadcast(action: String?): Verdict {
        val b = broadcastOf(action)
        if (b == Broadcast.UNKNOWN) return Verdict(
            Broadcast.UNKNOWN, Action.NOOP, false, false, false,
            false, false, "unrelated-broadcast-ignored")
        // Only a wall-clock / zone / locale change moves RTC_WAKEUP triggers.
        val drifts = b == Broadcast.TIME_SET || b == Broadcast.DATE_CHANGED ||
            b == Broadcast.TIMEZONE_CHANGED
        val sandbox = b == Broadcast.TIMEZONE_CHANGED
        val reason = when (b) {
            Broadcast.TIME_SET -> "system-clock-jumped-rearm-absolute-rtc-alarms"
            Broadcast.DATE_CHANGED -> "calendar-date-changed-rearm-daily-slots"
            Broadcast.TIMEZONE_CHANGED ->
                "device-zone-changed-rearm-and-notify-sandbox"
            Broadcast.LOCALE_CHANGED ->
                "locale-changed-rearm-fgs-exemption-window"
            else -> "noop"
        }
        return Verdict(b, Action.REARM_ALL_ALARMS, true, true, drifts,
            sandbox, true, reason)
    }

    /**
     * `RTC_WAKEUP` is a wall-clock basis; `AFTER` / `INTERVAL` in
     * `ScheduledTask` use `anchorMs + delaySec*1000` and are elapsed. A clock
     * jump only drifts the wall-clock half — board 16's RecurrenceGuard
     * classified them exactly this way.
     */
    fun basisFor(triggerKind: String): ClockBasis = when (triggerKind.uppercase()) {
        "CALENDAR" -> ClockBasis.WALL_CLOCK
        "AFTER", "INTERVAL" -> ClockBasis.ELAPSED
        else -> ClockBasis.WALL_CLOCK
    }

    fun line(v: Verdict): String = buildString(440) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"broadcast\":\"").append(v.broadcast.name.lowercase()).append('"')
        append(",\"action\":\"").append(v.action.name.lowercase()).append('"')
        append(",\"should_reschedule\":").append(v.shouldReschedule)
        append(",\"is_fgs_start_exemption\":").append(v.isFgsStartExemption)
        append(",\"rtc_trigger_drifts\":").append(v.rtcTriggerDrifts)
        append(",\"sandbox_also_notified\":").append(v.sandboxAlsoNotified)
        append(",\"must_return_early\":").append(v.mustReturnEarly)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(220) {
        append("{\"wired_actions\":").append(actions().size)
        append(",\"broadcasts\":").append(Broadcast.values().size)
        append(",\"actions_enum\":").append(Action.values().size)
        append(",\"clock_bases\":").append(ClockBasis.values().size)
        append(",\"timezone_sandbox_consumer\":\"")
            .append(SANDBOX_CONSUMER).append('"')
        append(",\"closes_board16_gap\":\"clock_change_rearm_gap\"")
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
