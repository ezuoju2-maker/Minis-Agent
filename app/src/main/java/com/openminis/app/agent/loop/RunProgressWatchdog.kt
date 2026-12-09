package com.openminis.app.agent.loop

/**
 * Run-level progress watchdog.
 *
 * `ToolLoopDetector` counts repeats per (tool, arguments). A run can still make
 * no progress while never repeating a call: different tools, different arguments,
 * the same normalised evidence over and over. This object watches what a whole
 * turn produced instead of the identity of one call.
 *
 * A new failure counts as evidence: an error the model has not seen before
 * changes what it should do next, so discarding it would fake a stall.
 *
 * It never stops the run. Hard limits stay in `TurnBudget` and `ToolLoopDetector`;
 * this only queues one steer note when the run keeps spinning.
 */
class RunProgressWatchdog(
    private val warnAt: Int = DEFAULT_WARN_AT,
    private val escalateAt: Int = DEFAULT_ESCALATE_AT,
    private val repeatEvery: Int = DEFAULT_REPEAT_EVERY,
) {

    init {
        require(warnAt > 0) { "warnAt must be positive" }
        require(escalateAt > warnAt) { "escalateAt must be greater than warnAt" }
        require(repeatEvery > 0) { "repeatEvery must be positive" }
    }

    /** `digest` is a normalised tool-result fingerprint, see `ToolProgressSignature`. */
    data class Evidence(val ok: Boolean, val digest: String)

    data class Verdict(
        val newEvidence: Int,
        val stalledTurns: Int,
        val lastProgressTurn: Int?,
        val level: Level,
    )

    enum class Level { NONE, WARN, ESCALATE }

    // No eviction: one run can issue at most TurnBudget.DEFAULT_MAX_TOOL_CALLS
    // (400) tool calls, so both sets are bounded by the run itself. Evicting old
    // digests would let a long loop replay them as "new evidence" and reset the
    // stall clock.
    private val successDigests = LinkedHashSet<String>()
    private val failureDigests = LinkedHashSet<String>()
    private var stalledTurns = 0
    private var lastProgressTurn: Int? = null
    private var lastVerdict: Verdict = Verdict(0, 0, null, Level.NONE)
    private var lastNoticeLevel: Level = Level.NONE
    private var lastNoticeTurn: Int? = null

    /**
     * Feed one turn's tool results. An empty list is a thinking-only turn:
     * neither progress nor a stall, so a model "taking a turn to think" cannot
     * wash out an existing stall.
     */
    fun onTurn(turn: Int, evidence: List<Evidence>): Verdict {
        if (evidence.isEmpty()) return lastVerdict

        var fresh = 0
        for (e in evidence) {
            val seen = if (e.ok) successDigests else failureDigests
            if (seen.add(e.digest)) fresh++
        }
        if (fresh > 0) {
            stalledTurns = 0
            lastProgressTurn = turn
            // Progress closes the current stall: the next one must be able to
            // emit its own WARN instead of being muted by an old notice.
            lastNoticeLevel = Level.NONE
            lastNoticeTurn = null
        } else {
            stalledTurns++
        }
        val level = when {
            stalledTurns >= escalateAt -> Level.ESCALATE
            stalledTurns >= warnAt -> Level.WARN
            else -> Level.NONE
        }
        lastVerdict = Verdict(fresh, stalledTurns, lastProgressTurn, level)
        return lastVerdict
    }

    /**
     * One note per escalation step. WARN is emitted once; ESCALATE repeats at
     * most every `repeatEvery` turns so a long stall is not nagged every turn.
     * Progress resets the ladder, so the next stall gets its own WARN.
     */
    fun takeNotice(turn: Int): Level? {
        val level = lastVerdict.level
        if (level == Level.NONE) return null
        if (level.ordinal < lastNoticeLevel.ordinal) {
            lastNoticeLevel = Level.NONE
            lastNoticeTurn = null
            return null
        }
        if (level == lastNoticeLevel) {
            if (level != Level.ESCALATE) return null
            val last = lastNoticeTurn
            if (last != null && turn - last < repeatEvery) return null
        }
        lastNoticeLevel = level
        lastNoticeTurn = turn
        return level
    }

    fun snapshot(): Verdict = lastVerdict

    /** Human intervention changes the plan, so the stall clock starts over. */
    fun onUserSteer() {
        stalledTurns = 0
        lastVerdict = lastVerdict.copy(stalledTurns = 0, level = Level.NONE)
        lastNoticeLevel = Level.NONE
        lastNoticeTurn = null
    }

    companion object {
        const val DEFAULT_WARN_AT = 3
        const val DEFAULT_ESCALATE_AT = 6
        const val DEFAULT_REPEAT_EVERY = 4

        fun noticeText(level: Level, verdict: Verdict): String = when (level) {
            Level.NONE -> ""
            Level.WARN ->
                "[progress] ${verdict.stalledTurns} consecutive turns produced no new evidence " +
                    "(last progress at turn ${verdict.lastProgressTurn ?: "start"}). " +
                    "Change the approach, verify an artefact you already have, or state what " +
                    "is blocked. Do not repeat the previous call with cosmetic changes."
            Level.ESCALATE ->
                "[progress] ${verdict.stalledTurns} turns without new evidence. Stop exploring. " +
                    "Either verify one concrete result, or answer with what is done, what is " +
                    "not, and what the next run should do."
        }
    }
}
