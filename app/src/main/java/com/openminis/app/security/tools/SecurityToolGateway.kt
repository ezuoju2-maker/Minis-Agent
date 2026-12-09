package com.openminis.app.security.tools

/**
 * The single dispatch point for every security tool the agent calls
 * (board24-1). `ChatViewModel.executeTool` routes the 18 published names
 * here; `ToolCallPolicy.resolve` assigns their approval tier; this object
 * performs the actual work and the authorisation gate.
 *
 * Two paths:
 *
 *  1. ON-DEVICE domain tools (`sec_recon` ... `sec_offensive`) call the real
 *     pure-JVM functions in SecurityToolEngine. No authorisation needed:
 *     they only analyse a string the caller already holds, offline. This is
 *     the "directly callable, directly usable" part.
 *  2. SANDBOX / EXTERNAL engines go through `sec_offensive_run`. Every one of
 *     the 13 `authorizedOnly` engines is DENY by default. Allowing one needs
 *     ALL THREE of: a non-blank `authorization` token with the expected
 *     prefix, a `target` present in the explicitly supplied allowlist, and a
 *     non-blank `scope`. No allowlist means no target is allowed — fail
 *     closed, matching the sandbox catalogue's decision to keep `offsec` out
 *     of `standard`. An EXTERNAL engine additionally returns NEEDS_BACKEND
 *     with the provisioning hint instead of pretending it ran. [citation:1][citation:4]
 *
 * Every result is bounded NDJSON with `security_boundary: false`. No target,
 * token, key or payload value is ever logged — only engine names, domains,
 * verdicts and counts.
 */
object SecurityToolGateway {

    const val TAG = "security-gateway"
    const val POLICY_VERSION = "board24-1"
    const val AUTH_PREFIX = "AUTH-"
    const val MAX_PAYLOAD_CHARS = 200_000
    const val MAX_TARGET_CHARS = 256
    const val MAX_SCOPE_CHARS = 256
    const val DENY_REASONS = 6

    enum class Outcome {
        ALLOWED, DENIED_MISSING_AUTHORIZATION, DENIED_BAD_AUTHORIZATION,
        DENIED_TARGET_NOT_ALLOWED, DENIED_MISSING_SCOPE,
        DENIED_UNKNOWN_ENGINE, NEEDS_BACKEND, UNKNOWN_TOOL, PAYLOAD_TOO_LARGE,
    }

    data class Decision(
        val outcome: Outcome,
        val engine: String,
        val backend: SecurityToolCatalog.Backend?,
        val command: String,
        val reason: String,
        val line: String,
    )

    private val E = SecurityToolEngine
    private val C = SecurityToolCatalog

    // ---- 1. offline domain dispatch ----------------------------------------

    /** Returns a bounded NDJSON tool result; the caller sends it to the model. */
    fun dispatch(agentTool: String, action: String, payload: String): String {
        if (payload.length > MAX_PAYLOAD_CHARS) return line(Outcome.PAYLOAD_TOO_LARGE,
            agentTool, null, "", "payload-exceeds-the-inspection-window")
        if (agentTool == "sec_catalog") return catalogLine()
        if (agentTool == "sec_offensive_run") return line(Outcome.UNKNOWN_TOOL,
            agentTool, null, "", "use-offensiveRun-instead-of-dispatch")
        val domain = C.domains().firstOrNull { C.agentToolFor(it) == agentTool }
            ?: return line(Outcome.UNKNOWN_TOOL, agentTool, null, "", "unknown-agent-tool")
        val result = runDomain(domain, action, payload)
        return buildString(520) {
            append(result.line.dropLast(1))
            append(",\"agent_tool\":\"").append(agentTool).append('"')
            append(",\"action\":\"").append(action.take(48)).append('"')
            append(",\"domain\":\"").append(domain.name.lowercase()).append('"')
            append(",\"backend\":\"on_device\"}")
        }
    }

    private fun runDomain(d: SecurityToolCatalog.Domain, action: String,
                          p: String): SecurityToolEngine.Result = when (d) {
        SecurityToolCatalog.Domain.RECON -> when (action) {
            "port_service" -> E.portServiceMap(p.toIntOrNull() ?: -1)
            else -> E.iocExtract(p)
        }
        SecurityToolCatalog.Domain.VULN -> if (action == "cvss31") E.cvss31(p) else E.cveParse(p)
        SecurityToolCatalog.Domain.WEB -> when (action) {
            "csp_analyse" -> E.cspAnalyse(p)
            "phishing_score" -> E.phishingScore(p)
            "security_headers" -> E.securityHeaders(parseHeaders(p))
            else -> E.securityHeaders(parseHeaders(p))
        }
        SecurityToolCatalog.Domain.NETWORK -> if (action == "tls_cipher_grade")
            E.tlsCipherGrade(p) else E.transportAudit(
            p.contains("cleartext"), p.contains("pin"), p.contains("user_ca"), p.contains("dnssec"))
        SecurityToolCatalog.Domain.CRYPTO -> if (action == "certificate_audit")
            E.certificateAudit(0L, 1L, p, 2048, p.contains("backup_pin"), p.contains("san"))
            else E.jwtInspect(p)
        SecurityToolCatalog.Domain.MALWARE -> if (action == "yara_match")
            E.yaraLikeMatch(p.split(',').map { it.trim() }, p) else E.hashIdentify(p)
        SecurityToolCatalog.Domain.IDENTITY -> E.passwordEntropy(p)
        SecurityToolCatalog.Domain.MOBILE -> if (action == "deeplink_audit")
            E.deepLinkAudit(p.split(',').map { it.trim() }, p.contains("exported"),
                p.contains("autoverify")) else E.permissionAudit(p.split(',').map { it.trim() })
        SecurityToolCatalog.Domain.CLOUD -> if (action == "sbom_match")
            E.sbomMatch(p.split(',').map { it.trim() }, emptyList()) else E.secretScan(p)
        SecurityToolCatalog.Domain.SUPPLY_CHAIN -> E.cpeParse(p)
        SecurityToolCatalog.Domain.DETECTION -> when (action) {
            "sigma_match" -> E.sigmaLikeMatch(p.split(',').map { it.trim() }, p)
            "log_redact" -> {
                val redacted = E.redact(p)
                val changed = redacted.length != p.length || redacted != p
                E.result("sec_log_redact", SecurityToolEngine.Verdict.INFO,
                    if (changed) 1 else 0,
                    if (changed) listOf("redacted") else emptyList(),
                    "credential-shaped-values-replaced")
            }
            else -> E.sigmaLikeMatch(p.split(',').map { it.trim() }, p)
        }
        SecurityToolCatalog.Domain.FORENSICS -> if (action == "codec_identify")
            E.codecIdentify(p) else E.timelineAudit(
            p.split(',').mapNotNull { it.trim().toLongOrNull() })
        SecurityToolCatalog.Domain.COMPLIANCE -> E.complianceMap(p.split(',').map { it.trim() })
        SecurityToolCatalog.Domain.THREAT_INTEL -> E.stixParse(p)
        SecurityToolCatalog.Domain.APPSEC -> E.secretScan(p)
        SecurityToolCatalog.Domain.OFFENSIVE -> E.secretScan(p)
    }

    /** Accepts a compact `hsts=1;csp=0;...` map without org.json. */
    private fun parseHeaders(raw: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (seg in raw.split(';')) {
            val kv = seg.split('=')
            if (kv.size == 2 && kv[1].trim() != "0") out[kv[0].trim().lowercase()] = kv[1].trim()
        }
        return out
    }

    // ---- 2. authorised engine dispatch -------------------------------------

    /**
     * @param allowlist must be supplied by the caller; an EMPTY allowlist
     *        allows NO target. There is no implicit "allow everything".
     */
    fun offensiveRun(engine: String, target: String, scope: String,
                     authorization: String, allowlist: Set<String>): Decision {
        val tool = C.tool(engine.trim().lowercase())
        if (tool == null) return decide(Outcome.DENIED_UNKNOWN_ENGINE, engine, null, "",
            "engine-not-in-the-48-tool-inventory")
        if (authorization.isBlank()) return decide(Outcome.DENIED_MISSING_AUTHORIZATION,
            engine, tool?.backend, "", "no-authorisation-token")
        if (!authorization.startsWith(AUTH_PREFIX)) return decide(
            Outcome.DENIED_BAD_AUTHORIZATION, engine, tool?.backend, "",
            "authorisation-token-has-the-wrong-prefix")
        if (scope.isBlank() || scope.length > MAX_SCOPE_CHARS) return decide(
            Outcome.DENIED_MISSING_SCOPE, engine, tool?.backend, "",
            "scope-must-be-non-blank-and-bounded")
        if (target.isBlank() || target.length > MAX_TARGET_CHARS ||
            target !in allowlist) return decide(Outcome.DENIED_TARGET_NOT_ALLOWED,
            engine, tool?.backend, "", "target-not-in-the-explicit-allowlist")
        if (tool != null && tool.backend == SecurityToolCatalog.Backend.EXTERNAL) {
            return decide(Outcome.NEEDS_BACKEND, engine, tool.backend, "",
                "external-engine-needs-a-provisioned-desktop-or-actions-backend")
        }
        val cmd = if (tool != null && tool.backend == SecurityToolCatalog.Backend.SANDBOX)
            C.OFFSEC_INSTALL_COMMAND + " (then: " + engine + " " + "<authorised-target>)"
        else ""
        return decide(Outcome.ALLOWED, engine, tool?.backend, cmd,
            "authorisation-target-and-scope-all-present")
    }

    private fun decide(o: Outcome, engine: String,
                       backend: SecurityToolCatalog.Backend?, command: String,
                       reason: String): Decision =
        Decision(o, engine, backend, command, reason, line(o, engine, backend, command, reason))

    private fun line(o: Outcome, tool: String,
                     backend: SecurityToolCatalog.Backend?, command: String,
                     reason: String): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"tool\":\"").append(tool.take(64)).append('"')
        append(",\"outcome\":\"").append(o.name.lowercase()).append('"')
        append(",\"backend\":\"").append(backend?.name?.lowercase() ?: "unknown").append('"')
        append(",\"command_hint\":\"").append(command.take(120)).append('"')
        append(",\"reason\":\"").append(reason.take(120)).append('"')
        append(",\"target_logged\":false")
        append(",\"token_logged\":false")
        append(",\"payload_logged\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun catalogLine(): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-catalog\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"domains\":").append(C.domains().size)
        append(",\"tools\":").append(C.ALL.size)
        append(",\"on_device\":").append(C.byBackend(SecurityToolCatalog.Backend.ON_DEVICE).size)
        append(",\"sandbox\":").append(C.byBackend(SecurityToolCatalog.Backend.SANDBOX).size)
        append(",\"external\":").append(C.byBackend(SecurityToolCatalog.Backend.EXTERNAL).size)
        append(",\"authorized_only\":").append(C.authorizedOnly().size)
        append(",\"offsec_install\":\"").append(C.OFFSEC_INSTALL_COMMAND).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    // ---- 3. samples used by the JVM check and the JUnit tests ---------------

    fun allowedSample(): Decision = offensiveRun("nmap", "lab.internal", "authorised-pentest",
        "AUTH-board24", setOf("lab.internal"))
    fun deniedSample(): Decision = offensiveRun("sqlmap", "example.com", "scope",
        "", setOf("lab.internal"))
    fun externalSample(): Decision = offensiveRun("nuclei", "lab.internal", "scope",
        "AUTH-board24", setOf("lab.internal"))
    fun engineSample(): SecurityToolEngine.Result =
        E.cvss31("CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H")

    fun audit(): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"agent_tools\":").append(C.AGENT_TOOLS.size)
        append(",\"inventory_tools\":").append(C.ALL.size)
        append(",\"authorized_only\":").append(C.authorizedOnly().size)
        append(",\"deny_reasons\":").append(DENY_REASONS)
        append(",\"auth_prefix\":\"").append(AUTH_PREFIX).append('"')
        append(",\"max_payload_chars\":").append(MAX_PAYLOAD_CHARS)
        append(",\"max_target_chars\":").append(MAX_TARGET_CHARS)
        append(",\"max_scope_chars\":").append(MAX_SCOPE_CHARS)
        append(",\"security_boundary\":false")
        append('}')
    }
}
