package com.openminis.app.diagnostics.contract

/**
 * Machine-readable capability contract for DIAGNOSTICS AND OBSERVABILITY
 * (user-sequence board 20 / board20-1).
 *
 * Boards 08..19 declared 17 / 18 / 19 / 20 / 21 / 22 / 23 / 24 / 25 / 26 /
 * 27 / 28 capabilities (9..20 PROVIDED, 2 PARTIAL, 6 ABSENT). Board 20
 * declares **29 (21/2/6)** — one more PROVIDED row — and `requiredGates()`
 * grows from 50 to **51**.
 *
 * SCOPE LINE: board 19 owns the shape of a release (which APK exists, how it
 * is signed, how it is versioned, how the user obtains it, and the dead
 * residue left by the deleted updater). Board 20 owns the *evidence a running
 * app leaves behind*: structured logs, bounded reads, correlation ids, span
 * trees, crash / ANR / native-tombstone reports, pure-function environment
 * self-checks, performance probes, and — this round's concrete finding —
 * whether every one of those writers passes through the same redaction
 * rules before a user can share the file. Board 20 does NOT add a metrics
 * pipeline, an OTLP receiver, an SLO, a new probe or a remote uploader.
 *
 * NUMBERING: like boards 14..19, `docs/` has no `board 20` label (0 hits),
 * so this round adds no new collision. The historical ones remain and are
 * NOT renamed: `docs/roadmap.md` + `docs/sandbox-execution.md` use
 * `board 13` for sandbox runtime audit, `docs/mcp.md` + `docs/security.md`
 * use `board 12` for MCP isolation, `docs/security.md` has four `(board 04)`
 * sections, `docs/observability.md` has an "Audit chain (board 04)" section,
 * `docs/i18n.md` uses board 15, `docs/agent-loop.md` uses board 16,
 * `docs/permissions.md` uses `board17-1`, `docs/architecture.md` carries the
 * board 13 / 14 / 18 sections, the remote `main` commit message says
 * `(board 13)`, and board 19 used `board19-1` in `docs/distribution.md`.
 * This board uses `board20-1`.
 *
 * DOCUMENT BASELINE: `docs/observability.md` is a **locally accumulated**
 * 229-line file (HEAD has 181 lines; the board-04 audit pass inserted a
 * wiring row and an "Audit chain (board 04)" section and rewrote the
 * Known-gaps block). Board 20 appends to the LOCAL file, never re-exports
 * HEAD over it. `ExitInfoCollectorTest.kt` is HEAD-only in the sparse
 * checkout and is exported before being extended. `CHANGELOG.md`,
 * `AndroidManifest.xml` and `ChatViewModel.kt` carry earlier accumulated
 * edits and are only appended to / wired.
 *
 * The 2 PARTIAL rows are the two directions this board improves without
 * claiming completion:
 *  - **Redaction rule unification** gains a real behaviour change — the
 *    `exitinfo-*.log` leak path is closed and both crash writers now share
 *    one 11-rule table — but the four redactors still keep independent rule
 *    sets and there is no CI gate for new evidence writers.
 *  - **Metrics and SLO** keeps the real signals (AppLogger self-stats,
 *    JankDiag windows, RunTrace spans, 14 diagnostics probes) but still has
 *    no aggregate RED/USE layer, no percentile dashboard, no SLO and no
 *    error budget.
 *
 * The 6 ABSENT rows are repo-wide zero hits verified against the current
 * worktree (kt / xml / gradle / md / yml, comments excluded).
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object DiagnosticsSurfaceContract {

    const val TAG = "diagnostics-observability-surface"
    const val POLICY_VERSION = "board20-1"
    const val OBSERVABILITY_DOC_LINES_AT_BASE = 229
    const val OBSERVABILITY_DOC_LINES_AT_HEAD = 181
    const val CRASH_RULE_COUNT = 11
    const val REDACTOR_COUNT = 4
    const val EVIDENCE_EXITS = 5
    const val DIAGNOSTIC_PROBE_COUNT = 14
    const val ENVIRONMENT_CHECK_RULES = 8
    const val PROVIDED_COUNT = 21
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        OPT_IN_BOUNDED_APP_LOG, BOUNDED_TEXT_READS, LOGCAT_TAIL_AND_ECHO_FILTER,
        LOG_LEVEL_AND_RETENTION_TESTS, LOGGER_SELF_TELEMETRY,
        PURE_ENVIRONMENT_SELF_CHECK, COMPATIBILITY_SCREEN_WIRING,
        HANG_AND_JANK_PROBES, STREAM_AND_RESOURCE_PROBES,
        W3C_TRACE_CONTEXT, SPAN_TREE_WITH_RETRY_SEMANTICS,
        OTLP_EXPORT_AND_SAMPLING, TRACE_REDACTION_AND_BOUNDS,
        AUDIT_CHAIN_INTEGRITY, CONFIG_AND_SANDBOX_AUDIT_LINES,
        CRASH_STACK_REDACTION, APPLICATION_EXIT_INFO_COLLECTOR,
        TOMBSTONE_PARSER_BOUNDS, LOG_MANAGEMENT_UI,
        OBSERVABILITY_DOC_AND_KNOWN_GAPS, EXIT_INFO_REDACTION_FIXED,
        REDACTION_RULE_UNIFICATION, METRICS_AND_SLO,
        OTLP_HTTP_RECEIVER, REMOTE_CRASH_UPLOAD_CONSENT,
        UNIFIED_REDACTION_CI_GATE, CROSS_PROCESS_W3C,
        REAL_DEVICE_LOG_REGRESSION, NATIVE_CRASH_REDACTION,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.OPT_IN_BOUNDED_APP_LOG, Status.PROVIDED,
            "logging/AppLogger.kt: default-off opt-in capture, MAX_LOG_FILE_BYTES = 64 MB, truncateIfNeeded keeps the newest half, SIZE_CHECK_EVERY_BYTES = 1 MB, MAX_AGE_DAYS = 15 with pruneOldLogs() [citation:3][citation:15]"),
        GapFact(Gap.BOUNDED_TEXT_READS, Status.PROVIDED,
            "util/TextFiles.kt: readHead(file, 2 MB) and readHeadChars(file, maxChars) stop at the cap instead of allocating the whole file first; used by AppLogger.readLog and LogManagementScreen.shareLogFile (100 000 chars)"),
        GapFact(Gap.LOGCAT_TAIL_AND_ECHO_FILTER, Status.PROVIDED,
            "logging/LogcatTailer.kt + AppLogger.writeLogcatLine(): stdout/stderr line capture plus a priority-filtered logcat tail, with an echo filter that drops the app's own tags so a captured line is not written twice; LogcatEchoFilterTest pins it [citation:1][citation:13]"),
        GapFact(Gap.LOG_LEVEL_AND_RETENTION_TESTS, Status.PROVIDED,
            "logging/LogRetentionAndLevelTest.kt (4 @Test: INFO/DEBUG gating, verbose, cap truncation, cleaner quarantine) and logging/LogHotPathTest.kt pin the main-thread write path; AppLogger.traceEnabled is gated on BuildConfig.DEBUG or enabled+verbose [citation:17]"),
        GapFact(Gap.LOGGER_SELF_TELEMETRY, Status.PROVIDED,
            "AppLogger.drainStats() returns lines / mainCalls / mainNs / mainMaxNs accumulated with AtomicLong; diagnostics/JankDiag.summarize() is its one consumer and reports logLines/s plus main-thread write cost [citation:7]"),
        GapFact(Gap.PURE_ENVIRONMENT_SELF_CHECK, Status.PROVIDED,
            "diagnostics/EnvironmentCheck.kt: 8 pure Snapshot→CheckItem rules (Android SDK, arm64 ABI, storage 2/3 GB thresholds, notifications, battery optimisation, WebView, rootfs, low RAM) with OK/WARN/FAIL and 4 action targets; EnvironmentCheckTest has 10 @Test [citation:10]"),
        GapFact(Gap.COMPATIBILITY_SCREEN_WIRING, Status.PROVIDED,
            "ui/settings/CompatibilityScreen.kt consumes EnvironmentCheck.evaluate()/summary(); the snapshot is collected once per screen visit and nothing runs at startup; the check is read-only and uploads nothing"),
        GapFact(Gap.HANG_AND_JANK_PROBES, Status.PROVIDED,
            "diagnostics/HangDetector.kt (3 tests: background freeze, caller attribution, false positive), JankDiag.kt + JankDiagStats.kt (2 tests), with frame/stream windows and off-main markdown parse percentiles; JankStats reports per-frame isJank and frameDurationUiNanos on API 24+ [citation:6][citation:18]"),
        GapFact(Gap.STREAM_AND_RESOURCE_PROBES, Status.PROVIDED,
            "diagnostics/ contains 14 objects: StreamPerfMonitor, StreamJitterProbe, ResourceWatermark (tested), LaunchCycleBeacon, MemorySnapshot, ContentDiag, LargeAllocProbe, PerfLongCtx, EnvironmentProbe/Banner, plus the hang/jank pair"),
        GapFact(Gap.W3C_TRACE_CONTEXT, Status.PROVIDED,
            "observability/TraceIds.kt + TraceContext.kt: 32/16-hex ids, Level-1 `00-<32>-<16>-<flags>` traceparent parse/format, child context, sampled bit, rejecting ff / all-zero / wrong-width / non-hex [citation:7][citation:11]"),
        GapFact(Gap.SPAN_TREE_WITH_RETRY_SEMANTICS, Status.PROVIDED,
            "observability/RunTrace.kt: span tree with SpanHandle start/child/succeed/fail/note/retry, a retry is a child of the retried span (never a sibling), parent carries retry_count, 4 096-span cap with drop counters, bounded NDJSON; ObservabilityContractTest pins the shape"),
        GapFact(Gap.OTLP_EXPORT_AND_SAMPLING, Status.PROVIDED,
            "observability/otlp/OtlpTrace.kt (GenAI attributes, real parents, whitelisted error.type), TraceLog migration bridge toRunTrace(), SamplingPolicy (FNV-1a + splitmix64, decided once per traceId, 53-bit mapping), CostAttribution (token counts, no stale price table) with 11 observability tests"),
        GapFact(Gap.TRACE_REDACTION_AND_BOUNDS, Status.PROVIDED,
            "observability/TraceRedaction.kt: 21 SENSITIVE_KEYS dropped entirely (a masked value still reveals the key exists), 27 SAFE_KEYS kept verbatim, 6 free-text patterns, attributes capped 32 / key 64 / value 512; docs/observability.md 'Redaction and bounds' documents it [citation:4][citation:16]"),
        GapFact(Gap.AUDIT_CHAIN_INTEGRITY, Status.PROVIDED,
            "observability/AuditChain.kt + agent/guard/ExecutionGate.kt + observability/SecurityNoiseRollup.kt: SHA-256 hash chain with prev_hash/seq, resume(), heartbeat(), verify() reporting hash-mismatch / prev-hash-mismatch / seq-gap, append-only never rotated; board-04 section in docs/observability.md"),
        GapFact(Gap.CONFIG_AND_SANDBOX_AUDIT_LINES, Status.PROVIDED,
            "config/audit/ConfigAuditLog.kt, sandbox/SandboxAuditLine.kt + SandboxRunAudit.kt, web/WebFetchAuditLine.kt, agent/loop/LoopTrace.kt, debug/LLMRequestLog.kt, speech/VoicePipelineLog.kt, data/PayloadSizeAudit.kt, backup/BackupLogRules.kt and tools/ToolHealth.kt each emit bounded structured lines"),
        GapFact(Gap.CRASH_STACK_REDACTION, Status.PROVIDED,
            "crash/CrashLogRedactor.kt: 11 regexes (provider keys, GitHub tokens, AWS/Google/Slack ids, private-key blocks, bearer headers, key=value secrets, shell exports) plus a 400-char line cap and 24 000-char total cap; crash/CrashFileReporter.kt routes the whole stack trace through redact() before writing crash-*.log [citation:4][citation:16]"),
        GapFact(Gap.APPLICATION_EXIT_INFO_COLLECTOR, Status.PROVIDED,
            "crash/ExitInfoCollector.kt: API 31+ ActivityManager.getHistoricalProcessExitReasons, isInteresting() = CRASH / CRASH_NATIVE / ANR, persisted high-water de-dup, MAX_RECORDS = 16, MAX_TRACE_BYTES = 256 kB, description + traceInputStream + resource watermark; ExitInfoCollectorTest has 12 @Test [citation:8]"),
        GapFact(Gap.TOMBSTONE_PARSER_BOUNDS, Status.PROVIDED,
            "crash/TombstoneSummary.kt: proto (API 31+) and text parsers, 64 MB global cap, 1 MB per thread entry, HeadTee bounded head copy, abort message capped at 4 096 bytes; TombstoneSummaryTest and NativeAbortMessageCaptureTest pin it"),
        GapFact(Gap.LOG_MANAGEMENT_UI, Status.PROVIDED,
            "ui/settings/LogManagementScreen.kt: lists minis-*.log / crash-*.log / native-crash-*.log with metas, enables/disables logging and verbose, clears logs, opens with a lazy RandomAccessFile reader, shares via FileProvider with an EXTRA_TEXT fallback, and exports OTLP / NDJSON trace blobs"),
        GapFact(Gap.OBSERVABILITY_DOC_AND_KNOWN_GAPS, Status.PROVIDED,
            "docs/observability.md (229 local lines / 181 at HEAD): the model, W3C/GenAI attributes, redaction and bounds, migration bridge, live instrumentation, cost attribution, wiring matrix, board-04 audit chain and an explicit Known-gaps list"),
        GapFact(Gap.EXIT_INFO_REDACTION_FIXED, Status.PROVIDED,
            "board 20: ExitInfoCollector now writes CrashLogRedactor.redactUnbounded(body) instead of body; CrashLogRedactor.redact() delegates to the same 11-rule redactUnbounded() so the two crash-evidence writers in filesDir/logs/ cannot drift. The unbounded variant deliberately keeps the existing 256 kB tombstone cap instead of applying the 24 kB crash-file cap"),
        GapFact(Gap.REDACTION_RULE_UNIFICATION, Status.PARTIAL,
            "board 20 REALLY closes one leak path and shares the crash rule table between two writers, and adds four pure-JVM guard/contract objects plus three test files; RedactionBoundaryGuard.shipped() returns BOUNDARY_PARTIAL while beforeFix() returns LEAK_PATH_DETECTED",
            residual = "four redactors (OAuthLogRedaction 13 params, CrashLogRedactor 11 regexes, EnvVarRedactor exact-value masking, TraceRedaction 21+27 keys) still keep independent tables; TraceRedaction has no rule for the OAuth code_verifier/device_code/user_code family; CrashLogRedactor has no email/phone pattern; there is no CI gate asserting a new evidence writer calls a redactor; native-crash-*.log is written by C++ and bypasses the Kotlin redactor entirely [citation:4][citation:11][citation:16]",
            mitigation = "RedactionBoundaryGuard.audit() pins 4 redactors / 5 exits / 11 crash rules / 21+27 trace keys / 13 OAuth params; the extended ExitInfoCollectorTest asserts redactUnbounded is on the write path"),
        GapFact(Gap.METRICS_AND_SLO, Status.PARTIAL,
            "the repo has real signals: AppLogger.drainStats() self-telemetry, JankDiag per-window frame/stream/parse percentiles, ResourceWatermark, 14 diagnostics probes, RunTrace span durations and CostAttribution token counts",
            residual = "no aggregate RED/USE layer, no p50/p95/p99 dashboard, no SLO or error budget, no symptom-based alerting with runbooks, and no bounded-cardinality metric registry; AppLogger.drainStats() has exactly one consumer and the log screen does not display logger self-telemetry; the legacy OTLP exporter still has synthetic parents and all TraceLog.record() sites emit turn=0 [citation:7][citation:19]",
            mitigation = "DiagnosticSignalGuard.shipped() returns METRICS_DEGRADED (DEGRADED, shippable), withMetrics() returns SIGNALS_READY and signalLost() returns SIGNAL_LOST (BLOCKED); docs/observability.md Known gaps already records the turn-less sites and legacy exporter"),

        GapFact(Gap.OTLP_HTTP_RECEIVER, Status.ABSENT,
            "0 hits for an opt-in network receiver, background flush or retry queue; RunTraceCollector is local and in-memory, export is an explicit JSON blob from the log screen / debug RPC",
            residual = "a run cannot be observed off-device without a manual share; there is no tail-based sampling that keeps only the failed runs [citation:7][citation:11]",
            mitigation = "recorded as an ABSENT row and an existing Known gap; DiagnosticSignalGuard.audit() pins the local-only signal counts"),
        GapFact(Gap.REMOTE_CRASH_UPLOAD_CONSENT, Status.ABSENT,
            "0 hits for a remote crash uploader or an explicit consent flow; ACRA is initialised with no sender factory so reports are collected and dropped, and CrashFileWriter is the only path that leaves a file [citation:2][citation:14]",
            residual = "crash evidence never reaches a maintainer automatically, which is a deliberate privacy choice, but it also means no fleet-level crash clustering, no affected-cohort comparison and no post-fix verification [citation:16]",
            mitigation = "the local-only design is documented; adding an uploader would need a consent gate, a redacted working copy and mapping files matched to the exact artifact [citation:16]"),
        GapFact(Gap.UNIFIED_REDACTION_CI_GATE, Status.ABSENT,
            "0 hits for a CI step that enumerates every writer into filesDir/logs/ and asserts it calls a redactor; board 20 fixes the one writer found by reading the code",
            residual = "the next evidence writer can reintroduce the same bypass with no gate failing; the 11 shared rules are pinned only by a source-contract test, not by a scanner over all call sites",
            mitigation = "RedactionBoundaryGuard.audit() makes the rule matrix machine-readable and the extended ExitInfoCollectorTest pins the one fixed path; a general scanner remains a separate increment"),
        GapFact(Gap.CROSS_PROCESS_W3C, Status.ABSENT,
            "0 hits for traceparent propagation into the sandbox guest or MCP servers; TraceContext parses/formats it but nothing forwards it",
            residual = "a tool call that crosses into the Linux guest or an MCP bridge loses its parent span, so the trace is a tree only inside the app process [citation:7][citation:11]",
            mitigation = "recorded as an existing Known gap; RunTrace keeps a real traceId inside the app and docs/observability.md states the boundary"),
        GapFact(Gap.REAL_DEVICE_LOG_REGRESSION, Status.ABSENT,
            "0 hits for an instrumented test that enables logging on a real device, runs a long agent turn and verifies the 64 MB cap / 15-day prune / share fallback end to end; CI runs JVM unit tests and a static audit only",
            residual = "the bounded-reader and truncation logic is proven on a temp directory in JVM tests, but file rotation across a real midnight boundary, FileProvider share on OEM ROMs and logcat tail permission behaviour are not observed",
            mitigation = "LogRetentionGuard.audit() pins all 17 bounds and exitInfoWorstCaseBytes() makes the composite worst case explicit; real-device validation is left to the account-side Actions run"),
        GapFact(Gap.NATIVE_CRASH_REDACTION, Status.ABSENT,
            "0 hits for a redaction call on the native-crash-*.log path; crash/NativeCrashHandler.kt only loads libminis_crash_handler and calls nativeInstall(logsDir), the file is written from C++",
            residual = "a native tombstone produced by the in-process signal handler can contain argv, paths and mapped file names without passing the shared 11 Kotlin rules",
            mitigation = "LogManagementScreen lists native-crash-*.log separately and the ABSENT row is explicit; unifying the native writer needs a C++ side change, not a Kotlin one"),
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
            // The one new derived control
            "shared_crash_redaction_rules",
        )
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No id, path, key or message. */
    fun line(modelId: String = ""): String = buildString(940) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(96))).append('"')
        }
        append(",\"observability_doc_lines\":").append(OBSERVABILITY_DOC_LINES_AT_BASE)
        append(",\"observability_doc_lines_at_head\":").append(OBSERVABILITY_DOC_LINES_AT_HEAD)
        append(",\"redactors\":").append(REDACTOR_COUNT)
        append(",\"evidence_exits\":").append(EVIDENCE_EXITS)
        append(",\"crash_rules\":").append(CRASH_RULE_COUNT)
        append(",\"diagnostic_probes\":").append(DIAGNOSTIC_PROBE_COUNT)
        append(",\"environment_check_rules\":").append(ENVIRONMENT_CHECK_RULES)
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
