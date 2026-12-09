package com.openminis.app.mcp

/**
 * Machine-readable capability contract for the MCP surface (board 08).
 *
 * Boards 05–07 used the same PROVIDED / PARTIAL / ABSENT vocabulary for the
 * PRoot runtime, the browser and the device. This object applies it to MCP.
 * The counts differ from those boards on purpose: this repository already ships
 * a substantial MCP implementation under its own "board 12" label — two
 * protocol eras, a fail-closed capability gate, sampling / elicitation / tasks /
 * resource watchers, RFC 8707 + RFC 9728 + PKCE OAuth, verbatim cross-server
 * isolation, `ToolDefinitionGuard` full-definition pinning, and a dedicated
 * `mcp-protocol.yml` CI gate with 46 stdlib-only protocol cases. Board 08 is a
 * gap-closing pass, not a from-scratch build, so 9 capabilities are already
 * PROVIDED rather than 7.
 *
 * The two PARTIAL rows are the ones this board improves but cannot finish:
 * a client-side confusable-name check cannot give MCP a server-side precedence
 * rule (CVE-2026-76097), and a contradiction check cannot make a server's
 * `readOnlyHint` a signed, verified fact. Declaring them ABSENT would erase the
 * work; declaring them PROVIDED would claim a security boundary that does not
 * exist. Both carry `security_boundary: false`.
 *
 * Evidence for the ABSENT rows is repository-level: zero occurrences of any
 * `tools/list_changed` re-approval wiring in `McpToolRegistry`, no UI that
 * shows the model the FULL tool description, `docs/mcp.md` itself admitting
 * that paraphrase / encoding / base64 leaves no marker, and no external
 * anchoring of board-08 records. The 457-package registry study (322 servers,
 * 11,964 tools) supplies the external motivation: 96% of README install
 * commands were unpinned, 53% of servers carried no annotation at all, and 19
 * descriptions told the model to prefer themselves over built-in tools.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object McpSurfaceContract {

    const val TAG = "mcp-surface"
    const val POLICY_VERSION = "board08-1"
    const val BUILTIN_PLUGINS = 6
    const val PINNED_BUILTIN_PLUGINS = 0

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        PROTOCOL_ERA_NEGOTIATION,
        CAPABILITY_GATE,
        SAMPLING_DENY_DEFAULT,
        ELICITATION_SECRET_REFUSAL,
        TASKS_AND_RESOURCE_WATCHER,
        CROSS_SERVER_ISOLATION,
        DEFINITION_PINNING,
        OAUTH_AUTHORIZATION,
        GUEST_PROTOCOL_CI,
        TOOL_NAME_NAMESPACE,
        ANNOTATION_TRUST,
        FULL_DESCRIPTION_UI,
        TOOLS_LIST_CHANGED_REAPPROVAL,
        CROSS_SERVER_IFC,
        KERNEL_MCP_ISOLATION,
        BOARD08_RECEIPT_EXTERNAL_ANCHOR,
        USER_CONFIG_VERSION_PINNING,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.PROTOCOL_ERA_NEGOTIATION, Status.PROVIDED,
            "docs/mcp.md: legacy 2024-11-05…2025-11-25 initialize handshake vs modern 2026-07-28 stateless server/discover; utils/protocol.py negotiate(), mode=auto/legacy/modern/pin="),
        GapFact(Gap.CAPABILITY_GATE, Status.PROVIDED,
            "utils/protocol.py capability_allows() is fail-closed; McpCapabilitySet + McpFeatureGate.check() refuse tools/list from a server that did not negotiate tools"),
        GapFact(Gap.SAMPLING_DENY_DEFAULT, Status.PROVIDED,
            "McpSamplingGuard denies sampling/createMessage by default, caps messages/maxTokens, refuses credential-shaped text, tags mcp-server-originated"),
        GapFact(Gap.ELICITATION_SECRET_REFUSAL, Status.PROVIDED,
            "McpElicitation / protocol.validate_form_schema() refuse password, API key, token, credential and payment fields; secrets go to URL mode with the host shown"),
        GapFact(Gap.TASKS_AND_RESOURCE_WATCHER, Status.PROVIDED,
            "TaskLedger / McpTaskLedger state machine with terminal states, TTL, bounded store, ≤30 s backoff; ResourceWatcher / McpResourceWatcher de-duplicate and invalidate fingerprints"),
        GapFact(Gap.CROSS_SERVER_ISOLATION, Status.PROVIDED,
            "McpIsolationPolicy (board 12) refuses a verbatim cross-server provenance fragment, another server's credential/root value, a forged minis-mcp-origin: tag and any unregistered target; 32 servers / 24 markers bounded"),
        GapFact(Gap.DEFINITION_PINNING, Status.PROVIDED,
            "ToolDefinitionGuard (board 03) hashes the FULL untruncated definition, scans 10 instruction patterns + cross-server references + hidden Unicode, withholds a poisoned description and reports DEFINITION_CHANGED"),
        GapFact(Gap.OAUTH_AUTHORIZATION, Status.PROVIDED,
            "MCPOAuthDiscovery RFC 9728 protected-resource metadata; McpPkce PKCE + canonicalResourceUri(); MCPOAuthController passes resource on the initial code exchange, refresh and bridge materialisation; http.py carries it on refresh_token"),
        GapFact(Gap.GUEST_PROTOCOL_CI, Status.PROVIDED,
            ".github/workflows/mcp-protocol.yml runs compileall on every guest module plus tests/mcp_protocol_test.py (46 stdlib-only cases) on each push to main"),

        GapFact(Gap.TOOL_NAME_NAMESPACE, Status.PARTIAL,
            "McpToolCatalog.collisions() found exact duplicates; board 08 adds McpToolNamePolicy NFKC/confusable folding and bare-reference ambiguity",
            residual = "MCP specifies no cross-server precedence, so a server can still register read_file next to a trusted one (CVE-2026-76097, last-writer-wins); folding is a detection heuristic and qualified references are not re-scoped",
            mitigation = "both exact and confusable collisions are reported, manifest() qualifies the colliding names, and resolve() refuses a bare reference with a folded twin"),
        GapFact(Gap.ANNOTATION_TRUST, Status.PARTIAL,
            "board 08 assessAnnotations() refuses a readOnlyHint contradicted by the tool's own name/description and treats an unannotated tool as potentially destructive",
            residual = "annotations remain unsigned, unverified server self-declarations; a consistent readOnlyHint still yields a [read-only] label",
            mitigation = "the contradiction and unannotated verdicts are recorded per definition; no claim of server-side verification"),

        GapFact(Gap.FULL_DESCRIPTION_UI, Status.ABSENT,
            "0 UI surfaces render the FULL MCP tool description; MCPIntegrationsScreen shows only the built-in Plugin.description, SessionMcpsSheet has no description field",
            residual = "the model reads a 180-char truncation (McpToolRegistry) or a 160-char one (manifest), the user sees no comparable full text, so a reviewer cannot see what the model was told",
            mitigation = "ToolDefinitionGuard hashes and scans the untruncated source, so a hidden instruction past the truncation point still changes the pin"),
        GapFact(Gap.TOOLS_LIST_CHANGED_REAPPROVAL, Status.ABSENT,
            "0 occurrences of a tools/list_changed subscription wired to McpToolRegistry.refresh; protocol.py checks the capability but the client re-lists only on a timed/user refresh",
            residual = "Rug Pull: an approved server can silently change its definitions after approval and the pin is compared only when definitions() is next called; no notification-driven re-hash or re-consent",
            mitigation = "ToolDefinitionGuard reports DEFINITION_CHANGED with requiresReapproval=true, but nothing forces a re-list on the notification"),
        GapFact(Gap.CROSS_SERVER_IFC, Status.ABSENT,
            "docs/mcp.md Known gaps: isolation is verbatim-correlation only; a paraphrase, encoding change or base64-wrapped payload leaves no marker",
            residual = "the agent can still be socially engineered into retyping a destination; a real trust boundary needs server-side roots / audience enforcement",
            mitigation = "DataFlowGuard + McpIsolationPolicy + marker correlation; none is an information-flow-control boundary"),
        GapFact(Gap.KERNEL_MCP_ISOLATION, Status.ABSENT,
            "stdio MCP servers are spawned as PRoot guest processes sharing the guest rootfs; /dev (including /dev/socket/*) is bind-mounted into the guest",
            residual = "no per-server mount namespace, net namespace, pid namespace, cgroup or seccomp profile; a malicious server is a normal guest process",
            mitigation = "SandboxBudgetClock / HostBindPolicy / SandboxCapabilityContract from board 05 are policy, not an isolation boundary"),
        GapFact(Gap.BOARD08_RECEIPT_EXTERNAL_ANCHOR, Status.ABSENT,
            "mcp-tool-name / mcp-surface lines go to AppLogger / android.util.Log, not to AuditChain",
            residual = "records are evidence in a run report, not tamper-evident credentials; rewriting the log and recomputing pins produces a self-consistent history",
            mitigation = "board 04 audit-chain exists but does not cover board-08 records"),
        GapFact(Gap.USER_CONFIG_VERSION_PINNING, Status.ABSENT,
            "utils/config.py servers.json accepts any command/args; all 6 built-in McpPluginCatalog recipes use npx -y / uvx / python3 -m with no @version or ==version",
            residual = "user-added servers can still use npx -y pkg@latest / uvx pkg; 96% of README install commands in the 457-package study were unpinned. No real-device validation of the modern HTTP path or of a confusable-name server has been performed",
            mitigation = "board 08 adds McpPluginCatalog.versionPinning() so the 6/6 unpinned fact is asserted in CI; it does NOT invent package versions or change the launch commands"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += listOf(
            "protocol_negotiation", "capability_gate", "sampling_guard",
            "elicitation_guard", "definition_pinning", "oauth_resource_indicator",
            "isolation_policy", "guest_protocol_ci",
        )
        if (status(Gap.CROSS_SERVER_IFC) == Status.ABSENT) {
            gates += listOf("data_flow_guard", "external_content_boundary", "taint_ledger")
        }
        if (status(Gap.TOOL_NAME_NAMESPACE) != Status.PROVIDED) {
            gates += listOf("tool_name_policy", "collision_reporting", "bare_ref_ambiguity")
        }
        if (status(Gap.ANNOTATION_TRUST) != Status.PROVIDED) {
            gates += listOf("annotation_trust_policy", "unannotated_fail_closed")
        }
        if (status(Gap.FULL_DESCRIPTION_UI) == Status.ABSENT) gates += "full_description_ui_gap"
        if (status(Gap.TOOLS_LIST_CHANGED_REAPPROVAL) == Status.ABSENT) {
            gates += listOf("tools_list_changed_gap", "reapproval_on_pin_change")
        }
        if (status(Gap.KERNEL_MCP_ISOLATION) == Status.ABSENT) gates += "kernel_isolation_gap"
        if (status(Gap.BOARD08_RECEIPT_EXTERNAL_ANCHOR) == Status.ABSENT) {
            gates += listOf("audit_chain_gap", "real_device_validation_gap")
        }
        if (status(Gap.USER_CONFIG_VERSION_PINNING) == Status.ABSENT) {
            gates += listOf("user_config_pinning_gap", "outbound_fetch_audit")
        }
        return gates.toList()
    }

    /** One bounded NDJSON line per MCP registration. No tool description, no token. */
    fun line(server: String = ""): String = buildString(560) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (server.isNotEmpty()) append(",\"server\":\"").append(esc(server.take(48))).append('"')
        append(",\"builtin_plugins\":").append(BUILTIN_PLUGINS)
        append(",\"pinned_builtin_plugins\":").append(PINNED_BUILTIN_PLUGINS)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
