package com.openminis.app.data.context

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage

/**
 * Per-tool observation masking, applied to the outbound history only.
 *
 * A long agent run keeps every tool result it ever produced. Most of them are
 * re-readable: `file_read`, `web_fetch`, `shell_execute`, search results. After
 * a few dozen turns the oldest ones are pure prefill cost. JetBrains' masking
 * study (NeurIPS DL4Code 2025) measures >50% cost reduction from keeping only
 * the last M results per tool, with no LLM call and no loss of solve rate.
 * Claude Code's microcompact does the same thing every turn.
 *
 * This is deliberately *not* "delete the middle turns". Messages, tool-use ids
 * and their result parts stay in place — only the text of an old result is
 * replaced by a structured placeholder. The agent still knows the call
 * happened, and the placeholder carries the exact evidence (error lines,
 * paths, versions, exit codes) that TACO showed summarisers tend to discard.
 *
 * Cache economics: rewriting an old result splits the cached prefix from that
 * point on. The caller therefore arms masking only when a frozen trim plan
 * already exists, i.e. when the prefix is being rewritten anyway. A healthy
 * cached prefix is never touched. `minSavedChars` is the ROI gate: a rewrite
 * that frees too little is refused.
 *
 * Pure JVM, no Android, no JSON: safe to call on every outbound history.
 */
object ObservationMasker {

    const val TAG = "ctx-mask"
    const val DEFAULT_KEEP_LAST = 2
    const val DEFAULT_MIN_SAVED_CHARS = 4_000
    const val DEFAULT_MIN_RESULT_CHARS = 400
    const val PLACEHOLDER_PREFIX = "[Observation masked"

    /** Stateful results must survive: credentials, goals, checkpoints, memory. */
    val PROTECTED_TOOLS: Set<String> = setOf(
        "memory_get", "memory_fact", "memory_search", "memory_write",
        "session_goal", "checkpoint", "checkpoint_list", "checkpoint_restore",
        "auth", "oauth", "account", "quota", "usage", "config_read", "config_write",
        "github_auth", "cloudflare_auth", "mcp_auth",
        "user_ask", "approval", "task_status", "todo_write", "todo_read",
    )

    data class Config(
        val keepLast: Int = DEFAULT_KEEP_LAST,
        val minSavedChars: Int = DEFAULT_MIN_SAVED_CHARS,
        val minResultChars: Int = DEFAULT_MIN_RESULT_CHARS,
        val protectedTools: Set<String> = PROTECTED_TOOLS,
    ) {
        init {
            require(keepLast >= 1) { "keepLast must be at least 1" }
            require(minSavedChars >= 0) { "minSavedChars must not be negative" }
            require(minResultChars >= 0) { "minResultChars must not be negative" }
        }
    }

    data class Result(
        val messages: List<LLMMessage>,
        val maskedCount: Int,
        val savedChars: Int,
        val skippedReason: String?,
    ) {
        val applied: Boolean get() = maskedCount > 0
    }

    fun isPlaceholder(text: String): Boolean = text.startsWith(PLACEHOLDER_PREFIX)

    private data class Occurrence(
        val messageIndex: Int,
        val partIndex: Int,
        val name: String,
        val content: String,
    )

    /**
     * Keep the exact lines that change the next decision. A blanket truncation
     * loses these; that is the failure TACO and the anchored-summary literature
     * both report.
     */
    fun evidenceDigest(content: String): String {
        if (content.isBlank()) return ""
        val picked = ArrayList<String>(6)
        val seen = HashSet<String>()
        for (raw in content.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.length > 400) continue
            if (!EVIDENCE_PATTERNS.any { it.containsMatchIn(line) }) continue
            val key = line.lowercase()
            if (!seen.add(key)) continue
            picked.add(if (line.length > 180) line.take(180) + "…" else line)
            if (picked.size == 6) break
        }
        return picked.joinToString(" | ")
    }

    fun mask(messages: List<LLMMessage>, config: Config = Config()): Result {
        val occurrences = ArrayList<Occurrence>()
        for (mi in messages.indices) {
            val parts = messages[mi].contentParts
            for (pi in parts.indices) {
                val part = parts[pi]
                if (part is AgentContentPart.ToolResult &&
                    !part.isError &&
                    part.imageData == null &&
                    !isPlaceholder(part.content)
                ) {
                    occurrences.add(Occurrence(mi, pi, part.name, part.content))
                }
            }
        }
        if (occurrences.isEmpty()) return Result(messages, 0, 0, "no-tool-results")

        val byName = LinkedHashMap<String, MutableList<Occurrence>>()
        for (o in occurrences) byName.getOrPut(o.name) { ArrayList() }.add(o)

        val candidates = ArrayList<Occurrence>()
        for ((name, list) in byName) {
            if (name in config.protectedTools) continue
            if (list.size <= config.keepLast) continue
            for (o in list.subList(0, list.size - config.keepLast)) {
                if (o.content.length < config.minResultChars) continue
                candidates.add(o)
            }
        }
        if (candidates.isEmpty()) return Result(messages, 0, 0, "nothing-eligible")

        val saved = candidates.sumOf { it.content.length }
        if (saved < config.minSavedChars) {
            return Result(messages, 0, 0, "roi-below-threshold:$saved/${config.minSavedChars}")
        }

        val replacements = HashMap<Pair<Int, Int>, String>(candidates.size)
        for (o in candidates) {
            val digest = evidenceDigest(o.content)
            val stub = buildString(220) {
                append(PLACEHOLDER_PREFIX).append(": tool=").append(o.name)
                append(", omitted older result, kept last ").append(config.keepLast)
                append(" full results for this tool. ")
                if (digest.isNotEmpty()) append("Evidence kept: ").append(digest).append(". ")
                append("Re-run the tool if the full output is needed.]")
            }
            replacements[o.messageIndex to o.partIndex] = stub
        }

        val out = ArrayList<LLMMessage>(messages.size)
        for (mi in messages.indices) {
            val message = messages[mi]
            var changed = false
            val parts = message.contentParts.toMutableList()
            for (pi in parts.indices) {
                val stub = replacements[mi to pi] ?: continue
                val part = parts[pi] as AgentContentPart.ToolResult
                parts[pi] = part.copy(content = stub)
                changed = true
            }
            out.add(if (changed) message.copy(contentParts = parts) else message)
        }
        return Result(out, candidates.size, saved, null)
    }

    fun line(turn: Int, result: Result): String = buildString(180) {
        append("{\"seq\":").append(turn)
        append(",\"turn\":").append(turn)
        append(",\"masked\":").append(result.maskedCount)
        append(",\"saved_chars\":").append(result.savedChars)
        append(",\"applied\":").append(result.applied)
        append(",\"reason\":\"").append(esc(result.skippedReason ?: "applied")).append('"')
        append('}')
    }

    private val EVIDENCE_PATTERNS: List<Regex> = listOf(
        Regex("""(?i)\b(error|errors|failed|failure|exception|denied|refused|fatal|cannot|unable|not found|no such)\b"""),
        Regex("""(?i)\b(exit\s*code|return\s*code|status)\s*[:=]?\s*\d+"""),
        Regex("""(/[\w.\-]+){2,}"""),
        Regex("""\bv?\d+\.\d+(\.\d+)?([-+][\w.\-]+)?\b"""),
        Regex("""(?i)\b(version|dependency|conflict|mismatch|timeout|retry|warning)\b"""),
        Regex("""(?i)(错误|失败|异常|拒绝|不允许|找不到|超时|版本冲突)"""),
    )

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            else -> sb.append(ch)
        }
        return sb.toString()
    }
}
