package com.openminis.app.data.context

import com.openminis.app.data.model.LLMMessage

/**
 * Keeps the observation-mask decision monotonic across turns.
 *
 * Prompt caches match on bytes. If each turn re-masks "all but the last two
 * results", a newly arriving result pushes one previously full result behind
 * the cut line, so a different old part is rewritten every single turn and the
 * cached prefix dies from that point on. The fix is to freeze the set of
 * stubbed tool-call ids, never remove one, and only grow it in a batch that is
 * worth one cache rewrite.
 *
 * Pure JVM: no Android, no JSON, no clock. [update] is idempotent for one
 * history, so a request builder may call it more than once per turn.
 */
class ObservationMaskPlan(
    private val config: ObservationMasker.Config = ObservationMasker.Config(),
    private val batchChars: Int = DEFAULT_BATCH_CHARS,
) {

    init {
        require(batchChars > 0) { "batchChars must be positive" }
    }

    private val frozen = LinkedHashMap<String, String>()

    data class Verdict(
        val messages: List<LLMMessage>,
        val activeStubs: Int,
        val addedStubs: Int,
        val freedChars: Int,
    ) {
        val changed: Boolean get() = addedStubs > 0
    }

    /**
     * Re-plan against the current history, keep every existing stub, and only
     * adopt new ones when they free at least [batchChars] characters in one go.
     */
    fun update(messages: List<LLMMessage>): Verdict {
        val fresh = ObservationMasker.plan(messages, config)
        val extra = fresh.filter { it.id !in frozen }
        val freed = extra.sumOf { it.savedChars }
        var added = 0
        if (freed >= batchChars) {
            for (s in extra) frozen[s.id] = s.text
            added = extra.size
        }
        val applied = ObservationMasker.applyStubs(messages, frozen)
        return Verdict(applied.messages, frozen.size, added, applied.savedChars)
    }

    /** A new run starts with a clean plan. */
    fun reset() {
        frozen.clear()
    }

    fun line(seq: Int, verdict: Verdict): String = buildString(160) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"seq\":").append(seq)
        append(",\"active_stubs\":").append(verdict.activeStubs)
        append(",\"added_stubs\":").append(verdict.addedStubs)
        append(",\"freed_chars\":").append(verdict.freedChars)
        append(",\"batch_chars\":").append(batchChars)
        append('}')
    }

    companion object {
        const val TAG = "ctx-mask-plan"
        const val DEFAULT_BATCH_CHARS = 12_000
    }
}
