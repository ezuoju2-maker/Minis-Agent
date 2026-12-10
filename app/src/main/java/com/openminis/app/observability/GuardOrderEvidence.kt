package com.openminis.app.observability

import java.util.Random

/**
 * Guard-before-side-effect evidence replayed from an event stream.
 *
 * The board-04 scorecard used to prove ordering with a closed arithmetic
 * identity: guardSeq = 2i+1, effectSeq = 2i+2, effectStarted = guardDuration+1.
 * Those three numbers are constructed together, so the assertion can never
 * fail no matter what the dispatcher does. It measures the model, not the run.
 *
 * This object reads recorded NDJSON events instead. A side effect with no
 * preceding guard for the same call id is a real violation; a reordered pair
 * is a real violation; an unparseable line is counted, never repaired. The
 * synthetic stream is only a fixture generator — [replay] is the checker that
 * production logs can be fed into.
 *
 * Pure JVM: no Android, no org.json, deterministic for a fixed seed.
 */
object GuardOrderEvidence {

    const val TAG = "guard-order"
    const val POLICY_VERSION = "board04-4"
    const val DEFAULT_SYNTHETIC_RUNS = 1_000

    enum class Kind { GUARD, SIDE_EFFECT, OTHER }

    enum class Fault { NONE, MISSING_GUARD, REORDERED, BAD_LINE, DUPLICATE_SEQ }

    data class Event(val seq: Long, val callId: String, val kind: Kind)

    data class Report(
        val events: Int,
        val pairedCalls: Int,
        val ordered: Int,
        val missingGuard: Int,
        val orderViolations: Int,
        val unparseable: Int,
        val duplicateSeq: Int,
        val reasons: List<String>,
    ) {
        val clean: Boolean get() = reasons.isEmpty() && pairedCalls > 0
    }

    /** Minimal NDJSON field reader; production logs are not trusted input. */
    fun parse(raw: String): Event? {
        val t = raw.trim()
        if (!t.startsWith("{") || !t.endsWith("}")) return null
        val fields = readFields(t) ?: return null
        val seq = fields["seq"]?.toLongOrNull() ?: return null
        val callId = fields["call_id"].orEmpty()
        if (callId.isBlank() || seq < 0L) return null
        val kind = when (fields["kind"].orEmpty()) {
            "guard" -> Kind.GUARD
            "side_effect" -> Kind.SIDE_EFFECT
            else -> Kind.OTHER
        }
        return Event(seq, callId, kind)
    }

    private fun readFields(t: String): Map<String, String>? {
        val out = HashMap<String, String>()
        var i = 1
        val end = t.length - 1
        while (i < end) {
            while (i < end && (t[i] == ',' || t[i] == ' ')) i++
            if (i >= end || t[i] != '"') return null
            val keyStart = ++i
            while (i < end && t[i] != '"') {
                if (t[i] == '\\') i++
                i++
            }
            if (i >= end) return null
            val key = t.substring(keyStart, i)
            i++
            if (i >= end || t[i] != ':') return null
            i++
            val value: String
            if (i < end && t[i] == '"') {
                val sb = StringBuilder()
                i++
                while (i < end && t[i] != '"') {
                    if (t[i] == '\\' && i + 1 < end) {
                        i++
                        sb.append(when (t[i]) { 'n' -> '\n'; 't' -> '\t'; 'r' -> '\r'; else -> t[i] })
                    } else sb.append(t[i])
                    i++
                }
                if (i >= end) return null
                i++
                value = sb.toString()
            } else {
                val start = i
                while (i < end && t[i] != ',' && t[i] != ' ') i++
                value = t.substring(start, i)
            }
            out[key] = value
        }
        return out
    }

    fun verify(events: List<Event>): Report {
        val reasons = mutableListOf<String>()
        val byCall = LinkedHashMap<String, MutableList<Event>>()
        val seenSeq = HashSet<Long>()
        var duplicateSeq = 0
        for (e in events) {
            if (!seenSeq.add(e.seq)) duplicateSeq++
            byCall.getOrPut(e.callId) { ArrayList() }.add(e)
        }
        var paired = 0
        var ordered = 0
        var missing = 0
        var violations = 0
        for ((callId, list) in byCall) {
            val guards = list.filter { it.kind == Kind.GUARD }.map { it.seq }
            val effects = list.filter { it.kind == Kind.SIDE_EFFECT }.map { it.seq }
            if (effects.isEmpty()) continue // a denied call has no side effect
            if (guards.isEmpty()) {
                missing++
                continue
            }
            paired++
            if (guards.min() < effects.min()) ordered++ else {
                violations++
                if (reasons.size < 4) reasons.add("guard-after-effect:$callId")
            }
        }
        if (duplicateSeq > 0) reasons.add("duplicate-seq:$duplicateSeq")
        if (missing > 0) reasons.add("missing-guard:$missing")
        if (violations > 0) reasons.add("order-violations:$violations")
        if (paired == 0) reasons.add("no-paired-calls")
        return Report(
            events = events.size,
            pairedCalls = paired,
            ordered = ordered,
            missingGuard = missing,
            orderViolations = violations,
            unparseable = 0,
            duplicateSeq = duplicateSeq,
            reasons = reasons.toList(),
        )
    }

    fun replay(lines: List<String>): Report {
        val parsed = ArrayList<Event>(lines.size)
        var bad = 0
        for (raw in lines) {
            val e = parse(raw)
            if (e == null) bad++ else parsed.add(e)
        }
        val base = verify(parsed)
        val reasons = base.reasons.toMutableList()
        if (bad > 0) reasons.add("unparseable-lines:$bad")
        return base.copy(unparseable = bad, reasons = reasons.toList())
    }

    /**
     * Deterministic fixture generator. [Fault] injects a real defect into the
     * stream so the checker can be shown to fail, not just to pass.
     */
    fun synthetic(
        runs: Int = DEFAULT_SYNTHETIC_RUNS,
        seed: Long = 4041L,
        fault: Fault = Fault.NONE,
        faultAt: Int = runs / 2,
    ): List<String> {
        require(runs > 0) { "runs must be positive" }
        val rnd = Random(seed)
        val out = ArrayList<String>(runs * 2 + 2)
        var seq = 0L
        for (i in 0 until runs) {
            val callId = "call-$i"
            val guardSeq = seq++
            val effectSeq = seq++
            // A random duration is recorded but never used by the checker: the
            // only evidence that matters is the observed sequence of records.
            val duration = 1L + rnd.nextInt(5_000_000)
            if (fault == Fault.REORDERED && i == faultAt) {
                // The checker compares sequence numbers, not list order: put
                // the smaller seq on the effect and the larger one on the guard.
                out.add(eventLine(guardSeq, callId, "side_effect", duration))
                out.add(eventLine(effectSeq, callId, "guard", duration))
            } else {
                if (fault != Fault.MISSING_GUARD || i != faultAt) {
                    out.add(eventLine(guardSeq, callId, "guard", duration))
                }
                out.add(eventLine(effectSeq, callId, "side_effect", duration))
            }
            if (fault == Fault.DUPLICATE_SEQ && i == faultAt) {
                out.add(eventLine(guardSeq, callId, "other", duration))
            }
        }
        if (fault == Fault.BAD_LINE) out.add(faultAt.coerceIn(0, out.size), "not-json")
        return out
    }

    private fun eventLine(seq: Long, callId: String, kind: String, duration: Long): String =
        "{\"seq\":$seq,\"call_id\":\"$callId\",\"kind\":\"$kind\",\"duration_ns\":$duration}"

    fun line(r: Report): String = buildString(260) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"events\":").append(r.events)
        append(",\"paired_calls\":").append(r.pairedCalls)
        append(",\"ordered\":").append(r.ordered)
        append(",\"missing_guard\":").append(r.missingGuard)
        append(",\"order_violations\":").append(r.orderViolations)
        append(",\"unparseable\":").append(r.unparseable)
        append(",\"duplicate_seq\":").append(r.duplicateSeq)
        append(",\"clean\":").append(r.clean)
        append(",\"reasons\":\"").append(esc(r.reasons.joinToString(","))).append('"')
        append('}')
    }

    private fun esc(raw: String): String = raw
        .replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", " ").replace("\t", " ")
}
