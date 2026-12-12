package com.openminis.app.scheduled.contract

/**
 * Board 16 P2-2 evidence: rolling SLO aggregation over misfire / outcome
 * lines, bounded memory, no task id in the clear.
 *
 * The shipped `ScheduledRunReliabilityGuard.sloSignals()` lists six signals
 * that are not collected today. This object consumes only counts and delays
 * (never task labels, session ids or prompts) and emits one NDJSON line for
 * board 20. It is NOT wired into any real log sink.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ScheduleSloProbe {

    const val TAG = "schedule-slo-probe"
    const val POLICY_VERSION = "board16-2"
    const val ON_TIME_WINDOW_MS = 60_000L
    const val HISTOGRAM_BUCKETS = 256
    const val FUZZ_EVENTS = 10_000

    data class Event(
        val delayMs: Long,
        val success: Boolean,
        val duplicate: Boolean,
        val missedOccurrences: Int = 0,
        val consecutiveFailures: Int = 0,
    )

    data class Snapshot(
        val events: Int,
        val onTimeRate: Double,
        val successRate: Double,
        val duplicateRate: Double,
        val p95DelayMs: Long,
        val consecutiveFailures: Int,
        val missedOccurrences: Int,
        val histogramNonEmpty: Int,
    )

    /** Bounded aggregator: 6 counters + a 256-bucket delay histogram. */
    class Aggregator {
        private var events = 0
        private var onTime = 0
        private var successes = 0
        private var duplicates = 0
        private var missed = 0
        private var maxConsecutive = 0
        private val hist = IntArray(HISTOGRAM_BUCKETS)

        fun add(e: Event): Aggregator {
            events++
            // A duplicate fire is not an on-time delivery.
            if (e.delayMs <= ON_TIME_WINDOW_MS && !e.duplicate) onTime++
            if (e.success) successes++
            if (e.duplicate) duplicates++
            missed += e.missedOccurrences
            maxConsecutive = maxOf(maxConsecutive, e.consecutiveFailures)
            val bucket = (e.delayMs / 1_000L).toInt().coerceIn(0, HISTOGRAM_BUCKETS - 1)
            hist[bucket]++
            return this
        }

        fun snapshot(): Snapshot {
            val total = events.toDouble()
            var target = (total * 0.95).toInt().coerceAtLeast(if (events > 0) 1 else 0)
            var p95 = 0L
            for (i in hist.indices) {
                target -= hist[i]
                if (target <= 0) { p95 = i.toLong() * 1_000L; break }
            }
            return Snapshot(events,
                if (events == 0) 0.0 else onTime / total,
                if (events == 0) 0.0 else successes / total,
                if (events == 0) 0.0 else duplicates / total,
                p95, maxConsecutive, missed,
                hist.count { it > 0 })
        }

        /** A window slide drops the aggregate, not individual events. */
        fun slide(): Aggregator {
            events = 0; onTime = 0; successes = 0; duplicates = 0
            missed = 0; maxConsecutive = 0
            hist.fill(0)
            return this
        }
    }

    /** 100 events: 95 on time, 3 late, 2 duplicates; deterministic. */
    fun referenceWindow(): Snapshot {
        val a = Aggregator()
        repeat(95) { a.add(Event(1_000L, true, false)) }
        repeat(3) { a.add(Event(180_000L, false, false)) }
        repeat(2) { a.add(Event(0L, false, true)) }
        return a.snapshot()
    }

    /** 10,000 events still bounded to 6 counters + 256 buckets. */
    fun boundedCount(events: Int = FUZZ_EVENTS): Pair<Int, Int> {
        val a = Aggregator()
        val rnd = java.util.Random(16023L)
        repeat(events) {
            a.add(Event((rnd.nextInt(600_000)).toLong(), rnd.nextInt(5) != 0,
                rnd.nextInt(50) == 0, rnd.nextInt(3), rnd.nextInt(6)))
        }
        val s = a.snapshot()
        return s.events to s.histogramNonEmpty
    }

    /** Only the first 8 hex chars of a hash may leave the process. */
    fun hashKey(taskId: String): String =
        Integer.toHexString(taskId.hashCode()).take(8)

    fun line(s: Snapshot = referenceWindow()): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"events\":").append(s.events)
        append(",\"on_time_rate\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f", s.onTimeRate))
        append(",\"success_rate\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f", s.successRate))
        append(",\"duplicate_rate\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f", s.duplicateRate))
        append(",\"p95_delay_ms\":").append(s.p95DelayMs)
        append(",\"consecutive_failures\":").append(s.consecutiveFailures)
        append(",\"missed_occurrences\":").append(s.missedOccurrences)
        append(",\"histogram_non_empty\":").append(s.histogramNonEmpty)
        append(",\"task_id_in_audit\":false")
        append(",\"slo_signals_listed\":")
        append(ScheduledRunReliabilityGuard.sloSignals().size)
        append(",\"installed_in_log_sink\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String {
        val (n, buckets) = boundedCount()
        return buildString(340) {
            append("{\"event\":\"").append(TAG).append("-audit\"")
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"fuzz_events\":").append(n)
            append(",\"histogram_non_empty\":").append(buckets)
            append(",\"histogram_buckets\":").append(HISTOGRAM_BUCKETS)
            append(",\"empty_window_rate\":")
            append(Aggregator().snapshot().onTimeRate)
            append(",\"installed_in_log_sink\":false")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
