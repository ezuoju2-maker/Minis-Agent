package com.openminis.app.tools

import com.openminis.app.data.context.PrefixStability

/**
 * Append-only tool audit events and an offline replayer.
 *
 * A tool tier, its routing decision and its outcome are only useful if the
 * stream can be replayed later without the UI. Each line is self-verifying:
 * the digest is recomputed from the fields, sequence numbers must be strictly
 * increasing, and a corrupt line is reported rather than silently repaired.
 *
 * Pure JVM, no Android, no org.json. The loop writes one line per tool call;
 * the acceptance test replays 100 of them and asserts a 100% consistency rate.
 */
object ToolAuditReplay {

    const val TAG = "tool-audit"
    const val POLICY_VERSION = "board03-1"

    data class Event(
        val seq: Long,
        val turn: Int,
        val tool: String,
        val tier: String,
        val domain: String,
        val outcome: String,
        val idempotencyKey: String,
    ) {
        fun digest(): String = PrefixStability.fnv(
            listOf(seq.toString(), turn.toString(), tool, tier, domain, outcome, idempotencyKey)
                .joinToString("|"),
        )
    }

    data class ReplayReport(
        val events: Int,
        val consistent: Int,
        val corruptLines: Int,
        val outOfOrder: Int,
        val digestMismatches: Int,
        val firstBadSeq: Long?,
    ) {
        val consistencyRate: Double get() = if (events == 0) 0.0 else consistent.toDouble() / events.toDouble()
        val clean: Boolean get() = corruptLines == 0 && outOfOrder == 0 && digestMismatches == 0
    }

    fun line(e: Event): String = buildString(240) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"seq\":").append(e.seq)
        append(",\"turn\":").append(e.turn)
        append(",\"tool\":\"").append(esc(e.tool)).append('"')
        append(",\"tier\":\"").append(esc(e.tier)).append('"')
        append(",\"domain\":\"").append(esc(e.domain)).append('"')
        append(",\"outcome\":\"").append(esc(e.outcome)).append('"')
        append(",\"idempotency_key\":\"").append(esc(e.idempotencyKey)).append('"')
        append(",\"digest\":\"").append(e.digest()).append('"')
        append('}')
    }

    /** Bounded NDJSON summary for the run report. */
    fun line(r: ReplayReport): String = buildString(200) {
        append("{\"event\":\"").append(TAG).append("-replay\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"events\":").append(r.events)
        append(",\"consistent\":").append(r.consistent)
        append(",\"consistency_rate\":").append(String.format(java.util.Locale.US, "%.3f", r.consistencyRate))
        append(",\"corrupt_lines\":").append(r.corruptLines)
        append(",\"out_of_order\":").append(r.outOfOrder)
        append(",\"digest_mismatches\":").append(r.digestMismatches)
        append(",\"clean\":").append(r.clean)
        append('}')
    }

    /** Replays NDJSON lines. Corrupt lines are counted, never patched or dropped silently. */
    fun replay(lines: List<String>): ReplayReport {
        var events = 0
        var consistent = 0
        var corrupt = 0
        var outOfOrder = 0
        var mismatches = 0
        var firstBad: Long? = null
        var lastSeq = Long.MIN_VALUE
        for (raw in lines) {
            val f = parse(raw)
            if (f == null) { corrupt++; continue }
            events++
            val e = Event(
                seq = f["seq"]?.toLongOrNull() ?: -1,
                turn = f["turn"]?.toIntOrNull() ?: -1,
                tool = f["tool"].orEmpty(),
                tier = f["tier"].orEmpty(),
                domain = f["domain"].orEmpty(),
                outcome = f["outcome"].orEmpty(),
                idempotencyKey = f["idempotency_key"].orEmpty(),
            )
            val ordered = e.seq > lastSeq
            if (!ordered) {
                outOfOrder++
                if (firstBad == null) firstBad = e.seq
            }
            lastSeq = e.seq
            val digestOk = f["digest"] == e.digest()
            if (!digestOk) {
                mismatches++
                if (firstBad == null) firstBad = e.seq
            }
            if (ordered && digestOk && e.tool.isNotBlank()) consistent++
        }
        return ReplayReport(events, consistent, corrupt, outOfOrder, mismatches, firstBad)
    }

    /** Minimal field reader; no org.json dependency in production code. */
    private fun parse(raw: String): Map<String, String>? {
        val t = raw.trim()
        if (!t.startsWith("{") || !t.endsWith("}")) return null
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

    private fun esc(raw: String): String = raw.replace("\\", "\\\\")
        .replace("\"", "\\\"").replace("\n", " ").replace("\t", " ")
}
