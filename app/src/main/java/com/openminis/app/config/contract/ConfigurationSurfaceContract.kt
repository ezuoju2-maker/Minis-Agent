package com.openminis.app.config.contract

/**
 * Machine-readable capability contract for the CONFIG SYSTEM
 * (user-sequence board 21 / board21-1).
 *
 * Boards 08..20 declared 17 / 18 / 19 / 20 / 21 / 22 / 23 / 24 / 25 / 26 /
 * 27 / 28 / 29 capabilities (9..21 PROVIDED, 2 PARTIAL, 6 ABSENT). Board 21
 * declares **30 (22/2/6)** and `requiredGates()` grows from 51 to **52**
 * (the new gate is `shared_config_audit_redaction`).
 *
 * SCOPE LINE: Board 20 owns the evidence a running app leaves behind
 * (structured logs, correlation ids, span trees, crash / ANR / tombstone
 * reports, environment self-checks, performance probes) and, specifically,
 * whether every one of those writers redacts before a user can share a file.
 * Board 21 owns **how a setting is described, resolved, validated, confirmed,
 * written, audited and reverted**. The overlap is deliberate: board 20 found
 * one unredacted crash writer in `filesDir/logs/`; board 21 finds the same
 * shape in `config_audit` — four audit writers, one masked. Board 21 does NOT
 * add a metrics pipeline, a remote config receiver, an encryption layer or a
 * new probe.
 *
 * NUMBERING: like boards 14..20, `docs/` has no `board 21` label (0 hits), so
 * this round adds no collision. Historical ones remain and are NOT renamed:
 * `docs/roadmap.md` + `docs/sandbox-execution.md` use `board 13` for sandbox
 * runtime audit, `docs/mcp.md` + `docs/security.md` use `board 12` for MCP
 * isolation, `docs/security.md` has four `(board 04)` sections,
 * `docs/observability.md` has "Audit chain (board 04)", `docs/i18n.md` uses
 * board 15, `docs/agent-loop.md` board 16, `docs/permissions.md` `board17-1`,
 * `docs/architecture.md` carries board 13 / 14 / 18 sections, the remote
 * `main` commit message says `(board 13)`, `docs/distribution.md` uses
 * `board19-1` and `docs/observability.md` uses `board20-1`. This board uses
 * `board21-1`.
 *
 * DOCUMENT BASELINE (tenth direction: a NEW document plus three file kinds):
 *  - `docs/config.md` did not exist in HEAD and does not exist locally →
 *    created from scratch (the same move as board 09's `docs/skills.md` and
 *    board 10's `docs/memory.md`);
 *  - `ConfigBridge.kt`, `ConfigSchema.kt`, `ConfigValue.kt`,
 *    `ConfigAuditLog.kt` and the other 28+14 config package files are
 *    **byte-identical to HEAD** → edited in place, never re-exported;
 *  - `docs/observability.md` (294 local lines), `docs/permissions.md` (421),
 *    `docs/architecture.md` (461), `docs/security.md` (423),
 *    `AndroidManifest.xml` (392) and `ChatViewModel.kt` (14 170) carry all
 *    earlier accumulated edits → only appended to / wired;
 *  - all 14 `app/src/test/java/.../config/` test files are **HEAD-only** in
 *    the sparse checkout → board 21 adds three NEW test files and asserts the
 *    existing contracts by reading HEAD, without materialising or editing
 *    any of them.
 *
 * The 2 PARTIAL rows are the two directions this board improves without
 * claiming completion: audit redaction gains a real behaviour change (all
 * four writers now share one boundary), but `SECRET_KEYS` is still a
 * five-name case-sensitive allow-list; validation gains a real fail-closed
 * fix, but the five config sources still have no published precedence table
 * and no atomic writes.
 *
 * The 6 ABSENT rows are repo-wide zero hits verified against the current
 * worktree (kt / xml / gradle / md / yml, comments excluded).
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object ConfigurationSurfaceContract {

    const val TAG = "configuration-surface"
    const val POLICY_VERSION = "board21-1"
    const val CONFIG_DOC_LINES_AT_HEAD = 0
    const val CONFIG_DOC_LINES_SHIPPED = 166
    const val AUDIT_WRITERS = 4
    const val SECRET_KEY_COUNT = 5
    const val LEAK_SURFACES = 3
    const val CONFIG_SOURCES = 5
    const val SCHEMA_KINDS = 9
    const val REGISTERED_ITEMS = 58
    const val CONFIG_TEST_FILES = 14
    const val PROVIDED_COUNT = 22
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        TYPED_SCHEMA, DECLARATIVE_FIELDS, COLLECTIONS, UNKNOWN_PATH_STRICT,
        VALIDATION_PIPELINE, ACCESS_CONTROL, RISK_AND_AUTO_APPLY,
        CONFIRMATION_GATE, AUDIT_LOG, AUDIT_UI, SECRET_REDACTION,
        READABLE_RENDERER, READABLE_LEAK_TESTS, CLI_BRIDGE,
        PERMISSION_STORE, ENV_VAR_ISOLATION, PREFS_FIELDS,
        NETWORK_CONFIG_FIELDS, PROVIDER_MODEL_COLLECTIONS,
        CONFIG_WRITE_WARNINGS, ACCUMULATED_BOARD20_CONTRACT,
        SHARED_AUDIT_REDACTION_FIXED,
        AUDIT_REDACTION_KEY_COVERAGE, CONFIG_SOURCE_PRECEDENCE,
        CONFIG_AUDIT_INTEGRITY_CHAIN, CONFIG_SCHEMA_VERSION_DRIFT_GATE,
        ATOMIC_CONFIG_WRITE_FSYNC, CONFIG_SECRET_KEY_CI_GATE,
        CONFIG_INJECTION_EVAL, REAL_DEVICE_CONFIG_REGRESSION,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.TYPED_SCHEMA, Status.PROVIDED,
            "config/ConfigSchema.kt: sealed Bool / Int(min,max) / Double(min,max) / Str(maxLength,regex) / StrEnum(cases) / Path / Optional / Array / Json with nine validate() branches and helpDescription [citation:1][citation:11]"),
        GapFact(Gap.DECLARATIVE_FIELDS, Status.PROVIDED,
            "config/ConfigField.kt: one interface (path, displayName, description, valueSchema, access, risk, revertable, autoApply, readable, normalize, validate, read, write); ConfigBuiltins registers 58 items into ConfigRegistry"),
        GapFact(Gap.COLLECTIONS, Status.PROVIDED,
            "config/collections/ has 7 collections (EnvVars, Groups, Models, Providers, Proxies, SubAgents, ThinkingRules) with childIds()/fields(forId)/add/remove, addable/removable flags and addPayloadSchema"),
        GapFact(Gap.UNKNOWN_PATH_STRICT, Status.PROVIDED,
            "ConfigRegistry.resolveField() + explainUnknownPath() + ConfigError.UnknownPath: a typo gets an actionable 'No topic / Unknown field / names an entry, not a field' reply rather than being silently dropped [citation:8]"),
        GapFact(Gap.VALIDATION_PIPELINE, Status.PROVIDED,
            "ConfigBridge.performWriteBatch() runs normalize → field.valueSchema.validate(it) → field.validate(it) in that order, and NetworkConfigFieldsTest pins the ordering"),
        GapFact(Gap.ACCESS_CONTROL, Status.PROVIDED,
            "ConfigAccess.HIDDEN / READONLY / READWRITE; HIDDEN fields never reach minis-config and READWRITE is required before a write (9 HIDDEN / 4 READONLY / 12 READWRITE literals)"),
        GapFact(Gap.RISK_AND_AUTO_APPLY, Status.PROVIDED,
            "ConfigRisk.NORMAL / SENSITIVE / DESTRUCTIVE (31 / 46 / 3 literals), PendingConfigChangeItem carries risk, and autoApply skips the confirmation card only when every resolved row is low-risk"),
        GapFact(Gap.CONFIRMATION_GATE, Status.PROVIDED,
            "config/confirm/ConfigConfirmationGate.kt: Mutex + ArrayDeque queue + 120 s timeout + suspendCoroutine + background notifier dedup + cancelNotification; ConfigConfirmationGateNotifyTest pins it"),
        GapFact(Gap.AUDIT_LOG, Status.PROVIDED,
            "config/audit/ConfigAuditLog.kt: 13-column SQLite table, @Synchronized append() in beginTransactionNonExclusive, 1 000-row cap, 3 indexes, revision StateFlow, onOpen() readable-column migration, 4 statuses, revertOf/caption/readable"),
        GapFact(Gap.AUDIT_UI, Status.PROVIDED,
            "ui/settings/ConfigAuditScreen.kt + ConfigAuditDetailScreen.kt + ConfigConfirmDialog.kt render the readable summary and displayJSON(old/new), with a revert action that writes a compensating entry"),
        GapFact(Gap.SECRET_REDACTION, Status.PROVIDED,
            "ConfigValue.SECRET_KEYS = apiKey / oauthToken / manualOAuthToken / password / authKey; redactingSecrets() masks object values (skipping $$ env references), ConfigBridge.maskScalarSecret() masks scalar leaf fields, RedactedConfigValue wraps both; NetworkConfigFieldsTest pins it [citation:3]"),
        GapFact(Gap.READABLE_RENDERER, Status.PROVIDED,
            "config/readable/ConfigReadableRenderer.kt + ConfigReadable.kt + ConfigReadableStrings.kt (232 label mappings): forFieldWrite / forCollectionAdd / forCollectionRemove, validateRegistry() on a daemon thread at ConfigRegistry.init()"),
        GapFact(Gap.READABLE_LEAK_TESTS, Status.PROVIDED,
            "config/readable/ConfigReadableLeakTest.kt (4 @Test) pins the CLI audit dict allow-list, asserts no bridge response carries readable text, that all four audit rows carry a description, and that descriptions are rendered before the dialog"),
        GapFact(Gap.CLI_BRIDGE, Status.PROVIDED,
            "config/ConfigBridge.kt (836 lines): list-topics / fieldsForTopic / readField / writeFields / performWriteBatch / auditList / auditGet / auditRevert / unavailableErrorEnvelope / disabledErrorEnvelope, with .append and .remove verbs"),
        GapFact(Gap.PERMISSION_STORE, Status.PROVIDED,
            "config/MinisConfigPermissionStore.kt: opt-out minis-config switch, default enabled, MutableStateFlow, init-once SharedPreferences backing; disabledErrorEnvelope() returns a typed permission_denied"),
        GapFact(Gap.ENV_VAR_ISOLATION, Status.PROVIDED,
            "EnvVarRepository / EnvVarStateStore / EnvVarPrivacyStore / EnvVarRedactor / collections/EnvVarsCollection: secrets are referenced as \$\$NAME rather than stored in config documents, with privacy-mode masking and a system-reminder [citation:7]"),
        GapFact(Gap.PREFS_FIELDS, Status.PROVIDED,
            "config/fields/PrefsFields.kt: 17 PrefsBoolField + PrefsStringField + PrefsEnumField, path-to-key binding covered by ChatConfigPrefsBindingTest / BackgroundConfigPrefsBindingTest / ConfigCoverageBindingTest"),
        GapFact(Gap.NETWORK_CONFIG_FIELDS, Status.PROVIDED,
            "config/fields/NetworkConfigFields.kt + ContainerDnsFields.kt + ClosureField.kt: direct / tailscale / proxy:P route validation, DNS resolution, NetworkConfigFieldsTest (6 @Test) and ContainerDnsConfigTest (12 @Test)"),
        GapFact(Gap.PROVIDER_MODEL_COLLECTIONS, Status.PROVIDED,
            "ProvidersCollection.kt (420 lines) + ModelsCollection.kt (516) + data/db/ProviderConfigDao / ProviderConfigMapping / ProviderConfigMetaEntity: Room-backed provider and model config with legacy dotted-segment round-trip tests"),
        GapFact(Gap.CONFIG_WRITE_WARNINGS, Status.PROVIDED,
            "config/ConfigWriteWarnings.kt: ThreadLocal collector with nesting-safe previous-state restore, surfaced as a distinct() warnings array on the write response"),
        GapFact(Gap.ACCUMULATED_BOARD20_CONTRACT, Status.PROVIDED,
            "diagnostics/contract/DiagnosticsSurfaceContract.kt still declares 29 capabilities (21 PROVIDED / 2 PARTIAL / 6 ABSENT) with 51 requiredGates(); boards 08-19 contracts keep their 17..28 counts and policy_version strings; ChatViewModel still emits all thirteen accumulated contract lines"),
        GapFact(Gap.SHARED_AUDIT_REDACTION_FIXED, Status.PROVIDED,
            "board 21: ConfigBridge adds auditSafe / auditNewOf / auditOldOf as the ONE boundary; TIMEOUT, batch REJECTED, per-row REJECTED and the APPLIED initial/snapshot values now use it, so a cancelled key, the previous key and a REMOVED provider's credentials no longer land in cleartext in config_audit"),

        GapFact(Gap.AUDIT_REDACTION_KEY_COVERAGE, Status.PARTIAL,
            "board 21 REALLY closes three leak surfaces across four audit writers and adds three pure-JVM guard objects plus three test files; ConfigAuditRedactionGuard.shipped() is BOUNDARY_PARTIAL while beforeFix() is LEAK_PATH_DETECTED",
            residual = "ConfigValue.SECRET_KEYS is a case-sensitive allow-list of exactly five leaf names; a future field named token / secret / client_secret / access_token / authorization / private_key would pass through unmasked, and ConfigSchema.Json.validate() is a no-op so arbitrary JSON payloads are never inspected",
            mitigation = "ConfigAuditRedactionGuard.audit() pins 4 writers / 3 leak surfaces / 5 keys / 1 previously-masked writer; the new source-contract test asserts all four ConfigAuditEntry rows call auditOldOf/auditNewOf and that the REMOVE snapshot goes through auditSafe"),
        GapFact(Gap.CONFIG_SOURCE_PRECEDENCE, Status.PARTIAL,
            "the repo has real boundaries: strict unknown-path rejection, a nine-kind typed schema, a three-step validation pipeline (now fail-closed), 3 access levels and 3 risk levels across 58 registered items",
            residual = "five sources (builtin default / SharedPreferences / Room / $$ env reference / CLI write) have no published precedence chain; there is no schema version or sha256 drift fingerprint [citation:5]; every write uses SharedPreferences.edit().apply() with no temp+rename or fsync, and a process killed between the StateFlow update and the disk flush can lose a permission change [citation:9]",
            mitigation = "ConfigSourcePrecedenceGuard.shipped() returns PRECEDENCE_IMPLICIT (DEGRADED, shippable), beforeFix() returns SOURCE_LOST (BLOCKED) when validation was fail-open, and withExplicitPrecedence() returns PRECEDENCE_EXPLICIT; audit() pins 0 atomic writes"),

        GapFact(Gap.CONFIG_AUDIT_INTEGRITY_CHAIN, Status.ABSENT,
            "0 hits for a hash chain, sequence continuity or detached anchor on config_audit; board 04's observability/AuditChain (prev_hash / seq / resume / heartbeat / verify) is wired to installEventSink() and events.jsonl ONLY",
            residual = "clearAll(), markReverted(), CONFLICT_REPLACE, the 1 000-row rolling DELETE, an empty onUpgrade() and the absence of a chain mean the log answers 'who changed a setting' but not 'was this record edited afterwards' [citation:4]",
            mitigation = "recorded as a Known gap in docs/observability.md since board 04 and as an ABSENT row in boards 20-21; ConfigIntegrityGuard.audit() pins all 6 mutable surfaces, 13 columns and 5 verifier checks"),
        GapFact(Gap.CONFIG_SCHEMA_VERSION_DRIFT_GATE, Status.ABSENT,
            "0 hits for a config schema version, sha256(schema_json) fingerprint or a CI diff that compares the registered field set between two commits [citation:5]",
            residual = "adding, renaming or removing a field is only caught by JVM unit tests that happen to bind that path; an unintended structural drift ships silently",
            mitigation = "ConfigurationSurfaceContract pins REGISTERED_ITEMS = 58 and the new wiring test asserts ConfigBuiltins still registers into ConfigRegistry; a real drift gate remains a separate increment"),
        GapFact(Gap.ATOMIC_CONFIG_WRITE_FSYNC, Status.ABSENT,
            "0 hits for temp+rename, FileChannel.force / fsync or renameat2 in any config writer; PrefsStringField.write() and MinisConfigPermissionStore.setEnabled() both use edit().apply() [citation:9]",
            residual = "config writes are atomic only at the SQLite audit layer; the preference layer can be torn or lost across a process kill, and the StateFlow can disagree with disk",
            mitigation = "ConfigSourcePrecedenceGuard.audit() records atomic_writes = 0 rather than implying a guarantee; DataStore-style transactional edits are a separate increment [citation:1][citation:11]"),
        GapFact(Gap.CONFIG_SECRET_KEY_CI_GATE, Status.ABSENT,
            "0 hits for a CI step that enumerates every ConfigField with risk = SENSITIVE and asserts its leaf name is in ConfigValue.SECRET_KEYS; board 21 fixed the four writers but not the coverage rule",
            residual = "the next sensitive field can reintroduce the same cleartext-audit leak with no gate failing, exactly as the board-20 exit-info writer did",
            mitigation = "ConfigAuditRedactionGuard.audit() makes the five-key allow-list machine-readable and the new test pins the four redacted writers; a scanner over all registered fields is left explicit"),
        GapFact(Gap.CONFIG_INJECTION_EVAL, Status.ABSENT,
            "0 hits for an eval fixture that feeds a hostile value through a config field into an agent-visible readable description; ConfigReadableLeakTest proves the readable text never leaves in a bridge response, but there is no adversarial dataset [citation:10]",
            residual = "config values such as a model name, proxy caption or collection label are rendered as natural-language descriptions; a value engineered as an instruction has no measured resistance, even though the bridge response is clean",
            mitigation = "config values are wrapped through RedactedConfigValue and the readable text is excluded from every bridge response (pinned by ConfigReadableLeakTest); an eval set is a separate increment"),
        GapFact(Gap.REAL_DEVICE_CONFIG_REGRESSION, Status.ABSENT,
            "0 hits for an instrumented test that writes a config value, kills the process and re-reads it, or that verifies the confirmation dialog / audit screen on a real device; CI runs JVM unit tests and a static audit only",
            residual = "the apply() durability window, the 120 s confirm timeout, the background notifier and the ConfigAuditScreen rendering are proven only by JVM tests and source contracts",
            mitigation = "all three guards emit bounded NDJSON verdicts and the verification script asserts the wiring on source; real-device validation is left to the account-side Actions run"),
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
            "shared_crash_redaction_rules",
            // The one new derived control
            "shared_config_audit_redaction",
        )
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No key, value, path or secret. */
    fun line(modelId: String = ""): String = buildString(940) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(96))).append('"')
        }
        append(",\"config_doc_lines\":").append(CONFIG_DOC_LINES_SHIPPED)
        append(",\"config_doc_lines_at_head\":").append(CONFIG_DOC_LINES_AT_HEAD)
        append(",\"audit_writers\":").append(AUDIT_WRITERS)
        append(",\"secret_keys\":").append(SECRET_KEY_COUNT)
        append(",\"leak_surfaces\":").append(LEAK_SURFACES)
        append(",\"config_sources\":").append(CONFIG_SOURCES)
        append(",\"schema_kinds\":").append(SCHEMA_KINDS)
        append(",\"registered_items\":").append(REGISTERED_ITEMS)
        append(",\"config_test_files\":").append(CONFIG_TEST_FILES)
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
