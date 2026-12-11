package com.openminis.app.tools

import com.openminis.app.data.model.AgentToolDefinition
import com.openminis.app.data.model.AgentToolParam
import com.openminis.app.mcp.McpFeatureGate
import com.openminis.app.mcp.McpReapprovalGate
import com.openminis.app.mcp.McpSurfaceContract
import com.openminis.app.mcp.McpToolNamePolicy
import org.json.JSONObject

object McpToolRegistry {

    private const val MAX_SERVERS = 4
    private const val PER_SERVER_CAP = 20
    private const val TOTAL_CAP = 48
    private const val DESCRIPTION_CAP = 180

    @Volatile
    private var snapshot: List<McpToolCatalog.Tool> = emptyList()

    @Volatile
    private var generation: Int = 0

    /**
     * Board 08 follow-up: a fresh `tools/list` is the only thing that can
     * clear a stale definition pin. A changed hash demands explicit human
     * re-approval before any tool on that server may be called again.
     */
    private val reapprovalGate = McpReapprovalGate()

    @Volatile
    var reapprovalLine: String? = null
        private set

    @Volatile
    var lastReapprovalReason: String? = null
        private set

    /** Deliver a `notifications/tools/list_changed` event. */
    fun onToolsListChanged(server: String): Boolean {
        val changed = reapprovalGate.onListChanged(server)
        reapprovalLine = reapprovalGate.line(server)
        return changed
    }

    /** Whether a tool call on this server may proceed right now. */
    fun reapprovalDecision(server: String): McpReapprovalGate.Decision =
        reapprovalGate.check(server)

    fun approveDefinitions(server: String): Boolean {
        val ok = reapprovalGate.approve(server)
        reapprovalLine = reapprovalGate.line(server)
        return ok
    }

    private fun definitionHash(tools: List<McpToolCatalog.Tool>): String {
        val sb = StringBuilder()
        for (tool in tools) {
            sb.append(tool.server).append('|').append(tool.name).append('|')
                .append(tool.description).append('\n')
        }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(sb.toString().toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        return digest.joinToString("") { byte ->
            val v = byte.toInt() and 0xff
            "${hex[v ushr 4]}${hex[v and 0x0f]}"
        }
    }

    fun version(): Int = generation

    fun current(): List<McpToolCatalog.Tool> = snapshot

    fun clear() {
        synchronized(this) {
            snapshot = emptyList()
            generation++
        }
            // Pinning belongs to the same server roster. A cleared roster
            // must not let a later re-ingest look like an unchanged definition.
            ToolDefinitionGuard.reset()
            definitionAudit = emptyList()
            nameAuditLine = null
            surfaceAuditLine = null
            reapprovalGate.clear()
            reapprovalLine = null
            lastReapprovalReason = null
            // the isolation scope belongs to the same server roster.
        com.openminis.app.mcp.McpIsolationPolicy.clear()
    }

    @Synchronized
    fun ingest(server: String, json: String): Int {
        val parsed = McpToolCatalog.parse(json, server)
            .filter { it.name.isNotBlank() }
            .take(PER_SERVER_CAP)
        if (parsed.isEmpty()) return 0
        val merged = snapshot.filter { it.server != server } + parsed
        val capped = merged.take(TOTAL_CAP)
        if (capped != snapshot) {
            snapshot = capped
            generation++
        }
        return parsed.size
    }

    /** Last capability decision, as a single NDJSON line for the trace. */
    @Volatile
    var lastGateLine: String? = null
        private set

    /** One integrity line per published definition (turn 0 = registration time). */
    @Volatile
    var definitionAudit: List<String> = emptyList()
        private set

    /** Board 08: one line per registration about names, annotations and shadowing. */
    @Volatile
    var nameAuditLine: String? = null
        private set

    /** Board 08: one capability-contract line per registration. */
    @Volatile
    var surfaceAuditLine: String? = null
        private set

    /**
     * Ingest only when the server actually negotiated `tools`. An older CLI
     * payload without `capabilities` stays usable (see McpCapabilitySet), but
     * the decision is recorded rather than silently assumed.
     */
    @Synchronized
    fun ingestEnvelope(server: String, json: String): Int {
        val envelope = McpToolCatalog.parseEnvelope(json, server)
        val decision = McpFeatureGate.check(envelope.capabilities, server, "tools/list")
        lastGateLine = decision.line()
        if (!decision.allowed) return 0
        // a server that negotiated tools joins the isolation scope
        // before any of its tools can be published or called.
        com.openminis.app.mcp.McpIsolationPolicy.register(server)
        // Record the name-namespace / annotation posture of this
        // registration. The lines carry counts and rule ids, never descriptions.
        val tools = envelope.tools
        val collisions = McpToolCatalog.shadowCollisions(tools)
        val findings = tools.flatMap { McpToolCatalog.shadowFindings(it) }
        val verdicts = tools.map { McpToolCatalog.annotationTrust(it) }
        nameAuditLine = McpToolNamePolicy.line(server, tools.size, collisions, findings, verdicts)
        surfaceAuditLine = McpSurfaceContract.line(server)
        // Board 08 follow-up: record the pin of this fresh tools/list. A
        // changed hash leaves the server in REAPPROVAL_REQUIRED until a human
        // approves; a stale server is refused by reapprovalDecision().
        val drift = reapprovalGate.relist(server, definitionHash(tools))
        lastReapprovalReason = drift.reason
        reapprovalLine = reapprovalGate.line(server)
        return ingest(server, json)
    }

    suspend fun refresh(servers: List<String>, run: suspend (String) -> String?) {
        for (server in servers.distinct().take(MAX_SERVERS)) {
            val json = try { run(server) } catch (_: Exception) { null }
            if (json.isNullOrBlank()) continue
            ingestEnvelope(server, json)
        }
    }

    fun definitions(): List<AgentToolDefinition> {
        val audit = ArrayList<String>(snapshot.size)
        val out = snapshot.map { tool ->
            val name = McpNativeTools.toolName(tool.server, tool.name)
            val head = if (tool.description.isBlank()) {
                "MCP tool " + tool.name + " on server " + tool.server + "."
            } else {
                tool.description.replace(Regex("\\s+"), " ").trim().take(DESCRIPTION_CAP)
            }
            val hint = if (tool.inputNames.isEmpty()) {
                ""
            } else {
                " Arguments: " + tool.inputNames.joinToString(", ") + "."
            }
            val raw = AgentToolDefinition(
                name = name,
                description = head + hint,
                parameters = mapOf(
                    "tool_title" to AgentToolParam("string", "A concise 5-10 word summary shown to the user."),
                    "arguments" to AgentToolParam("string", "JSON object with this tool's arguments (as the server reports them). Omit when none are needed."),
                ),
                required = listOf("tool_title"),
                propertyOrdering = listOf("tool_title", "arguments"),
            )
            // A tool description is trusted context read before any call. Pin the
            // FULL definition (the prompt only sees 180 chars), scan for poisoned
            // metadata and publish the neutralised description when one is found.
            val inspected = ToolDefinitionGuard.inspect(tool, raw)
            audit += ToolDefinitionGuard.line(0, inspected)
            // Board 08: record whether the server's own annotations were trusted.
            // A contradictory readOnlyHint or an unannotated tool is flagged here;
            // the published description itself is deliberately left unchanged so
            // the existing wire-format contracts stay stable.
            val trust = McpToolCatalog.annotationTrust(tool)
            audit += JSONObject()
                .put("turn", 0)
                .put("event", "mcp-annotation")
                .put("tool", tool.qualified)
                .put("trust", trust.trust.name.lowercase())
                .put("rule", trust.rule)
                .put("effective_read_only", trust.effectiveReadOnly)
                .put("security_boundary", false)
                .toString()
            inspected.definition
        }
        definitionAudit = audit
        return out
    }
}
