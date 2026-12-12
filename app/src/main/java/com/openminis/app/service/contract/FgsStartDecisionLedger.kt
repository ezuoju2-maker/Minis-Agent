package com.openminis.app.service.contract

/**
 * Board 17 P1-1: make advisory start verdicts countable.
 *
 * `ForegroundServiceStartPolicy.evaluate()` already returns ALLOW /
 * DEFER_TO_FOREGROUND / BLOCKED_BY_TYPE with `shouldAttemptStart`, but the
 * shipped code only emits an advisory line; a refused or deferred start is
 * silently dropped from any aggregate. This ledger adds a bounded ring and a
 * window roll-up as pure JVM evidence. `installed_in_service=false`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object FgsStartDecisionLedger {

    const val TAG = "fgs-start-decision-ledger"
    const val POLICY_VERSION = "board17-2"
    const val RING_CAPACITY = 256
    const val WINDOW_MS = 60_000L
    const val STRESS_THREADS = 8
    const val STRESS_PER_THREAD = 1000

    data class Stats(
        val attempts: Int,
        val allowed: Int,
        val deferred: Int,
        val blockedByType: Int,
        val refusedByPlatform: Int,
        val windowMs: Long,
    ) {
        val deferRatio: Double get() =
            if (attempts == 0) 0.0 else deferred.toDouble() / attempts
    }

    private data class Event(
        val startId: Int,
        val verdict: ForegroundServiceStartPolicy.Verdict,
        val elapsedMs: Long,
        val refused: Boolean,
    )

    /** Bounded, synchronized ring: O(1) per record, at most 256 entries. */
    class Ring(private val capacity: Int = RING_CAPACITY,
               private val windowMs: Long = WINDOW_MS) {
        private val events = ArrayList<Event>(capacity)
        private val seen = HashSet<Int>()

        @Synchronized
        fun record(
            decision: ForegroundServiceStartPolicy.Decision,
            elapsedMs: Long,
            startId: Int,
            refusedByPlatform: Boolean = false,
        ): Boolean {
            if (!seen.add(startId)) return false
            if (events.size == capacity) {
                val oldest = events.removeAt(0)
                seen.remove(oldest.startId)
            }
            val effective = when {
                refusedByPlatform -> ForegroundServiceStartPolicy.Verdict.DEFER_TO_FOREGROUND
                !decision.shouldAttemptStart ->
                    ForegroundServiceStartPolicy.Verdict.BLOCKED_BY_TYPE
                else -> decision.verdict
            }
            events.add(Event(startId, effective, elapsedMs, refusedByPlatform))
            return true
        }

        @Synchronized
        fun stats(nowMs: Long = Long.MAX_VALUE): Stats {
            val lower = if (nowMs == Long.MAX_VALUE) Long.MIN_VALUE else nowMs - windowMs
            val inWindow = events.filter { it.elapsedMs >= lower }
            return Stats(inWindow.size,
                inWindow.count { it.verdict == ForegroundServiceStartPolicy.Verdict.ALLOW },
                inWindow.count {
                    it.verdict == ForegroundServiceStartPolicy.Verdict.DEFER_TO_FOREGROUND },
                inWindow.count {
                    it.verdict == ForegroundServiceStartPolicy.Verdict.BLOCKED_BY_TYPE },
                inWindow.count { it.refused }, windowMs)
        }

        @Synchronized
        fun size(): Int = events.size
    }

    fun newRing(): Ring = Ring()

    fun line(s: Stats): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-stat\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"attempts\":").append(s.attempts)
        append(",\"allowed\":").append(s.allowed)
        append(",\"deferred\":").append(s.deferred)
        append(",\"blocked_by_type\":").append(s.blockedByType)
        append(",\"refused_by_platform\":").append(s.refusedByPlatform)
        append(",\"window_ms\":").append(s.windowMs)
        append(",\"defer_ratio\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f", s.deferRatio))
        append(",\"model_id_in_audit\":false")
        append(",\"session_id_in_audit\":false")
        append(",\"installed_in_service\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    /** 12-event reference window: 10 defer + 2 allow -> deferRatio 0.833. */
    fun referenceWindow(): Stats {
        val r = Ring()
        val p = ForegroundServiceStartPolicy
        repeat(12) { i ->
            val d = p.evaluate(appVisible = i >= 10)
            r.record(d, elapsedMs = 1_000L + i, startId = i,
                refusedByPlatform = i < 10)
        }
        return r.stats()
    }

    fun audit(): String {
        val s = referenceWindow()
        return buildString(360) {
            append("{\"event\":\"").append(TAG).append("-audit\"")
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"ring_capacity\":").append(RING_CAPACITY)
            append(",\"window_ms\":").append(WINDOW_MS)
            append(",\"reference_attempts\":").append(s.attempts)
            append(",\"reference_deferred\":").append(s.deferred)
            append(",\"reference_allowed\":").append(s.allowed)
            append(",\"reference_defer_ratio\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", s.deferRatio))
            append(",\"installed_in_service\":false")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
