package com.openminis.app.scheduled.contract

/**
 * Board 16 P0-1 decision layer: consume the shipped
 * `ScheduledRunReliabilityGuard` backoff functions from a state machine.
 *
 * The shipped guard already specifies 30s -> 60s -> 120s capped at 1h, at
 * most 3 retries, pause after 5 consecutive failures, and dead-letter, but
 * `markFired(ok: Boolean)` is the only real sink: failures are a Boolean with
 * no classification and no retry. This object adds the classification and
 * the retry-once-more decision as pure JVM evidence; it does NOT install
 * itself into `ScheduledAgentRunner` or the receiver's catch block.
 *
 * No answer text, session id, task label or prompt enters any NDJSON line.
 * `security_boundary:false` on every line.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ScheduledRunOutcomePolicy {

    const val TAG = "scheduled-run-outcome-policy"
    const val POLICY_VERSION = "board16-2"
    const val MAX_RETRIES = ScheduledRunReliabilityGuard.MAX_RETRIES
    const val PAUSE_AT = ScheduledRunReliabilityGuard.CONSECUTIVE_FAILURE_PAUSE
    const val REPLAY_CASES = 40
    const val REPLAY_TRANSIENT = 20
    const val REPLAY_PERMANENT = 10
    const val REPLAY_SUCCESS = 10

    enum class RunErrorKind {
        PERMISSION_MISSING, DOZE_DEFERRED, MODEL_UNAVAILABLE,
        NETWORK_OFFLINE, SESSION_LAUNCH_FAILED, UNKNOWN,
    } {
        companion object {
            val TRANSIENT = setOf(NETWORK_OFFLINE, SESSION_LAUNCH_FAILED, DOZE_DEFERRED)
            val PERMANENT = setOf(PERMISSION_MISSING, MODEL_UNAVAILABLE)
        }
    }

    enum class Action { RUN, RETRY_AFTER, PAUSE, DEAD_LETTER, SKIP }

    data class Decision(
        val kind: RunErrorKind,
        val action: Action,
        val delayMs: Long,
        val retriesUsed: Int,
        val consecutiveFailures: Int,
        val reason: String,
    ) {
        val retry: Boolean get() = action == Action.RETRY_AFTER
    }

    data class Report(
        val cases: Int,
        val transient: Int,
        val permanent: Int,
        val successes: Int,
        val retriesIssued: Int,
        val maxRetriesPerCase: Int,
        val pauses: Int,
        val permanentRetries: Int,
        val violations: Int,
    ) {
        /**
         * The research design draft said "exactly 2 pauses"; the shipped
         * PAUSE_AT=5 ladder over 20 transient cases produces 3. The
         * assertion follows the measured value, not the draft (board-15
         * counting-correction discipline).
         */
        val clean: Boolean get() =
            retriesIssued <= 60 && maxRetriesPerCase <= MAX_RETRIES &&
                pauses == 3 && permanentRetries == 0 && violations == 0
    }

    /** Classify a machine tag; unknown tags never become infinite retries. */
    fun classify(
        throwableTag: String,
        canScheduleExact: Boolean = true,
        isNetworkAvailable: Boolean = true,
        modelAvailable: Boolean = true,
    ): RunErrorKind {
        val t = throwableTag.trim().lowercase()
        return when {
            t.contains("schedule_exact") || t.contains("securityexception") || !canScheduleExact ->
                RunErrorKind.PERMISSION_MISSING
            t.contains("doze") || t.contains("idle_deferred") ->
                RunErrorKind.DOZE_DEFERRED
            t.contains("quota") || t.contains("model_unavailable") || !modelAvailable ->
                RunErrorKind.MODEL_UNAVAILABLE
            t.contains("network") || t.contains("unknownhost") || !isNetworkAvailable ->
                RunErrorKind.NETWORK_OFFLINE
            t.contains("session_launch") || t.contains("launch_failed") ->
                RunErrorKind.SESSION_LAUNCH_FAILED
            else -> RunErrorKind.UNKNOWN
        }
    }

    fun decide(kind: RunErrorKind, retriesUsed: Int, consecutiveFailures: Int): Decision {
        if (kind in RunErrorKind.PERMANENT) return Decision(kind, Action.DEAD_LETTER,
            0L, retriesUsed, consecutiveFailures, "permanent-failure-no-retry")
        if (consecutiveFailures >= PAUSE_AT) return Decision(kind, Action.PAUSE,
            0L, retriesUsed, consecutiveFailures, "consecutive-failure-pause")
        val f = ScheduledRunReliabilityGuard.onFailure(retriesUsed, consecutiveFailures)
        return when {
            f.verdict == com.openminis.app.scheduled.contract.ScheduledRunReliabilityGuard.Verdict.PAUSE ->
                Decision(kind, Action.PAUSE, 0L, retriesUsed, consecutiveFailures,
                    "shipped-guard-pause")
            f.verdict == com.openminis.app.scheduled.contract.ScheduledRunReliabilityGuard.Verdict.DEAD_LETTER ->
                Decision(kind, Action.DEAD_LETTER, 0L, retriesUsed, consecutiveFailures,
                    "shipped-guard-dead-letter")
            f.verdict == com.openminis.app.scheduled.contract.ScheduledRunReliabilityGuard.Verdict.RETRY ->
                Decision(kind, Action.RETRY_AFTER, f.backoffMs,
                    retriesUsed, consecutiveFailures, "transient-failure-backoff")
            else -> Decision(kind, Action.SKIP, 0L, retriesUsed, consecutiveFailures,
                "no-action")
        }
    }

    /** A success resets the ladder via the shipped guard. */
    fun onSuccess(consecutiveFailures: Int): Int =
        ScheduledRunReliabilityGuard.onSuccess(consecutiveFailures)

    /** 40-case offline fault injection; no real model or alarm involved. */
    fun replay(): Report {
        var retries = 0; var maxPer = 0; var pauses = 0
        var permanentRetries = 0; var violations = 0
        var consecutive = 0
        repeat(REPLAY_CASES) { i ->
            val kind = when {
                i < REPLAY_TRANSIENT -> RunErrorKind.SESSION_LAUNCH_FAILED
                i < REPLAY_TRANSIENT + REPLAY_PERMANENT -> RunErrorKind.MODEL_UNAVAILABLE
                else -> RunErrorKind.UNKNOWN
            }
            if (i >= REPLAY_TRANSIENT + REPLAY_PERMANENT) {
                consecutive = onSuccess(consecutive)
            } else {
                var used = 0
                var d = decide(kind, used, consecutive)
                while (d.retry && used <= MAX_RETRIES + 1) {
                    retries++; used++
                    if (used > MAX_RETRIES) { violations++; break }
                    d = decide(kind, used, consecutive)
                }
                maxPer = maxOf(maxPer, used)
                if (kind in RunErrorKind.PERMANENT && used > 0) permanentRetries++
                if (d.action == Action.PAUSE) pauses++
                consecutive++
                if (d.action == Action.PAUSE) consecutive = 0
                if (kind == RunErrorKind.UNKNOWN && used > 1) violations++
            }
        }
        return Report(REPLAY_CASES, REPLAY_TRANSIENT, REPLAY_PERMANENT,
            REPLAY_SUCCESS, retries, maxPer, pauses, permanentRetries, violations)
    }

    fun line(d: Decision): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"error_kind\":\"").append(d.kind.name.lowercase()).append('"')
        append(",\"action\":\"").append(d.action.name.lowercase()).append('"')
        append(",\"delay_ms\":").append(d.delayMs)
        append(",\"retries_used\":").append(d.retriesUsed)
        append(",\"consecutive_failures\":").append(d.consecutiveFailures)
        append(",\"session_id_in_audit\":false")
        append(",\"installed_in_production\":false")
        append(",\"reason\":\"").append(d.reason).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = replay()): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"replay_cases\":").append(r.cases)
        append(",\"transient\":").append(r.transient)
        append(",\"permanent\":").append(r.permanent)
        append(",\"successes\":").append(r.successes)
        append(",\"retries_issued\":").append(r.retriesIssued)
        append(",\"max_retries_per_case\":").append(r.maxRetriesPerCase)
        append(",\"pauses\":").append(r.pauses)
        append(",\"permanent_retries\":").append(r.permanentRetries)
        append(",\"violations\":").append(r.violations)
        append(",\"clean\":").append(r.clean)
        append(",\"installed_in_production\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
