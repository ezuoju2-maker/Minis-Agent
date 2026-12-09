package com.openminis.app.security.contract

import com.openminis.app.ProductionSources
import com.openminis.app.security.contract.SecuritySurfaceContract.Gap
import com.openminis.app.security.contract.SecuritySurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SecuritySurfaceWiringTest {

    private val M = SecuritySurfaceContract

    // ---- 33-capability contract ---------------------------------------------

    @Test fun `there are 33 capabilities with 25 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(33, M.GAPS.size)
        assertEquals(25, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(33, p + part + a)
        assertEquals(25, M.PROVIDED_COUNT)
        assertEquals(2, M.PARTIAL_COUNT)
        assertEquals(6, M.ABSENT_COUNT)
    }

    @Test fun `every gap has exactly one fact with evidence`() {
        val all = Gap.values().toList()
        assertEquals(all.size, M.GAPS.size)
        assertEquals(all.size, M.BY_GAP.size)
        assertEquals(all.toSet(), M.GAPS.map { it.gap }.toSet())
        for (f in M.GAPS) assertTrue(f.gap.name, f.evidence.isNotBlank())
    }

    @Test fun `every non provided capability names a residual and a mitigation`() {
        for (f in M.GAPS) {
            if (f.status != Status.PROVIDED) {
                assertTrue("${f.gap} residual", f.residual.isNotBlank())
                assertTrue("${f.gap} mitigation", f.mitigation.isNotBlank())
            }
        }
    }

    @Test fun `the twenty five provided capabilities`() {
        for (g in listOf(
            Gap.OFFLINE_ENGINE_IMPLEMENTATIONS, Gap.SIXTEEN_DOMAIN_COVERAGE,
            Gap.THREE_BACKEND_MODEL, Gap.FORTY_EIGHT_TOOL_INVENTORY,
            Gap.EIGHTEEN_AGENT_TOOL_DEFINITIONS, Gap.TOOLCATALOG_REGISTRATION,
            Gap.AGENTTOOLS_PUBLICATION, Gap.TOOLCALLPOLICY_TIER,
            Gap.CHATVIEWMODEL_DISPATCH, Gap.AUTHORIZATION_TOKEN_GATE,
            Gap.TARGET_ALLOWLIST_GATE, Gap.SCOPE_GATE,
            Gap.FAIL_CLOSED_OFFENSIVE_DEFAULT, Gap.EXTERNAL_BACKEND_NEEDS_BACKEND,
            Gap.OFFSEC_INSTALL_COMMAND_PINNED, Gap.STANDARD_BOOTSTRAP_EXCLUDES_OFFSEC,
            Gap.CVSS31_REAL_FORMULA, Gap.JWT_ALG_NONE_DETECTION,
            Gap.CSP_WEAKNESS_DETECTION, Gap.SECRET_SCAN_FIVE_FAMILIES,
            Gap.IOC_TEN_FAMILIES, Gap.REDACTED_NDJSON_ONLY,
            Gap.CI_VERIFIER_STRICT, Gap.DOCS_NEW_SECURITY_TOOLCHAIN,
            Gap.FULL_HISTORY_RETROSPECTIVE,
        )) {
            assertEquals(g.name, Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two partial capabilities are the honest limits`() {
        assertEquals(Status.PARTIAL, M.status(Gap.SANDBOX_OFFSEC_AVAILABILITY))
        assertEquals(Status.PARTIAL, M.status(Gap.EXTERNAL_ENGINE_ADAPTERS))
        assertTrue(M.BY_GAP.getValue(Gap.SANDBOX_OFFSEC_AVAILABILITY)
            .residual.contains("ZERO"))
        assertTrue(M.BY_GAP.getValue(Gap.EXTERNAL_ENGINE_ADAPTERS)
            .residual.contains("none of them has an on-device backend"))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.REAL_NMAP_SQLMAP_EXECUTION, Gap.ANDROID_KERNEL_PACKET_CAPTURE,
            Gap.LIVE_THREAT_INTEL_FEED, Gap.MALWARE_SANDBOX_DETONATION,
            Gap.HARDWARE_BACKED_KEY_ATTESTATION, Gap.REAL_DEVICE_PENTEST_VALIDATION,
        )) {
            assertEquals(g.name, Status.ABSENT, M.status(g))
        }
        assertEquals(6, M.absent().size)
    }

    @Test fun `all six ABSENT rows are repo wide zero hits`() {
        for (g in M.absent()) {
            assertTrue(g.name, M.BY_GAP.getValue(g).evidence.contains("0 hits"))
        }
    }

    @Test fun `required gates grow from 54 to 55`() {
        val gates = M.requiredGates()
        for (g in listOf(
            "single_github_flavour", "fail_closed_release_signing",
            "strict_source_audit_in_ci", "eval_scorecard_in_ci",
            "shared_crash_redaction_rules", "shared_config_audit_redaction",
            "i18n_coverage_ci_gate", "share_clipdata_ci_gate",
            "security_toolchain_ci_gate",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(55, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("security-surface", j.getString("event"))
        assertEquals("board24-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(24, j.getInt("board_count"))
        assertEquals(110, j.getInt("security_toolchain_doc_lines"))
        assertEquals(0, j.getInt("security_toolchain_doc_lines_at_head"))
        assertEquals(39, j.getInt("toolcatalog_rows_before"))
        assertEquals(57, j.getInt("toolcatalog_rows_after"))
        assertEquals(14, j.getInt("toolcatalog_categories_before"))
        assertEquals(15, j.getInt("toolcatalog_categories_after"))
        assertEquals(18, j.getInt("agent_tools"))
        assertEquals(48, j.getInt("inventory_tools"))
        assertEquals(16, j.getInt("domains"))
        assertEquals(25, j.getInt("on_device_tools"))
        assertEquals(15, j.getInt("sandbox_tools"))
        assertEquals(8, j.getInt("external_tools"))
        assertEquals(13, j.getInt("authorized_only"))
        assertEquals(33, j.getInt("capabilities"))
        assertEquals(25, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(55, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("real_nmap_sqlmap_execution"))
        assertTrue(j.getString("gates").contains("security_toolchain_ci_gate"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no target or token`() {
        val s = M.line()
        assertFalse(s.contains("AUTH-"))
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("/storage"))
    }

    // ---- numbering / baseline ----------------------------------------------

    @Test fun `the contract documents the numbering landscape`() {
        val s = ProductionSources.read("security/contract/SecuritySurfaceContract.kt")
        assertTrue(s.contains("no `board 24` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("board15-1"))
        assertTrue(s.contains("board17-1"))
        assertTrue(s.contains("board19-1"))
        assertTrue(s.contains("board20-1"))
        assertTrue(s.contains("board21-1"))
        assertTrue(s.contains("board23-1"))
        assertTrue(s.contains("from 54 to"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `the contract separates board 24 from its neighbours`() {
        val s = ProductionSources.read("security/contract/SecuritySurfaceContract.kt")
        assertTrue(s.contains("SCOPE LINE"))
        assertTrue(s.contains("24th and final board"))
        assertTrue(s.contains("DOCUMENT BASELINE"))
        assertTrue(s.contains("thirteenth direction"))
        assertTrue(s.contains("full 24-board retrospective"))
        assertTrue(s.contains("211 -> 220 -> 227 -> 234"))
    }

    @Test fun `the contract object stays pure JVM`() {
        val s = ProductionSources.read("security/contract/SecuritySurfaceContract.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import androidx."))
        assertFalse(s.contains("import org.json"))
        assertFalse(s.contains("buildList"))
        assertTrue(s.contains("board24-1"))
    }

    // ---- real fix wiring ----------------------------------------------------

    @Test fun `the workflow runs all four CI gates`() {
        val f = docFile(".github/workflows/android.yml") ?: return
        val s = f.readText()
        for (x in listOf(
            "python3 scripts/audit-sources.py --strict",
            "python3 scripts/verify_i18n_coverage.py --strict",
            "python3 scripts/verify_share_clipdata.py --strict",
            "python3 scripts/verify_security_toolchain.py --strict",
            "security-toolchain.txt",
        )) {
            assertTrue("missing workflow step: $x", s.contains(x))
        }
        // The whole-file line count used to be pinned here. It failed on every
        // unrelated workflow edit (a new job, a comment) and proved nothing about
        // security: what matters is that each gate is present exactly once.
        for (x in listOf(
            "python3 scripts/audit-sources.py --strict",
            "python3 scripts/verify_i18n_coverage.py --strict",
            "python3 scripts/verify_share_clipdata.py --strict",
            "python3 scripts/verify_security_toolchain.py --strict",
        )) {
            assertEquals("gate must appear once: $x", 1, s.split(x).size - 1)
        }
    }

    @Test fun `de-injecting board 24 restores the board-23 workflow state`() {
        val f = docFile(".github/workflows/android.yml") ?: return
        val local = f.readText()
        val b24 = ("      # Board 24: the security toolchain must stay registered, gated and\n"
            + "      # inventoried. This gate fails if an offensive tool loses its\n"
            + "      # authorisation gate or a tool claims a backend it does not have.\n"
            + "      - name: Verify security toolchain registration\n"
            + "        run: |\n"
            + "          python3 scripts/verify_security_toolchain.py --strict | tee security-toolchain.txt\n")
        val a23 = "            i18n-coverage.txt\n            share-clipdata.txt\n"
        val a24 = a23 + "            security-toolchain.txt\n"
        assertEquals(1, local.split(b24).size - 1)
        assertEquals(1, local.split(a24).size - 1)
        val no24 = run {
            val i = local.indexOf(b24)
            val stripped = if (i >= 0) local.substring(0, i) + local.substring(i + b24.length) else local
            val j = stripped.indexOf(a24)
            if (j >= 0) stripped.substring(0, j) + a23 + stripped.substring(j + a24.length) else stripped
        }
        // De-injection must remove exactly the board-24 block and nothing else.
        // An absolute line count was the old proxy and broke on unrelated edits.
        fun countLines(t: String) = t.split("\n").size - if (t.endsWith("\n")) 1 else 0
        // 6 lines of the block, plus the one artifact-list entry it adds.
        assertEquals(
            "de-injection must remove only the board-24 block and its artifact entry",
            b24.count { it == '\n' } + 1,
            countLines(local) - countLines(no24),
        )
        assertTrue(no24.contains("Verify outbound share clipData grants"))
        assertTrue(no24.contains("Verify i18n coverage against resources"))
        assertTrue(no24.contains("python3 scripts/check-cli-assets.py"))
    }

    @Test fun `the new security doc keeps the required markers`() {
        val d = docFile("docs/security-toolchain.md")?.readText() ?: return
        for (x in listOf(
            "# 网络安全工具链", "board24-1", "没有 `board 24` 标签", "0 命中",
            "第十三种方向", "16 个域", "48 个工具", "三种后端",
            "ON_DEVICE（25 个", "SANDBOX（15 个", "EXTERNAL（8 个",
            "18 个具名工具", "13 个攻击性引擎默认拒绝", "空 allowlist",
            "NEEDS_BACKEND", "minis-sandbox install offsec offsec-py",
            "2 个 PARTIAL", "6 个 ABSENT", "没有 kotlinc",
            "security_boundary", "grep -v '^offsec'",
        )) {
            assertTrue("missing docs marker: $x", d.contains(x))
        }
    }

    @Test fun `tools md and security md gained board-24 sections`() {
        val t = docFile("docs/tools.md")?.readText() ?: return
        val s = docFile("docs/security.md")?.readText() ?: return
        assertTrue(t.contains("Network-security toolchain (board24-1)"))
        assertTrue(t.contains("SECURITY"))
        assertTrue(s.contains("十三、网络安全工具链（board24-1，最终板块）"))
        assertTrue(s.contains("NEEDS_BACKEND"))
    }

    @Test fun `the full-history retrospective exists`() {
        val f = File("板块24_全历史回顾.md").takeIf { it.isFile }
            ?: File("../板块24_全历史回顾.md")
        if (!f.isFile()) return
        val s = f.readText()
        assertTrue(s.contains("24 个板块"))
        assertTrue(s.contains("板块 01"))
        assertTrue(s.contains("板块 23"))
        assertTrue(s.contains("未推送"))
    }

    @Test fun `ChatViewModel emits all accumulated contract lines`() {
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
            "SecuritySurfaceContract.line(", "secCatalog.audit()",
            "secGateway.audit()", "secEngine.audit()",
            "i18nCoverage.audit()", "configIntegrity.audit()",
        )) {
            assertTrue("missing $x", s.contains(x))
        }
    }

    @Test fun `boards 08 through 24 keep their version strings`() {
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
            "share/contract/ShareSurfaceContract.kt" to "board23-1",
            "security/contract/SecuritySurfaceContract.kt" to "board24-1",
        )) {
            assertTrue("$f $v",
                ProductionSources.read(f).contains("POLICY_VERSION = \"$v\""))
        }
    }

    @Test fun `earlier capability counts stay intact`() {
        val tests = listOf(
            "i18n/contract/I18nSurfaceWiringTest.kt",
            "diagnostics/contract/DiagnosticsSurfaceWiringTest.kt",
            "config/contract/ConfigurationSurfaceWiringTest.kt",
            "share/contract/ShareSurfaceWiringTest.kt",
        )
        val all = tests.joinToString("\n") { testSource(it) }
        for (x in listOf(
            "there are 29 capabilities with 21 provided 2 partial and 6 absent",
            "there are 30 capabilities with 22 provided 2 partial and 6 absent",
            "there are 31 capabilities with 23 provided 2 partial and 6 absent",
            "there are 32 capabilities with 24 provided 2 partial and 6 absent",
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
