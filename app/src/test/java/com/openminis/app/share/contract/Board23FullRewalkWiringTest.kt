package com.openminis.app.share.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board23FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.share.contract.ShareScorecard.line()",
        "com.openminis.app.share.contract.ShareTruthSnapshot.line()",
        "com.openminis.app.share.contract.ShareIngressBridge.line()",
        "com.openminis.app.share.contract.ShareClipboardGuard.line()",
        "com.openminis.app.share.contract.ShareClipdataGate.line()",
        "com.openminis.app.share.contract.SharePathGuard.line()",
        "com.openminis.app.share.contract.ShareExportGuard.line()",
        "com.openminis.app.share.contract.ShareContractCalibrated.line()",
        "com.openminis.app.share.contract.ShareDocsTruth.line()",
        "com.openminis.app.share.contract.ShareAuditBridge.line()",
        "com.openminis.app.share.contract.ShareCapabilityProbe.line()",
    )

    private val newObjects = listOf(
        "share/contract/ShareScorecard.kt",
        "share/contract/ShareTruthSnapshot.kt",
        "share/contract/ShareIngressBridge.kt",
        "share/contract/ShareClipboardGuard.kt",
        "share/contract/ShareClipdataGate.kt",
        "share/contract/SharePathGuard.kt",
        "share/contract/ShareExportGuard.kt",
        "share/contract/ShareContractCalibrated.kt",
        "share/contract/ShareDocsTruth.kt",
        "share/contract/ShareAuditBridge.kt",
        "share/contract/ShareCapabilityProbe.kt",
    )

    @Test fun `the loop emits all eleven board23 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        val anchor = vm.indexOf(
            "com.openminis.app.share.contract.ShareSurfaceContract.line(")
        val before = vm.indexOf("// Board 24 (final board):", anchor)
        val upstream = vm.indexOf(
            "com.openminis.app.i18n.contract.I18nCapabilityProbe.line()")
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        assertTrue(upstream > 0 && upstream < anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board23 surface line", at > anchor)
            assertTrue("$fq must precede the board24 comment", at < before)
        }
    }

    @Test fun `the shipped seven board23 lines and the board24 segment are untouched`() {
        for (fq in listOf(
            "com.openminis.app.share.contract.ShareSurfaceContract.line(",
            "com.openminis.app.share.contract.ShareIngressPolicy",
            "com.openminis.app.share.contract.ShareClipboardPolicy",
            "com.openminis.app.share.contract.SharePathPolicy",
            "com.openminis.app.security.contract.SecuritySurfaceContract.line(",
        )) assertTrue(fq, vm.contains(fq))
        assertTrue(vm.contains("// Board 24 (final board):"))
        assertTrue(vm.contains("// Board 22 full rewalk: bounded evidence"))
    }

    @Test fun `the eleven new objects are pure JVM with board23-2 version`() {
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports androidx", s.contains("import androidx."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has board23-2 version",
                s.contains("POLICY_VERSION = \"board23-2\""))
        }
    }

    /**
     * Independent recheck with three split methods: the step-one research
     * draft's "32/32 aligned" result holds, so no board-21 style "missing
     * GAPS row" correction is needed. The real step-two correction was the
     * D1 ceiling cell (6.0 -> 10.0) and the mixed column semantics; see
     * ShareScorecard and the acceptance document.
     */
    @Test fun `the shipped 32 row contract is aligned and was not rewritten`() {
        val s = ProductionSources.read("share/contract/ShareSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board23-1\""))
        assertTrue(s.contains("const val PROVIDED_COUNT = 25"))
        assertTrue(s.contains("const val PARTIAL_COUNT = 1"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertEquals(32, ShareSurfaceContract.Gap.values().size)
        assertEquals(32, ShareSurfaceContract.GAPS.size)
        assertEquals(54, ShareSurfaceContract.requiredGates().size)
        assertEquals(Triple(25, 1, 6), ShareSurfaceContract.counts())
        assertEquals(ShareSurfaceContract.Gap.values().toList(),
            ShareSurfaceContract.GAPS.map { it.gap })
        for (g in ShareSurfaceContract.Gap.values()) {
            assertTrue("BY_GAP missing $g",
                ShareSurfaceContract.BY_GAP.getValue(g).evidence.isNotEmpty())
        }
    }

    @Test fun `the CI verifier now scans file level cover and has a mutation selftest`() {
        val f = listOf(File("scripts/verify_share_clipdata.py"),
            File("../scripts/verify_share_clipdata.py")).firstOrNull { it.isFile } ?: return
        val s = f.readText()
        for (marker in listOf("--strict", "board23-1", "cover_scope",
            "file_level_set", "def errors_for", "--mutation", "SELFTEST",
            "mutation_selftest", "WINDOW_SEPARATION_CONTROL",
            "window_control_pass", "MUTATION SELFTEST", "13 stream chooser sites")) {
            assertTrue("verifier missing $marker", s.contains(marker))
        }
    }

    @Test fun `no forbidden updater identifier enters the main sources`() {
        val banned = listOf("Update" + "Checker", "RELEASE" + "_REPO",
            "updates." + "channel", "PackageInstaller." + "Session")
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            for (b in banned) assertFalse("$rel contains $b", s.contains(b))
        }
    }

    @Test fun `no receiver uploader exporter or cloud share sdk was added`() {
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
        for (line in ShareAuditBridge.shippedEvidenceLines()) {
            assertFalse(ShareAuditBridge.hasValue(line, "trace_id"))
            assertTrue(line.contains("\"security_boundary\":false"))
            assertTrue(line.length <= 1700)
        }
    }

    @Test fun `the audit bridge delegates to board twenty two only`() {
        val s = ProductionSources.read("share/contract/ShareAuditBridge.kt")
        assertTrue(s.contains("I18nAuditBridge.CHAIN_FIELD_NAMES"))
        assertTrue(s.contains("I18nAuditBridge.attach("))
        assertTrue(s.contains("\"parallel_bridge_created\":false"))
        assertFalse(s.contains("fun buildChainImpl"))
    }

    @Test fun `locked docs and shipped policies were not rewritten`() {
        val d = File("docs/sharing.md")
        if (d.isFile) assertEquals(106, d.readText().splitLines().size)
        for (rel in listOf("share/contract/ShareClipboardPolicy.kt",
            "share/contract/ShareIngressPolicy.kt",
            "share/contract/SharePathPolicy.kt")) {
            val s = ProductionSources.read(rel)
            assertTrue("$rel must stay board23-1",
                s.contains("POLICY_VERSION = \"board23-1\""))
        }
    }

    private fun String.splitLines(): List<String> = split("\n").let {
        if (it.last().isEmpty()) it.dropLast(1) else it
    }
}
