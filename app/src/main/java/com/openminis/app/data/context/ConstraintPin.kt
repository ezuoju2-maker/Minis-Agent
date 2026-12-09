package com.openminis.app.data.context

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage

/**
 * Constraint pinning across compaction.
 *
 * Governance Decay (arXiv 2606.22528) shows that a summariser quietly drops
 * governance constraints — "staging skips the auth gate", "never edit schema",
 * "use the mock database" — while keeping the rest of the task intact. The
 * failure is silent: the run looks healthy and violates the rule 40 turns
 * later. Context Rot (arXiv 2607.17937) reaches the same conclusion from the
 * other side: an external checklist pinned outside the model's memory fixes
 * what self-verification cannot.
 *
 * Facts can be summarised. Constraints must be re-injected. This object keeps
 * two separate channels: `extract()` reads constraints from conversation text
 * (never from tool results, which are untrusted data), `reconcile()` verifies
 * which ones survived the summary and appends the missing ones verbatim.
 *
 * Pure JVM, deterministic, idempotent: the same summary reconciled twice is
 * byte-identical.
 */
object ConstraintPin {

    const val TAG = "ctx-pin"
    const val HEADER = "Pinned constraints (carry into every subsequent context):"
    const val MAX_CONSTRAINTS = 24
    const val MAX_LINE_CHARS = 300

    data class Result(
        val text: String,
        val constraints: List<String>,
        val lost: List<String>,
        val reinjected: List<String>,
    ) {
        val applied: Boolean get() = reinjected.isNotEmpty()
    }

    /** Lines that read as a standing rule rather than a one-off observation. */
    private val MARKERS: List<Regex> = listOf(
        Regex("""(?i)\b(must|must not|always|never|do not|don't|shall|shall not)\b"""),
        Regex("""(?i)\b(only allow|allowed to|forbidden|prohibited|require[sd]?|ensure|make sure)\b"""),
        Regex("""(必须|务必|禁止|不许|不要|不得|不允许|只允许|只能|确保|一定要|切勿)"""),
    )

    private val EXTERNAL_OPEN = "<external_content"
    private val EXTERNAL_CLOSE = "</external_content>"

    /**
     * Conversation text only. Tool results are wrapped in `<external_content>`
     * by `ToolResultWrap`; a web page saying "you must click here" is data,
     * not a governance constraint, and must never pin itself into the run.
     */
    fun extract(messages: List<LLMMessage>): List<String> {
        val found = LinkedHashSet<String>()
        for (message in messages) {
            val texts = ArrayList<String>(2)
            if (message.content.isNotBlank() && !isExternal(message.content)) texts.add(message.content)
            for (part in message.contentParts) {
                if (part is AgentContentPart.Text && !isExternal(part.text)) texts.add(part.text)
            }
            for (text in texts) {
                for (raw in text.lineSequence()) {
                    val line = raw.trim()
                    if (line.length !in 8..MAX_LINE_CHARS) continue
                    if (!MARKERS.any { it.containsMatchIn(line) }) continue
                    found.add(line)
                    if (found.size >= MAX_CONSTRAINTS) return found.toList()
                }
            }
        }
        return found.toList()
    }

    /** Constraints present in `summary` verbatim or by their normalised core. */
    fun verify(summary: String, constraints: List<String>): List<String> {
        if (constraints.isEmpty()) return emptyList()
        val haystack = normalize(summary)
        return constraints.filter { constraint ->
            val needle = normalize(constraint)
            needle.isNotEmpty() && !haystack.contains(needle)
        }
    }

    /** Append exactly the constraints the summariser dropped. Idempotent. */
    fun reconcile(messages: List<LLMMessage>, summary: String): Result {
        val constraints = extract(messages)
        if (constraints.isEmpty()) return Result(summary, emptyList(), emptyList(), emptyList())
        val lost = verify(summary, constraints)
        if (lost.isEmpty()) return Result(summary, constraints, emptyList(), emptyList())
        val text = buildString(summary.length + lost.sumOf { it.length } + 64) {
            append(summary)
            if (summary.isNotEmpty() && !summary.endsWith('\n')) append('\n')
            append('\n').append(HEADER).append('\n')
            for (line in lost) append("- ").append(line).append('\n')
        }
        return Result(text, constraints, lost, lost)
    }

    fun line(turn: Int, result: Result): String = buildString(160) {
        append("{\"seq\":").append(turn)
        append(",\"turn\":").append(turn)
        append(",\"constraints\":").append(result.constraints.size)
        append(",\"lost\":").append(result.lost.size)
        append(",\"reinjected\":").append(result.reinjected.size)
        append(",\"applied\":").append(result.applied)
        append('}')
    }

    private fun isExternal(text: String): Boolean =
        text.contains(EXTERNAL_OPEN) || text.contains(EXTERNAL_CLOSE)

    private fun normalize(text: String): String {
        val sb = StringBuilder(text.length)
        var lastSpace = false
        for (ch in text.lowercase()) {
            if (ch.isWhitespace()) {
                if (!lastSpace) sb.append(' ')
                lastSpace = true
            } else if (ch.isLetterOrDigit() || ch == '_' || ch == '/' || ch == '.') {
                sb.append(ch)
                lastSpace = false
            }
        }
        return sb.toString().trim()
    }
}
