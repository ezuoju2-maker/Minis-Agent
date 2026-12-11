package com.openminis.app.agent.loop

/**
 * A one-line projection of the evidence a run already emitted.
 *
 * The loop writes loop-state lines, seals effect results, replays the state
 * trace and records phase checkpoints. Each of those is a separate stream; this
 * folds them into one run-level verdict so a broken exit cannot hide behind a
 * healthy-looking individual line. It reports problems, it does not stop the
 * run: an inconsistent digest is a warning with a reason, not a new gate.
 *
 * Pure JVM: no Android, no org.json, deterministic.
 */
object LoopRunDigest {

    const val TAG = "loop-digest"
    const val POLICY_VERSION = "board01-3"

    private val URGENCIES = setOf("NORMAL", "WRAP_UP", "CRITICAL")

    data class Report(
        val stateEvents: Int,
        val sealedTerminals: Int,
        val replayValid: Boolean,
        val replayReasons: List<String>,
        val effectTotal: Int,
        val effectUnknown: Int,
        val residualTools: Int,
        val checkpointStages: Int,
        val checkpointDone: Int,
        val deadlineUrgency: String,
        val resumable: Boolean,
        val problems: List<String>,
    ) {
        val consistent: Boolean get() = problems.isEmpty()
    }

    fun build(
        stateLines: List<String>,
        replay: LoopReplayVerifier.Report,
        effects: List<LoopEffectLog.Effect>,
        checkpointStages: Int,
        checkpointDone: Int,
        deadlineUrgency: String,
    ): Report {
        val sealedLines = stateLines.filter { truthy(it, "sealed") }
        val lastSealed = sealedLines.lastOrNull()
        val residual = effects.count {
            it.state == LoopEffectLog.EffectState.PLANNED ||
                it.state == LoopEffectLog.EffectState.RUNNING
        }
        val unknown = effects.count { it.state == LoopEffectLog.EffectState.UNKNOWN }
        val problems = mutableListOf<String>()
        if (!replay.valid) {
            problems.add("replay-invalid:" + replay.reasons.joinToString("|"))
        }
        if (sealedLines.size != 1) problems.add("sealed-terminals:${sealedLines.size}")
        if (residual > 0) problems.add("residual-tools:$residual")
        if (checkpointStages == 0) problems.add("no-checkpoints")
        if (deadlineUrgency !in URGENCIES) problems.add("bad-urgency:$deadlineUrgency")
        return Report(
            stateEvents = stateLines.size,
            sealedTerminals = sealedLines.size,
            replayValid = replay.valid,
            replayReasons = replay.reasons.toList(),
            effectTotal = effects.size,
            effectUnknown = unknown,
            residualTools = residual,
            checkpointStages = checkpointStages,
            checkpointDone = checkpointDone,
            deadlineUrgency = deadlineUrgency,
            resumable = lastSealed?.let { truthy(it, "resumable") } ?: false,
            problems = problems.toList(),
        )
    }

    fun line(r: Report): String = buildString(220) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"state_events\":").append(r.stateEvents)
        append(",\"sealed_terminals\":").append(r.sealedTerminals)
        append(",\"replay_valid\":").append(r.replayValid)
        append(",\"replay_reasons\":\"").append(esc(r.replayReasons.joinToString(","))).append('"')
        append(",\"effects\":").append(r.effectTotal)
        append(",\"effect_unknown\":").append(r.effectUnknown)
        append(",\"residual_tools\":").append(r.residualTools)
        append(",\"checkpoint_stages\":").append(r.checkpointStages)
        append(",\"checkpoint_done\":").append(r.checkpointDone)
        append(",\"deadline_urgency\":\"").append(esc(r.deadlineUrgency)).append('"')
        append(",\"resumable\":").append(r.resumable)
        append(",\"consistent\":").append(r.consistent)
        append(",\"problems\":\"").append(esc(r.problems.joinToString(","))).append('"')
        append('}')
    }

    private fun truthy(raw: String, key: String): Boolean {
        val marker = "\"$key\":"
        val start = raw.indexOf(marker)
        if (start < 0) return false
        return raw.substring(start + marker.length).startsWith("true")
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
