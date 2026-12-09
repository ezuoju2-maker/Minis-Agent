package com.openminis.app.scheduled.contract

/**
 * Recurrence / timezone policy (user-sequence board 16, "scheduled tasks").
 *
 * The repo ALREADY has a surprisingly rich model in `scheduled/ScheduledTask.kt`:
 *
 *  - `ScheduledRepeatMode` = ONCE / DAILY / WEEKDAYS / CUSTOM (a Set<Int> of
 *    Calendar.DAY_OF_WEEK), plus `customDays`, `startDateMs`, `endDateMs`.
 *  - `ScheduledTriggerKind` = CALENDAR / AFTER / INTERVAL / ON_COMPLETION,
 *    with `delaySec`, `intervalSec`, `anchorMs`, `maxFires`, `triggeredCount`.
 *  - `nextTriggerMs()` computes a `Calendar.getInstance()` candidate at
 *    `timeOfDayHour:timeOfDayMinute`, applies a `floor = maxOf(now,
 *    startDateMs, runNowSlotMs+1)`, skips weekends for WEEKDAYS, walks up to
 *    8 days for CUSTOM, and honours an end-of-day `endDateMs` cutoff.
 *  - `AFTER` and `INTERVAL` use `anchorMs + delaySec*1000` and are therefore
 *    ELAPSED cadences, not wall-clock rules.
 *
 * What is MISSING is the layer above that: an explicit IANA timezone, a
 * standard recurrence grammar, and DST / clock-change semantics. In kt the
 * strings `TZID`, `zoneId`, `BYSETPOS`, `BYMONTHDAY`, `COUNT`, `UNTIL`,
 * `EXDATE` and `CRON` are **0 hits** in the scheduler (the only two `RRULE`
 * hits are `CalendarContract.Events.RRULE` in calendar offload, i.e. reading
 * the SYSTEM calendar, not this app's own tasks). `nextTriggerMs()` calls
 * `Calendar.getInstance()` with NO zone argument and `ScheduledTask` stores
 * no timezone at all — so a 09:00 task created in Tokyo silently becomes a
 * 09:00 task in New York after the user travels [citation:4][citation:14].
 *
 * Industry guidance is unambiguous here: cron has no timezone concept and
 * shifts silently at DST or when the host zone changes; an RRULE is paired
 * with an explicit TZID so "9am means 9am local, always" is answered without
 * ambiguity, with UTC offsets shifting automatically at DST boundaries
 * [citation:4]. Calendar rules follow the LOCAL clock (an autumn overlap
 * selects the first passage of 02:30), while elapsed cadences keep their
 * phase and continue through both passages [citation:14]. A recurrence
 * should be a pure function that can be simulated/audited without a clock
 * [citation:4].
 *
 * Pure JVM, state-free, advisory. Every line is redacted NDJSON with
 * `security_boundary: false`; no task label or prompt is logged.
 */
object RecurrenceGuard {

    const val TAG = "recurrence"
    const val POLICY_VERSION = "board16-1"

    const val DAY_MS = 86_400_000L
    const val HOUR_MS = 3_600_000L
    const val MINUTE_MS = 60_000L

    /** Exactly what `ScheduledTask` supports today. */
    enum class Kind { ONCE, DAILY, WEEKDAYS, CUSTOM, AFTER, INTERVAL, ON_COMPLETION }

    /** Standard recurrence features that are 0-hit in the scheduler. */
    enum class MissingFeature {
        TZID, RRULE, CRON, BYMONTHDAY, BYSETPOS, COUNT, UNTIL, EXDATE,
        DST_WALL_CLOCK, TIME_SET_REARM, MONTHLY, YEARLY,
    }

    enum class ClockBasis { WALL_CLOCK, ELAPSED }
    enum class TzRisk { PINNED, FOLLOWS_DEVICE, CLOCK_CHANGED, UNKNOWN }

    data class Verdict(
        val kind: Kind?,
        val basis: ClockBasis,
        val hasExplicitTzid: Boolean,
        val deviceZoneChanged: Boolean,
        val wallClockChanged: Boolean,
        val tzRisk: TzRisk,
        val missing: List<MissingFeature>,
        val reason: String,
    ) {
        val needsExplicitZone: Boolean get() = tzRisk != TzRisk.PINNED
    }

    fun isCalendar(kind: Kind): Boolean = when (kind) {
        Kind.ONCE, Kind.DAILY, Kind.WEEKDAYS, Kind.CUSTOM -> true
        Kind.AFTER, Kind.INTERVAL, Kind.ON_COMPLETION -> false
    }

    fun basis(kind: Kind): ClockBasis =
        if (isCalendar(kind)) ClockBasis.WALL_CLOCK else ClockBasis.ELAPSED

    /** The 7 kinds are supported; the 12 features below are not. */
    fun missingFor(kind: Kind): List<MissingFeature> {
        val base = mutableListOf(
            MissingFeature.TZID, MissingFeature.RRULE, MissingFeature.CRON,
            MissingFeature.BYMONTHDAY, MissingFeature.BYSETPOS,
            MissingFeature.COUNT, MissingFeature.UNTIL, MissingFeature.EXDATE,
            MissingFeature.DST_WALL_CLOCK, MissingFeature.TIME_SET_REARM,
        )
        if (kind == Kind.ONCE || kind == Kind.DAILY || kind == Kind.WEEKDAYS ||
            kind == Kind.CUSTOM) {
            base += listOf(MissingFeature.MONTHLY, MissingFeature.YEARLY)
        }
        return base
    }

    fun inspect(
        kind: Kind,
        hasExplicitTzid: Boolean = false,
        deviceZoneChanged: Boolean = false,
        wallClockChanged: Boolean = false,
    ): Verdict {
        val risk = when {
            hasExplicitTzid && !wallClockChanged -> TzRisk.PINNED
            wallClockChanged -> TzRisk.CLOCK_CHANGED
            deviceZoneChanged -> TzRisk.FOLLOWS_DEVICE
            else -> TzRisk.UNKNOWN
        }
        val reason = when (risk) {
            TzRisk.PINNED -> "explicit-tzid-local-time-stays-fixed"
            TzRisk.CLOCK_CHANGED -> "system-clock-jump-absolute-rtc-trigger-drifts"
            TzRisk.FOLLOWS_DEVICE -> "no-tzid-task-moves-with-device-zone"
            TzRisk.UNKNOWN -> "no-tzid-no-zone-change-observed"
        }
        return Verdict(kind, basis(kind), hasExplicitTzid, deviceZoneChanged,
            wallClockChanged, risk, missingFor(kind), reason)
    }

    /**
     * Daily wall-clock occurrence, explicit fixed offset (no ICU / ZoneId).
     * If `hour:minute` has already passed today, roll to tomorrow. This is the
     * calendar-rule behaviour: local 09:00 stays 09:00 across DST, while the
     * UTC instant shifts with the zone's offset [citation:4][citation:14].
     */
    fun nextDailySlot(nowMs: Long, hour: Int, minute: Int, zoneOffsetMs: Long = 0L): Long {
        val localNow = nowMs + zoneOffsetMs
        val dayStart = (localNow / DAY_MS) * DAY_MS
        val target = dayStart + hour * HOUR_MS + minute * MINUTE_MS
        val localNext = if (target < localNow) target + DAY_MS else target
        return localNext - zoneOffsetMs
    }

    /**
     * Show the DST invariant: the same local 09:00 maps to a different UTC
     * instant when the offset changes from UTC-5 to UTC-4. The wall clock is
     * stable; the absolute trigger is not.
     */
    fun dstUtcInstants(localHour: Int, offsetBeforeMs: Long, offsetAfterMs: Long): Pair<Long, Long> =
        (localHour * HOUR_MS - offsetBeforeMs) to (localHour * HOUR_MS - offsetAfterMs)

    fun wallClockStable(before: Long, after: Long, offsetBeforeMs: Long, offsetAfterMs: Long): Boolean =
        (before + offsetBeforeMs) == (after + offsetAfterMs)

    /** `ACTION_TIME_SET` / `ACTION_TIME_CHANGED` / `DATE_CHANGED` are 0 hits. */
    fun clockChangeActions(): List<String> = listOf(
        "android.intent.action.TIME_SET",
        "android.intent.action.TIME_CHANGED",
        "android.intent.action.DATE_CHANGED",
    )

    /** `ACTION_TIMEZONE_CHANGED` exists but only reaches the sandbox. */
    const val SANDBOX_TIMEZONE_ACTION = "android.intent.action.TIMEZONE_CHANGED"
    const val SANDBOX_TIMEZONE_CONSUMER = "ExecutionCoordinator.broadcastTimezoneChange()"

    fun line(v: Verdict): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"kind\":\"").append(v.kind?.name?.lowercase() ?: "none").append('"')
        append(",\"basis\":\"").append(v.basis.name.lowercase()).append('"')
        append(",\"has_explicit_tzid\":").append(v.hasExplicitTzid)
        append(",\"device_zone_changed\":").append(v.deviceZoneChanged)
        append(",\"wall_clock_changed\":").append(v.wallClockChanged)
        append(",\"tz_risk\":\"").append(v.tzRisk.name.lowercase()).append('"')
        append(",\"missing_features\":").append(v.missing.size)
        append(",\"missing_names\":\"").append(esc(
            v.missing.joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(220) {
        append("{\"supported_kinds\":").append(Kind.values().size)
        append(",\"missing_features\":").append(MissingFeature.values().size)
        append(",\"clock_bases\":").append(ClockBasis.values().size)
        append(",\"tz_risks\":").append(TzRisk.values().size)
        append(",\"clock_change_actions_unhandled\":").append(clockChangeActions().size)
        append(",\"timezone_action_consumer\":\"").append(SANDBOX_TIMEZONE_CONSUMER).append('"')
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
