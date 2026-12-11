package com.openminis.app.tools

import android.content.Context
import android.util.Log
import com.openminis.app.data.model.AgentToolDefinition
import com.openminis.app.data.model.AgentToolParam
import com.openminis.app.data.repository.SkillRepository
import com.openminis.app.skills.guard.SkillDefinitionGuard
import com.openminis.app.skills.guard.SkillSurfaceContract
import com.openminis.app.skills.manifest.SkillManifest
import org.json.JSONObject
import java.io.File

object SkillLoadTool {

    const val NAME = "skill_load"
    private const val TAG = "SkillLoadTool"

    /** Last integrity decision, as one redacted NDJSON line for the trace. */
    @Volatile
    var lastAuditLine: String? = null
        private set

    /** Last capability-contract line, emitted once per load. */
    @Volatile
    var lastSurfaceLine: String? = null
        private set

    /** Board 9 recheck: host-policy decision for this skill load. */
    @Volatile
    var lastSkillManifestLine: String? = null
        private set

    fun definition(): AgentToolDefinition = AgentToolDefinition(
        name = NAME,
        description = "Load the full instructions of a skill by its name. Use this when a task matches an available skill listed in the system prompt — call skill_load with the skill's name to get its complete SKILL.md content before following it. This is more reliable than file_read because you do not need to know the skill's storage path or id.",
        parameters = mapOf(
            "tool_title" to AgentToolParam("string", "A concise 5-10 word summary of what this call does, shown to the user. Use the same language as the user."),
            "name" to AgentToolParam("string", "The skill's display name (as shown in <available_skills>), or its id, or a distinctive fragment of the name. Matching is case-insensitive."),
        ),
        required = listOf("tool_title", "name"),
        propertyOrdering = listOf("tool_title", "name"),
    )

    private fun originOf(source: SkillRepository.ImportSource): SkillDefinitionGuard.Origin =
        when (source) {
            SkillRepository.ImportSource.BUNDLED -> SkillDefinitionGuard.Origin.BUNDLED
            SkillRepository.ImportSource.SESSION -> SkillDefinitionGuard.Origin.SESSION
            SkillRepository.ImportSource.FILE -> SkillDefinitionGuard.Origin.FILE
            SkillRepository.ImportSource.URL -> SkillDefinitionGuard.Origin.URL
        }

    fun execute(
        context: Context,
        repo: SkillRepository,
        argsJson: String,
    ): ToolExecutionResult {
        val args = try { JSONObject(argsJson) } catch (_: Exception) {
            return ToolExecutionResult("Error: invalid arguments", false)
        }
        val toolTitle = args.optString("tool_title", "Load skill")
        val query = args.optString("name", "").trim()
        if (query.isEmpty()) {
            return ToolExecutionResult("Error: 'name' is required", false, toolTitle = toolTitle)
        }

        val all = repo.skills.value
        val q = query.lowercase()
        val skill = all.firstOrNull { it.name.equals(query, ignoreCase = true) }
            ?: all.firstOrNull { it.id.equals(query, ignoreCase = true) }
            ?: all.firstOrNull { it.name.lowercase().startsWith(q) }
            ?: all.firstOrNull { it.name.lowercase().contains(q) }
            ?: all.firstOrNull { it.id.lowercase().contains(q) }

        if (skill == null) {
            val names = all.joinToString(", ") { it.name }.ifEmpty { "(no skills installed)" }
            return ToolExecutionResult(
                "Skill '$query' not found. Available skills: $names",
                false,
                toolTitle = toolTitle,
            )
        }

        val mdFile = File(context.filesDir, "minis-global/skills/${skill.id}/SKILL.md")
        val content = try {
            if (mdFile.exists()) mdFile.readText() else skill.body
        } catch (_: Exception) { skill.body }

        // Re-verify the EXACT bytes that were pinned at import time.
        // A same-version content swap (rug pull) or a local edit after approval
        // shows up as CONTENT_CHANGED here, which SkillRegistry.compareVersions
        // cannot see. The raw body is withheld in that case.
        val verdict = SkillDefinitionGuard.inspect(
            id = skill.id,
            origin = originOf(skill.importSource),
            rawMd = content,
            description = skill.description,
        )
        val audit = SkillDefinitionGuard.line(0, verdict)
        lastAuditLine = audit
        lastSurfaceLine = SkillSurfaceContract.line(skill.id)
        Log.i(TAG, audit)
        Log.i(TAG, lastSurfaceLine!!)

        // Board 9 recheck: the SKILL.md's own `allowed-tools` declaration can
        // never widen the host policy. A declaration outside it is refused
        // BEFORE the body reaches the model, not repaired after a bad call.
        val declaration = SkillManifest.parseDeclaration(content)
        val loadDecision = SkillManifest.decideDeclaration(declaration)
        lastSkillManifestLine = SkillManifest.line(loadDecision, skill.id)
        Log.i(TAG, lastSkillManifestLine!!)
        if (!loadDecision.allowed) {
            return ToolExecutionResult(
                "Loaded skill '${skill.name}' (${skill.id}):\n\n" +
                    SkillDefinitionGuard.BOUNDARY_NOTICE +
                    "[Skill content withheld] " + loadDecision.reason +
                    ". A SKILL.md cannot grant itself tools or bypass the host " +
                    "policy; the raw instructions were NOT loaded. Review the skill " +
                    "in Settings → Skills.",
                false,
                toolTitle = toolTitle,
            )
        }

        repo.recordSkillUse(skill.id)
        val header = "Loaded skill '${skill.name}' (${skill.id}):\n\n"

        if (verdict.requiresReapproval) {
            val reason = when (verdict.status) {
                SkillDefinitionGuard.Status.POISONED -> "its SKILL.md failed an integrity scan"
                SkillDefinitionGuard.Status.NEEDS_REVIEW ->
                    "the skill's import source changed since it was last reviewed"
                else -> "the SKILL.md on disk changed after it was last reviewed"
            }
            return ToolExecutionResult(
                header + SkillDefinitionGuard.BOUNDARY_NOTICE +
                    "[Skill content withheld] $reason. The raw instructions were NOT " +
                    "loaded. Review the skill in Settings → Skills, then re-import or " +
                    "re-approve it before use. Findings: " +
                    verdict.findings.joinToString(", ") { it.kind }.ifEmpty { "none" } + ".",
                false,
                toolTitle = toolTitle,
            )
        }

        val notice = verdict.boundaryNotice.orEmpty()
        return ToolExecutionResult(header + notice + content, content.isNotBlank(), toolTitle = toolTitle)
    }
}
