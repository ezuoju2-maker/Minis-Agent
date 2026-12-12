package com.openminis.app.scheduled.contract

/**
 * Board 16 P1-1 decision layer: explicit TZID / DST semantics.
 *
 * `ScheduledTask` has 0 occurrences of zoneId: calendar triggers follow the
 * device timezone implicitly. Board 17's clock broadcasts re-arm everything,
 * but "09:00 local stays 09:00 across a DST jump" is not modelled. This
 * object proves the rule with `java.util.TimeZone` + `java.util.Calendar`
 * (available on both JVM and Android without java.time desugaring).
 *
 * It does NOT change `ScheduledTask`, `nextTriggerMs()` or `registerAlarm`:
 * `installed_in_scheduler=false`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ScheduledZonePolicy {

    const val TAG = "scheduled-zone-policy"
    const val POLICY_VERSION = "board16-2"
    const val DEVICE_LOCAL = "DEVICE_LOCAL"
    const val VECTOR_ZONES = 6
    const val VECTOR_DAYS = 365

    val ZONE_IDS = listOf(
        "Asia/Shanghai", "America/New_York", "Europe/Berlin",
        "Europe/London", "Asia/Tokyo", "Australia/Sydney",
    )

    data class TaskClock(val kind: String, val zoneId: String?)

    enum class Resolve { OK, GAP_FORWARDED, OVERLAP_FIRST, FALLBACK_DEVICE_LOCAL }

    data class Decision(
        val wallHour: Int,
        val minute: Int,
        val zoneId: String,
        val epochMs: Long,
        val resolve: Resolve,
        val offsetMs: Int,
    ) {
        val pinned: Boolean get() = zoneId != DEVICE_LOCAL
    }

    private fun utcCalendar(epoch: Long): java.util.Calendar =
        java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = epoch
        }

    /** Wall-clock fields interpreted as if UTC; used as the arithmetic base. */
    private fun wallAsUtc(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun localMatches(tz: java.util.TimeZone, epoch: Long,
                             year: Int, month: Int, day: Int, hour: Int, minute: Int): Boolean {
        val c = java.util.Calendar.getInstance(tz).apply { timeInMillis = epoch }
        return c.get(java.util.Calendar.YEAR) == year &&
            c.get(java.util.Calendar.MONTH) == month - 1 &&
            c.get(java.util.Calendar.DAY_OF_MONTH) == day &&
            c.get(java.util.Calendar.HOUR_OF_DAY) == hour &&
            c.get(java.util.Calendar.MINUTE) == minute
    }

    /**
     * Resolve a local wall time to an instant. Both candidate offsets around
     * the date are tried: overlap -> earliest matching instant (first
     * occurrence), gap -> no match so we forward to the first valid instant
     * after the gap (java.util.Calendar's lenient behaviour).
     */
    fun resolve(year: Int, month: Int, day: Int, hour: Int, minute: Int,
                zoneId: String): Decision {
        val tz = java.util.TimeZone.getTimeZone(zoneId)
        val fallback = tz.getID() == "GMT" && zoneId !in ZONE_IDS && zoneId != "UTC"
        if (fallback) return Decision(hour, minute, DEVICE_LOCAL,
            wallAsUtc(year, month, day, hour, minute), Resolve.FALLBACK_DEVICE_LOCAL, 0)
        val base = wallAsUtc(year, month, day, hour, minute)
        val offsets = linkedSetOf(
            tz.getOffset(base - RecurrenceGuard.DAY_MS),
            tz.getOffset(base + RecurrenceGuard.DAY_MS),
            tz.getOffset(base),
        )
        val candidates = offsets.map { base - it }
            .filter { localMatches(tz, it, year, month, day, hour, minute) }
            .sorted()
        val epoch: Long
        val how: Resolve
        if (candidates.size >= 2) {
            epoch = candidates.first(); how = Resolve.OVERLAP_FIRST
        } else if (candidates.size == 1) {
            epoch = candidates.first(); how = Resolve.OK
        } else {
            // DST gap: lenient Calendar rolls 02:30 to 03:30 (or similar).
            val lenient = java.util.Calendar.getInstance(tz).apply {
                clear()
                set(year, month - 1, day, hour, minute, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            epoch = lenient.timeInMillis; how = Resolve.GAP_FORWARDED
        }
        return Decision(hour, minute, tz.id, epoch, how, tz.getOffset(epoch))
    }

    /** ELAPSED-class tasks advance by fixed milliseconds, DST-immune. */
    fun intervalNext(fromMs: Long, stepMs: Long, steps: Int = 1): Long =
        fromMs + stepMs * steps

    data class VectorReport(
        val zones: Int,
        val daysPerZone: Int,
        val samples: Int,
        val wallClockStable: Int,
        val violations: Int,
    ) {
        val clean: Boolean get() = violations == 0 && wallClockStable == samples
    }

    /** 6 zones x 365 daily 09:00 resolutions; local time must stay 09:00. */
    fun vectors(days: Int = VECTOR_DAYS): VectorReport {
        var samples = 0; var stable = 0; var violations = 0
        for (z in ZONE_IDS) {
            val tz = java.util.TimeZone.getTimeZone(z)
            for (day in 0 until days) {
                val c = utcCalendar(1_767_225_600_000L + day.toLong() * RecurrenceGuard.DAY_MS)
                val r = resolve(c.get(java.util.Calendar.YEAR),
                    c.get(java.util.Calendar.MONTH) + 1,
                    c.get(java.util.Calendar.DAY_OF_MONTH), 9, 0, z)
                samples++
                val local = java.util.Calendar.getInstance(tz).apply {
                    timeInMillis = r.epochMs
                }
                if (local.get(java.util.Calendar.HOUR_OF_DAY) == 9 &&
                    local.get(java.util.Calendar.MINUTE) == 0) stable++
                else violations++
                if (r.epochMs <= 0) violations++
            }
        }
        return VectorReport(ZONE_IDS.size, days, samples, stable, violations)
    }

    fun line(d: Decision): String = buildString(340) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"zone_id\":\"").append(d.zoneId.take(32)).append('"')
        append(",\"wall_hour\":").append(d.wallHour)
        append(",\"minute\":").append(d.minute)
        append(",\"offset_ms\":").append(d.offsetMs)
        append(",\"resolve\":\"").append(d.resolve.name.lowercase()).append('"')
        append(",\"pinned\":").append(d.pinned)
        append(",\"installed_in_scheduler\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(v: VectorReport = vectors()): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"zones\":").append(v.zones)
        append(",\"days_per_zone\":").append(v.daysPerZone)
        append(",\"samples\":").append(v.samples)
        append(",\"wall_clock_stable\":").append(v.wallClockStable)
        append(",\"violations\":").append(v.violations)
        append(",\"clean\":").append(v.clean)
        append(",\"installed_in_scheduler\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
