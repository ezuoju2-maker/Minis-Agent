package com.openminis.app.data.context

/**
 * A compaction summary replaces a chunk of history. If the summary is as large as the
 * chunk it replaces, the run pays a model call, loses detail, and gains nothing — and
 * the in-loop planner will then try to compact again on the next turn.
 *
 * The check is deliberately blunt: a summary must be non-trivial (or the model returned
 * an apology) and must actually shrink the context (or the whole exercise is theatre).
 * It is not a quality judgement; quality is the model's job.
 *
 * 纯比例判据在大块上会误伤：30 000 token 的历史压到 22 600（省 7 400）被判成 theatre，
 * 可这 7 400 token 已经是好几轮对话的空间，压缩本身有收益。所以判据是比例 **或** 绝对
 * 节省：比例低于 0.75 直接过；0.75–0.95 之间时只要绝对省下至少
 * [MIN_ABSOLUTE_SAVING] 个 token 也放行；0.95 以上一律拒绝（那才是真没省）。
 *
 * Every verdict also writes one structured boundary receipt to [CompactionReceipts].
 * The loop reaches this object through `rejectionReason` in ChatViewModel, so the
 * pre/post token pair and the accept/reject state are recorded on the real compaction
 * path rather than reconstructed from a log string.
 */
object CompactionGuard {

    /** The summary must be at most this share of the history it replaces. */
    const val MAX_SHRINK_RATIO = 0.75

    /** Above this share the compaction frees almost nothing, whatever the absolute size. */
    const val HARD_RATIO = 0.95

    /** Absolute floor that makes an above-threshold compaction worth the model call. */
    const val MIN_ABSOLUTE_SAVING = 4_000

    sealed class Verdict {
        object Accept : Verdict()
        data class Reject(val reason: String) : Verdict()
    }

    fun judge(summaryTokens: Int, replacedTokens: Int): Verdict =
        judgeWithReceipt(summaryTokens, replacedTokens)

    /**
     * Same verdict, plus a receipt carrying the digest of the summary text when the
     * caller has it. Pure callers keep using [judge]; nothing about the decision changes.
     */
    fun judgeWithReceipt(
        summaryTokens: Int,
        replacedTokens: Int,
        summaryText: String = "",
    ): Verdict {
        val verdict = decide(summaryTokens, replacedTokens)
        val digest = if (summaryText.isEmpty()) "" else CompactionLedger.sha256(summaryText)
        CompactionReceipts.ledger.recordDecision(
            replacedTokens = replacedTokens,
            summaryTokens = summaryTokens,
            accepted = verdict is Verdict.Accept,
            summarySha256 = digest,
        )
        return verdict
    }

    private fun decide(summaryTokens: Int, replacedTokens: Int): Verdict = when {
        summaryTokens <= 0 -> Verdict.Reject("empty-summary")
        replacedTokens <= 0 -> Verdict.Reject("nothing-replaced")
        summaryTokens < (replacedTokens * MAX_SHRINK_RATIO).toInt() -> Verdict.Accept
        summaryTokens >= (replacedTokens * HARD_RATIO).toInt() ->
            Verdict.Reject("no-shrink:$summaryTokens/$replacedTokens")
        replacedTokens - summaryTokens >= MIN_ABSOLUTE_SAVING -> Verdict.Accept
        else -> Verdict.Reject("no-shrink:$summaryTokens/$replacedTokens")
    }

    /** Null when acceptable, otherwise a short machine-readable reason. */
    fun rejectionReason(summaryTokens: Int, replacedTokens: Int): String? =
        (judge(summaryTokens, replacedTokens) as? Verdict.Reject)?.reason
}
