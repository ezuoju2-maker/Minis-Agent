package com.openminis.app.agent.loop

/**
 * Replay check for the `loop-state` NDJSON a run emits.
 *
 * The loop writes one state line per phase change. A recording is only usable
 * as evidence if its transitions really are legal, its sequence numbers are
 * monotonic, and it ends in exactly one sealed terminal. Those checks used to
 * live only in the unit tests of the state machine; this runs them against the
 * lines the loop actually produced, so an exported trace can be verified
 * offline and a broken run is visible in its own log.
 *
 * Pure JVM: no Android, no org.json, deterministic.
 */
object LoopReplayVerifier {

    const val TAG = "loop-replay"
    const val POLICY_VERSION = "board01-2"

    data class Report(
        val lines: Int,
        val events: Int,
        val terminalEvents: Int,
        val sealedEvents: Int,
        val seqErrors: Int,
        val illegalTransitions: Int,
        val reportedIllegalTransitions: Int,
        val eventsAfterTerminal: Int,
        val malformedEvents: Int,
        val reasons: List<String>,
    ) {
        val valid: Boolean get() = reasons.isEmpty()
    }

    fun verify(ndjson: String): Report = verifyLines(ndjson.lineSequence())

    fun verifyLines(lines: Sequence<String>): Report {
        var total = 0
        var events = 0
        var terminalEvents = 0
        var sealedEvents = 0
        var seqErrors = 0
        var illegalTransitions = 0
        var reportedIllegalTransitions = 0
        var eventsAfterTerminal = 0
        var malformed = 0
        var lastSeq = Long.MIN_VALUE
        var previous: LoopStateMachine.Phase? = null
        var sawTerminal = false
        val reasons = mutableListOf<String>()

        for (raw in lines) {
            val text = raw.trim()
            if (text.isEmpty()) continue
            total++
            if (!text.contains("\"event\":\"${LoopStateMachine.TAG}\"")) continue
            events++

            val seq = fieldLong(text, "seq")
            val phaseWire = fieldString(text, "phase")
            val sealed = fieldBool(text, "sealed")
            val declaredIllegal = fieldLong(text, "illegal_transitions")
            val priority = fieldString(text, "stop_priority")
            val phase = phaseWire?.let { wire ->
                LoopStateMachine.Phase.entries.firstOrNull { it.wire == wire }
            }

            if (seq == null || phase == null || sealed == null ||
                declaredIllegal == null || priority == null
            ) {
                malformed++
                continue
            }

            if (seq <= lastSeq) seqErrors++
            lastSeq = seq

            if (declaredIllegal > 0L) reportedIllegalTransitions++

            if (previous != null && !LoopStateMachine.canMove(previous, phase)) {
                illegalTransitions++
            }
            previous = phase

            if (sawTerminal) {
                eventsAfterTerminal++
                if (!reasons.contains("event-after-terminal")) reasons.add("event-after-terminal")
            }
            if (sealed) sealedEvents++
            if (phase == LoopStateMachine.Phase.TERMINAL) {
                terminalEvents++
                if (!sealed || priority == "none") {
                    if (!reasons.contains("unsealed-terminal")) reasons.add("unsealed-terminal")
                }
                if (sawTerminal) {
                    if (!reasons.contains("duplicate-terminal")) reasons.add("duplicate-terminal")
                }
                sawTerminal = true
            }
        }

        addReason(reasons, events == 0, "no-events")
        addReason(reasons, terminalEvents == 0, "missing-terminal")
        addReason(reasons, seqErrors > 0, "seq-errors:$seqErrors")
        addReason(reasons, illegalTransitions > 0, "illegal-transitions:$illegalTransitions")
        addReason(reasons, reportedIllegalTransitions > 0, "reported-illegal:$reportedIllegalTransitions")
        addReason(reasons, malformed > 0, "malformed:$malformed")
        addReason(reasons, eventsAfterTerminal > 0, "after-terminal:$eventsAfterTerminal")

        return Report(
            lines = total,
            events = events,
            terminalEvents = terminalEvents,
            sealedEvents = sealedEvents,
            seqErrors = seqErrors,
            illegalTransitions = illegalTransitions,
            reportedIllegalTransitions = reportedIllegalTransitions,
            eventsAfterTerminal = eventsAfterTerminal,
            malformedEvents = malformed,
            reasons = reasons.toList(),
        )
    }

    /** One bounded NDJSON line per verified recording, for the run report. */
    fun line(r: Report): String = buildString {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"lines\":").append(r.lines)
        append(",\"events\":").append(r.events)
        append(",\"terminal_events\":").append(r.terminalEvents)
        append(",\"sealed_events\":").append(r.sealedEvents)
        append(",\"seq_errors\":").append(r.seqErrors)
        append(",\"illegal_transitions\":").append(r.illegalTransitions)
        append(",\"reported_illegal\":").append(r.reportedIllegalTransitions)
        append(",\"after_terminal\":").append(r.eventsAfterTerminal)
        append(",\"malformed\":").append(r.malformedEvents)
        append(",\"valid\":").append(r.valid)
        append(",\"reasons\":\"").append(esc(r.reasons.joinToString(","))).append('"')
        append('}')
    }

    private fun addReason(out: MutableList<String>, bad: Boolean, text: String) {
        if (bad && !out.contains(text)) out.add(text)
    }

    private fun fieldLong(raw: String, key: String): Long? {
        val marker = "\"$key\":"
        val start = raw.indexOf(marker)
        if (start < 0) return null
        var i = start + marker.length
        val sb = StringBuilder()
        while (i < raw.length && (raw[i].isDigit() || raw[i] == '-')) {
            sb.append(raw[i]); i++
        }
        return sb.toString().toLongOrNull()
    }

    private fun fieldBool(raw: String, key: String): Boolean? {
        val marker = "\"$key\":"
        val start = raw.indexOf(marker)
        if (start < 0) return null
        val tail = raw.substring(start + marker.length)
        return when {
            tail.startsWith("true") -> true
            tail.startsWith("false") -> false
            else -> null
        }
    }

    private fun fieldString(raw: String, key: String): String? {
        val marker = "\"$key\":\""
        val start = raw.indexOf(marker)
        if (start < 0) return null
        val from = start + marker.length
        var i = from
        while (i < raw.length) {
            if (raw[i] == '"' && (i == from || raw[i - 1] != '\\')) {
                return raw.substring(from, i)
            }
            i++
        }
        return null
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
