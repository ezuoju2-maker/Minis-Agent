package com.openminis.app.board24.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board24FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.board24.contract.Board24SurfaceContract.line()",
        "com.openminis.app.board24.contract.Board24Scorecard.line()",
        "com.openminis.app.board24.contract.Board24TruthSnapshot.line()",
        "com.openminis.app.board24.contract.Board24DocsTruth.line()",
        "com.openminis.app.board24.contract.Board24CapabilityProbe.line()",
        "com.openminis.app.board24.contract.Board24AuditBridge.line()",
        "com.openminis.app.board24.contract.SpeechCapabilityNegotiator.line()",
        "com.openminis.app.board24.contract.DataAssetRetentionPolicy.line()",
        "com.openminis.app.board24.contract.OffloadDegradePolicy.line()",
        "com.openminis.app.board24.contract.DebugSurfaceGate.line()",
        "com.openminis.app.board24.contract.TrustOriginPolicy.line()",
        "com.openminis.app.board24.contract.UrlMarkerPolicy.line()",
        "com.openminis.app.board24.contract.CleanupCandidateLedger.line()",
        "com.openminis.app.board24.contract.ReplayVerifier.line()",
        "com.openminis.app.board24.contract.CacheGovernanceGate.line()",
        "com.openminis.app.board24.contract.OutputCodec.line()",
        "com.openminis.app.board24.contract.ResourceBudgetLedger.line()",
    )

    private val newObjects = listOf(
        "board24/contract/Board24SurfaceContract.kt",
        "board24/contract/Board24Scorecard.kt",
        "board24/contract/Board24TruthSnapshot.kt",
        "board24/contract/Board24DocsTruth.kt",
        "board24/contract/Board24CapabilityProbe.kt",
        "board24/contract/Board24AuditBridge.kt",
        "board24/contract/SpeechCapabilityNegotiator.kt",
        "board24/contract/DataAssetRetentionPolicy.kt",
        "board24/contract/OffloadDegradePolicy.kt",
        "board24/contract/DebugSurfaceGate.kt",
        "board24/contract/TrustOriginPolicy.kt",
        "board24/contract/UrlMarkerPolicy.kt",
        "board24/contract/CleanupCandidateLedger.kt",
        "board24/contract/ReplayVerifier.kt",
        "board24/contract/CacheGovernanceGate.kt",
        "board24/contract/OutputCodec.kt",
        "board24/contract/ResourceBudgetLedger.kt",
    )

    @Test fun `the loop emits all seventeen board24 evidence lines`() {
        val anchor = vm.indexOf("// Board 24 (final board):")
        val before = vm.indexOf(
            "val fallbackProviders = buildFallbackProviders", anchor)
        val upstream = vm.indexOf(
            "com.openminis.app.share.contract.ShareCapabilityProbe.line()")
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        assertTrue(upstream > 0 && upstream < anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq not wired into ChatViewModel", at > 0)
            assertTrue("$fq must follow the board24 comment", at > anchor)
            assertTrue("$fq must precede fallbackProviders", at < before)
        }
    }

    @Test fun `the shipped board24 security segment and board23 lines are untouched`() {
        for (fq in listOf(
            "com.openminis.app.security.contract.SecuritySurfaceContract.line(",
            "com.openminis.app.security.tools.SecurityToolCatalog",
            "com.openminis.app.security.tools.SecurityToolDefinitions",
            "com.openminis.app.share.contract.ShareAuditBridge.line()",
            "com.openminis.app.share.contract.ShareCapabilityProbe.line()",
        )) assertTrue(fq, vm.contains(fq))
        assertTrue(vm.contains("// Board 24 (final board):"))
        assertTrue(vm.contains("// Board 23 full rewalk: bounded evidence"))
    }

    @Test fun `the seventeen new objects are pure JVM with board24-2 version`() {
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports androidx", s.contains("import androidx."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has board24-2 version",
                s.contains("POLICY_VERSION = \"board24-2\""))
        }
    }

    /** Independent recheck: the shipped 33-row security contract stays put. */
    @Test fun `the shipped security contract was not rewritten`() {
        val s = ProductionSources.read(
            "security/contract/SecuritySurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board24-1\""))
        assertTrue(s.contains("const val BOARD_COUNT = 24"))
        assertTrue(s.contains("const val PROVIDED_COUNT = 25"))
        assertEquals("board24-1", Board24SurfaceContract.SHIPPED_SECURITY_VERSION)
        assertEquals(33, Board24SurfaceContract.SHIPPED_SECURITY_GAPS)
        assertEquals(55, Board24SurfaceContract.SHIPPED_SECURITY_GATES)
    }

    @Test fun `the board24 CI verifier has strict and mutation selftest`() {
        val f = listOf(File("scripts/verify_board24_other.py"),
            File("../scripts/verify_board24_other.py")).firstOrNull { it.isFile }
            ?: return
        val s = f.readText()
        for (marker in listOf("--strict", "board24-2", "board24-1",
            "def errors_for", "--mutation", "SELFTEST", "mutation_selftest",
            "MISSING_DECISION_OBJECT", "FROZEN_CONTRACT_TAMPERED",
            "LOOP_EVIDENCE_LINE_REMOVED", "ACCEPTANCE_DOC_REMOVED",
            "COMMENT_ONLY_CONTROL", "MUTATION SELFTEST", "security_boundary")) {
            assertTrue("verifier missing $marker", s.contains(marker))
        }
    }

    @Test fun `no forbidden updater identifier enters the new sources`() {
        val banned = listOf("Update" + "Checker", "Update" + "Policy",
            "RELEASE" + "_REPO", "updates." + "channel",
            "PackageInstaller." + "Session")
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            for (b in banned) assertFalse("$rel contains $b", s.contains(b))
        }
    }

    @Test fun `no receiver uploader exporter or cloud sdk was added`() {
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel must not import androidx.work",
                s.contains("import androidx.work"))
            assertFalse("$rel must not declare an exporter",
                s.contains("exporter_present\":true"))
            assertFalse("$rel must not declare an OTLP receiver",
                s.contains("otlp_receiver_present\":true"))
        }
        assertFalse("no PackageInstaller call site should appear in the loop",
            vm.contains("PackageInstaller("))
    }

    @Test fun `no text uri or path enters the security boundary`() {
        for (line in Board24AuditBridge.shippedEvidenceLines()) {
            assertFalse(Board24AuditBridge.hasValue(line, "trace_id"))
            assertTrue(line.contains("\"security_boundary\":false"))
            assertTrue(line.length <= 1800)
        }
    }

    @Test fun `the audit bridge delegates to board twenty three only`() {
        val s = ProductionSources.read("board24/contract/Board24AuditBridge.kt")
        assertTrue(s.contains("ShareAuditBridge.CHAIN_FIELD_NAMES"))
        assertTrue(s.contains("ShareAuditBridge.attach("))
        assertTrue(s.contains("parallel_bridge_created"))
        assertFalse(s.contains("fun buildChainImpl"))
    }

    @Test fun `locked docs were not rewritten`() {
        val sharing = File("docs/sharing.md")
        if (sharing.isFile) assertEquals(106, splitLines(sharing.readText()).size)
        val security = File("docs/security-toolchain.md")
        if (security.isFile) assertEquals(110,
            splitLines(security.readText()).size)
        for (rel in listOf("security/contract/SecuritySurfaceContract.kt",
            "share/contract/ShareScorecard.kt")) {
            val s = ProductionSources.read(rel)
            assertTrue("$rel must keep its shipped version",
                s.contains("POLICY_VERSION = \"board24-1\"") ||
                    s.contains("POLICY_VERSION = \"board23-2\""))
        }
    }

    @Test fun `gap contract enum and rows align by three splits`() {
        val c = Board24SurfaceContract
        assertEquals(36, Board24SurfaceContract.Gap.values().size)
        assertEquals(33, c.GAPS.size)
        assertEquals(Board24SurfaceContract.Gap.values().take(c.GAPS.size).toList(),
            c.GAPS.map { it.gap })
        val (p, part, a) = c.counts()
        assertEquals(31, p); assertEquals(2, part); assertEquals(3, a)
        assertEquals(8, c.requiredGates().size)
        assertEquals(8, c.requiredGates().toSet().size)
        for (g in c.GAPS) assertTrue(g.evidence.isNotBlank())
    }

    private fun splitLines(text: String): List<String> = text.split("\n").let {
        if (it.last().isEmpty()) it.dropLast(1) else it
    }
}
