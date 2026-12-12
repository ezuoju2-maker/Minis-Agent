package com.openminis.app.scheduled.contract

/**
 * Board 16 P0-2: make the coalesced misfire measurable.
 *
 * `nextTriggerMs()` correctly folds several missed occurrences into ONE fire
 * (otherwise a phone off for 8 hours would launch 8 Agent sessions at boot).
 * The shipped `ScheduledRunReliabilityGuard.coalesce()` already carries
 * delayMs / missedCount / coalesced, but `ScheduledRun` has only
 * (firedAt, sessionId, preview, ok), so the record cannot express it.
 *
 * This object turns a reschedule frame into that shipped Misfire and supplies
 * the forward/backward compatible 8-field run shape. It does NOT rewrite the
 * real store or install into `rescheduleNext`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object MisfireLedger {

    const val TAG = "misfire-ledger"
    const val POLICY_VERSION = "board16-2"
    const val MAX_MISSED_COUNT = 10_000
    const val CUSTOM_SCAN_DAYS = 8
    const val FUZZ_CASES = 100_000

    enum class Verdict { COALESCE_MISSED, SKIP_DUPLICATE }

    data class Frame(
        val expectedAtMs: Long,
        val actualAtMs: Long,
        val slotMs: Long,
        val runNowConsumed: Boolean,
        val stepMs: Long = RecurrenceGuard.DAY_MS,
        val customDays: Set<Int> = emptySet(),
    )

    data class Entry(
        val verdict: Verdict,
        val delayMs: Long,
        val missedCount: Int,
        val coalesced: Boolean,
        val late: Boolean,
        val shipped: ScheduledRunReliabilityGuard.Misfire,
    )

    /** 8-field shape; new fields are nullable / zero for legacy rows. */
    data class StoredRun(
        val firedAt: Long,
        val sessionId: String,
        val preview: String,
        val ok: Boolean,
        val expectedAt: Long? = null,
        val finishedAt: Long? = null,
        val errorKind: String? = null,
        val missedCount: Int = 0,
    )

    /** Legacy four-field store row upgrades with no data loss. */
    fun fromLegacy(firedAt: Long, sessionId: String, preview: String, ok: Boolean) =
        StoredRun(firedAt, sessionId, preview, ok)

    /** Count calendar occurrences between expected and actual, bounded. */
    fun missedCount(f: Frame): Int {
        val span = (f.actualAtMs - f.expectedAtMs).coerceAtLeast(0L)
        if (f.stepMs <= 0L) return 0
        if (f.customDays.isEmpty()) {
            // The occurrence now firing is consumed, not "missed".
            return ((span / f.stepMs).toInt() - 1).coerceIn(0, MAX_MISSED_COUNT)
        }
        // CUSTOM: scan at most 8 days, as `nextTriggerMs` does; use UTC days
        // so the count is device-timezone independent (a pure JVM decision).
        var count = 0
        var at = f.expectedAtMs
        val end = f.actualAtMs
        var days = 0
        while (at < end && days < CUSTOM_SCAN_DAYS && count < MAX_MISSED_COUNT) {
            val dow = ((at / RecurrenceGuard.DAY_MS + 4) % 7).toInt() + 1 // 1970-01-01 = Thu
            if (dow in f.customDays) count++
            at += RecurrenceGuard.DAY_MS
            days++
        }
        return (count - 1).coerceIn(0, MAX_MISSED_COUNT)
    }

    fun decide(f: Frame): Entry {
        val delay = (f.actualAtMs - f.expectedAtMs).coerceAtLeast(0L)
        val count = missedCount(f)
        val m = ScheduledRunReliabilityGuard.coalesce(f.expectedAtMs, f.actualAtMs, count)
        val verdict = if (f.runNowConsumed) Verdict.SKIP_DUPLICATE else Verdict.COALESCE_MISSED
        return Entry(verdict, delay, count, !f.runNowConsumed, m.late, m)
    }

    data class FuzzReport(
        val cases: Int,
        val negativeMissed: Int,
        val negativeDelay: Int,
        val overflow: Int,
    ) {
        val clean: Boolean get() = negativeMissed == 0 && negativeDelay == 0 && overflow == 0
    }

    /** 100,000 deterministic frames; each decision is O(1) or at most 8 days. */
    fun fuzz(cases: Int = FUZZ_CASES, seed: Long = 16019L): FuzzReport {
        val rnd = java.util.Random(seed)
        var negM = 0; var negD = 0; var over = 0
        repeat(cases) {
            val expected = (rnd.nextDouble() * 4.0e12).toLong()
            val actual = expected + (rnd.nextDouble() * 8.0e8).toLong()
            val f = Frame(expected, actual, actual,
                runNowConsumed = rnd.nextInt(11) == 0,
                stepMs = if (rnd.nextInt(3) == 0) RecurrenceGuard.HOUR_MS * 2
                    else RecurrenceGuard.DAY_MS)
            val e = decide(f)
            if (e.missedCount < 0) negM++
            if (e.delayMs < 0) negD++
            if (e.missedCount > MAX_MISSED_COUNT) over++
        }
        return FuzzReport(cases, negM, negD, over)
    }

    fun line(e: Entry): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(e.verdict.name.lowercase()).append('"')
        append(",\"delay_ms\":").append(e.delayMs)
        append(",\"missed_count\":").append(e.missedCount)
        append(",\"coalesced\":").append(e.coalesced)
        append(",\"late\":").append(e.late)
        append(",\"session_id_in_audit\":false")
        append(",\"installed_in_store\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(f: FuzzReport = fuzz()): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"fuzz_cases\":").append(f.cases)
        append(",\"negative_missed\":").append(f.negativeMissed)
        append(",\"negative_delay\":").append(f.negativeDelay)
        append(",\"overflow\":").append(f.overflow)
        append(",\"clean\":").append(f.clean)
        append(",\"stored_fields\":")
        append(ScheduledRunReliabilityGuard.storedFields().size)
        append(",\"missing_fields\":")
        append(ScheduledRunReliabilityGuard.missingFields().size)
        append(",\"installed_in_store\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
