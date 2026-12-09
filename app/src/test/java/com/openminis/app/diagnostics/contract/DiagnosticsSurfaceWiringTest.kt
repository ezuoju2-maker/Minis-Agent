package com.openminis.app.diagnostics.contract

import com.openminis.app.ProductionSources
import com.openminis.app.diagnostics.contract.DiagnosticsSurfaceContract.Gap
import com.openminis.app.diagnostics.contract.DiagnosticsSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DiagnosticsSurfaceWiringTest {

    private val M = DiagnosticsSurfaceContract

    // ---- 29-capability contract ---------------------------------------------

    @Test fun `there are 29 capabilities with 21 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(29, M.GAPS.size)
        assertEquals(21, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(29, p + part + a)
        assertEquals(21, M.PROVIDED_COUNT)
        assertEquals(2, M.PARTIAL_COUNT)
        assertEquals(6, M.ABSENT_COUNT)
    }

    @Test fun `every gap has exactly one fact with evidence`() {
        val all = Gap.values().toList()
        assertEquals(all.size, M.GAPS.size)
        assertEquals(all.size, M.BY_GAP.size)
        assertEquals(all.toSet(), M.GAPS.map { it.gap }.toSet())
        for (f in M.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test fun `every non provided capability names a residual and a mitigation`() {
        for (f in M.GAPS) {
            if (f.status != Status.PROVIDED) {
                assertTrue("${f.gap} residual", f.residual.isNotBlank())
                assertTrue("${f.gap} mitigation", f.mitigation.isNotBlank())
            }
        }
    }

    @Test fun `the twenty one provided diagnostics capabilities`() {
        for (g in listOf(
            Gap.OPT_IN_BOUNDED_APP_LOG, Gap.BOUNDED_TEXT_READS,
            Gap.LOGCAT_TAIL_AND_ECHO_FILTER, Gap.LOG_LEVEL_AND_RETENTION_TESTS,
            Gap.LOGGER_SELF_TELEMETRY, Gap.PURE_ENVIRONMENT_SELF_CHECK,
            Gap.COMPATIBILITY_SCREEN_WIRING, Gap.HANG_AND_JANK_PROBES,
            Gap.STREAM_AND_RESOURCE_PROBES, Gap.W3C_TRACE_CONTEXT,
            Gap.SPAN_TREE_WITH_RETRY_SEMANTICS, Gap.OTLP_EXPORT_AND_SAMPLING,
            Gap.TRACE_REDACTION_AND_BOUNDS, Gap.AUDIT_CHAIN_INTEGRITY,
            Gap.CONFIG_AND_SANDBOX_AUDIT_LINES, Gap.CRASH_STACK_REDACTION,
            Gap.APPLICATION_EXIT_INFO_COLLECTOR, Gap.TOMBSTONE_PARSER_BOUNDS,
            Gap.LOG_MANAGEMENT_UI, Gap.OBSERVABILITY_DOC_AND_KNOWN_GAPS,
            Gap.EXIT_INFO_REDACTION_FIXED,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.REDACTION_RULE_UNIFICATION))
        assertEquals(Status.PARTIAL, M.status(Gap.METRICS_AND_SLO))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.OTLP_HTTP_RECEIVER, Gap.REMOTE_CRASH_UPLOAD_CONSENT,
            Gap.UNIFIED_REDACTION_CI_GATE, Gap.CROSS_PROCESS_W3C,
            Gap.REAL_DEVICE_LOG_REGRESSION, Gap.NATIVE_CRASH_REDACTION,
        )) {
            assertEquals("$g", Status.ABSENT, M.status(g))
        }
        assertEquals(6, M.absent().size)
    }

    @Test fun `all six ABSENT rows are repo wide zero hits`() {
        for (g in M.absent()) {
            assertTrue("$g", M.BY_GAP.getValue(g).evidence.contains("0 hits"))
        }
    }

    @Test fun `the fixed leak path evidence names the real change`() {
        val f = M.BY_GAP.getValue(Gap.EXIT_INFO_REDACTION_FIXED)
        assertTrue(f.evidence.contains("redactUnbounded(body)"))
        assertTrue(f.evidence.contains("11-rule"))
        assertTrue(f.evidence.contains("256 kB"))
    }

    @Test fun `the partial evidence names the real residual`() {
        val f = M.BY_GAP.getValue(Gap.REDACTION_RULE_UNIFICATION)
        assertTrue(f.evidence.contains("ExitInfoCollector"))
        assertTrue(f.residual.contains("code_verifier"))
        assertTrue(f.residual.contains("native-crash"))
        val g = M.BY_GAP.getValue(Gap.METRICS_AND_SLO)
        assertTrue(g.residual.contains("RED/USE"))
        assertTrue(g.mitigation.contains("METRICS_DEGRADED"))
    }

    @Test fun `the accumulated board 19 contract is preserved`() {
        // The board-19 contract is not a board-20 capability; it stays checked
        // against the shipped source instead of being inflated into the count.
        val s = ProductionSources.read(
            "distribution/contract/DistributionSurfaceContract.kt")
        assertTrue(s.contains("const val PROVIDED_COUNT = 20"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertTrue(s.contains("POLICY_VERSION = \"board19-1\""))
        assertTrue(s.contains("fun requiredGates("))
        assertTrue(ProductionSources.read("ui/chat/ChatViewModel.kt")
            .contains("DistributionSurfaceContract.line("))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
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
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(51, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("diagnostics-observability-surface", j.getString("event"))
        assertEquals("board20-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(229, j.getInt("observability_doc_lines"))
        assertEquals(181, j.getInt("observability_doc_lines_at_head"))
        assertEquals(4, j.getInt("redactors"))
        assertEquals(5, j.getInt("evidence_exits"))
        assertEquals(11, j.getInt("crash_rules"))
        assertEquals(14, j.getInt("diagnostic_probes"))
        assertEquals(8, j.getInt("environment_check_rules"))
        assertEquals(29, j.getInt("capabilities"))
        assertEquals(21, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(51, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("otlp_http_receiver"))
        assertTrue(j.getString("gates").contains("shared_crash_redaction_rules"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no key material or url`() {
        val s = M.line()
        assertFalse(s.contains("password"))
        assertFalse(s.contains("keystore"))
        assertFalse(s.contains("https://"))
    }

    // ---- pure JVM / numbering -----------------------------------------------

    @Test fun `all four new objects stay pure JVM`() {
        for (f in listOf(
            "diagnostics/contract/RedactionBoundaryGuard.kt",
            "diagnostics/contract/DiagnosticSignalGuard.kt",
            "diagnostics/contract/LogRetentionGuard.kt",
            "diagnostics/contract/DiagnosticsSurfaceContract.kt",
        )) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f audit", s.contains("security_boundary"))
        }
    }

    @Test fun `the contract documents the numbering landscape`() {
        val s = ProductionSources.read(
            "diagnostics/contract/DiagnosticsSurfaceContract.kt")
        assertTrue(s.contains("no `board 20` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("board 16"))
        assertTrue(s.contains("board17-1"))
        assertTrue(s.contains("board 18"))
        assertTrue(s.contains("board19-1"))
        assertTrue(s.contains("grows from 50"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `the contract separates board 19 and board 20`() {
        val s = ProductionSources.read(
            "diagnostics/contract/DiagnosticsSurfaceContract.kt")
        assertTrue(s.contains("SCOPE LINE"))
        assertTrue(s.contains("Board 19 owns the shape of a release"))
        assertTrue(s.contains("Board 20 owns the *evidence"))
        assertTrue(s.contains("DOCUMENT BASELINE"))
        assertTrue(s.contains("229-line"))
    }

    // ---- real fix wiring ----------------------------------------------------

    @Test fun `the crash redactor exposes the shared unbounded variant`() {
        val s = ProductionSources.read("crash/CrashLogRedactor.kt")
        assertTrue(s.contains("fun redactUnbounded("))
        assertTrue(s.contains("redactUnbounded(text)"))
        assertTrue(s.contains("MAX_TOTAL"))
    }

    @Test fun `the exit info collector writes the redacted body`() {
        val s = ProductionSources.read("crash/ExitInfoCollector.kt")
        assertTrue(s.contains("CrashLogRedactor.redactUnbounded(body)"))
        assertFalse(s.contains("out.writeText(body)"))
        assertTrue(s.contains("MAX_TRACE_BYTES"))
    }

    @Test fun `the stack writer still redacts`() {
        assertTrue(ProductionSources.read("crash/CrashFileReporter.kt")
            .contains("CrashLogRedactor.redact(stack)"))
    }

    @Test fun `the docs keep the local prefix and gain board 20`() {
        val d = File(repoRoot(), "docs/observability.md").readText()
        for (x in listOf("# Observability and the run trace", "## The model",
            "## W3C context and GenAI attributes", "## Redaction and bounds",
            "## The migration bridge", "## Wiring matrix (boards 1",
            "## Audit chain (board 04)", "## Known gaps",
            "04 (audit boundary pass)",
            "## Diagnostics and observability boundary (user-sequence board 20 / board20-1)",
            "29 capabilities: 21 PROVIDED", "grows from 50 to **51**",
            "one directory, two crash writers", "No real Kotlin build locally",
            "security_boundary: false")) {
            assertTrue("missing docs marker: $x", d.contains(x))
        }
        assertEquals(294, d.split("\n").size - if (d.endsWith("\n")) 1 else 0)
    }

    @Test fun `the extended collector test is a superset of HEAD`() {
        val s = File(repoRoot(),
            "app/src/test/java/com/openminis/app/crash/ExitInfoCollectorTest.kt").readText()
        for (x in listOf("native crashes are collected", "the trace cap is bounded",
            "a diagnostic must never crash", "board 20 the exit-info report",
            "board 20 both crash writers", "board 20 the report keeps its own tombstone cap",
            "board 20 the unbounded variant does not truncate")) {
            assertTrue("missing $x", s.contains(x))
        }
        assertTrue(s.split("@Test").size - 1 >= 16)
    }

    @Test fun `ChatViewModel emits all accumulated contract and guard lines`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        for (x in listOf(
            "ProviderWireContract.RequestShape(needsTools = true)",
            "AccountSurfaceContract.line(", "SessionSurfaceContract.line(",
            "UiSurfaceContract.line(", "LanguageSurfaceContract.line(",
            "ScheduledTaskSurfaceContract.line(",
            "ForegroundServiceSurfaceContract.line(",
            "BackupSurfaceContract.line(",
            "DistributionSurfaceContract.line(",
            "DiagnosticsSurfaceContract.line(",
            "residue.line(residue.shipped())", "releaseIdentity.audit()",
            "installSurface.audit()",
            "redaction.line(redaction.shipped())", "redaction.audit()",
            "signal.line(signal.shipped())", "signal.audit()",
            "retention.line(retention.shipped())", "retention.audit()",
        )) {
            assertTrue("missing $x", s.contains(x))
        }
    }

    @Test fun `the board 19 and 18 wirings are still on source`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("BackupRestoreConsistencyGuard"))
        assertTrue(vm.contains("DistributionResiduePolicy"))
        assertTrue(ProductionSources.read("offload/AlarmReceiver.kt")
            .contains("SystemBroadcastRecoveryGuard"))
        assertTrue(ProductionSources.read("service/AgentForegroundService.kt")
            .contains("return try {"))
        assertTrue(ProductionSources.read("ui/settings/backup/BackupViewModel.kt")
            .contains("ScheduledTaskManager(getApplication())"))
    }

    // ---- accumulated contracts ---------------------------------------------

    @Test fun `boards 08 through 19 contracts keep their version strings`() {
        for ((f, v) in listOf(
            "mcp/McpSurfaceContract.kt" to "board08-1",
            "skills/guard/SkillSurfaceContract.kt" to "board09-1",
            "memory/guard/MemorySurfaceContract.kt" to "board10-1",
            "provider/contract/ModelAccessSurfaceContract.kt" to "board11-1",
            "account/contract/AccountSurfaceContract.kt" to "board12-1",
            "data/session/contract/SessionSurfaceContract.kt" to "board13-1",
            "ui/chat/contract/UiSurfaceContract.kt" to "board14-1",
            "i18n/contract/LanguageSurfaceContract.kt" to "board15-1",
            "scheduled/contract/ScheduledTaskSurfaceContract.kt" to "board16-1",
            "service/contract/ForegroundServiceSurfaceContract.kt" to "board17-1",
            "backup/contract/BackupSurfaceContract.kt" to "board18-1",
            "distribution/contract/DistributionSurfaceContract.kt" to "board19-1",
        )) {
            assertTrue("$f $v",
                ProductionSources.read(f).contains("POLICY_VERSION = \"$v\""))
        }
        assertEquals("board20-1", M.POLICY_VERSION)
    }

    @Test fun `earlier capability counts stay intact`() {
        for (x in listOf(
            "there are 24 capabilities with 16 provided 2 partial and 6 absent",
            "there are 25 capabilities with 17 provided 2 partial and 6 absent",
            "there are 26 capabilities with 18 provided 2 partial and 6 absent",
            "there are 27 capabilities with 19 provided 2 partial and 6 absent",
            "there are 28 capabilities with 20 provided 2 partial and 6 absent",
        )) {
            val found = listOf(
                "i18n/contract/LanguageSurfaceWiringTest.kt",
                "scheduled/contract/ScheduledTaskSurfaceWiringTest.kt",
                "service/contract/ForegroundServiceSurfaceWiringTest.kt",
                "backup/contract/BackupSurfaceWiringTest.kt",
                "distribution/contract/DistributionSurfaceWiringTest.kt",
            ).any { testSource(it).contains(x) }
            assertTrue("missing earlier count: $x", found)
        }
    }

    @Test fun `the observability contract test markers still exist in the doc`() {
        // ObservabilityContractTest.kt is HEAD-only in the sparse checkout; in a
        // full CI checkout it reads docs/observability.md and asserts these
        // markers. Assert them on the document itself so the contract holds in
        // both layouts.
        val d = File(repoRoot(), "docs/observability.md").readText()
        for (x in listOf("## The model", "## W3C context and GenAI attributes",
            "## Redaction and bounds", "## The migration bridge",
            "## Wiring matrix (boards 1", "## Known gaps", "retry",
            "traceparent", "SENSITIVE_KEYS", "toRunTrace")) {
            assertTrue("missing marker $x", d.contains(x))
        }
    }

    private fun repoRoot(): File {
        var dir: File? = ProductionSources.mainRoot()
        while (dir != null && !File(dir, "docs/observability.md").isFile) {
            dir = dir.parentFile
        }
        return dir ?: error("repo root with docs/observability.md not found")
    }

    private fun testSource(rel: String): String =
        File(repoRoot(), "app/src/test/java/com/openminis/app/$rel")
            .let { if (it.isFile) it.readText() else "" }
}
