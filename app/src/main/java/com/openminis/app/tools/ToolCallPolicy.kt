package com.openminis.app.tools

/**
 * One risk vocabulary for every tool call.
 *
 * Before this, `ToolCatalog.Risk` was registration metadata, `CommandRiskPolicy.Level`
 * drove only shell commands, and MCP annotations were parsed but never consumed.
 * Three names for the same idea, with no place that reconciled them. This object
 * normalises all three into one tier and emits one audit line per call, so a
 * reviewer can prove which policy was applied without reading the executor.
 *
 * MCP hints are advisory by spec and untrusted by default. Undeclared hints use
 * the spec's pessimistic defaults (not read-only, destructive, not idempotent,
 * open-world) rather than letting a server omit its way into AUTO.
 *
 * Pure JVM: no Android, no org.json, safe on every turn.
 */
object ToolCallPolicy {

    const val TAG = "tool-policy"

    enum class Tier { AUTO, ASK, REFUSE }

    data class McpHints(
        val readOnly: Boolean? = null,
        val destructive: Boolean? = null,
        val idempotent: Boolean? = null,
        val openWorld: Boolean? = null,
    )

    data class Decision(
        val tool: String,
        val tier: Tier,
        val source: String,
        val reason: String,
        /** openWorldHint=true or an undeclared MCP tool: its output is untrusted input. */
        val untrustedOutput: Boolean = false,
        val idempotent: Boolean = false,
    )

    data class Audit(
        val tools: Int,
        val auto: Int,
        val ask: Int,
        val refuse: Int,
        val unregistered: List<String>,
        val mcpGatewayTier: Tier,
    ) {
        val covered: Boolean get() = unregistered.isEmpty()
    }

    fun fromCatalogRisk(risk: ToolCatalog.Risk): Tier = when (risk) {
        ToolCatalog.Risk.SAFE -> Tier.AUTO
        ToolCatalog.Risk.WARN -> Tier.ASK
        ToolCatalog.Risk.BLOCK -> Tier.REFUSE
    }

    /** Reconciles the shell-command level with the catalogue tier. */
    fun fromCommandLevel(level: String): Tier = when (level.uppercase()) {
        "SAFE" -> Tier.AUTO
        "WARN" -> Tier.ASK
        "BLOCK" -> Tier.REFUSE
        else -> Tier.ASK
    }

    /** Spec defaults are the worst case; nothing declared is never "safe". */
    fun fromMcp(name: String, hints: McpHints?): Decision {
        val h = hints ?: McpHints()
        val readOnly = h.readOnly ?: false
        val destructive = h.destructive ?: true
        val openWorld = h.openWorld ?: true
        val idempotent = h.idempotent ?: false
        val declared = h.readOnly != null || h.destructive != null ||
            h.idempotent != null || h.openWorld != null
        val tier = when {
            destructive && !readOnly -> Tier.ASK
            readOnly && !destructive -> Tier.AUTO
            else -> Tier.ASK
        }
        return Decision(
            tool = name,
            tier = tier,
            source = if (declared) "mcp-annotations" else "mcp-pessimistic-default",
            reason = if (declared) "server-declared hints" else "undeclared hints use MCP worst-case defaults",
            untrustedOutput = openWorld,
            idempotent = idempotent,
        )
    }

    fun resolve(name: String, mcp: McpHints? = null): Decision {
        if (name.startsWith("mcp__") || name == "mcp_call") return fromMcp(name, mcp)
        val e = ToolCatalog.entry(name)
        if (e == null) {
            return Decision(name, Tier.ASK, "unknown-tool", "not in the registry; conservative ask")
        }
        // Board 24: SECURITY is a registered category like any other, but
        // sec_offensive_run additionally passes through a runtime
        // fail-closed authorisation gate (token + allowlist + scope) that a
        // catalogue tier alone cannot express. Say so in the audit line.
        val securityGate = e.category == ToolCatalog.Category.SECURITY &&
            name == "sec_offensive_run"
        return Decision(
            tool = name,
            tier = fromCatalogRisk(e.risk),
            source = if (securityGate) "catalog+security-gateway" else "catalog",
            reason = "registered ${e.category.name} ${e.risk.name}" +
                if (securityGate) " + runtime-authorisation-gate" else "",
            untrustedOutput = e.category == ToolCatalog.Category.WEB ||
                e.category == ToolCatalog.Category.BROWSER ||
                e.category == ToolCatalog.Category.MCP ||
                !e.offline,
        )
    }

    /** Board 24: every shipped SECURITY name must resolve to a tier. */
    fun securityAudit(): Audit {
        val decisions = ToolCatalog.BUILT_IN
            .filter { it.category == ToolCatalog.Category.SECURITY }
            .map { resolve(it.name) }
        return Audit(
            tools = decisions.size,
            auto = decisions.count { it.tier == Tier.AUTO },
            ask = decisions.count { it.tier == Tier.ASK },
            refuse = decisions.count { it.tier == Tier.REFUSE },
            unregistered = decisions.filter { it.source == "unknown-tool" }.map { it.tool },
            mcpGatewayTier = resolve("mcp_call").tier,
        )
    }

    /** A build-time-style invariant: every shipped tool must resolve to a tier. */
    fun audit(): Audit {
        val decisions = ToolCatalog.BUILT_IN.map { resolve(it.name) }
        return Audit(
            tools = decisions.size,
            auto = decisions.count { it.tier == Tier.AUTO },
            ask = decisions.count { it.tier == Tier.ASK },
            refuse = decisions.count { it.tier == Tier.REFUSE },
            unregistered = decisions.filter { it.source == "unknown-tool" }.map { it.tool },
            mcpGatewayTier = resolve("mcp_call").tier,
        )
    }

    fun line(turn: Int, d: Decision): String = buildString(220) {
        append("{\"turn\":").append(turn)
        append(",\"tool\":\"").append(esc(d.tool)).append('"')
        append(",\"tier\":\"").append(d.tier.name.lowercase()).append('"')
        append(",\"source\":\"").append(esc(d.source)).append('"')
        append(",\"untrusted_output\":").append(d.untrustedOutput)
        append(",\"idempotent\":").append(d.idempotent)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append('}')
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
