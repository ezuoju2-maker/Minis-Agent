package com.openminis.app.auth

import java.util.Calendar
import java.util.Locale

/**
 * 把平台给出的「已签到日期」整理成当前自然周（周一至周日）的七格记录。
 * 只标记平台确实返回过的日期，其余留空，不猜。
 */
object CheckinWeek {
    const val CLAIMED = "claimed"
    const val CLAIMABLE = "claimable"
    const val TODAY = "today"
    const val UNKNOWN = "unknown"
    const val FUTURE = "future"

    private val iso = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US).withZone(java.time.ZoneOffset.UTC)

    @Synchronized
    fun isoOf(timeMs: Long = System.currentTimeMillis()): String = iso.format(java.time.Instant.ofEpochMilli(timeMs))

    @Synchronized
    fun build(
        claimedDates: Set<String>,
        todayIso: String = isoOf(),
        canClaimToday: Boolean = false,
        points: Map<String, Int> = emptyMap(),
    ): List<CheckinWeekDay> {
        val cal = Calendar.getInstance()
        cal.firstDayOfWeek = Calendar.MONDAY
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val offset = if (dow == Calendar.SUNDAY) 6 else dow - 2
        cal.add(Calendar.DAY_OF_MONTH, -offset)
        return (0..6).map { i ->
            val c = cal.clone() as Calendar
            c.add(Calendar.DAY_OF_MONTH, i)
            val date = iso.format(java.time.Instant.ofEpochMilli(c.timeInMillis))
            val state = when {
                claimedDates.contains(date) -> CLAIMED
                date == todayIso && canClaimToday -> CLAIMABLE
                date == todayIso -> TODAY
                date > todayIso -> FUTURE
                else -> UNKNOWN
            }
            CheckinWeekDay(date = date, weekday = i + 1, state = state, points = points[date] ?: 0)
        }
    }
}
