package com.openminis.app.tools

import com.openminis.app.mcp.McpCapabilitySet
import com.openminis.app.mcp.McpProtocolEra
import com.openminis.app.mcp.McpToolNamePolicy
import org.json.JSONObject

object McpToolCatalog {

    /**
     * Behaviour hints a server may publish per tool (MCP `annotations`). They are
     * hints, not guarantees, but they let the agent tell a lookup apart from a
     * write without guessing from the name.
     *
     * Board 08: the MCP spec says a client MUST treat these as untrusted unless
     * the server is trusted, and an unannotated tool must be assumed potentially
     * destructive. `isWrite` below is the legacy, name-free hint used by the
     * eval suite. Publishing paths must use `effectiveIsWrite` /
     * `McpToolCatalog.annotationTrust(tool)`, which fold in the tool's own name
     * and description and refuse a contradictory readOnlyHint.
     */
    data class Annotations(
        val readOnly: Boolean = false,
        val destructive: Boolean? = null,
        val idempotent: Boolean? = null,
        val openWorld: Boolean? = null,
    ) {
        /** Legacy name-free hint. Prefer `Tool.effectiveIsWrite` at publish time. */
        val isWrite: Boolean get() = !readOnly || destructive == true
    }

    data class Tool(
        val server: String,
        val name: String,
        val description: String,
        val inputNames: List<String> = emptyList(),
        val annotations: Annotations = Annotations(),
    ) {
        val qualified: String get() = "$server.$name"

        /** Board 08: untrusted annotations cannot make a destructive tool read-only. */
        val effectiveIsWrite: Boolean get() = McpToolCatalog.annotationTrust(this).effectiveIsWrite
    }

    /**
     * The `minis-mcp-cli tools` envelope now carries `era`, `protocolVersion`
     * and `capabilities` alongside the tool list. Keeping them together means
     * the registry can gate on what the server actually negotiated instead of
     * assuming every server exposes tools.
     */
    data class Envelope(
        val tools: List<Tool>,
        val capabilities: McpCapabilitySet,
        val era: McpProtocolEra,
        val protocolVersion: String?,
    )

    fun parseEnvelope(json: String, serverHint: String = ""): Envelope {
        val caps = McpCapabilitySet.fromCli(json)
        return Envelope(parse(json, serverHint), caps, caps.era, caps.protocolVersion)
    }

    fun parse(json: String, serverHint: String = ""): List<Tool> {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return emptyList()
        return runCatching {
            if (trimmed.startsWith("[")) {
                parseArray(org.json.JSONArray(trimmed), serverHint)
            } else {
                val root = JSONObject(trimmed)
                val result = root.optJSONObject("result") ?: root
                val server = result.optString("server", serverHint)
                val arr = result.optJSONArray("tools") ?: root.optJSONArray("tools")
                if (arr == null) emptyList() else parseArray(arr, server)
            }
        }.getOrDefault(emptyList())
    }

    private fun parseArray(arr: org.json.JSONArray, server: String): List<Tool> =
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name", "")
            if (name.isEmpty()) return@mapNotNull null
            val desc = o.optString("description", "")
            val schema = o.optJSONObject("inputSchema")
            val props = schema?.optJSONObject("properties")
            val inputNames = if (props == null) emptyList() else (0 until props.length()).map { props.names()?.optString(it) ?: "" }
                .filter { it.isNotEmpty() }
            val ann = o.optJSONObject("annotations")
            Tool(
                server = server,
                name = name,
                description = desc,
                inputNames = inputNames,
                annotations = Annotations(
                    readOnly = ann?.optBoolean("readOnlyHint", false) == true,
                    destructive = ann?.let { if (it.has("destructiveHint")) it.optBoolean("destructiveHint") else null },
                    idempotent = ann?.let { if (it.has("idempotentHint")) it.optBoolean("idempotentHint") else null },
                    openWorld = ann?.let { if (it.has("openWorldHint")) it.optBoolean("openWorldHint") else null },
                ),
            )
        }

    /** Exact-name collisions across servers. Kept for the existing eval/contract tests. */
    fun collisions(tools: List<Tool>): Map<String, List<String>> =
        tools.groupBy { it.name }.filter { it.value.map { t -> t.server }.distinct().size > 1 }
            .mapValues { (_, list) -> list.map { it.server }.distinct().sorted() }

    // ---- board 08: name namespace + annotation integrity --------------------

    private fun asRef(t: Tool): McpToolNamePolicy.ToolRef = McpToolNamePolicy.ToolRef(
        server = t.server,
        name = t.name,
        description = t.description,
        readOnlyHint = t.annotations.readOnly,
        destructiveHint = t.annotations.destructive,
        idempotentHint = t.annotations.idempotent,
        openWorldHint = t.annotations.openWorld,
    )

    /**
     * Confusable-name collisions: `read_file` vs `read_fi1e`, `send_message` vs
     * `send_rnessage`, Cyrillic/Greek homoglyphs, fullwidth forms. MCP specifies
     * no cross-server precedence, so a flat namespace plus an undocumented
     * resolution order is a real shadowing surface (CVE-2026-76097).
     */
    fun shadowCollisions(tools: List<Tool>): List<McpToolNamePolicy.Collision> =
        McpToolNamePolicy.findCollisions(tools.map(::asRef))

    /** Per-tool trust decision for the server's own annotations. */
    fun annotationTrust(tool: Tool): McpToolNamePolicy.AnnotationVerdict =
        McpToolNamePolicy.assessAnnotations(asRef(tool))

    /** Instruction-shaped redirection inside a description, without a name clash. */
    fun shadowFindings(tool: Tool): List<McpToolNamePolicy.Finding> =
        McpToolNamePolicy.scanDescription(tool.description)

    fun manifest(tools: List<Tool>, maxTools: Int = 40, maxChars: Int = 4_000, alwaysQualify: Boolean = false): String {
        if (tools.isEmpty()) return ""
        // Board 08: qualify exact duplicates AND names that only collide after
        // folding homoglyphs/separators, so a confusable twin cannot hide behind
        // an unqualified short name.
        val dupNames = (collisions(tools).keys +
            shadowCollisions(tools).flatMap { it.names + listOf(it.key) }).toSet()
        val sb = StringBuilder()
        var count = 0
        for (t in tools.sortedWith(compareBy<Tool> { it.server }.thenBy { it.name })) {
            if (count >= maxTools) break
            val needsQualify = alwaysQualify || t.name in dupNames ||
                McpToolNamePolicy.fold(t.name) in dupNames
            val ref = if (needsQualify) t.qualified else t.name
            val oneLine = com.openminis.app.data.SafeText.takeCodePoints(
                t.description.replace(Regex("\\s+"), " ").trim(), 160,
            )
            // Board 08: a self-declared readOnlyHint that contradicts the tool's
            // own name/description must NOT earn a `[read-only]` tag, and an
            // unannotated tool is flagged rather than silently treated as safe.
            val trust = annotationTrust(t)
            val hint = when {
                trust.effectiveReadOnly -> " [read-only]"
                t.annotations.destructive == true -> " [destructive]"
                trust.trust == McpToolNamePolicy.Trust.CONTRADICTION -> " [annotation-contradiction]"
                trust.trust == McpToolNamePolicy.Trust.UNANNOTATED -> " [unannotated]"
                else -> ""
            }
            val line = "- $ref$hint: ${oneLine.ifEmpty { "(no description)" }}\n"
            if (sb.length + line.length > maxChars) break
            sb.append(line)
            count++
        }
        return sb.toString().trimEnd()
    }

    fun resolve(ref: String, tools: List<Tool>): ResolveResult {
        val r = ref.trim()
        if (r.isEmpty()) return ResolveResult.Error("empty tool reference")
        val parts = r.split('.', '/').filter { it.isNotEmpty() }
        val matches = if (parts.size >= 2) {
            val server = parts[0]
            val name = parts.drop(1).joinToString(".")
            tools.filter { it.server.equals(server, true) && it.name.equals(name, true) }
        } else {
            tools.filter { it.name.equals(r, true) }
        }
        return when {
            matches.isEmpty() -> ResolveResult.Error("unknown MCP tool: $r")
            matches.size > 1 -> ResolveResult.Ambiguous(r, matches.map { it.qualified }.distinct())
            // An exact single match can still have a confusable twin on
            // another server. A BARE reference must not silently pick one.
            parts.size < 2 && McpToolNamePolicy.foldedAmbiguity(r, tools.map(::asRef))
                .any { !it.equals(matches[0].server, true) } -> {
                val twins = McpToolNamePolicy.foldedAmbiguity(r, tools.map(::asRef))
                ResolveResult.Ambiguous(r,
                    (listOf(matches[0].qualified) + twins.map { "$it.${matches[0].name}" }).distinct())
            }
            else -> ResolveResult.Found(matches[0])
        }
    }

    sealed class ResolveResult {
        data class Found(val tool: Tool) : ResolveResult()
        data class Ambiguous(val ref: String, val candidates: List<String>) : ResolveResult()
        data class Error(val message: String) : ResolveResult()
    }

    /**
     * 单引号包参数、换个单引号就断：`{"text":"it's"}` 会让整条命令被 shell 截成两段，
     * 工具报"参数不对"，用户看到的是"MCP 工具用不了"。用 '\'' 收尾再开，JSON 原样传给 CLI。
     */
    fun callCommand(tool: Tool, argsJson: String = "{}"): String {
        val quoted = argsJson.replace("'", "'\\''")
        return "minis-mcp-cli call ${tool.server} ${tool.name} '$quoted'"
    }
}
