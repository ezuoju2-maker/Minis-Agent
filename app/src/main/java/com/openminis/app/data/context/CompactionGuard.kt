package com.openminis.app.data.context

/**
 * A compaction summary replaces a chunk of history. If the summary is as large as the
 * chunk it replaces, the run pays a model call, loses detail, and gains nothing — and
 * the in-loop planner will then try to compact again on the next turn.
 *
 * The check is deliberately blunt: a summary must be non-trivial (or the model returned
 * an apology) and must actually shrink the context (or the whole exercise is theatre).
 * It is not a quality judgement; quality is the model's job.
 */
object CompactionGuard {

    /** The summary must be at most this share of the history it replaces. */
    const val MAX_SHRINK_RATIO = 0.75

    sealed class Verdict {
        object Accept : Verdict()
        data class Reject(val reason: String) : Verdict()
    }

    fun judge(summaryTokens: Int, replacedTokens: Int): Verdict = when {
        summaryTokens <= 0 -> Verdict.Reject("empty-summary")
        replacedTokens <= 0 -> Verdict.Reject("nothing-replaced")
        summaryTokens >= (replacedTokens * MAX_SHRINK_RATIO).toInt() ->
            Verdict.Reject("no-shrink:$summaryTokens/$replacedTokens")
        else -> Verdict.Accept
    }

    /** Null when acceptable, otherwise a short machine-readable reason. */
    fun rejectionReason(summaryTokens: Int, replacedTokens: Int): String? =
        (judge(summaryTokens, replacedTokens) as? Verdict.Reject)?.reason
}
