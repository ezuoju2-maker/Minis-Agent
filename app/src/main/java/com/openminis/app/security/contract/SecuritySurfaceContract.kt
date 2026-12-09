package com.openminis.app.security.contract

/**
 * Machine-readable capability contract for the NETWORK-SECURITY TOOLCHAIN
 * (user-sequence board 24 / board24-1) — the 24th and final board.
 *
 * Boards 07..23 declared 17 / 18 / 19 / 20 / 21 / 22 / 23 / 24 / 25 / 26 /
 * 27 / 28 / 29 / 30 / 31 / 32 capabilities (9..24 PROVIDED, 2 PARTIAL,
 * 6 ABSENT). Board 24 declares **33 (25/2/6)** and `requiredGates()` grows
 * from 54 to **55** (the new gate is `security_toolchain_ci_gate`).
 *
 * SCOPE LINE: boards 03 (tool system), 05 (sandbox/PRoot) and 07 (device
 * control) touched the GENERIC toolchain; none of them governed the security
 * tool surface. The PRoot catalogue already declares two `offsec` groups
 * (12 apt packages + 3 pip libraries) and the standard bootstrap
 * deliberately EXCLUDES them, but no board ever registered a single one as
 * an agent-callable tool. Board 24 owns that whole surface: a 48-tool /
 * 16-domain inventory, 18 first-class tool definitions, a real offline
 * engine, an authorisation gateway and a CI verifier.
 *
 * NUMBERING: like boards 14..23, `docs/` has no `board 24` label (0 hits),
 * so this round adds no collision. Historical ones remain and are NOT
 * renamed: `docs/roadmap.md` + `docs/sandbox-execution.md` use `board 13`,
 * `docs/mcp.md` + `docs/security.md` use `board 12`, `docs/security.md` has
 * four `(board 04)` sections, `docs/observability.md` has
 * "Audit chain (board 04)", `docs/i18n.md` uses `board15-1` and `board22-1`,
 * `docs/agent-loop.md` board 16, `docs/permissions.md` `board17-1`,
 * `docs/architecture.md` board 13 / 14 / 18, `docs/distribution.md`
 * `board19-1`, `docs/observability.md` `board20-1`, `docs/config.md`
 * `board21-1`, `docs/sharing.md` `board23-1`, and the remote `main` commit
 * message says `(board 13)`. This board uses `board24-1`.
 *
 * DOCUMENT BASELINE (thirteenth direction: FINAL BOARD = a real tool
 * registration layer + a full 24-board retrospective):
 *  - `ToolCatalog.BUILT_IN` had 39 rows in 14 categories and ZERO security
 *    rows; `AgentTools.buildTools()` published none of the 15 pre-declared
 *    offsec packages. `docs/security-toolchain.md` did not exist in HEAD.
 *  - `scripts/verify_security_toolchain.py` is NEW.
 *  - `.github/workflows/android.yml` carries board 22 (i18n) + board 23
 *    (share clipData) accumulated gates → one more `audit` step plus one
 *    artifact path entry (211 -> 220 -> 227 -> 234 lines). A triple
 *    de-injection in the board-24 verifier reconstructs HEAD byte-for-byte.
 *  - `ChatViewModel.kt` carries boards 1..23 → only wired.
 *  - `板块24_全历史回顾.md` is NEW: it scans all 01..23 briefs, verification
 *    results, regression summaries and delivery manifests.
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object SecuritySurfaceContract {

    const val TAG = "security-surface"
    const val POLICY_VERSION = "board24-1"
    const val BOARD_COUNT = 24
    const val SECURITY_TOOLCHAIN_DOC_LINES = 110
    const val SECURITY_TOOLCHAIN_DOC_LINES_AT_HEAD = 0
    const val TOOLCATALOG_ROWS_BEFORE = 39
    const val TOOLCATALOG_ROWS_AFTER = 57
    const val TOOLCATALOG_CATEGORIES_BEFORE = 14
    const val TOOLCATALOG_CATEGORIES_AFTER = 15
    const val AGENT_TOOLS = 18
    const val INVENTORY_TOOLS = 48
    const val DOMAINS = 16
    const val ON_DEVICE_TOOLS = 25
    const val SANDBOX_TOOLS = 15
    const val EXTERNAL_TOOLS = 8
    const val AUTHORIZED_ONLY = 13
    const val PROVIDED_COUNT = 25
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        OFFLINE_ENGINE_IMPLEMENTATIONS, SIXTEEN_DOMAIN_COVERAGE,
        THREE_BACKEND_MODEL, FORTY_EIGHT_TOOL_INVENTORY,
        EIGHTEEN_AGENT_TOOL_DEFINITIONS, TOOLCATALOG_REGISTRATION,
        AGENTTOOLS_PUBLICATION, TOOLCALLPOLICY_TIER, CHATVIEWMODEL_DISPATCH,
        AUTHORIZATION_TOKEN_GATE, TARGET_ALLOWLIST_GATE, SCOPE_GATE,
        FAIL_CLOSED_OFFENSIVE_DEFAULT, EXTERNAL_BACKEND_NEEDS_BACKEND,
        OFFSEC_INSTALL_COMMAND_PINNED, STANDARD_BOOTSTRAP_EXCLUDES_OFFSEC,
        CVSS31_REAL_FORMULA, JWT_ALG_NONE_DETECTION, CSP_WEAKNESS_DETECTION,
        SECRET_SCAN_FIVE_FAMILIES, IOC_TEN_FAMILIES, REDACTED_NDJSON_ONLY,
        CI_VERIFIER_STRICT, DOCS_NEW_SECURITY_TOOLCHAIN,
        FULL_HISTORY_RETROSPECTIVE,
        SANDBOX_OFFSEC_AVAILABILITY, EXTERNAL_ENGINE_ADAPTERS,
        REAL_NMAP_SQLMAP_EXECUTION, ANDROID_KERNEL_PACKET_CAPTURE,
        LIVE_THREAT_INTEL_FEED, MALWARE_SANDBOX_DETONATION,
        HARDWARE_BACKED_KEY_ATTESTATION, REAL_DEVICE_PENTEST_VALIDATION,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.OFFLINE_ENGINE_IMPLEMENTATIONS, Status.PROVIDED,
            "NEW SecurityToolEngine.kt: 25 real pure-JVM functions (IOC, CVSS v3.1, JWT, CSP, headers, entropy, hash, TLS, X.509, SECRET, Sigma, YARA, SBOM, STIX, CPE, phishing, permissions, deeplink, timeline, codec, transport, compliance) compiled and run on a real JVM"),
        GapFact(Gap.SIXTEEN_DOMAIN_COVERAGE, Status.PROVIDED,
            "16 domains: RECON VULN WEB NETWORK CRYPTO MALWARE IDENTITY MOBILE CLOUD SUPPLY_CHAIN DETECTION FORENSICS COMPLIANCE THREAT_INTEL APPSEC OFFENSIVE, each with at least one tool and its own agent entry point"),
        GapFact(Gap.THREE_BACKEND_MODEL, Status.PROVIDED,
            "ON_DEVICE (25 real offline) / SANDBOX (15 pre-declared PRoot offsec) / EXTERNAL (8 adapters) — no backend is silently conflated with another"),
        GapFact(Gap.FORTY_EIGHT_TOOL_INVENTORY, Status.PROVIDED,
            "SecurityToolCatalog.ALL = 48 named tools, 25+15+8, with domain, backend, tier, authorizedOnly, offline, summary and search tags"),
        GapFact(Gap.EIGHTEEN_AGENT_TOOL_DEFINITIONS, Status.PROVIDED,
            "NEW SecurityToolDefinitions.all() = 16 domain tools + sec_offensive_run + sec_catalog, each a real AgentToolDefinition with typed parameters and required/ordering"),
        GapFact(Gap.TOOLCATALOG_REGISTRATION, Status.PROVIDED,
            "REAL EDIT: ToolCatalog.Category gains SECURITY and BUILT_IN grows 39 -> 57 rows, so findUnregistered() and ToolCallPolicy.audit() cover every new name"),
        GapFact(Gap.AGENTTOOLS_PUBLICATION, Status.PROVIDED,
            "REAL EDIT: AgentTools.buildTools() adds all 18 definitions, so the model actually sees and can call them by name"),
        GapFact(Gap.TOOLCALLPOLICY_TIER, Status.PROVIDED,
            "REAL EDIT: ToolCallPolicy.resolve() marks SECURITY names (offline domain tools AUTO, sec_offensive_run ASK, untrustedOutput for online backends)"),
        GapFact(Gap.CHATVIEWMODEL_DISPATCH, Status.PROVIDED,
            "REAL EDIT: ChatViewModel.executeTool when(name) routes the 18 names to SecurityToolGateway.dispatch / offensiveRun and emits the contract line"),
        GapFact(Gap.AUTHORIZATION_TOKEN_GATE, Status.PROVIDED,
            "SecurityToolGateway.offensiveRun requires a non-blank AUTH- prefixed token; blank or wrong prefix returns a bounded DENY decision"),
        GapFact(Gap.TARGET_ALLOWLIST_GATE, Status.PROVIDED,
            "target must appear in an EXPLICIT caller-supplied allowlist; an empty allowlist allows no target — fail closed by construction"),
        GapFact(Gap.SCOPE_GATE, Status.PROVIDED,
            "scope must be non-blank and <= 256 chars; missing scope is a DENY reason, not a warning"),
        GapFact(Gap.FAIL_CLOSED_OFFENSIVE_DEFAULT, Status.PROVIDED,
            "13 authorizedOnly engines (nmap sqlmap nikto gobuster ffuf hydra john hashcat mitmproxy impacket nuclei zaproxy metasploit) default to DENY; the PRoot catalogue already chose to keep both offsec groups out of `standard`"),
        GapFact(Gap.EXTERNAL_BACKEND_NEEDS_BACKEND, Status.PROVIDED,
            "8 EXTERNAL engines return NEEDS_BACKEND with a provisioning hint instead of pretending to have run; no silent fake success"),
        GapFact(Gap.OFFSEC_INSTALL_COMMAND_PINNED, Status.PROVIDED,
            "SecurityToolCatalog.OFFSEC_INSTALL_COMMAND = `minis-sandbox install offsec offsec-py`, matching the existing explicit installer path in minis-sandbox"),
        GapFact(Gap.STANDARD_BOOTSTRAP_EXCLUDES_OFFSEC, Status.PROVIDED,
            "minis-sandbox cmd_install `standard|recommended|full` filters out both offsec groups (line 251); board 24 does NOT weaken that decision"),
        GapFact(Gap.CVSS31_REAL_FORMULA, Status.PROVIDED,
            "cvss31() implements the real CVSS v3.1 ISS / Impact / Exploitability / scope-changed / round-up formula; the JVM check pins AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H = 9.8"),
        GapFact(Gap.JWT_ALG_NONE_DETECTION, Status.PROVIDED,
            "jwtInspect() decodes both segments, flags alg=none, empty signature, expired/not-yet-valid and missing iss/sub/aud/exp/iat claims"),
        GapFact(Gap.CSP_WEAKNESS_DETECTION, Status.PROVIDED,
            "cspAnalyse() flags unsafe-inline, unsafe-eval, wildcard source, cleartext source and missing default-src / object-src / base-uri (6 checks)"),
        GapFact(Gap.SECRET_SCAN_FIVE_FAMILIES, Status.PROVIDED,
            "secretScan()/redact() carry 5 credential families matching board 20's CrashLogRedactor shape, and never log the value"),
        GapFact(Gap.IOC_TEN_FAMILIES, Status.PROVIDED,
            "iocExtract() carries 10 indicator families (IPv4 IPv6 domain URL MD5 SHA1 SHA256 CVE email JA3) and caps results at 200 per family"),
        GapFact(Gap.REDACTED_NDJSON_ONLY, Status.PROVIDED,
            "every engine result and gateway decision is bounded NDJSON with value_logged/token_logged/target_logged/payload_logged = false and security_boundary = false"),
        GapFact(Gap.CI_VERIFIER_STRICT, Status.PROVIDED,
            "NEW scripts/verify_security_toolchain.py --strict scans the catalog, definitions, catalog registration, gateway deny paths and contract arithmetic; workflow audit job runs it and uploads security-toolchain.txt"),
        GapFact(Gap.DOCS_NEW_SECURITY_TOOLCHAIN, Status.PROVIDED,
            "NEW docs/security-toolchain.md (110 lines, 0 at HEAD) documents 16 domains, 48 tools, 3 backends, the authorisation model and the honest limits; docs/tools.md and docs/security.md gain board-24 sections"),
        GapFact(Gap.FULL_HISTORY_RETROSPECTIVE, Status.PROVIDED,
            "NEW 板块24_全历史回顾.md scans all 01..23 briefs, verification results, regression summaries and delivery manifests into one 24-board table — the user's requested review of the whole history"),

        GapFact(Gap.SANDBOX_OFFSEC_AVAILABILITY, Status.PARTIAL,
            "REAL WIRING: the 15 SANDBOX tools are declared in the shipped minis-sandbox catalogue (12 apt + 3 pip) and are now first-class agent tools via sec_offensive_run",
            residual = "the standard bootstrap still EXCLUDES both offsec groups; installing them needs the explicit `minis-sandbox install offsec offsec-py`, and this workspace has no PRoot/apt so ZERO of the 15 packages was actually installed or executed here",
            mitigation = "SecurityToolGateway returns the exact install command on an ALLOWED SANDBOX decision and NEEDS_INSTALL semantics; the verifier pins 12 apt + 3 pip + the exclusion rule; device-side `minis-sandbox status` is the real check"),
        GapFact(Gap.EXTERNAL_ENGINE_ADAPTERS, Status.PARTIAL,
            "REAL WIRING: 8 EXTERNAL engines (nuclei zaproxy trivy semgrep yara volatility3 metasploit wireshark) are registered with domain, tier and a structured adapter",
            residual = "none of them has an on-device backend; nuclei/ZAP/trivy/semgrep/YARA/Volatility/Metasploit/Wireshark have no apt package in the shipped catalogue and need a desktop host, an Actions runner or separate provisioning",
            mitigation = "EXTERNAL decisions fail closed with NEEDS_BACKEND + a provisioning hint; the verifier asserts that no EXTERNAL tool claims ALLOWED; this is declared as a gap, not as a working tool"),

        GapFact(Gap.REAL_NMAP_SQLMAP_EXECUTION, Status.ABSENT,
            "0 hits for an actual nmap / sqlmap / metasploit invocation in this workspace; only source-level registration and a real JVM check of the OFFLINE algorithms",
            residual = "no claim is made that any active scanner ran, found a host, or produced a finding",
            mitigation = "the JVM check compiles the 25 offline algorithms for real; active scanning remains a device-side, explicitly authorised action"),
        GapFact(Gap.ANDROID_KERNEL_PACKET_CAPTURE, Status.ABSENT,
            "0 hits for a raw packet-capture hook in the app; an unprivileged Android app cannot open an AF_PACKET socket",
            residual = "Wireshark / tcpdump / Suricata / Zeek class tools cannot be made directly usable inside this app",
            mitigation = "they are registered as EXTERNAL adapters; sec_network's transportAudit covers the achievable Android network-security-config checks instead"),
        GapFact(Gap.LIVE_THREAT_INTEL_FEED, Status.ABSENT,
            "0 hits for a TAXII / MISP / commercial feed client; the 25 offline tools are pure functions over caller-supplied text",
            residual = "no live IOC enrichment, reputation lookup or CVE feed sync",
            mitigation = "sec_threat_intel validates STIX 2.1 SDO types and sec_recon extracts IOCs locally; feed ingestion is a separate increment"),
        GapFact(Gap.MALWARE_SANDBOX_DETONATION, Status.ABSENT,
            "0 hits for an isolated sample-execution / detonation environment in the app",
            residual = "no dynamic malware behaviour analysis is possible on-device",
            mitigation = "sec_malware offers hash identification and literal YARA-style matching only; full YARA is an EXTERNAL adapter"),
        GapFact(Gap.HARDWARE_BACKED_KEY_ATTESTATION, Status.ABSENT,
            "0 hits for Android Keystore key attestation wiring in the security tool path",
            residual = "certificate / pinning checks are field-level audits, not hardware-backed proof",
            mitigation = "board 07's device-capability gaps remain declared; board 24 does not claim to close them"),
        GapFact(Gap.REAL_DEVICE_PENTEST_VALIDATION, Status.ABSENT,
            "0 hits for an instrumented authorised-target test, a share-sheet/pentest baseline or a real-device offsec install run",
            residual = "the 13 authorised engines are proven only by source assertions, a CI verifier and a real JVM check of the gate logic",
            mitigation = "the verifier pins 13 authorizedOnly names and 6 DENY reasons; real-device validation is left to the account-side Actions run after the atomic commit"),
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
            "single_github_flavour", "fail_closed_release_signing",
            "public_dev_key_isolation", "monotonic_version_code",
            "target_sdk_36", "min_sdk_26", "sixteen_kb_elf_gate",
            "rolling_prerelease_link", "no_store_listing_decision",
            "no_in_app_updater_decision", "install_surface_guard_test",
            "distribution_doc_truthful", "roadmap_explicitly_not_planned",
            "changelog_version_consistency", "no_install_permission",
            "no_installer_session_api", "apk_preview_not_install",
            "package_source_read_only", "residue_cleanup_complete",
            "dead_resource_scan", "build_config_channel_removed",
            "changelog_stale_entry_rewritten",
            "three_update_error_keys_removed", "two_config_labels_removed",
            "network_route_copy_rewritten", "surface_test_extended",
            "four_preserved_classes_documented",
            "sixteen_kb_gate_on_real_apk", "latest_build_prerelease_link",
            "release_signing_fail_closed", "changelog_entry_per_release",
            "signing_doc_published", "unit_tests_in_ci",
            "strict_source_audit_in_ci", "eval_scorecard_in_ci",
            "sha256sums_asset_manifest_gap", "anonymous_download_recheck_gap",
            "signer_cert_digest_gap", "signing_key_rotation_lineage_gap",
            "v3_lineage_gap", "real_device_overinstall_gap",
            "downgrade_install_test_gap", "signature_mismatch_test_gap",
            "dead_resource_ci_gap", "release_checklist_automation_gap",
            "r8_full_mode_gap", "baseline_profile_gap",
            "apk_size_budget_gap", "staged_rollout_gap", "rollback_plan_gap",
            "shared_crash_redaction_rules", "shared_config_audit_redaction",
            "i18n_coverage_ci_gate", "share_clipdata_ci_gate",
            // The one new derived control
            "security_toolchain_ci_gate",
        )
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No text, path, key or target. */
    fun line(modelId: String = ""): String = buildString(1120) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(modelId.take(96)).append('"')
        }
        append(",\"board_count\":").append(BOARD_COUNT)
        append(",\"security_toolchain_doc_lines\":").append(SECURITY_TOOLCHAIN_DOC_LINES)
        append(",\"security_toolchain_doc_lines_at_head\":").append(SECURITY_TOOLCHAIN_DOC_LINES_AT_HEAD)
        append(",\"toolcatalog_rows_before\":").append(TOOLCATALOG_ROWS_BEFORE)
        append(",\"toolcatalog_rows_after\":").append(TOOLCATALOG_ROWS_AFTER)
        append(",\"toolcatalog_categories_before\":").append(TOOLCATALOG_CATEGORIES_BEFORE)
        append(",\"toolcatalog_categories_after\":").append(TOOLCATALOG_CATEGORIES_AFTER)
        append(",\"agent_tools\":").append(AGENT_TOOLS)
        append(",\"inventory_tools\":").append(INVENTORY_TOOLS)
        append(",\"domains\":").append(DOMAINS)
        append(",\"on_device_tools\":").append(ON_DEVICE_TOOLS)
        append(",\"sandbox_tools\":").append(SANDBOX_TOOLS)
        append(",\"external_tools\":").append(EXTERNAL_TOOLS)
        append(",\"authorized_only\":").append(AUTHORIZED_ONLY)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(absent().joinToString(",") { it.name.lowercase() }).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(gates.joinToString(",")).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }
}
