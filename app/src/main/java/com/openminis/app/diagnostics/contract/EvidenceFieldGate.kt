package com.openminis.app.diagnostics.contract

/**
 * Board 20 P0: field-completeness gate for diagnostic NDJSON lines.
 *
 * Before this board the chain had no per-event field check: a line could lose
 * `chain_seq` and nothing would notice. This object makes completeness a
 * measurable, fail-closed property without an uploader, a receiver, a new
 * dependency or any filesystem access.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object EvidenceFieldGate {

    const val TAG = "evidence-field-gate"
    const val POLICY_VERSION = "board20-2"
    const val FUZZ_CASES = 1_000
    const val EVENT_TYPES = 4

    enum class EventType(val wire: String, val required: List<String>) {
        SURFACE("diagnostics-observability-surface",
            listOf("event", "policy_version", "capabilities", "provided",
                "partial", "absent", "required_gates", "security_boundary")),
        REQUEST_FINISHED("request_finished",
            listOf("event", "event_id", "trace_id", "chain_seq", "outcome",
                "latency_ns", "turn", "security_boundary")),
        CHAIN("diagnostics-audit-bridge",
            listOf("event", "policy_version", "startup_probe_rows",
                "backref_unique", "mutation_red", "security_boundary")),
        SCORECARD("diagnostics-scorecard",
            listOf("event", "policy_version", "dimensions", "weight_sum",
                "capped_score", "claim_9_pass", "security_boundary")),
        ;

        companion object {
            val ALL: Set<EventType> = EventType.values().toSet()
        }
    }

    /** Keys that must never appear in a diagnostic evidence line. */
    val SENSITIVE: List<String> = listOf("password", "passwd", "secret",
        "api_key", "credential", "private_key", "access_token")

    enum class Verdict { PASS, MISSING_REQUIRED, SENSITIVE_LEAK, UNKNOWN_EVENT }

    data class Report(
        val event: String,
        val eventType: EventType?,
        val missing: List<String>,
        val sensitiveFound: List<String>,
        val verdict: Verdict,
    ) {
        val pass: Boolean get() = verdict == Verdict.PASS
    }

    private fun field(line: String, key: String): String? {
        val marker = "\"" + key + "\":"
        val at = line.indexOf(marker)
        if (at < 0) return null
        var i = at + marker.length
        while (i < line.length && line[i].isWhitespace()) i++
        if (i >= line.length) return ""
        return if (line[i] == '"') {
            val end = line.indexOf('"', i + 1)
            if (end < 0) "" else line.substring(i + 1, end)
        } else {
            var end = i
            while (end < line.length && line[end] != ',' && line[end] != '}') end++
            line.substring(i, end).trim()
        }
    }

    fun hasKey(line: String, key: String): Boolean = field(line, key) != null

    fun verify(line: String): Report {
        val event = field(line, "event") ?: ""
        val type = EventType.ALL.firstOrNull { it.wire == event }
        if (type == null) return Report(event, null, emptyList(),
            emptyList(), Verdict.UNKNOWN_EVENT)
        val missing = type.required.filter { !hasKey(line, it) }
        val leaks = SENSITIVE.filter { hasKey(line, it) }
        val verdict = when {
            leaks.isNotEmpty() -> Verdict.SENSITIVE_LEAK
            missing.isNotEmpty() -> Verdict.MISSING_REQUIRED
            else -> Verdict.PASS
        }
        return Report(event, type, missing, leaks, verdict)
    }

    /** A well-formed line for each event type, used by tests and the probe. */
    fun sample(type: EventType): String {
        val sb = StringBuilder(320)
        sb.append('{')
        for (k in type.required) {
            if (sb.length > 1) sb.append(',')
            sb.append('"').append(k).append("\":")
            when (k) {
                "event" -> sb.append('"').append(type.wire).append('"')
                "policy_version" -> sb.append('"').append(POLICY_VERSION).append('"')
                "security_boundary", "claim_9_pass" -> sb.append("false")
                "mutation_red" -> sb.append("true")
                else -> sb.append('"').append(k).append("-value\"")
            }
        }
        sb.append('}')
        return sb.toString()
    }

    fun samples(): List<String> = EventType.ALL.map { sample(it) }

    /** Drop one required field at a time; the gate must never miss it. */
    fun fuzz(cases: Int = FUZZ_CASES): Pair<Int, Int> {
        val types = EventType.ALL.toList()
        var checked = 0; var missed = 0
        val seed = java.util.Random(20007L)
        repeat(cases) {
            val t = types[seed.nextInt(types.size)]
            val droppable = t.required - "event"
            val drop = droppable[seed.nextInt(droppable.size)]
            val line = sample(t).replace(
                "\"" + drop + "\":", "\"zz_" + drop + "\":")
            val r = verify(line)
            checked++
            if (r.verdict != Verdict.MISSING_REQUIRED) missed++
        }
        return checked to missed
    }

    fun line(): String = buildString(620) {
        val s = samples()
        val reports = s.map { verify(it) }
        val (checked, missed) = fuzz()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"event_types\":").append(EVENT_TYPES)
        append(",\"required_fields\":").append(
            EventType.ALL.sumOf { it.required.size })
        append(",\"sensitive_keys\":").append(SENSITIVE.size)
        append(",\"sample_lines\":").append(s.size)
        append(",\"samples_pass\":").append(reports.count { it.pass })
        append(",\"field_completeness\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f",
            reports.count { it.pass }.toDouble() / reports.size))
        append(",\"fuzz_cases\":").append(checked)
        append(",\"fuzz_missed\":").append(missed)
        append(",\"line_in_audit\":false")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
