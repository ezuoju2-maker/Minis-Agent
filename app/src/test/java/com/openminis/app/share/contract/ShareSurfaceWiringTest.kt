package com.openminis.app.share.contract

import com.openminis.app.ProductionSources
import com.openminis.app.share.contract.ShareSurfaceContract.Gap
import com.openminis.app.share.contract.ShareSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShareSurfaceWiringTest {

    private val M = ShareSurfaceContract

    // ---- 32-capability contract ---------------------------------------------

    @Test fun `there are 32 capabilities with 24 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(32, M.GAPS.size)
        assertEquals(24, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(32, p + part + a)
        assertEquals(24, M.PROVIDED_COUNT)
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

    @Test fun `the twenty four provided share capabilities`() {
        for (g in listOf(
            Gap.SHARE_RECEIVER_ACTIONS, Gap.EXPORTED_RECEIVER_DECLARATION,
            Gap.STAGING_QUOTA, Gap.ATOMIC_STAGING, Gap.UUID_NAMES,
            Gap.MIME_EXTENSION_GUESS, Gap.PROVIDER_JSON_IMPORT_DIALOG,
            Gap.HANDOFF_PRIMARY_FALLBACK, Gap.BUFFER_TTL_AND_MERGE,
            Gap.SESSION_ADDRESSING, Gap.PENDING_SHARE_WIRE_FORMAT,
            Gap.FILESHARING_SINGLE_ENTRY, Gap.FILE_NAME_SANITISATION,
            Gap.FILEPROVIDER_NOT_EXPORTED, Gap.CHAT_EXPORT_FORMATS,
            Gap.PNG_WRITER_NO_METADATA, Gap.EXPORT_TOOL_OUTPUT_CAP,
            Gap.MARKDOWN_CLIPBOARD_THREE_MODES,
            Gap.LOG_MANAGEMENT_CLIPDATA_EXAMPLE, Gap.BOARD22_I18N_CONTRACT,
            Gap.BOARD21_CONFIG_CONTRACT, Gap.SHARE_INGRESS_POLICY,
            Gap.SHARE_LOG_REDACTION, Gap.SHARE_CI_VERIFIER,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.FILEPROVIDER_PATH_SCOPE))
        assertEquals(Status.PARTIAL, M.status(Gap.SHARE_CLIPDATA_COVERAGE))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.EXTERNAL_CONTENT_ON_SHARE_TEXT, Gap.PSEUDO_SEND_ORIGIN_ATTESTATION,
            Gap.SHARE_TARGET_ALLOWLIST, Gap.SENSITIVE_EXPORT_CONFIRMATION,
            Gap.SHARE_SCREENSHOT_BASELINE, Gap.SHARE_EGRESS_DLP,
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

    @Test fun `the log redaction evidence names the third writer`() {
        val f = M.BY_GAP.getValue(Gap.SHARE_LOG_REDACTION)
        assertTrue(f.evidence.contains("third log writer"))
        assertTrue(f.evidence.contains("ShareCoordinator.logBufferState"))
        assertTrue(f.evidence.contains("board 20"))
        assertTrue(f.evidence.contains("board 21"))
    }

    @Test fun `the two partial rows name the real residuals`() {
        val p = M.BY_GAP.getValue(Gap.FILEPROVIDER_PATH_SCOPE)
        assertTrue(p.residual.contains("UNCHANGED"))
        assertTrue(p.residual.contains("root-path"))
        val c = M.BY_GAP.getValue(Gap.SHARE_CLIPDATA_COVERAGE)
        assertTrue(c.residual.contains("11 legacy sites"))
        assertTrue(c.mitigation.contains("verify_share_clipdata.py --strict"))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
            "single_github_flavour", "fail_closed_release_signing",
            "strict_source_audit_in_ci", "eval_scorecard_in_ci",
            "shared_crash_redaction_rules", "shared_config_audit_redaction",
            "i18n_coverage_ci_gate", "share_clipdata_ci_gate",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(54, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("share-surface", j.getString("event"))
        assertEquals("board23-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(99, j.getInt("sharing_doc_lines"))
        assertEquals(0, j.getInt("sharing_doc_lines_at_head"))
        assertEquals(19, j.getInt("share_module_files"))
        assertEquals(13, j.getInt("chooser_stream_sites"))
        assertEquals(11, j.getInt("clipdata_missing_after"))
        assertEquals(11, j.getInt("ingress_pattern_families"))
        assertEquals(7, j.getInt("sensitive_dirs"))
        assertEquals(11, j.getInt("path_elements"))
        assertEquals(32, j.getInt("capabilities"))
        assertEquals(24, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(54, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("external_content_on_share_text"))
        assertTrue(j.getString("gates").contains("share_clipdata_ci_gate"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no text uri or path`() {
        val s = M.line()
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("content://"))
        assertFalse(s.contains("/storage"))
    }

    // ---- numbering / baseline ----------------------------------------------

    @Test fun `the contract documents the numbering landscape`() {
        val s = ProductionSources.read("share/contract/ShareSurfaceContract.kt")
        assertTrue(s.contains("no `board 23` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("board15-1"))
        assertTrue(s.contains("board17-1"))
        assertTrue(s.contains("board19-1"))
        assertTrue(s.contains("board20-1"))
        assertTrue(s.contains("board21-1"))
        assertTrue(s.contains("board22-1"))
        assertTrue(s.contains("grows from 53"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `the contract separates board 23 from its neighbours`() {
        val s = ProductionSources.read("share/contract/ShareSurfaceContract.kt")
        assertTrue(s.contains("SCOPE LINE"))
        assertTrue(s.contains("Board 23 owns the SHARE SURFACE"))
        assertTrue(s.contains("Board 07 explicitly logged"))
        assertTrue(s.contains("DOCUMENT BASELINE"))
        assertTrue(s.contains("twelfth direction"))
        assertTrue(s.contains("a WHOLE UNTOUCHED MODULE"))
    }

    @Test fun `all four new board 23 objects stay pure JVM`() {
        for (f in listOf(
            "share/contract/ShareIngressPolicy.kt",
            "share/contract/ShareClipboardPolicy.kt",
            "share/contract/SharePathPolicy.kt",
            "share/contract/ShareSurfaceContract.kt",
        )) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertFalse("$f buildList", s.contains("buildList"))
            assertTrue("$f version", s.contains("board23-1"))
        }
    }

    // ---- real fix wiring ----------------------------------------------------

    @Test fun `the workflow runs both CI gates`() {
        val f = docFile(".github/workflows/android.yml") ?: return
        val s = f.readText()
        assertTrue(s.contains("Verify i18n coverage against resources"))
        assertTrue(s.contains("python3 scripts/verify_i18n_coverage.py --strict"))
        assertTrue(s.contains("Verify outbound share clipData grants"))
        assertTrue(s.contains("python3 scripts/verify_share_clipdata.py --strict"))
        assertTrue(s.contains("share-clipdata.txt"))
    }

    @Test fun `the new sharing doc keeps the required markers`() {
        val d = docFile("docs/sharing.md")?.readText() ?: return
        for (x in listOf(
            "# 分享与导出", "board23-1", "没有 `board 23` 标签", "0 命中",
            "第十二种方向", "19 个文件", "11 个路径元素",
            "四处真缺口", "配置与自己的注释互相矛盾",
            "第三个往日志里写原文的书写者", "没有不可信内容边界",
            "13 个带 EXTRA_STREAM", "11 处", "剪贴板敏感标记",
            "32 项能力：24 PROVIDED / 2 PARTIAL / 6 ABSENT",
            "53 → **54**", "share_clipdata_ci_gate",
            "没有真实 Kotlin 构建", "security_boundary",
        )) {
            assertTrue("missing docs marker: $x", d.contains(x))
        }
        assertEquals(99, d.split("\n").size - (if (d.endsWith("\n")) 1 else 0))
    }

    @Test fun `ChatViewModel emits all sixteen accumulated contract lines`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        for (x in listOf(
            "ProviderWireContract.RequestShape(needsTools = true)",
            "AccountSurfaceContract.line(", "SessionSurfaceContract.line(",
            "UiSurfaceContract.line(", "LanguageSurfaceContract.line(",
            "ScheduledTaskSurfaceContract.line(",
            "ForegroundServiceSurfaceContract.line(",
            "BackupSurfaceContract.line(", "DistributionSurfaceContract.line(",
            "DiagnosticsSurfaceContract.line(",
            "ConfigurationSurfaceContract.line(",
            "I18nSurfaceContract.line(", "ShareSurfaceContract.line(",
            "i18nCoverage.audit()", "i18nLiterals.audit()", "i18nLocale.audit()",
            "shareIngress.audit()", "shareClipboard.audit()", "sharePath.audit()",
            "configIntegrity.audit()",
        )) {
            assertTrue("missing $x", s.contains(x))
        }
    }

    @Test fun `the board 22 and 21 wirings are still on source`() {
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

    @Test fun `boards 08 through 22 contracts keep their version strings`() {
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
            "i18n/contract/I18nSurfaceContract.kt" to "board22-1",
        )) {
            assertTrue("$f $v",
                ProductionSources.read(f).contains("POLICY_VERSION = \"$v\""))
        }
        assertEquals("board23-1", M.POLICY_VERSION)
    }

    @Test fun `earlier capability counts stay intact`() {
        val tests = listOf(
            "i18n/contract/I18nSurfaceWiringTest.kt",
            "diagnostics/contract/DiagnosticsSurfaceWiringTest.kt",
            "config/contract/ConfigurationSurfaceWiringTest.kt",
            "distribution/contract/DistributionSurfaceWiringTest.kt",
        )
        val all = tests.joinToString("\n") { testSource(it) }
        for (x in listOf(
            "there are 29 capabilities with 21 provided 2 partial and 6 absent",
            "there are 30 capabilities with 22 provided 2 partial and 6 absent",
            "there are 31 capabilities with 23 provided 2 partial and 6 absent",
        )) {
            assertTrue("missing earlier count: $x", all.contains(x))
        }
    }

    private fun docFile(rel: String): File? =
        listOf(File(rel), File("../$rel")).firstOrNull { it.isFile }

    private fun testSource(rel: String): String =
        listOf(File("app/src/test/java/com/openminis/app/$rel"),
            File("../app/src/test/java/com/openminis/app/$rel"))
            .firstOrNull { it.isFile }?.readText() ?: ""
}
