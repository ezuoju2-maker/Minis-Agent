package com.openminis.app.data.context

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage

/**
 * Providers reject a tool result that has no matching tool call, and a tool call that
 * never receives a result. The loop builds pairs correctly, but messages also arrive
 * from forks, imports, backups and mid-flight session restores — all paths that can
 * leave a pair half-open.
 *
 * This inspects, it does not rewrite: silently dropping a message has caused more
 * damage than a rejected request, and a rejected request at least names the problem.
 */
object ToolPairIntegrity {

    data class Finding(
        val orphanToolResults: Int,
        val orphanToolUses: Int,
        val duplicateResultIds: Int,
    ) {
        val clean: Boolean
            get() = orphanToolResults == 0 && orphanToolUses == 0 && duplicateResultIds == 0

        fun summary(): String =
            "orphan_results=$orphanToolResults orphan_uses=$orphanToolUses duplicates=$duplicateResultIds"
    }

    fun inspect(messages: List<LLMMessage>): Finding {
        val useIds = HashSet<String>()
        val resultIds = HashSet<String>()
        var duplicates = 0

        for (m in messages) {
            for (p in m.contentParts) {
                when (p) {
                    is AgentContentPart.ToolUse -> useIds += p.id
                    is AgentContentPart.ToolResult -> if (!resultIds.add(p.id)) duplicates++
                    else -> Unit
                }
            }
        }

        var orphanResults = 0
        for (m in messages) {
            for (p in m.contentParts) {
                if (p is AgentContentPart.ToolResult && p.id !in useIds) orphanResults++
            }
        }

        // A tool call with no result is only a defect when a later user turn proves the
        // loop moved on; the trailing assistant turn of an in-flight run is normal.
        var orphanUses = 0
        for ((i, m) in messages.withIndex()) {
            val unanswered = m.contentParts.filterIsInstance<AgentContentPart.ToolUse>()
                .map { it.id }
                .filter { it !in resultIds }
            if (unanswered.isEmpty()) continue
            val movedOn = messages.drop(i + 1).any { it.role == LLMMessage.Role.USER }
            if (movedOn) orphanUses += unanswered.size
        }

        return Finding(orphanResults, orphanUses, duplicates)
    }
}
