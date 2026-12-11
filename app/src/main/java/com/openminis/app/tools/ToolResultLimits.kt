package com.openminis.app.tools

/**
 * How much of a tool result is allowed to enter the model context.
 *
 * Line and character caps are per tool: a directory listing or a grep never needs the room a
 * file dump does, and spending 28k characters on a 40-line listing is pure context waste.
 * Anything above the cap is still written to the session's offload directory by the caller, so
 * the model can read it back with `file_read` (or slice it with `sed -n`) instead of re-running.
 *
 * The table keys are *families*, not always exact registry names. `memory`,
 * `sessions`, `browser_use` and `web_search` were written as family labels while
 * the registry ships `memory_write` / `memory_get` / `history_search` /
 * `browser_headless` / `session_goal`. An exact-only lookup let all of those
 * silently fall through to DEFAULT, i.e. the tight budget was never applied to
 * the tools it was written for. Exact names still win; family prefixes are the
 * second pass; a miss is reported through [ruleFor] so it is observable rather
 * than invisible.
 */
object ToolResultLimits {

    const val TAG = "tool-limits"
    const val POLICY_VERSION = "board03-2"

    data class Limit(val maxLines: Int, val maxChars: Int)

    /** Which rule produced the budget. `source` is exact / family / default. */
    data class Match(
        val tool: String,
        val rule: String,
        val source: String,
        val limit: Limit,
    )

    val DEFAULT = Limit(maxLines = 300, maxChars = 24_000)

    private val TABLE: Map<String, Limit> = mapOf(
        "shell_execute" to Limit(maxLines = 240, maxChars = 40_000),
        FileReadTool.NAME to Limit(maxLines = 400, maxChars = 48_000),
        "grep" to Limit(maxLines = 200, maxChars = 12_000),
        "glob" to Limit(maxLines = 200, maxChars = 8_000),
        RepoMapTool.NAME to Limit(maxLines = 250, maxChars = 20_000),
        "browser_use" to Limit(maxLines = 300, maxChars = 20_000),
        SkillLoadTool.NAME to Limit(maxLines = 400, maxChars = 40_000),
        "find_skills" to Limit(maxLines = 150, maxChars = 8_000),
        "memory" to Limit(maxLines = 200, maxChars = 12_000),
        "web_search" to Limit(maxLines = 200, maxChars = 14_000),
        "sessions" to Limit(maxLines = 200, maxChars = 14_000),
    )

    /** Family label -> real name prefixes -> budget. Order is deterministic. */
    private val FAMILY: List<Triple<String, List<String>, Limit>> = listOf(
        Triple("grep", listOf("file_search", "grep_", "ripgrep", "rg_"), TABLE.getValue("grep")),
        Triple("glob", listOf("file_find", "glob_", "find_files"), TABLE.getValue("glob")),
        Triple("memory", listOf("memory_", "memory-"), TABLE.getValue("memory")),
        Triple("sessions", listOf("history_", "session_", "minis-sessions", "sessions_"), TABLE.getValue("sessions")),
        Triple("web_search", listOf("web_", "sec_web", "browser_search"), TABLE.getValue("web_search")),
        Triple("browser_use", listOf("browser_"), TABLE.getValue("browser_use")),
    )

    fun match(name: String): Match? {
        val exact = TABLE[name]
        if (exact != null) return Match(name, name, "exact", exact)
        for ((rule, prefixes, limit) in FAMILY) {
            if (prefixes.any { name.startsWith(it) }) {
                return Match(name, rule, "family", limit)
            }
        }
        return null
    }

    fun forTool(name: String): Limit = match(name)?.limit ?: DEFAULT

    /** Never null: an unknown tool explicitly resolves to "default". */
    fun ruleFor(name: String): String = match(name)?.rule ?: "default"

    /** Rough character budget for one tool result; used by diagnostics and tests. */
    fun charBudget(name: String): Int = forTool(name).maxChars

    /** One NDJSON line per tool result, so a silent DEFAULT fall-through is visible. */
    fun line(turn: Int, name: String): String {
        val m = match(name)
        val limit = m?.limit ?: DEFAULT
        return buildString(180) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"turn\":").append(turn)
            append(",\"tool\":\"").append(esc(name)).append('"')
            append(",\"rule\":\"").append(esc(m?.rule ?: "default")).append('"')
            append(",\"source\":\"").append(m?.source ?: "default").append('"')
            append(",\"max_lines\":").append(limit.maxLines)
            append(",\"max_chars\":").append(limit.maxChars)
            append('}')
        }
    }

    private fun esc(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", " ")
        .replace("\r", " ")
        .replace("\t", " ")
}
