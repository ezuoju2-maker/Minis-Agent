package com.openminis.app.i18n.contract

import com.openminis.app.ProductionSources
import com.openminis.app.i18n.contract.I18nSurfaceContract.Gap
import com.openminis.app.i18n.contract.I18nSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class I18nSurfaceWiringTest {

    private val M = I18nSurfaceContract

    // ---- 31-capability contract ---------------------------------------------

    @Test fun `there are 31 capabilities with 23 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(31, M.GAPS.size)
        assertEquals(23, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(31, p + part + a)
        assertEquals(23, M.PROVIDED_COUNT)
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

    @Test fun `the twenty three provided i18n capabilities`() {
        for (g in listOf(
            Gap.DEFAULT_RESOURCE_SET, Gap.LANGUAGE_DIRS_22, Gap.LOCALE_CONFIG_23,
            Gap.MANIFEST_LOCALE_CONFIG, Gap.LOCALE_TAG_MAPPING,
            Gap.SINGLE_BASELINE_2499, Gap.ALL_BASELINE_2979,
            Gap.BOARD19_CLEANUP_CROSS_LANG, Gap.ZH_COMPLETE,
            Gap.ZH_HANT_COMPLETE, Gap.PLURALS_AND_FORMAT,
            Gap.STRING_RESOURCE_FILES, Gap.PLURAL_STRING_RESOURCE,
            Gap.CONFIG_READABLE_MAPPING, Gap.LOCALE_AWARE_CASE,
            Gap.TTS_SCRIPT_REGEXES, Gap.ASR_BUILTIN_TAGS,
            Gap.TITLE_PROMPT_LOCALE, Gap.ACCUMULATED_BOARD15_CONTRACT,
            Gap.ACCUMULATED_BOARD21_CONTRACT, Gap.I18N_COVERAGE_VERIFIER,
            Gap.I18N_CI_GATE, Gap.DUAL_BASELINE_DOC_TABLES,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.RESOURCE_COVERAGE_TRUTHFULNESS))
        assertEquals(Status.PARTIAL, M.status(Gap.HARDCODED_LITERAL_MIGRATION))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.DEFAULT_LOCALE_COMPLETENESS, Gap.PSEUDOLOCALE_DEBUG_BUILD,
            Gap.APPCOMPAT_LOCALE_BACKPORT, Gap.RTL_LAYOUT_DIRECTION,
            Gap.STRINGS_SHARD_PARITY, Gap.I18N_SCREENSHOT_BASELINE,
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

    @Test fun `the verifier evidence names the real change`() {
        val f = M.BY_GAP.getValue(Gap.I18N_COVERAGE_VERIFIER)
        assertTrue(f.evidence.contains("verify_i18n_coverage.py"))
        assertTrue(f.evidence.contains("2 499"))
        assertTrue(f.evidence.contains("2 979"))
    }

    @Test fun `the partial evidence names the real residual`() {
        val f = M.BY_GAP.getValue(Gap.RESOURCE_COVERAGE_TRUTHFULNESS)
        assertTrue(f.evidence.contains("COVERAGE_VERIFIED"))
        assertTrue(f.residual.contains("0 default-locale-missing keys"))
        assertTrue(f.residual.contains("22/22"))
        val g = M.BY_GAP.getValue(Gap.HARDCODED_LITERAL_MIGRATION)
        assertTrue(g.residual.contains("NOT yet migrated"))
        assertTrue(g.mitigation.contains("89"))
    }

    @Test fun `the accumulated board 21 contract is preserved`() {
        val f = M.BY_GAP.getValue(Gap.ACCUMULATED_BOARD21_CONTRACT)
        assertTrue(f.evidence.contains("30 capabilities"))
        assertTrue(f.evidence.contains("52 requiredGates"))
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
            "i18n_coverage_ci_gate",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(53, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("i18n-surface", j.getString("event"))
        assertEquals("board22-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(200, j.getInt("i18n_doc_lines"))
        assertEquals(51, j.getInt("i18n_doc_lines_at_head"))
        assertEquals(96, j.getInt("i18n_doc_lines_before_board22"))
        assertEquals(2499, j.getInt("single_baseline"))
        assertEquals(2979, j.getInt("all_baseline"))
        assertEquals(23, j.getInt("base_string_files"))
        assertEquals(22, j.getInt("language_dirs"))
        assertEquals(23, j.getInt("locale_tags"))
        assertEquals(0, j.getInt("orphan_referenced"))
        assertEquals(102, j.getInt("text_literals_wide"))
        assertEquals(13, j.getInt("text_literals_natural"))
        assertEquals(31, j.getInt("capabilities"))
        assertEquals(23, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(53, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("rtl_layout_direction"))
        assertTrue(j.getString("gates").contains("i18n_coverage_ci_gate"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no translated value or url`() {
        val s = M.line()
        assertFalse(s.contains("cfgr_"))
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("res/values"))
    }

    // ---- pure JVM / numbering ----------------------------------------------

    @Test fun `all four new board 22 objects stay pure JVM`() {
        for (f in listOf(
            "i18n/contract/ResourceCoverageGuard.kt",
            "i18n/contract/LiteralTextGuard.kt",
            "i18n/contract/LocaleConfigGuard.kt",
            "i18n/contract/I18nSurfaceContract.kt",
        )) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertFalse("$f buildList", s.contains("buildList"))
            assertTrue("$f audit", s.contains("security_boundary"))
            assertTrue("$f version", s.contains("board22-1"))
        }
    }

    @Test fun `the contract documents the numbering landscape`() {
        val s = ProductionSources.read("i18n/contract/I18nSurfaceContract.kt")
        assertTrue(s.contains("no `board 22` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("board15-1"))
        assertTrue(s.contains("board17-1"))
        assertTrue(s.contains("board19-1"))
        assertTrue(s.contains("board20-1"))
        assertTrue(s.contains("board21-1"))
        assertTrue(s.contains("grows from 52"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `the contract separates board 15 and board 22`() {
        val s = ProductionSources.read("i18n/contract/I18nSurfaceContract.kt")
        assertTrue(s.contains("SCOPE LINE"))
        assertTrue(s.contains("board 15 owns LANGUAGE BEHAVIOUR"))
        assertTrue(s.contains("Board 22 owns RESOURCE"))
        assertTrue(s.contains("DOCUMENT BASELINE"))
        assertTrue(s.contains("eleventh direction"))
    }

    // ---- real fix wiring ----------------------------------------------------

    @Test fun `the CI verifier is wired into the workflow`() {
        val f = docFile(".github/workflows/android.yml") ?: return
        val s = f.readText()
        assertTrue(s.contains("Verify i18n coverage against resources"))
        assertTrue(s.contains("python3 scripts/verify_i18n_coverage.py --strict"))
        assertTrue(s.contains("i18n-coverage.txt"))
    }

    @Test fun `the corrected doc keeps the stale table as a labelled snapshot`() {
        val d = docFile("docs/i18n.md")?.readText() ?: return
        for (x in listOf(
            "## 资源覆盖与国际化边界（用户序列板块 22 / board22-1）",
            "## 覆盖率", "## 检查方式",
            "## 语言行为（用户序列板块 15 / board15-1）",
            "历史快照", "已过期",
            "单文件口径（2 499", "全域口径（2 979",
            "0 个默认缺失键", "99.9%", "68.3%",
            "只有 13 处是含空格的自然语言文案",
            "31 项能力：23 PROVIDED / 2 PARTIAL / 6 ABSENT",
            "gates 52 → **53**", "board22-1",
            "没有 `board 22` 标签", "0 命中",
            "没有真实 Kotlin 构建",
        )) {
            assertTrue("missing docs marker: $x", d.contains(x))
        }
        assertTrue(d.contains("| zh（简体） | 2496 | 0 | 100.0% |"))
        assertTrue(d.contains("| zh-Hant（繁体） | 2972 | 4 | 99.9% | 232 / 104 |"))
        assertEquals(252, d.split("\n").size - if (d.endsWith("\n")) 1 else 0)
    }

    @Test fun `ChatViewModel emits all fifteen accumulated contract lines`() {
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
            "I18nSurfaceContract.line(",
            "residue.line(residue.shipped())", "releaseIdentity.audit()",
            "installSurface.audit()", "redaction.audit()", "signal.audit()",
            "retention.audit()", "configRedaction.audit()",
            "configSource.audit()", "configIntegrity.audit()",
            "i18nCoverage.line(i18nCoverage.shipped())",
            "i18nCoverage.audit()", "i18nLiterals.audit()",
            "i18nLocale.audit()",
        )) {
            assertTrue("missing $x", s.contains(x))
        }
    }

    @Test fun `the board 21 and 20 wirings are still on source`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("BackupRestoreConsistencyGuard"))
        assertTrue(vm.contains("DistributionResiduePolicy"))
        assertTrue(vm.contains("RedactionBoundaryGuard"))
        assertTrue(vm.contains("ConfigurationSurfaceContract.line("))
        assertTrue(ProductionSources.read("offload/AlarmReceiver.kt")
            .contains("SystemBroadcastRecoveryGuard"))
        assertTrue(ProductionSources.read("service/AgentForegroundService.kt")
            .contains("return try {"))
        assertTrue(ProductionSources.read("crash/ExitInfoCollector.kt")
            .contains("CrashLogRedactor.redactUnbounded(body)"))
        assertTrue(ProductionSources.read("config/ConfigBridge.kt")
            .contains("private fun auditSafe("))
    }

    // ---- accumulated contracts ---------------------------------------------

    @Test fun `boards 08 through 21 contracts keep their version strings`() {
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
            "config/contract/ConfigurationSurfaceContract.kt" to "board21-1",
        )) {
            assertTrue("$f $v",
                ProductionSources.read(f).contains("POLICY_VERSION = \"$v\""))
        }
        assertEquals("board22-1", M.POLICY_VERSION)
    }

    @Test fun `earlier capability counts stay intact`() {
        for (x in listOf(
            "there are 25 capabilities with 17 provided 2 partial and 6 absent",
            "there are 26 capabilities with 18 provided 2 partial and 6 absent",
            "there are 27 capabilities with 19 provided 2 partial and 6 absent",
            "there are 28 capabilities with 20 provided 2 partial and 6 absent",
            "there are 29 capabilities with 21 provided 2 partial and 6 absent",
            "there are 30 capabilities with 22 provided 2 partial and 6 absent",
        )) {
            val found = listOf(
                "i18n/contract/LanguageSurfaceWiringTest.kt",
                "scheduled/contract/ScheduledTaskSurfaceWiringTest.kt",
                "service/contract/ForegroundServiceSurfaceWiringTest.kt",
                "backup/contract/BackupSurfaceWiringTest.kt",
                "distribution/contract/DistributionSurfaceWiringTest.kt",
                "diagnostics/contract/DiagnosticsSurfaceWiringTest.kt",
                "config/contract/ConfigurationSurfaceWiringTest.kt",
            ).any { testSource(it).contains(x) }
            assertTrue("missing earlier count: $x", found)
        }
    }

    private fun docFile(rel: String): File? =
        listOf(File(rel), File("../$rel")).firstOrNull { it.isFile }

    private fun testSource(rel: String): String =
        listOf(File("app/src/test/java/com/openminis/app/$rel"),
            File("../app/src/test/java/com/openminis/app/$rel"))
            .firstOrNull { it.isFile }?.readText() ?: ""
}
