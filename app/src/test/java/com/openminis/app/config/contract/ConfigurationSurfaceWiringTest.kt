package com.openminis.app.config.contract

import com.openminis.app.ProductionSources
import com.openminis.app.config.contract.ConfigurationSurfaceContract.Gap
import com.openminis.app.config.contract.ConfigurationSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ConfigurationSurfaceWiringTest {

    private val M = ConfigurationSurfaceContract

    // ---- 30-capability contract ---------------------------------------------

    @Test fun `there are 30 capabilities with 22 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(30, M.GAPS.size)
        assertEquals(22, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(30, p + part + a)
        assertEquals(22, M.PROVIDED_COUNT)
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

    @Test fun `the twenty two provided config capabilities`() {
        for (g in listOf(
            Gap.TYPED_SCHEMA, Gap.DECLARATIVE_FIELDS, Gap.COLLECTIONS,
            Gap.UNKNOWN_PATH_STRICT, Gap.VALIDATION_PIPELINE,
            Gap.ACCESS_CONTROL, Gap.RISK_AND_AUTO_APPLY,
            Gap.CONFIRMATION_GATE, Gap.AUDIT_LOG, Gap.AUDIT_UI,
            Gap.SECRET_REDACTION, Gap.READABLE_RENDERER,
            Gap.READABLE_LEAK_TESTS, Gap.CLI_BRIDGE, Gap.PERMISSION_STORE,
            Gap.ENV_VAR_ISOLATION, Gap.PREFS_FIELDS,
            Gap.NETWORK_CONFIG_FIELDS, Gap.PROVIDER_MODEL_COLLECTIONS,
            Gap.CONFIG_WRITE_WARNINGS, Gap.ACCUMULATED_BOARD20_CONTRACT,
            Gap.SHARED_AUDIT_REDACTION_FIXED,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.AUDIT_REDACTION_KEY_COVERAGE))
        assertEquals(Status.PARTIAL, M.status(Gap.CONFIG_SOURCE_PRECEDENCE))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.CONFIG_AUDIT_INTEGRITY_CHAIN, Gap.CONFIG_SCHEMA_VERSION_DRIFT_GATE,
            Gap.ATOMIC_CONFIG_WRITE_FSYNC, Gap.CONFIG_SECRET_KEY_CI_GATE,
            Gap.CONFIG_INJECTION_EVAL, Gap.REAL_DEVICE_CONFIG_REGRESSION,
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

    @Test fun `the fixed audit evidence names the real change`() {
        val f = M.BY_GAP.getValue(Gap.SHARED_AUDIT_REDACTION_FIXED)
        assertTrue(f.evidence.contains("auditSafe / auditNewOf / auditOldOf"))
        assertTrue(f.evidence.contains("TIMEOUT"))
        assertTrue(f.evidence.contains("REMOVE"))
    }

    @Test fun `the partial evidence names the real residual`() {
        val f = M.BY_GAP.getValue(Gap.AUDIT_REDACTION_KEY_COVERAGE)
        assertTrue(f.evidence.contains("LEAK_PATH_DETECTED"))
        assertTrue(f.residual.contains("client_secret"))
        assertTrue(f.residual.contains("ConfigSchema.Json"))
        val g = M.BY_GAP.getValue(Gap.CONFIG_SOURCE_PRECEDENCE)
        assertTrue(g.residual.contains("no published precedence chain"))
        assertTrue(g.mitigation.contains("PRECEDENCE_IMPLICIT"))
    }

    @Test fun `the accumulated board 20 contract is preserved`() {
        val f = M.BY_GAP.getValue(Gap.ACCUMULATED_BOARD20_CONTRACT)
        assertTrue(f.evidence.contains("29 capabilities"))
        assertTrue(f.evidence.contains("51 requiredGates"))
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
            "shared_crash_redaction_rules", "shared_config_audit_redaction",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(52, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("configuration-surface", j.getString("event"))
        assertEquals("board21-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(166, j.getInt("config_doc_lines"))
        assertEquals(0, j.getInt("config_doc_lines_at_head"))
        assertEquals(4, j.getInt("audit_writers"))
        assertEquals(5, j.getInt("secret_keys"))
        assertEquals(3, j.getInt("leak_surfaces"))
        assertEquals(5, j.getInt("config_sources"))
        assertEquals(9, j.getInt("schema_kinds"))
        assertEquals(58, j.getInt("registered_items"))
        assertEquals(14, j.getInt("config_test_files"))
        assertEquals(30, j.getInt("capabilities"))
        assertEquals(22, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(52, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("config_audit_integrity_chain"))
        assertTrue(j.getString("gates").contains("shared_config_audit_redaction"))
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
            "config/contract/ConfigAuditRedactionGuard.kt",
            "config/contract/ConfigSourcePrecedenceGuard.kt",
            "config/contract/ConfigIntegrityGuard.kt",
            "config/contract/ConfigurationSurfaceContract.kt",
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
            "config/contract/ConfigurationSurfaceContract.kt")
        assertTrue(s.contains("no `board 21` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("board17-1"))
        assertTrue(s.contains("board19-1"))
        assertTrue(s.contains("board20-1"))
        assertTrue(s.contains("grows from 51"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `the contract separates board 20 and board 21`() {
        val s = ProductionSources.read(
            "config/contract/ConfigurationSurfaceContract.kt")
        assertTrue(s.contains("SCOPE LINE"))
        assertTrue(s.contains("Board 20 owns the evidence"))
        assertTrue(s.contains("Board 21 owns **how a setting"))
        assertTrue(s.contains("DOCUMENT BASELINE"))
        assertTrue(s.contains("tenth direction"))
    }

    // ---- real fix wiring ----------------------------------------------------

    @Test fun `the bridge exposes the single redaction boundary`() {
        val s = ProductionSources.read("config/ConfigBridge.kt")
        for (x in listOf("private fun auditSafe(", "private fun auditNewOf(",
            "private fun auditOldOf(", "r.auditNewValue ?: auditSafe(r.newValue)",
            "auditSafe(snapshotCollectionChild(")) {
            assertTrue("missing $x", s.contains(x))
        }
    }

    @Test fun `the schema fails closed`() {
        val s = ProductionSources.read("config/ConfigSchema.kt")
        assertTrue(s.contains("invalid regex in schema"))
        assertFalse(s.contains("catch (_: Throwable) { null }"))
        assertFalse(s.contains("re != null"))
    }

    @Test fun `the docs keep the finding and the gaps`() {
        val d = repoDocText("config.md") ?: return
        for (x in listOf("# Configuration system and its audit boundary",
            "## Numbering note (user-sequence board 21 / board21-1)",
            "## Scope line", "## What is already here (22 PROVIDED",
            "one SQLite table, four audit writers, one masked",
            "A cancelled write is still a durable secret",
            "## What board 21 really changes",
            "30 capabilities: 22 PROVIDED", "grows from 51 to **52**",
            "## Known gaps after this round",
            "No real Kotlin build locally", "security_boundary: false",
            "board 13", "board 12", "(board 04)", "board17-1",
            "board20-1", "0 hits")) {
            assertTrue("missing docs marker: $x", d.contains(x))
        }
        assertEquals(166, d.split("\n").size - if (d.endsWith("\n")) 1 else 0)
    }

    @Test fun `ChatViewModel emits all fourteen accumulated contract lines`() {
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
            "ConfigurationSurfaceContract.line(",
            "residue.line(residue.shipped())", "releaseIdentity.audit()",
            "installSurface.audit()", "redaction.audit()", "signal.audit()",
            "retention.audit()",
            "configRedaction.line(configRedaction.shipped())",
            "configRedaction.audit()", "configSource.audit()",
            "configIntegrity.audit()",
        )) {
            assertTrue("missing $x", s.contains(x))
        }
    }

    @Test fun `the board 20 and 19 wirings are still on source`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("BackupRestoreConsistencyGuard"))
        assertTrue(vm.contains("DistributionResiduePolicy"))
        assertTrue(vm.contains("RedactionBoundaryGuard"))
        assertTrue(ProductionSources.read("offload/AlarmReceiver.kt")
            .contains("SystemBroadcastRecoveryGuard"))
        assertTrue(ProductionSources.read("service/AgentForegroundService.kt")
            .contains("return try {"))
        assertTrue(ProductionSources.read("crash/ExitInfoCollector.kt")
            .contains("CrashLogRedactor.redactUnbounded(body)"))
    }

    // ---- accumulated contracts ----------------------------------------------

    @Test fun `boards 08 through 20 contracts keep their version strings`() {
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
            "diagnostics/contract/DiagnosticsSurfaceContract.kt" to "board20-1",
        )) {
            assertTrue("$f $v",
                ProductionSources.read(f).contains("POLICY_VERSION = \"$v\""))
        }
        assertEquals("board21-1", M.POLICY_VERSION)
    }

    @Test fun `earlier capability counts stay intact`() {
        for (x in listOf(
            "there are 25 capabilities with 17 provided 2 partial and 6 absent",
            "there are 26 capabilities with 18 provided 2 partial and 6 absent",
            "there are 27 capabilities with 19 provided 2 partial and 6 absent",
            "there are 28 capabilities with 20 provided 2 partial and 6 absent",
            "there are 29 capabilities with 21 provided 2 partial and 6 absent",
        )) {
            val found = listOf(
                "i18n/contract/LanguageSurfaceWiringTest.kt",
                "scheduled/contract/ScheduledTaskSurfaceWiringTest.kt",
                "service/contract/ForegroundServiceSurfaceWiringTest.kt",
                "backup/contract/BackupSurfaceWiringTest.kt",
                "distribution/contract/DistributionSurfaceWiringTest.kt",
                "diagnostics/contract/DiagnosticsSurfaceWiringTest.kt",
            ).any { testSource(it).contains(x) }
            assertTrue("missing earlier count: $x", found)
        }
    }

    @Test fun `the manifest and the board 20 doc keep their accumulated content`() {
        val m = listOf(File("../app/src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"))
            .firstOrNull { it.isFile }?.readText() ?: return
        assertTrue(m.contains("android:allowBackup=\"false\""))
        val d = repoDocText("observability.md") ?: return
        assertTrue(d.contains("## Diagnostics and observability boundary"))
        assertTrue(d.contains("29 capabilities: 21 PROVIDED"))
        assertTrue(d.split("\n").size >= 294)
    }

    @Test fun `the board 20 redaction fix is untouched by board 21`() {
        val c = ProductionSources.read("crash/CrashLogRedactor.kt")
        assertTrue(c.contains("fun redactUnbounded("))
        assertTrue(c.contains("redactUnbounded(text)"))
        val e = ProductionSources.read("crash/ExitInfoCollector.kt")
        assertTrue(e.contains("CrashLogRedactor.redactUnbounded(body)"))
        assertFalse(e.contains("out.writeText(body)"))
    }

    private fun repoDocText(name: String): String? =
        listOf(File("../docs/$name"), File("docs/$name"))
            .firstOrNull { it.isFile }?.readText()

    private fun testSource(rel: String): String =
        listOf(File("../app/src/test/java/com/openminis/app/$rel"),
            File("app/src/test/java/com/openminis/app/$rel"))
            .firstOrNull { it.isFile }?.readText() ?: ""
}
