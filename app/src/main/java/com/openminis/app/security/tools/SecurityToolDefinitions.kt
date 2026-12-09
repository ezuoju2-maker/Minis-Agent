package com.openminis.app.security.tools

import com.openminis.app.data.model.AgentToolDefinition
import com.openminis.app.data.model.AgentToolParam

/**
 * The 18 tool definitions actually published to the model (board24-1).
 *
 * `AgentTools.buildTools()` adds `all()`, `ToolCatalog.BUILT_IN` registers all
 * 18 names under the new SECURITY category, `ToolCallPolicy.resolve` assigns
 * their tier, and `ChatViewModel.executeTool` routes them to
 * `SecurityToolGateway`. These four edits are what make the security tools
 * "directly callable" — before board 24 the 15 pre-declared `offsec` packages
 * existed in the PRoot catalogue but had NO tool definition, so the model
 * could only guess a `shell_execute` command. [citation:1][citation:2]
 *
 * Deferred discovery is preserved: `sec_catalog` returns the full 48-tool
 * inventory on demand instead of putting 48 schemas into every request.
 * The 16 domain tools each carry a small `action` enum pointing at the
 * ON-DEVICE engine functions; the 23 SANDBOX / EXTERNAL engines are reached
 * through one `sec_offensive_run` entry behind the authorisation gate.
 */
object SecurityToolDefinitions {

    const val TAG = "security-definitions"
    const val POLICY_VERSION = "board24-1"

    /** Literal names so the CI verifier can diff against ToolCatalog. */
    val NAMES: List<String> = listOf(
        "sec_recon", "sec_vuln", "sec_web", "sec_network", "sec_crypto",
        "sec_malware", "sec_identity", "sec_mobile", "sec_cloud",
        "sec_supply_chain", "sec_detection", "sec_forensics",
        "sec_compliance", "sec_threat_intel", "sec_appsec", "sec_offensive",
        "sec_offensive_run", "sec_catalog",
    )

    private val DOMAIN_ACTIONS: Map<SecurityToolCatalog.Domain, List<String>> = mapOf(
        SecurityToolCatalog.Domain.RECON to listOf("ioc_extract", "port_service"),
        SecurityToolCatalog.Domain.VULN to listOf("cve_parse", "cvss31"),
        SecurityToolCatalog.Domain.WEB to listOf("security_headers", "csp_analyse", "phishing_score"),
        SecurityToolCatalog.Domain.NETWORK to listOf("tls_cipher_grade", "transport_audit"),
        SecurityToolCatalog.Domain.CRYPTO to listOf("jwt_inspect", "certificate_audit"),
        SecurityToolCatalog.Domain.MALWARE to listOf("hash_identify", "yara_match"),
        SecurityToolCatalog.Domain.IDENTITY to listOf("password_entropy"),
        SecurityToolCatalog.Domain.MOBILE to listOf("permission_audit", "deeplink_audit"),
        SecurityToolCatalog.Domain.CLOUD to listOf("sbom_match", "secret_scan"),
        SecurityToolCatalog.Domain.SUPPLY_CHAIN to listOf("cpe_parse"),
        SecurityToolCatalog.Domain.DETECTION to listOf("sigma_match", "log_redact"),
        SecurityToolCatalog.Domain.FORENSICS to listOf("timeline_audit", "codec_identify"),
        SecurityToolCatalog.Domain.COMPLIANCE to listOf("compliance_map"),
        SecurityToolCatalog.Domain.THREAT_INTEL to listOf("stix_parse"),
        SecurityToolCatalog.Domain.APPSEC to listOf("secret_scan"),
        SecurityToolCatalog.Domain.OFFENSIVE to listOf("secret_scan"),
    )

    private val DOMAIN_HELP: Map<SecurityToolCatalog.Domain, String> = mapOf(
        SecurityToolCatalog.Domain.RECON to "Asset reconnaissance: extract IOCs or map a port to its service.",
        SecurityToolCatalog.Domain.VULN to "Vulnerability work: validate a CVE id or compute a real CVSS v3.1 base score.",
        SecurityToolCatalog.Domain.WEB to "Web/API defence: score HTTP security headers, analyse a CSP, score a URL for phishing heuristics.",
        SecurityToolCatalog.Domain.NETWORK to "Network transport: grade a TLS cipher suite or audit Android network security config.",
        SecurityToolCatalog.Domain.CRYPTO to "Cryptography: inspect a JWT or audit X.509 expiry, signature, key size and pinning.",
        SecurityToolCatalog.Domain.MALWARE to "Malware analysis: identify a hash family or run literal YARA-style matching.",
        SecurityToolCatalog.Domain.IDENTITY to "Identity: estimate password entropy and flag common / sequential patterns.",
        SecurityToolCatalog.Domain.MOBILE to "Mobile (OWASP MASVS): flag dangerous permissions or unsafe deep-link filters.",
        SecurityToolCatalog.Domain.CLOUD to "Cloud: match SBOM components to advisories or scan for leaked credentials.",
        SecurityToolCatalog.Domain.SUPPLY_CHAIN to "Supply chain: validate a CPE 2.3 platform identifier.",
        SecurityToolCatalog.Domain.DETECTION to "Detection engineering: Sigma-style conjunction matching or credential-safe log redaction.",
        SecurityToolCatalog.Domain.FORENSICS to "Forensics: audit a timeline's ordering and gaps, or identify an encoding family.",
        SecurityToolCatalog.Domain.COMPLIANCE to "Compliance: map tags to MASVS / Top10 / NIST CSF / ATT&CK / CIS / ISO / GDPR / PCI.",
        SecurityToolCatalog.Domain.THREAT_INTEL to "Threat intelligence: validate a STIX 2.1 SDO type.",
        SecurityToolCatalog.Domain.APPSEC to "AppSec: scan source or config for credential-shaped secrets.",
        SecurityToolCatalog.Domain.OFFENSIVE to "Authorised-testing preview: classify a payload before any engine is invoked.",
    )

    fun all(): List<AgentToolDefinition> {
        val out = ArrayList<AgentToolDefinition>(18)
        for (d in SecurityToolCatalog.Domain.values()) {
            val actions = DOMAIN_ACTIONS.getValue(d)
            out += AgentToolDefinition(
                name = SecurityToolCatalog.agentToolFor(d),
                description = DOMAIN_HELP.getValue(d) +
                    " Runs fully offline on the device with no external binary. " +
                    "Returns bounded NDJSON with counts, families and a verdict; " +
                    "it never logs the input value. Use sec_catalog to discover " +
                    "the full 48-tool inventory and sec_offensive_run for " +
                    "authorised active-scanning engines.",
                parameters = mapOf(
                    "tool_title" to AgentToolParam("string",
                        "A concise 5-10 word summary shown to the user."),
                    "action" to AgentToolParam("string",
                        "Which offline analysis to run for this domain.",
                        enumValues = actions),
                    "payload" to AgentToolParam("string",
                        "The text, header map, CSP, JWT, vector, hash, URL or comma-separated list to analyse. Never a secret you want printed back."),
                ),
                required = listOf("tool_title", "action", "payload"),
                propertyOrdering = listOf("tool_title", "action", "payload"),
            )
        }
        out += AgentToolDefinition(
            name = "sec_offensive_run",
            description = "Invoke an authorised active-scanning / exploitation engine from the " +
                "48-tool inventory (nmap, sqlmap, nuclei, ZAP, metasploit, hashcat ...). " +
                "DENY by default: requires a non-blank authorization token with the AUTH- " +
                "prefix, a target that appears in the explicit allowlist, and a non-blank " +
                "scope. An empty allowlist allows no target. SANDBOX engines return the " +
                "explicit offsec install command; EXTERNAL engines return NEEDS_BACKEND. " +
                "Use only on systems you own or are explicitly authorised to test.",
            parameters = mapOf(
                "tool_title" to AgentToolParam("string", "A concise 5-10 word summary shown to the user."),
                "engine" to AgentToolParam("string",
                    "Exact inventory name, e.g. nmap / sqlmap / nuclei / metasploit.",
                    enumValues = SecurityToolCatalog.ALL
                        .filter { it.backend != SecurityToolCatalog.Backend.ON_DEVICE }
                        .map { it.name }),
                "target" to AgentToolParam("string", "Authorised target host or URL. Never logged."),
                "scope" to AgentToolParam("string", "Written scope of the engagement."),
                "authorization" to AgentToolParam("string",
                    "Explicit authorisation token starting with AUTH-. Never logged."),
                "allowlist" to AgentToolParam("string",
                    "Comma-separated explicit target allowlist. Empty means no target is allowed."),
            ),
            required = listOf("tool_title", "engine", "target", "scope",
                "authorization", "allowlist"),
            propertyOrdering = listOf("tool_title", "engine", "target", "scope",
                "authorization", "allowlist"),
        )
        out += AgentToolDefinition(
            name = "sec_catalog",
            description = "Discover the full board-24 security tool inventory without inflating " +
                "the request prefix: 48 tools across 16 domains and 3 backends (25 offline " +
                "ON-DEVICE, 15 pre-declared PRoot SANDBOX offsec, 8 EXTERNAL adapters). " +
                "Returns counts, domain coverage, the authorised-only set and the exact " +
                "offsec install command. Use this before choosing an engine.",
            parameters = mapOf(
                "tool_title" to AgentToolParam("string", "A concise 5-10 word summary shown to the user."),
                "filter" to AgentToolParam("string",
                    "Optional backend filter: on_device, sandbox, external or all (default all).",
                    enumValues = listOf("all", "on_device", "sandbox", "external")),
            ),
            required = listOf("tool_title"),
            propertyOrdering = listOf("tool_title", "filter"),
        )
        return out
    }

    fun names(): List<String> = all().map { it.name }
    fun count(): Int = all().size

    /** Build-time-style invariant: the literal list and the schemas agree. */
    fun consistent(): Boolean = names() == NAMES
}
