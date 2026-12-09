package com.openminis.app.scheduled.contract

/**
 * Scheduled-run reliability policy (user-sequence board 16, "scheduled tasks").
 *
 * The repo ALREADY has a serious idempotency layer — this is NOT a missing
 * feature, and this object does not claim otherwise:
 *
 *  - `ScheduledTaskManager.claimOneShotFire()` atomically flips
 *    `triggeredCount` to 1 and disables a one-shot.
 *  - `rescheduleNext()` uses `calendarSlotTakenByRunNow()` plus
 *    `ALARM_EARLY_SLACK_MS = 5_000` and `RUN_NOW_LATE_WINDOW_MS = 30 min` to
 *    refuse a duplicate fire when "Run now" already consumed the slot.
 *  - `claimRunNow()` rejects a run whose `pendingRunKey(cur, now)` no longer
 *    matches the expected `run:<count>` / `slot:<ms>` key, and refuses to
 *    start while the task `isRunning`.
 *  - `markFired()` records `ScheduledRun(firedAt, sessionId, preview, ok)`
 *    into a bounded `runHistory` of 50.
 *  - `ScheduledTaskAlarmReceiver` uses `goAsync()` + an 8 s
 *    `withTimeout` + `ScheduledSessionHold.beginRun/endRun` so a fire cannot
 *    be re-entered while its handoff is in flight.
 *
 * What is MISSING is everything that happens AFTER a run fails:
 * `ScheduledRun.ok` is just a Boolean, there is no errorKind, no
 * `expectedAt`, no `durationMs`, no `retryCount`, no `missedCount`, no
 * exponential backoff, no dead-letter queue, no "pause after N consecutive
 * failures", no SLO/alerting. `BackoffPolicy`, `deadLetter`,
 * `consecutiveFail`, `misfire`, `catchUp`, `expectedAt` are **0 real hits**
 * in the scheduler (the `durationMs` / `errorKind` hits elsewhere belong to
 * gesture dispatch and `HelperRunner`, not to scheduled tasks). Production
 * scheduling guidance calls for exactly these: idempotency, transient-error
 * retry with exponential backoff, a maximum retry count, a dead-letter queue,
 * per-run start/end/duration/status logging, and alerting on consecutive
 * failures [citation:8][citation:18]. A comparable agent scheduler retries
 * transient launch failures three times, pauses a recurring schedule after
 * five consecutive failures, and COALESCES missed recurring occurrences
 * rather than launching a backlog all at once [citation:17].
 *
 * `ScheduledTask.nextTriggerMs()` already implements the coalesce implicitly
 * (`floor = maxOf(now, …)`), but the run history cannot tell "this fire was
 * 3 hours late and swallowed 4 missed occurrences" from an on-time fire.
 *
 * Pure JVM, state-free, advisory. Every line is redacted NDJSON with
 * `security_boundary: false`; no prompt, preview or session id is logged.
 */
object ScheduledRunReliabilityGuard {

    const val TAG = "scheduled-run-reliability"
    const val POLICY_VERSION = "board16-1"

    const val MAX_RETRIES = 3
    const val BACKOFF_BASE_MS = 30_000L
    const val BACKOFF_CAP_MS = 3_600_000L
    const val CONSECUTIVE_FAILURE_PAUSE = 5
    const val MAX_RUN_HISTORY = 50
    const val ALARM_EARLY_SLACK_MS = 5_000L
    const val RUN_NOW_LATE_WINDOW_MS = 30 * 60_000L
    const val MISFIRE_COALESCE_LIMIT = 1

    enum class Verdict { RUN, SKIP_DUPLICATE, RETRY, PAUSE, DEAD_LETTER, COALESCE_MISSED }

    data class Claim(val verdict: Verdict, val expectedKey: String,
                     val observedKey: String, val reason: String)

    data class Failure(val verdict: Verdict, val retriesUsed: Int,
                       val consecutiveFailures: Int, val backoffMs: Long,
                       val shouldPause: Boolean, val reason: String)

    data class Misfire(val verdict: Verdict, val expectedAtMs: Long,
                       val actualAtMs: Long, val delayMs: Long,
                       val missedCount: Int, val coalesced: Boolean,
                       val reason: String) {
        val late: Boolean get() = delayMs > ALARM_EARLY_SLACK_MS
    }

    /** `30s → 60s → 120s`, capped at 1h; attempt 0 is not a retry. */
    fun backoffMs(attempt: Int): Long {
        if (attempt <= 0) return 0L
        var v = BACKOFF_BASE_MS
        var i = 1
        while (i < attempt && v < BACKOFF_CAP_MS) {
            v = (v * 2).coerceAtMost(BACKOFF_CAP_MS); i++
        }
        return v
    }

    /**
     * `pendingRunKey` in ScheduledTaskManager is `run:<count>` or
     * `slot:<ms>`; a mismatched key is a duplicate / stale fire.
     */
    fun claim(expectedKey: String?, observedKey: String?): Claim {
        val e = expectedKey.orEmpty(); val o = observedKey.orEmpty()
        return when {
            e.isEmpty() || o.isEmpty() -> Claim(Verdict.SKIP_DUPLICATE, e, o,
                "missing-run-key")
            e != o -> Claim(Verdict.SKIP_DUPLICATE, e, o,
                "stale-or-duplicate-fire")
            else -> Claim(Verdict.RUN, e, o, "run-key-matches")
        }
    }

    /** Transient failure: retry up to 3, pause after 5 consecutive failures. */
    fun onFailure(retriesUsed: Int, consecutiveFailures: Int): Failure {
        val pause = consecutiveFailures >= CONSECUTIVE_FAILURE_PAUSE
        return when {
            pause -> Failure(Verdict.PAUSE, retriesUsed, consecutiveFailures, 0L,
                true, "consecutive-failure-threshold-pause-schedule")
            retriesUsed >= MAX_RETRIES -> Failure(Verdict.DEAD_LETTER, retriesUsed,
                consecutiveFailures, 0L, false, "retries-exhausted-dead-letter")
            else -> {
                val next = retriesUsed + 1
                Failure(Verdict.RETRY, retriesUsed, consecutiveFailures,
                    backoffMs(next), false, "transient-failure-retry-with-backoff")
            }
        }
    }

    /** A success resets the consecutive-failure ladder. */
    fun onSuccess(consecutiveFailures: Int): Int = 0

    /**
     * Missed recurring occurrences coalesce into ONE fire, not a backlog
     * [citation:17]. The record still carries how many were swallowed and how
     * late the single fire was, which the current `ScheduledRun` cannot express.
     */
    fun coalesce(expectedAtMs: Long, actualAtMs: Long, missedCount: Int): Misfire {
        val delay = (actualAtMs - expectedAtMs).coerceAtLeast(0L)
        return Misfire(Verdict.COALESCE_MISSED, expectedAtMs, actualAtMs, delay,
            missedCount.coerceAtLeast(0), true,
            if (missedCount > 1) "missed-occurrences-coalesced" else "single-late-fire")
    }

    /** Fields `ScheduledRun` has today vs the ones the policy needs. */
    fun storedFields(): List<String> = listOf("firedAt", "sessionId", "preview", "ok")
    fun missingFields(): List<String> = listOf(
        "expectedAt", "finishedAt", "durationMs", "errorKind",
        "retryCount", "missedCount", "backoffMs", "deadLettered",
    )

    /** SRE-style SLO signals that are not collected today [citation:8][citation:18]. */
    fun sloSignals(): List<String> = listOf(
        "run_status", "run_duration_ms", "error_rate",
        "consecutive_failures", "queue_depth", "missed_occurrences",
    )

    fun line(c: Claim): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append("-claim\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(c.verdict.name.lowercase()).append('"')
        append(",\"expected_key\":\"").append(esc(c.expectedKey.take(48))).append('"')
        append(",\"observed_key\":\"").append(esc(c.observedKey.take(48))).append('"')
        append(",\"reason\":\"").append(esc(c.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun line(f: Failure): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-failure\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(f.verdict.name.lowercase()).append('"')
        append(",\"retries_used\":").append(f.retriesUsed)
        append(",\"consecutive_failures\":").append(f.consecutiveFailures)
        append(",\"backoff_ms\":").append(f.backoffMs)
        append(",\"should_pause\":").append(f.shouldPause)
        append(",\"reason\":\"").append(esc(f.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun line(m: Misfire): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-misfire\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(m.verdict.name.lowercase()).append('"')
        append(",\"delay_ms\":").append(m.delayMs)
        append(",\"missed_count\":").append(m.missedCount)
        append(",\"coalesced\":").append(m.coalesced)
        append(",\"late\":").append(m.late)
        append(",\"reason\":\"").append(esc(m.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(280) {
        append("{\"max_retries\":").append(MAX_RETRIES)
        append(",\"backoff_base_ms\":").append(BACKOFF_BASE_MS)
        append(",\"backoff_cap_ms\":").append(BACKOFF_CAP_MS)
        append(",\"consecutive_failure_pause\":").append(CONSECUTIVE_FAILURE_PAUSE)
        append(",\"max_run_history\":").append(MAX_RUN_HISTORY)
        append(",\"misfire_coalesce_limit\":").append(MISFIRE_COALESCE_LIMIT)
        append(",\"stored_fields\":").append(storedFields().size)
        append(",\"missing_fields\":").append(missingFields().size)
        append(",\"slo_signals\":").append(sloSignals().size)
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
