package com.openminis.app.security.tools

/**
 * The board-24 security tool inventory (board24-1).
 *
 * 48 tools across 16 domains, deliberately split by BACKEND rather than
 * pretending a phone can run a desktop pentest distro unchanged:
 *
 *  - ON_DEVICE (25): real pure-JVM implementations in SecurityToolEngine.
 *    Work offline, the instant the app starts, with no binary and no network.
 *  - SANDBOX (15): already declared in the PRoot Ubuntu catalogue
 *    `app/src/main/assets/default_mount/usr/local/bin/minis-sandbox`:
 *    `apt|offsec|安全测试（授权靶场）|nmap sqlmap nikto hydra john hashcat
 *    gobuster ffuf whatweb proxychains4 netcat-openbsd dnsutils|...` and
 *    `pip|offsec-py|渗透 Python 库|impacket mitmproxy pycryptodome|...`.
 *    The standard bootstrap EXCLUDES both offsec groups on purpose; they are
 *    installed only by the explicit `minis-sandbox install offsec offsec-py`.
 *  - EXTERNAL (8): nuclei / ZAP / trivy / semgrep / YARA / Volatility /
 *    Metasploit / Wireshark have no apt package in that catalogue and need a
 *    desktop host, an Actions runner or a separately provisioned engine.
 *    They are registered as ADAPTERS that fail closed with a structured
 *    `NEEDS_BACKEND` result, never as silently working tools. [citation:1][citation:2][citation:4]
 *
 * 13 tools are `authorizedOnly`: offensive / active-scanning engines. They
 * require an explicit authorisation token AND a target allowlist AND a scope
 * string in SecurityToolGateway; the default for every one of them is DENY.
 * That is not a limitation we hide — it is the same fail-closed posture the
 * sandbox catalogue already chose when it kept `offsec` out of `standard`.
 *
 * Pure JVM, state-free. No Android, no org.json, no network.
 */
object SecurityToolCatalog {

    const val TAG = "security-catalog"
    const val POLICY_VERSION = "board24-1"
    const val DOMAIN_COUNT = 16
    const val TOOL_COUNT = 48
    const val ON_DEVICE_COUNT = 25
    const val SANDBOX_COUNT = 15
    const val EXTERNAL_COUNT = 8
    const val AUTHORIZED_ONLY_COUNT = 13
    const val AGENT_TOOL_COUNT = 18
    const val OFFSEC_APT_COUNT = 12
    const val OFFSEC_PIP_COUNT = 3

    enum class Domain {
        RECON, VULN, WEB, NETWORK, CRYPTO, MALWARE, IDENTITY, MOBILE,
        CLOUD, SUPPLY_CHAIN, DETECTION, FORENSICS, COMPLIANCE,
        THREAT_INTEL, APPSEC, OFFENSIVE,
    }

    enum class Backend { ON_DEVICE, SANDBOX, EXTERNAL }
    enum class Tier { AUTO, ASK, REFUSE }

    data class Tool(
        val name: String,
        val domain: Domain,
        val backend: Backend,
        val tier: Tier,
        val authorizedOnly: Boolean,
        val offline: Boolean,
        val summary: String,
        val tags: String,
    ) {
        fun ndjson(): String = buildString(360) {
            append("{\"tool\":\"").append(name).append('"')
            append(",\"domain\":\"").append(domain.name.lowercase()).append('"')
            append(",\"backend\":\"").append(backend.name.lowercase()).append('"')
            append(",\"tier\":\"").append(tier.name.lowercase()).append('"')
            append(",\"authorized_only\":").append(authorizedOnly)
            append(",\"offline\":").append(offline)
            append(",\"summary\":\"").append(summary.take(110)).append('"')
            append(",\"security_boundary\":false")
            append('}')
        }
    }

    val ALL: List<Tool> = listOf(
        // ---- 25 ON-DEVICE: real implementations, offline, AUTO -------------
        Tool("sec_ioc_extract", Domain.RECON, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Extract IPv4/IPv6, domains, URLs, MD5/SHA1/SHA256, CVE, email and JA3 indicators", "ioc indicator ip domain hash cve url"),
        Tool("sec_port_service", Domain.RECON, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Map a well-known port to its service and risk note", "port service nmap 22 443 3389"),
        Tool("sec_cve_parse", Domain.VULN, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Validate a CVE identifier structure and extract year / id width", "cve identifier parse year"),
        Tool("sec_cvss31", Domain.VULN, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Compute the real CVSS v3.1 base score from an AV/AC/PR/UI/S/C/I/A vector", "cvss score severity vector exploitability"),
        Tool("sec_security_headers", Domain.WEB, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Score 7 HTTP security headers (HSTS, CSP, XCTO, XFO, Referrer, Permissions, COOP)", "header hsts csp x-frame-options referrer"),
        Tool("sec_csp_analyse", Domain.WEB, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Parse a CSP and flag unsafe-inline / unsafe-eval / wildcard / missing directives", "csp unsafe-inline unsafe-eval default-src"),
        Tool("sec_phishing_score", Domain.WEB, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Heuristic URL risk: cleartext, IP literal, userinfo, punycode, credential keywords", "phishing url credential keyword"),
        Tool("sec_tls_cipher_grade", Domain.NETWORK, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Grade a TLS cipher suite (NULL/EXPORT/RC4/3DES CBC vs AEAD ChaCha20/GCM)", "tls cipher suite grade rc4 3des"),
        Tool("sec_transport_audit", Domain.NETWORK, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Audit Android network security config: cleartext, pinning, user CAs, DNSSEC", "network security config cleartext pinning dnssec"),
        Tool("sec_jwt_inspect", Domain.CRYPTO, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Decode JWT header/payload, flag alg=none, empty signature, expired / missing claims", "jwt oauth oidc alg none exp claim"),
        Tool("sec_certificate_audit", Domain.CRYPTO, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Audit X.509 expiry, weak signature, key size, SAN and backup pin", "x509 certificate pinning sha1 expiry"),
        Tool("sec_password_entropy", Domain.IDENTITY, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Estimate password entropy, detect common / sequential / repeated patterns", "password entropy strength zxcvbn"),
        Tool("sec_hash_identify", Domain.MALWARE, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Identify MD5/NTLM, SHA1/256/512, bcrypt and base64 hash families", "hash md5 sha256 bcrypt ntlm identify"),
        Tool("sec_yara_match", Domain.MALWARE, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Literal / case-insensitive YARA-style pattern matching over a blob", "yara rule malware pattern match"),
        Tool("sec_permission_audit", Domain.MOBILE, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Flag dangerous Android permissions (SMS, contacts, call log, fine location...)", "android permission dangerous masvs"),
        Tool("sec_deeplink_audit", Domain.MOBILE, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Audit exported deep-link filters for missing autoVerify and broad schemes", "deeplink autoverify exported intent-filter"),
        Tool("sec_sbom_match", Domain.CLOUD, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Match SBOM components against advisory keys", "sbom dependency cve supply cloud"),
        Tool("sec_secret_scan", Domain.CLOUD, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Scan for API keys, OAuth tokens, private keys, Bearer and password assignments", "secret credential apikey token leak"),
        Tool("sec_cpe_parse", Domain.SUPPLY_CHAIN, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Validate a CPE 2.3 platform identifier structure", "cpe platform identifier nvd"),
        Tool("sec_sigma_match", Domain.DETECTION, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Conjunction-style Sigma rule matching over a structured event", "sigma siem detection rule"),
        Tool("sec_log_redact", Domain.DETECTION, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Redact credential-shaped values from a log body without logging them", "redact log secret scrub"),
        Tool("sec_timeline_audit", Domain.FORENSICS, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Check forensic timeline ordering and gaps", "forensics timeline chain of custody"),
        Tool("sec_codec_identify", Domain.FORENSICS, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Identify hex / base64 / URL-encoded / PEM payload families", "codec base64 hex url pem decode"),
        Tool("sec_compliance_map", Domain.COMPLIANCE, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Map tags to OWASP MASVS / Top10 / NIST CSF / MITRE ATT&CK / CIS / ISO / GDPR / PCI", "compliance masvs nist mitre cis gdpr pci"),
        Tool("sec_stix_parse", Domain.THREAT_INTEL, Backend.ON_DEVICE, Tier.AUTO, false, true,
            "Validate a STIX 2.1 SDO type (indicator, malware, threat-actor...)", "stix taxii threat intel indicator"),

        // ---- 15 SANDBOX: the two pre-declared offsec groups ----------------
        Tool("nmap", Domain.RECON, Backend.SANDBOX, Tier.REFUSE, true, false,
            "Port scan, service fingerprint and OS detection (apt offsec)", "nmap port scan service os nse"),
        Tool("whatweb", Domain.RECON, Backend.SANDBOX, Tier.ASK, false, false,
            "Web technology fingerprinting (apt offsec)", "whatweb fingerprint web stack"),
        Tool("dig", Domain.NETWORK, Backend.SANDBOX, Tier.ASK, false, false,
            "DNS resolution and record inspection (dnsutils, apt offsec)", "dns dig nslookup resolve"),
        Tool("netcat", Domain.NETWORK, Backend.SANDBOX, Tier.ASK, false, false,
            "Raw TCP/UDP socket utility (netcat-openbsd, apt offsec)", "netcat nc socket banner grab"),
        Tool("proxychains4", Domain.NETWORK, Backend.SANDBOX, Tier.ASK, false, false,
            "Route a command through a proxy chain (apt offsec)", "proxychains proxy socks pivot"),
        Tool("mitmproxy", Domain.NETWORK, Backend.SANDBOX, Tier.REFUSE, true, false,
            "Intercepting TLS proxy (pip offsec-py)", "mitmproxy intercept tls http"),
        Tool("sqlmap", Domain.WEB, Backend.SANDBOX, Tier.REFUSE, true, false,
            "Automated SQL injection detection and exploitation (apt offsec)", "sqlmap sqli database injection"),
        Tool("nikto", Domain.WEB, Backend.SANDBOX, Tier.REFUSE, true, false,
            "Web server vulnerability scanner (apt offsec)", "nikto web server scan cgi"),
        Tool("gobuster", Domain.WEB, Backend.SANDBOX, Tier.REFUSE, true, false,
            "Directory / DNS / vhost brute-force discovery (apt offsec)", "gobuster dirbust dns vhost"),
        Tool("ffuf", Domain.WEB, Backend.SANDBOX, Tier.REFUSE, true, false,
            "Fast web fuzzer for paths and parameters (apt offsec)", "ffuf fuzz web path parameter"),
        Tool("hydra", Domain.IDENTITY, Backend.SANDBOX, Tier.REFUSE, true, false,
            "Network login credential brute-force (apt offsec)", "hydra bruteforce login ssh ftp"),
        Tool("john", Domain.IDENTITY, Backend.SANDBOX, Tier.REFUSE, true, false,
            "Offline password hash cracking (apt offsec)", "john ripper password crack hash"),
        Tool("hashcat", Domain.CRYPTO, Backend.SANDBOX, Tier.REFUSE, true, false,
            "Advanced GPU/CPU hash recovery (apt offsec)", "hashcat crack hash gpu wordlist"),
        Tool("pycryptodome", Domain.CRYPTO, Backend.SANDBOX, Tier.ASK, false, false,
            "Low-level cryptographic primitives (pip offsec-py)", "crypto aes rsa primitive python"),
        Tool("impacket", Domain.OFFENSIVE, Backend.SANDBOX, Tier.REFUSE, true, false,
            "Network protocol / SMB / Kerberos toolkit (pip offsec-py)", "impacket smb kerberos psexec"),

        // ---- 8 EXTERNAL: adapters, fail closed until a backend exists ------
        Tool("nuclei", Domain.VULN, Backend.EXTERNAL, Tier.REFUSE, true, false,
            "Template-driven vulnerability scanner (needs provisioned engine)", "nuclei template cve scan"),
        Tool("zaproxy", Domain.WEB, Backend.EXTERNAL, Tier.REFUSE, true, false,
            "OWASP ZAP active/passive web scanner (needs provisioned engine)", "zap zaproxy owasp web scan"),
        Tool("trivy", Domain.CLOUD, Backend.EXTERNAL, Tier.ASK, false, false,
            "Container image, filesystem and SBOM vulnerability scanner", "trivy container image sbom scan"),
        Tool("semgrep", Domain.APPSEC, Backend.EXTERNAL, Tier.ASK, false, false,
            "Static analysis / SAST with custom rules", "semgrep sast static analysis rule"),
        Tool("yara", Domain.MALWARE, Backend.EXTERNAL, Tier.ASK, false, false,
            "Full YARA rule engine for malware classification", "yara malware rule classification"),
        Tool("volatility3", Domain.FORENSICS, Backend.EXTERNAL, Tier.ASK, false, false,
            "Memory forensics / RAM image analysis", "volatility memory forensics ram dump"),
        Tool("metasploit", Domain.OFFENSIVE, Backend.EXTERNAL, Tier.REFUSE, true, false,
            "Exploitation framework and payload library (authorised labs only)", "metasploit exploit payload msfconsole"),
        Tool("wireshark", Domain.NETWORK, Backend.EXTERNAL, Tier.ASK, false, false,
            "Protocol-level packet capture and analysis", "wireshark tshark pcap packet capture"),
    )

    private val byName: Map<String, Tool> = ALL.associateBy { it.name }

    fun tool(name: String): Tool? = byName[name]
    fun domains(): Set<Domain> = ALL.map { it.domain }.toSet()
    fun byDomain(d: Domain): List<Tool> = ALL.filter { it.domain == d }
    fun byBackend(b: Backend): List<Tool> = ALL.filter { it.backend == b }
    fun authorizedOnly(): List<Tool> = ALL.filter { it.authorizedOnly }

    /** The 18 first-class names actually published to the model. */
    val AGENT_TOOLS: List<String> = listOf(
        "sec_recon", "sec_vuln", "sec_web", "sec_network", "sec_crypto",
        "sec_malware", "sec_identity", "sec_mobile", "sec_cloud",
        "sec_supply_chain", "sec_detection", "sec_forensics",
        "sec_compliance", "sec_threat_intel", "sec_appsec", "sec_offensive",
        "sec_offensive_run", "sec_catalog",
    )

    /** Domain name -> the agent tool that dispatches it. */
    fun agentToolFor(d: Domain): String = "sec_" + d.name.lowercase()

    fun audit(): String = buildString(520) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"domains\":").append(domains().size)
        append(",\"tools\":").append(ALL.size)
        append(",\"on_device\":").append(byBackend(Backend.ON_DEVICE).size)
        append(",\"sandbox\":").append(byBackend(Backend.SANDBOX).size)
        append(",\"external\":").append(byBackend(Backend.EXTERNAL).size)
        append(",\"authorized_only\":").append(authorizedOnly().size)
        append(",\"agent_tools\":").append(AGENT_TOOLS.size)
        append(",\"offsec_apt\":").append(OFFSEC_APT_COUNT)
        append(",\"offsec_pip\":").append(OFFSEC_PIP_COUNT)
        append(",\"domains_list\":\"").append(
            Domain.values().joinToString(",") { it.name.lowercase() }).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    /** The exact command that installs the pre-declared offsec groups. */
    const val OFFSEC_INSTALL_COMMAND = "minis-sandbox install offsec offsec-py"
    const val OFFSEC_CHECK_COMMAND = "minis-sandbox status"
}
