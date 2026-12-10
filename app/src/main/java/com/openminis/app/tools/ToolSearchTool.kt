package com.openminis.app.tools

import com.openminis.app.data.model.AgentToolDefinition
import com.openminis.app.data.model.AgentToolParam
import org.json.JSONObject

/**
 * Deferred tool discovery. Only the tool definitions are sent every turn; the
 * domain index stays out of the prefix until the model asks for it. This is what
 * keeps a large tool inventory from growing the cached prefix.
 */
object ToolSearchTool {

    const val NAME = "tool_search"

    fun definition(): AgentToolDefinition = AgentToolDefinition(
        name = NAME,
        description = "Find a capability by what you want to do, instead of guessing a tool name or " +
            "probing the shell. Returns the exact tool name, its domain, approval tier, offline " +
            "availability and a one-line description. Use it when you are unsure which built-in " +
            "tool or preinstalled sandbox command fits the task (PDF, OCR, spreadsheets, images, " +
            "network, scheduling, GitHub, device actions, memory, MCP). Calling this costs one " +
            "short tool result, not a shell round trip.",
        parameters = mapOf(
            "tool_title" to AgentToolParam("string", "A concise 5-10 word summary shown to the user."),
            "query" to AgentToolParam("string", "What you want to do, in a few words. All terms are matched against tool names, domains, descriptions and tags."),
            "limit" to AgentToolParam("integer", "Maximum number of matches to return (1-20, default 8)."),
        ),
        required = listOf("tool_title", "query"),
        propertyOrdering = listOf("tool_title", "query", "limit"),
    )

    fun execute(argsJson: String): ToolExecutionResult {
        val o = runCatching { JSONObject(argsJson) }.getOrElse { JSONObject() }
        val query = o.optString("query", "").trim()
        val limit = o.optInt("limit", 8)
        val title = o.optString("tool_title", "").ifEmpty { "Find a capability" }
        if (query.isEmpty()) {
            return ToolExecutionResult(
                "Error: query is required. Describe what you want to do, e.g. \"extract text from a PDF\".",
                false,
                toolTitle = title,
            )
        }
        val found = ToolCatalog.searchRanked(query, limit)
        if (found.isEmpty()) {
            return ToolExecutionResult(
                buildString {
                    append("No built-in capability matched \"").append(query.take(120)).append("\". ")
                    append("The sandbox has a preinstalled toolchain (python3 with pandas/pypdf/" +
                        "beautifulsoup4, pandoc, poppler, tesseract, ffmpeg, imagemagick, node, " +
                        "gcc, ripgrep, jq, sqlite3). Use shell_execute, or `minis-sandbox add` to install a package. ")
                    append(ToolCatalog.promptIndex())
                    val hint = DomainToolIndex.hintFor(query)
                    if (hint.isNotEmpty()) append('\n').append(hint)
                    append('\n').append(ToolRoutePlanner.recommendation(query))
                },
                true,
                toolTitle = title,
            )
        }
        return ToolExecutionResult(
            buildString {
                append(found.size).append(" matching capabilit")
                append(if (found.size == 1) "y" else "ies").append(" for \"").append(query.take(120)).append("\":\n")
                for (hit in found) {
                    append("- ").append(hit.entry.oneLiner())
                        .append(" [tier=").append(
                            ToolCallPolicy.resolve(hit.entry.name).tier.name.lowercase(),
                        )
                        .append(" relevance=").append(hit.score).append("]\n")
                }
                append("Call the named tool directly. For sandbox commands, run them through shell_execute.")
                val hint = DomainToolIndex.hintFor(query)
                if (hint.isNotEmpty()) append('\n').append(hint)
                append('\n').append(ToolRoutePlanner.recommendation(query))
            }.trimEnd(),
            true,
            toolTitle = title,
        )
    }
}
