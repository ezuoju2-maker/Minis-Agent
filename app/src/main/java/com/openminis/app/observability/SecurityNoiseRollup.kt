package com.openminis.app.observability

/**
 * Rule-id noise rollup for the security boundary.
 *
 * `docs/security.md` lists two open gaps in its own "known weak points":
 * fine-grained security events are NDJSON-only with no automatic report by
 * rule id, and "which rule is noisiest" is currently answered by grepping the
 * event stream. That is more than a reporting inconvenience: the same
 * document argues that ten false positives cost more than one prompt, because
 * the user eventually clicks "allow everything for this session". A rule that
 * denies the same tool twenty times with no variation is the first candidate
 * for a misclassification review.
 *
 * This object consumes the existing `rule` fields — `DataFlowGuard.line()`
 * (`security-boundary`), `CommandRiskPolicy.Assessment.rule` (`[shell-risk]`)
 * and the guard events in the trace ring — and produces:
 *  - per-rule buckets: total / allow / deny / ask, distinct tools, first and
 *    last sequence number (a stable, bounded, machine-readable rollup);
 *  - `top(n)`: the noisiest rules;
 *  - `falsePositiveCandidates()`: high-volume denies concentrated on one
 *    tool with no allows — a review signal, never an automatic override;
 *  - one `security-noise` NDJSON line every `REPORT_EVERY` observations.
 *
 * Rule ids are normalised so prose summaries (sandbox refusal text) cannot
 * create an unbounded number of buckets. Buckets are capped and the object
 * never throws: a noisy guard must not be able to break a turn.
 *
 * Pure JVM: no Android, no org.json, deterministic, synchronised.
 */
object SecurityNoiseRollup {

    const val TAG = "security-noise"
    const val REPORT_EVERY = 20
    const val MAX_RULES = 256
    const val MIN_FALSE_POSITIVE_DENIES = 5

    data class Bucket(
        val rule: String,
        val total: Int,
        val allow: Int,
        val deny: Int,
        val ask: Int,
        val tools: Set<String>,
        val firstSeq: Int,
        val lastSeq: Int,
    ) {
        /** One tool, many denials, no allows: the classic false-positive shape. */
        val falsePositiveCandidate: Boolean
            get() = deny >= MIN_FALSE_POSITIVE_DENIES && allow == 0 && tools.size == 1
    }

    private val buckets = LinkedHashMap<String, Bucket>()
    private var seq = 0
    private var reports = 0
    private var dropped = 0

    /** Stable rule id: prose summaries collapse into one bounded bucket. */
    fun normalizeRule(raw: String): String {
        val t = raw.trim().lowercase()
        if (t.isEmpty()) return "unnamed"
        if (t.length <= 48 && t.all { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '-' || it == ':' }) {
            return t
        }
        return "prose:" + com.openminis.app.observability.AuditChain.hash(t).take(12)
    }

    /**
     * Record one decision. Returns a report line every `REPORT_EVERY` calls,
     * so callers need no timer and no background task.
     */
    @Synchronized
    fun observe(rule: String, action: String, tool: String): String? {
        val key = normalizeRule(rule)
        val a = when (action.trim().lowercase()) {
            "deny", "refuse", "blocked", "block" -> "deny"
            "ask", "warn", "warned" -> "ask"
            else -> "allow"
        }
        val n = ++seq
        val prev = buckets[key]
        val next = if (prev == null) {
            if (buckets.size >= MAX_RULES) {
                dropped++
                return if (n % REPORT_EVERY == 0) line() else null
            }
            Bucket(key, 1, if (a == "allow") 1 else 0, if (a == "deny") 1 else 0,
                if (a == "ask") 1 else 0, setOf(tool.take(64)), n, n)
        } else {
            Bucket(
                key, prev.total + 1,
                prev.allow + if (a == "allow") 1 else 0,
                prev.deny + if (a == "deny") 1 else 0,
                prev.ask + if (a == "ask") 1 else 0,
                if (tool.length <= 64 && prev.tools.size < 8) prev.tools + tool.take(64) else prev.tools,
                prev.firstSeq, n,
            )
        }
        buckets[key] = next
        return if (n % REPORT_EVERY == 0) line() else null
    }

    @Synchronized
    fun top(n: Int = 5): List<Bucket> = buckets.values
        .sortedWith(compareByDescending<Bucket> { it.total }.thenBy { it.rule })
        .take(n.coerceIn(1, MAX_RULES))

    @Synchronized
    fun falsePositiveCandidates(): List<Bucket> = buckets.values
        .filter { it.falsePositiveCandidate }
        .sortedWith(compareByDescending<Bucket> { it.deny }.thenBy { it.rule })

    @Synchronized
    fun bucket(rule: String): Bucket? = buckets[normalizeRule(rule)]

    /** One NDJSON line: a report, not a decision. No rule text beyond ids. */
    @Synchronized
    fun line(): String = buildString(320) {
        val all = buckets.values
        val noisiest = all.maxByOrNull { it.total }
        val candidates = all.filter { it.falsePositiveCandidate }
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"report_seq\":").append(++reports)
        append(",\"observations\":").append(seq)
        append(",\"rules\":").append(all.size)
        append(",\"allows\":").append(all.sumOf { it.allow })
        append(",\"denies\":").append(all.sumOf { it.deny })
        append(",\"asks\":").append(all.sumOf { it.ask })
        append(",\"dropped_rules\":").append(dropped)
        append(",\"top_rule\":\"").append(esc(noisiest?.rule ?: "")).append('"')
        append(",\"top_count\":").append(noisiest?.total ?: 0)
        append(",\"fp_candidates\":").append(candidates.size)
        append(",\"fp_rules\":\"").append(
            esc(candidates.joinToString(",") { it.rule }),
        ).append('"')
        append('}')
    }

    @Synchronized
    fun reset() {
        buckets.clear()
        seq = 0
        reports = 0
        dropped = 0
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
