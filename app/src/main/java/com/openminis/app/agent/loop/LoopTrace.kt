package com.openminis.app.agent.loop

/**
 * One line per loop turn, in a shape that survives being written to a log and
 * parsed later. The point is that a run can be replayed from the trace without
 * re-reading the conversation: how many turns, which tools, why it stopped,
 * how much budget was left.
 *
 * in a plain JVM test and emitted from any thread.
 */
data class LoopTurnRecord(
    val sequence: Int,
    val turn: Int,
    val maxTurns: Int,
    val finishReason: String?,
    val toolNames: List<String>,
    val outcome: String,
    val pressure: String,
    val elapsedMs: Long,
    val contextTokens: Long,
    val phase: String = "unknown",
    val stopReason: String? = null,
) {
    fun line(): String = buildString(160) {
        append("{\"seq\":").append(sequence)
        append(",\"turn\":").append(turn)
        append(",\"max_turns\":").append(maxTurns)
        append(",\"finish\":\"").append(LoopTrace.escape(finishReason ?: "none")).append('"')
        append(",\"tools\":\"").append(LoopTrace.escape(toolNames.joinToString(","))).append('"')
        append(",\"outcome\":\"").append(LoopTrace.escape(outcome)).append('"')
        append(",\"pressure\":\"").append(LoopTrace.escape(pressure)).append('"')
        append(",\"elapsed_ms\":").append(elapsedMs)
        append(",\"ctx_tokens\":").append(contextTokens)
        append(",\"phase\":\"").append(LoopTrace.escape(phase)).append('"')
        append(",\"stop_reason\":\"").append(LoopTrace.escape(stopReason ?: "none")).append('"')
        append('}')
    }
}

object LoopTrace {

    /** Tag used by AppLogger; one line per turn keeps NDJSON export trivial. */
    const val TAG = "loop-trace"

    fun line(
        sequence: Int,
        turn: Int,
        maxTurns: Int,
        finishReason: String?,
        toolNames: List<String>,
        outcome: String,
        pressure: String,
        elapsedMs: Long,
        contextTokens: Long,
        phase: String = "unknown",
        stopReason: String? = null,
    ): String = LoopTurnRecord(
        sequence = sequence,
        turn = turn,
        maxTurns = maxTurns,
        finishReason = finishReason,
        toolNames = toolNames,
        outcome = outcome,
        pressure = pressure,
        elapsedMs = elapsedMs,
        contextTokens = contextTokens,
        phase = phase,
        stopReason = stopReason,
    ).line()

    fun escape(raw: String): String {
        if (raw.isEmpty()) return raw
        val sb = StringBuilder(raw.length + 8)
        for (ch in raw) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') sb.append(String.format("\\u%04x", ch.code)) else sb.append(ch)
            }
        }
        return sb.toString()
    }
}
