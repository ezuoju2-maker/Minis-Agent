package com.openminis.app.tools

/**
 * How much of a tool result is allowed to enter the model context.
 *
 * Line and character caps are per tool: a directory listing or a grep never needs the room a
 * file dump does, and spending 28k characters on a 40-line listing is pure context waste.
 * Anything above the cap is still written to the session's offload directory by the caller, so
 * the model can read it back with `file_read` (or slice it with `sed -n`) instead of re-running.
 */
object ToolResultLimits {

    data class Limit(val maxLines: Int, val maxChars: Int)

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

    fun forTool(name: String): Limit = TABLE[name] ?: DEFAULT

    /** Rough character budget for one tool result; used by diagnostics and tests. */
    fun charBudget(name: String): Int = forTool(name).maxChars
}
