package com.openminis.app.agent.loop

import com.openminis.app.sandbox.ShellTermination

/**
 * Typed error taxonomy and retry policy for one model / tool call.
 *
 * The loop used to retry on a loose set of booleans: a timed-out run, a dropped
 * stream and a 503 were all "retry", even though a timeout may already have
 * produced a side effect. That is how a non-idempotent command gets replayed.
 * This object separates three questions that were previously one boolean:
 *  1. what happened ([classify]);
 *  2. may we issue a NEW call ([RetryDecision.retry] / [fallback]);
 *  3. may we REUSE the old effect ([RetryDecision.replayAllowed], always false).
 *
 * Exit codes are mapped from the single [ShellTermination] vocabulary rather
 * than carrying a second copy of the signal table.
 *
 * Pure JVM: no Android, no org.json, deterministic.
 */
object LoopErrorPolicy {

    const val TAG = "loop-error-policy"
    const val POLICY_VERSION = "board01-1"
    const val MAX_RETRIES_PER_CALL = 3
    const val BASE_BACKOFF_MS = 500L
    const val MAX_BACKOFF_MS = 2_000L
    const val MAX_JITTER_MS = 250L

    enum class ErrorClass(val wire: String) {
        TRANSIENT("transient"),
        PROVIDER("provider"),
        USER_INPUT("user_input"),
        FATAL("fatal"),
        CANCELLED("cancelled"),
        UNKNOWN_OUTCOME("unknown_outcome"),
    }

    data class ErrorSignal(
        val httpCode: Int? = null,
        val streamReason: String? = null,
        val timedOut: Boolean = false,
        val cancelled: Boolean = false,
        val exitCode: Int? = null,
        val securityDenied: Boolean = false,
        val outputLimitHit: Boolean = false,
        val message: String? = null,
    )

    data class RetryDecision(
        val errorClass: ErrorClass,
        val retry: Boolean,
        val fallback: Boolean,
        /** A side effect already happened: never replay it, only query it. */
        val replayAllowed: Boolean,
        val backoffMs: Long,
        val reason: String,
    )

    fun classify(s: ErrorSignal): ErrorClass {
        if (s.cancelled || s.exitCode == ShellTermination.CANCELLED_EXIT) return ErrorClass.CANCELLED
        if (s.securityDenied) return ErrorClass.FATAL
        if (s.outputLimitHit || s.exitCode == ShellTermination.OUTPUT_LIMIT_EXIT) return ErrorClass.USER_INPUT
        // The process is gone but no wait status was captured: the effect is
        // unknown, not failed. This is the LMK / tracer-death case.
        if (s.exitCode == null && (s.timedOut || s.message?.contains("no wait status") == true)) {
            return ErrorClass.UNKNOWN_OUTCOME
        }
        if (s.timedOut || s.exitCode == ShellTermination.TIMEOUT_EXIT) return ErrorClass.UNKNOWN_OUTCOME
        if (s.exitCode != null && ShellTermination.isSeccompFatalSignal(s.exitCode)) return ErrorClass.FATAL
        // 137 / 143 are our own kills: the result is unknown, not a clean failure.
        if (s.exitCode == 137 || s.exitCode == 143) return ErrorClass.UNKNOWN_OUTCOME
        val code = s.httpCode
        if (code != null) return when {
            code == 408 || code == 429 || code >= 500 -> ErrorClass.TRANSIENT
            code == 401 || code == 403 -> ErrorClass.PROVIDER
            code == 400 || code == 404 || code == 422 -> ErrorClass.USER_INPUT
            else -> ErrorClass.UNKNOWN_OUTCOME
        }
        val reason = s.streamReason?.lowercase().orEmpty()
        if (reason.contains("aborted") || reason.contains("dropped") ||
            reason.contains("incomplete") || reason.contains("network")
        ) return ErrorClass.TRANSIENT
        if (reason == "refusal" || reason == "content_filter") return ErrorClass.USER_INPUT
        if (s.streamReason != null) return ErrorClass.UNKNOWN_OUTCOME
        return ErrorClass.UNKNOWN_OUTCOME
    }

    /** 500 -> 1000 -> 2000, capped, plus bounded jitter. */
    fun backoffMs(attempt: Int, jitterMs: Long = 0L): Long {
        val shift = attempt.coerceIn(0, 2)
        val base = (BASE_BACKOFF_MS shl shift).coerceAtMost(MAX_BACKOFF_MS)
        return base + jitterMs.coerceIn(0L, MAX_JITTER_MS)
    }

    fun decide(signal: ErrorSignal, attempt: Int = 0): RetryDecision {
        val cls = classify(signal)
        return when (cls) {
            ErrorClass.TRANSIENT -> {
                val retry = attempt < MAX_RETRIES_PER_CALL
                RetryDecision(
                    errorClass = cls,
                    retry = retry,
                    fallback = !retry,
                    replayAllowed = false,
                    backoffMs = if (retry) backoffMs(attempt) else 0L,
                    reason = if (retry) "transient-retry-$attempt" else "transient-retries-exhausted",
                )
            }
            ErrorClass.PROVIDER -> RetryDecision(
                cls, retry = false, fallback = true, replayAllowed = false, 0L, "provider-fallback",
            )
            ErrorClass.USER_INPUT -> RetryDecision(
                cls, retry = false, fallback = false, replayAllowed = false, 0L, "user-input-no-retry",
            )
            ErrorClass.FATAL -> RetryDecision(
                cls, retry = false, fallback = false, replayAllowed = false, 0L, "fatal-no-retry",
            )
            ErrorClass.CANCELLED -> RetryDecision(
                cls, retry = false, fallback = false, replayAllowed = false, 0L, "cancelled-no-replay",
            )
            ErrorClass.UNKNOWN_OUTCOME -> RetryDecision(
                cls, retry = false, fallback = false, replayAllowed = false, 0L, "unknown-outcome-query-only",
            )
        }
    }

    fun line(signal: ErrorSignal, attempt: Int = 0): String = buildString {
        val d = decide(signal, attempt)
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"attempt\":").append(attempt)
        append(",\"error_class\":\"").append(d.errorClass.wire).append('"')
        append(",\"retry\":").append(d.retry)
        append(",\"fallback\":").append(d.fallback)
        append(",\"replay_allowed\":").append(d.replayAllowed)
        append(",\"backoff_ms\":").append(d.backoffMs)
        append(",\"reason\":\"").append(d.reason).append('"')
        append('}')
    }
}
