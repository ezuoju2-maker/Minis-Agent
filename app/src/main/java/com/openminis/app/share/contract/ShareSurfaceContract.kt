package com.openminis.app.share.contract

/**
 * Machine-readable capability contract for SHARING / EXPORT
 * (user-sequence board 23 / board23-1).
 *
 * Boards 08..22 declared 17 / 18 / 19 / 20 / 21 / 22 / 23 / 24 / 25 / 26 /
 * 27 / 28 / 29 / 30 / 31 capabilities (9..23 PROVIDED, 2 PARTIAL, 6 ABSENT).
 * Declares **32 (24/2/6)** and `requiredGates()` grows from 53 to
 * **54** (the new gate is `share_clipdata_ci_gate`).
 *
 * SCOPE LINE: board 18 owns backup/migration packages, board 19 owns update
 * residue, board 20 owns diagnostics redaction, board 21 owns configuration,
 * board 22 owns i18n resource coverage. Board 23 owns the SHARE SURFACE:
 * inbound `ACTION_SEND` / `ACTION_SEND_MULTIPLE` / `ACTION_VIEW`, staging,
 * pending-share handoff, chat/session export, clipboard copy and the outbound
 * `FileProvider` + `Intent.createChooser` path. Board 07 explicitly logged
 * `EXTRA_IS_SENSITIVE` as one of its eight ABSENT device capabilities; board
 * 23 closes that one for real. Board 20/21 fixed two of the three log writers
 * into `filesDir/logs/`; board 23 fixes the third (inbound share text).
 *
 * NUMBERING: like boards 14..22, `docs/` has no `board 23` label (0 hits), so
 * this round adds no collision. Historical ones remain and are NOT renamed:
 * `docs/roadmap.md` + `docs/sandbox-execution.md` use `board 13`,
 * `docs/mcp.md` + `docs/security.md` use `board 12`, `docs/security.md` has
 * four `(board 04)` sections, `docs/observability.md` has
 * "Audit chain (board 04)", `docs/i18n.md` uses `board15-1` and `board22-1`,
 * `docs/agent-loop.md` board 16, `docs/permissions.md` `board17-1`,
 * `docs/architecture.md` board 13 / 14 / 18, `docs/distribution.md`
 * `board19-1`, `docs/observability.md` `board20-1`, `docs/config.md`
 * `board21-1`, and the remote `main` commit message says `(board 13)`.
 * This board uses `board23-1`.
 *
 * DOCUMENT BASELINE (twelfth direction: a WHOLE UNTOUCHED MODULE + NEW doc):
 *  - All 8 `share/` Kotlin files and all 11 `ui/chat/share/` Kotlin files were
 *    byte-identical to HEAD before board 23 — an entire module that boards
 *    01..22 never edited. `docs/sharing.md` did not exist in HEAD or locally.
 *  - `app/src/main/res/xml/file_provider_paths.xml` was HEAD-only in the
 *    sparse checkout → exported byte-for-byte (16 lines, 11 path elements),
 *    content deliberately UNCHANGED (mounted folders are a first-class
 *    feature guarded by `MountedFileProviderRootTest`).
 *  - `scripts/verify_share_clipdata.py` is NEW (HEAD has no such file).
 *  - `.github/workflows/android.yml` carries board 22's accumulated CI gate →
 *    one more `audit` step plus one artifact path entry.
 *  - `ChatViewModel.kt` carries boards 1..22 → only wired.
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object ShareSurfaceContract {

    const val TAG = "share-surface"
    const val POLICY_VERSION = "board23-1"
    const val SHARING_DOC_LINES = 99
    const val SHARING_DOC_LINES_AT_HEAD = 0
    const val SHARE_MAIN_FILES = 8
    const val CHAT_SHARE_UI_FILES = 11
    const val SHARE_MODULE_FILES = 19
    const val CHOOSER_STREAM_SITES = 13
    const val CLIPDATA_MISSING_AFTER = 11
    const val INGRESS_PATTERN_FAMILIES = 11
    const val SENSITIVE_DIRS = 7
    const val PATH_ELEMENTS = 11
    const val PROVIDED_COUNT = 24
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        SHARE_RECEIVER_ACTIONS, EXPORTED_RECEIVER_DECLARATION,
        STAGING_QUOTA, ATOMIC_STAGING, UUID_NAMES, MIME_EXTENSION_GUESS,
        PROVIDER_JSON_IMPORT_DIALOG, HANDOFF_PRIMARY_FALLBACK,
        BUFFER_TTL_AND_MERGE, SESSION_ADDRESSING, PENDING_SHARE_WIRE_FORMAT,
        FILESHARING_SINGLE_ENTRY, FILE_NAME_SANITISATION,
        FILEPROVIDER_NOT_EXPORTED, CHAT_EXPORT_FORMATS, PNG_WRITER_NO_METADATA,
        EXPORT_TOOL_OUTPUT_CAP, MARKDOWN_CLIPBOARD_THREE_MODES,
        LOG_MANAGEMENT_CLIPDATA_EXAMPLE, BOARD22_I18N_CONTRACT,
        BOARD21_CONFIG_CONTRACT, SHARE_INGRESS_POLICY,
        SHARE_LOG_REDACTION, SHARE_CI_VERIFIER,
        FILEPROVIDER_PATH_SCOPE, SHARE_CLIPDATA_COVERAGE,
        EXTERNAL_CONTENT_ON_SHARE_TEXT, PSEUDO_SEND_ORIGIN_ATTESTATION,
        SHARE_TARGET_ALLOWLIST, SENSITIVE_EXPORT_CONFIRMATION,
        SHARE_SCREENSHOT_BASELINE, SHARE_EGRESS_DLP,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.SHARE_RECEIVER_ACTIONS, Status.PROVIDED,
            "ShareReceiverActivity handles ACTION_SEND, ACTION_SEND_MULTIPLE and ACTION_VIEW (315 lines), with unhandled actions logged and ignored"),
        GapFact(Gap.EXPORTED_RECEIVER_DECLARATION, Status.PROVIDED,
            "AndroidManifest declares android:exported=\"true\" with three intent-filters (SEND, SEND_MULTIPLE, VIEW) and mimeType=\"*/*\""),
        GapFact(Gap.STAGING_QUOTA, Status.PROVIDED,
            "256 MB per file, 1 GB staging total, 64 MB free headroom; the real cap is enforced while streaming, not from advisory SIZE metadata"),
        GapFact(Gap.ATOMIC_STAGING, Status.PROVIDED,
            "writes to <name>.part then renameTo(dest), deletes both on failure, and pruneOldest() reclaims by lastModified"),
        GapFact(Gap.UUID_NAMES, Status.PROVIDED,
            "shortId() = UUID.randomUUID().take(8) prevents collision / overwrite of staged inbound files"),
        GapFact(Gap.MIME_EXTENSION_GUESS, Status.PROVIDED,
            "guessExtension() uses MimeTypeMap then uri.lastPathSegment with a 1..6 char suffix bound"),
        GapFact(Gap.PROVIDER_JSON_IMPORT_DIALOG, Status.PROVIDED,
            "providerExportJsonOrNull() requires providerType + credentialType + models, caps at 1 MB, and offers import / attach / cancel"),
        GapFact(Gap.HANDOFF_PRIMARY_FALLBACK, Status.PROVIDED,
            "ShareHandoffPolicy.handOff() tries CLEAR_TOP primary, then NEW_TASK-only fallback, reports both failures via onError"),
        GapFact(Gap.BUFFER_TTL_AND_MERGE, Status.PROVIDED,
            "ShareCoordinator buffers 5 min (300 000 ms), merges by (kind,value) with a 50-item cap, and discards stale pending shares on launch"),
        GapFact(Gap.SESSION_ADDRESSING, Status.PROVIDED,
            "addressTo(sessionId) / consumeBuffer(sessionId) bind a buffered share to exactly one session and expire it with a toast"),
        GapFact(Gap.PENDING_SHARE_WIRE_FORMAT, Status.PROVIDED,
            "PendingShare serialises kind.wire + value + timestamp to JSON and rejects empty values / unknown kinds on decode"),
        GapFact(Gap.FILESHARING_SINGLE_ENTRY, Status.PROVIDED,
            "FileSharing.uriFor() is the single FileProvider.getUriForFile entry and falls back to copying into cacheDir/share on IllegalArgumentException"),
        GapFact(Gap.FILE_NAME_SANITISATION, Status.PROVIDED,
            "copyIntoShareCache() replaces every non [A-Za-z0-9._-] with '_' and truncates to 80 chars before writing"),
        GapFact(Gap.FILEPROVIDER_NOT_EXPORTED, Status.PROVIDED,
            "manifest declares androidx.core.content.FileProvider with android:exported=\"false\" and android:grantUriPermissions=\"true\" [citation:1][citation:2]"),
        GapFact(Gap.CHAT_EXPORT_FORMATS, Status.PROVIDED,
            "ChatExporter / SessionExporter produce zip with session.json, JSON or TXT bodies; ChatSharePreviewScreen offers PNG and PDF"),
        GapFact(Gap.PNG_WRITER_NO_METADATA, Status.PROVIDED,
            "ChatSharePngWriter emits ONLY IHDR / IDAT / IEND chunks — zero tEXt, tIME, pHYs or eXIf metadata, so a shared screenshot carries no device/time stamp [citation:8][citation:18]"),
        GapFact(Gap.EXPORT_TOOL_OUTPUT_CAP, Status.PROVIDED,
            "SessionExporter truncates tool output with SafeText.takeCodePoints(TOOL_OUTPUT_MAX) and replaces media parts with a neutral note"),
        GapFact(Gap.MARKDOWN_CLIPBOARD_THREE_MODES, Status.PROVIDED,
            "MarkdownClipboard.copyPlain / copyMarkdown / copyRichText with markdownToPlainText and markdownToHtml converters"),
        GapFact(Gap.LOG_MANAGEMENT_CLIPDATA_EXAMPLE, Status.PROVIDED,
            "LogManagementScreen.kt:502 is the only pre-board-23 site that sets clipData = ClipData.newRawUri(file.name, uri) before createChooser [citation:11]"),
        GapFact(Gap.BOARD22_I18N_CONTRACT, Status.PROVIDED,
            "i18n/contract/I18nSurfaceContract.kt still declares 31 capabilities (23/2/6) with 53 requiredGates(); docs/i18n.md stays at 200 lines"),
        GapFact(Gap.BOARD21_CONFIG_CONTRACT, Status.PROVIDED,
            "config/contract/ConfigurationSurfaceContract.kt still declares 30 capabilities (22/2/6) with 52 requiredGates(); boards 08-20 keep their 17..29 counts"),
        GapFact(Gap.SHARE_INGRESS_POLICY, Status.PROVIDED,
            "NEW ShareIngressPolicy: 6 injection + 5 credential regex families, three states CLEAN/SUSPICIOUS/INJECTION, bounded redacted NDJSON, wrap recommendation without rewriting the composer"),
        GapFact(Gap.SHARE_LOG_REDACTION, Status.PROVIDED,
            "REAL FIX: ShareCoordinator.logBufferState() no longer writes item.value.take(100); it emits length + family + verdict only. ShareReceiverActivity no longer logs the raw ACTION_VIEW uri. This is the third log writer into filesDir/logs/, after board 20's ExitInfoCollector and board 21's ConfigBridge"),
        GapFact(Gap.SHARE_CI_VERIFIER, Status.PROVIDED,
            "NEW scripts/verify_share_clipdata.py parses main Kotlin sources, reports the 13 EXTRA_STREAM chooser sites and fails --strict on any NEW site without clipData; .github/workflows/android.yml audit job runs it and uploads share-clipdata.txt"),

        GapFact(Gap.FILEPROVIDER_PATH_SCOPE, Status.PARTIAL,
            "REAL FIX: FileSharing.uriFor() now consults SharePathPolicy and copies any file under 7 sensitive dirs (logs, minis-sessions, minis-global, Backups, updates, ubuntu-rootfs, rpc-attachments) into cacheDir/share before granting a URI — the behaviour its own KDoc already promised",
            residual = "file_provider_paths.xml is deliberately UNCHANGED: it still has 1 <root-path path=\"storage/\"> (Android explicitly discourages root-path [citation:2][citation:12]) and still lists 6 sensitive <files-path> entries. Deleting them would break mounted-folder / SD-card sharing guarded by MountedFileProviderRootTest",
            mitigation = "SharePathPolicy.audit() pins 11 path elements / 1 root-path / 7 sensitive dirs; the copy-on-grant rule closes the practical oversharing path without removing the feature; the XML is exported byte-for-byte so the audit is reproducible"),
        GapFact(Gap.SHARE_CLIPDATA_COVERAGE, Status.PARTIAL,
            "REAL FIX: FileSharing.attachStream() sets clipData = ClipData.newRawUri + EXTRA_STREAM + FLAG_GRANT_READ_URI_PERMISSION, and ChatSharePreviewScreen now uses it; a CI verifier blocks regressions [citation:11]",
            residual = "of 13 EXTRA_STREAM chooser sites, 1 was already covered, 1 is wired by board 23, and 11 legacy sites (CrashFrequencyDetector, LargeContentGuard, FullscreenImageViewer, InlineMediaPlayer, FilePreviewScreen, 2x SessionListScreen, MCPIntegrationsScreen, SkillsManagementScreen, BackupAndRestoreScreen, WebAppActivity) still lack clipData; they were NOT rewritten because each needs a real Kotlin build to verify",
            mitigation = "verify_share_clipdata.py --strict pins the known 11 and fails only when the count grows; SharePathPolicy.audit() pins 13 / 1 / 12 / 1 / 11"),

        GapFact(Gap.EXTERNAL_CONTENT_ON_SHARE_TEXT, Status.ABSENT,
            "0 hits for UntrustedContent.wrap / <external_content anywhere on the share-ingress path: ChatScreen.kt:537-543 pastes PendingShare.Item.Kind.INLINE_TEXT straight into the composer via setInputText(draft), so it becomes a USER-ROLE message [citation:9][citation:19]",
            residual = "an app can share instruction-shaped text that the model treats as the user's own instruction (on-device 'man in the prompt'); the repo's own UntrustedContent.looksLikeInjection() exists but is never called here",
            mitigation = "ShareIngressPolicy detects the 6 injection families and emits a bounded verdict line with wrapRecommended=true; board 23 deliberately does NOT silently rewrite the composer because users share text intending the model to act on it — a UI confirmation is the correct next increment"),
        GapFact(Gap.PSEUDO_SEND_ORIGIN_ATTESTATION, Status.ABSENT,
            "0 hits for calling-package / referrer attestation on ACTION_SEND; Android does not give a reliable originating package to an exported SEND receiver",
            residual = "the app cannot distinguish a user-initiated share from one injected by another installed app",
            mitigation = "ShareIngressPolicy treats ALL inbound text as untrusted data and keeps text out of logs; app-level sender identity remains a platform limitation"),
        GapFact(Gap.SHARE_TARGET_ALLOWLIST, Status.ABSENT,
            "0 hits for Intent.setPackage / a target allowlist before createChooser; all 13 sites open the full system share sheet",
            residual = "exported chat sessions, backups and diagnostic logs can be handed to any installed app the user picks, with no egress label or DLP check",
            mitigation = "FileSharing.attachStream() grants only FLAG_GRANT_READ_URI_PERMISSION (never write) on a single content URI [citation:2]; content classification is a separate increment"),
        GapFact(Gap.SENSITIVE_EXPORT_CONFIRMATION, Status.ABSENT,
            "0 hits for a credential/secret pre-flight before ChatExporter / SessionExporter / backup share; exports carry full message parts (capped, not filtered)",
            residual = "a session containing an API key or OTP can be exported and shared with no second confirmation",
            mitigation = "board 21's ConfigAuditRedactionGuard and board 20's CrashLogRedactor cover their own channels; export-side DLP is not installed"),
        GapFact(Gap.SHARE_SCREENSHOT_BASELINE, Status.ABSENT,
            "0 hits for instrumented share-sheet tests, PNG pixel baselines or an Android 12+ preview-grant test; CI runs JVM unit tests, a strict source audit, i18n coverage and 16 KB ELF checks only",
            residual = "the 11 remaining clipData gaps are proven only by static source scanning, never on a real share sheet",
            mitigation = "all four guards emit bounded NDJSON verdicts and the verification script asserts the wiring on source; real-device validation is left to the account-side Actions run"),
        GapFact(Gap.SHARE_EGRESS_DLP, Status.ABSENT,
            "0 hits for an outbound data-loss-prevention classifier, per-export label or share audit chain",
            residual = "there is no machine-readable record of WHAT left the app through a share, only that a chooser was opened",
            mitigation = "board 04's AuditChain covers events.jsonl and config writes, not the share egress; this contract declares the gap rather than claiming a ledger exists"),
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
            "i18n_coverage_ci_gate",
            // The one new derived control
            "share_clipdata_ci_gate",
        )
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No text, path, key or URI. */
    fun line(modelId: String = ""): String = buildString(1020) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(modelId.take(96)).append('"')
        }
        append(",\"sharing_doc_lines\":").append(SHARING_DOC_LINES)
        append(",\"sharing_doc_lines_at_head\":").append(SHARING_DOC_LINES_AT_HEAD)
        append(",\"share_module_files\":").append(SHARE_MODULE_FILES)
        append(",\"chooser_stream_sites\":").append(CHOOSER_STREAM_SITES)
        append(",\"clipdata_missing_after\":").append(CLIPDATA_MISSING_AFTER)
        append(",\"ingress_pattern_families\":").append(INGRESS_PATTERN_FAMILIES)
        append(",\"sensitive_dirs\":").append(SENSITIVE_DIRS)
        append(",\"path_elements\":").append(PATH_ELEMENTS)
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
