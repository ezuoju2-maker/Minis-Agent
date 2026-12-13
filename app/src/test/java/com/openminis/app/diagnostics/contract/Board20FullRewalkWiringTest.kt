package com.openminis.app.diagnostics.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board20FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.diagnostics.contract.EvidenceFieldGate.line()",
        "com.openminis.app.diagnostics.contract.RedactionMutationCorpus.line()",
        "com.openminis.app.diagnostics.contract.TraceReverseIndex.line()",
        "com.openminis.app.diagnostics.contract.AuditRotationLinker.line()",
        "com.openminis.app.diagnostics.contract.DiagnosticsDocsTruth.line()",
        "com.openminis.app.diagnostics.contract.MetricRegistryLite.line()",
        "com.openminis.app.diagnostics.contract.SloDenominatorModel.line()",
        "com.openminis.app.diagnostics.contract.DiagnosticsAuditBridge.line()",
        "com.openminis.app.diagnostics.contract.DiagnosticsCapabilityProbe.line()",
        "com.openminis.app.diagnostics.contract.DiagnosticsScorecard.line()",
    )

    private val newObjects = listOf(
        "diagnostics/contract/EvidenceFieldGate.kt",
        "diagnostics/contract/RedactionMutationCorpus.kt",
        "diagnostics/contract/TraceReverseIndex.kt",
        "diagnostics/contract/AuditRotationLinker.kt",
        "diagnostics/contract/DiagnosticsDocsTruth.kt",
        "diagnostics/contract/MetricRegistryLite.kt",
        "diagnostics/contract/SloDenominatorModel.kt",
        "diagnostics/contract/DiagnosticsAuditBridge.kt",
        "diagnostics/contract/DiagnosticsCapabilityProbe.kt",
        "diagnostics/contract/DiagnosticsScorecard.kt",
    )

    @Test fun `the loop emits all ten board20 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        val anchor = vm.indexOf(
            "com.openminis.app.diagnostics.contract.DiagnosticsSurfaceContract.line(")
        val before = vm.indexOf(
            "com.openminis.app.config.contract.ConfigurationSurfaceContract.line(",
            anchor)
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board20 surface line", at > anchor)
            assertTrue("$fq must precede the board21 config line", at < before)
        }
    }

    @Test fun `boards 19 to 21 evidence lines are untouched`() {
        for (fq in listOf(
            "com.openminis.app.distribution.contract.DistributionScorecard.line()",
            "com.openminis.app.diagnostics.contract.DiagnosticsSurfaceContract.line(",
            "com.openminis.app.diagnostics.contract.RedactionBoundaryGuard",
            "com.openminis.app.diagnostics.contract.DiagnosticSignalGuard",
            "com.openminis.app.diagnostics.contract.LogRetentionGuard",
            "com.openminis.app.config.contract.ConfigurationSurfaceContract.line(",
        )) assertTrue(fq, vm.contains(fq))
    }

    @Test fun `the ten new objects are pure JVM with board20-2 version`() {
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports androidx", s.contains("import androidx."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has board20-2 version",
                s.contains("POLICY_VERSION = \"board20-2\""))
        }
    }

    @Test fun `the shipped 29 row contract and its version are not rewritten`() {
        val s = ProductionSources.read(
            "diagnostics/contract/DiagnosticsSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board20-1\""))
        assertTrue(s.contains("const val PROVIDED_COUNT = 21"))
        assertTrue(s.contains("const val PARTIAL_COUNT = 2"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertEquals(29, DiagnosticsSurfaceContract.Gap.values().size)
        assertEquals(29, DiagnosticsSurfaceContract.GAPS.size)
        assertEquals(51, DiagnosticsSurfaceContract.requiredGates().size)
        assertEquals(Triple(21, 2, 6), DiagnosticsSurfaceContract.counts())
    }

    @Test fun `no forbidden updater identifier enters the main sources`() {
        val banned = listOf("Update" + "Checker", "RELEASE" + "_REPO",
            "updates." + "channel", "PackageInstaller." + "Session")
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            for (b in banned) assertFalse("$rel contains $b", s.contains(b))
        }
    }

    @Test fun `no receiver uploader exporter or new dependency was added`() {
        for (rel in newObjects) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel must not import androidx.work",
                s.contains("import androidx.work"))
            assertFalse("$rel must not declare an OTLP receiver",
                s.contains("otlp_receiver_present\":true"))
            assertFalse("$rel must not declare an exporter",
                s.contains("exporter_present\":true"))
        }
        assertFalse("no PackageInstaller call site should appear in the loop",
            vm.contains("PackageInstaller("))
    }

    @Test fun `no diagnostics content enters the security boundary`() {
        for (line in DiagnosticsAuditBridge.shippedEvidenceLines()) {
            assertFalse(DiagnosticsAuditBridge.hasValue(line, "trace_id"))
            assertTrue(line.contains("\"security_boundary\":false"))
        }
    }
}
