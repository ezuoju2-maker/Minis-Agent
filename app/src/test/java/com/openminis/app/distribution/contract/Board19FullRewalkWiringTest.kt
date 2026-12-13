package com.openminis.app.distribution.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board19FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.distribution.contract.DistributionResidueScan.line()",
        "com.openminis.app.distribution.contract.DistributionResidueScan.audit()",
        "com.openminis.app.distribution.contract.DistributionAuditCalibration.line()",
        "com.openminis.app.distribution.contract.ResidueReferenceCounter.line()",
        "com.openminis.app.distribution.contract.InstallSurfaceMutationHarness.line()",
        "com.openminis.app.distribution.contract.ReleaseAssetChecklist.audit()",
        "com.openminis.app.distribution.contract.VersionIdentitySourceOfTruth.line()",
        "com.openminis.app.distribution.contract.DistributionAuditBridge.line()",
        "com.openminis.app.distribution.contract.DistributionCapabilityProbe.line()",
        "com.openminis.app.distribution.contract.DistributionScorecard.line()",
    )

    @Test fun `the loop emits all ten board19 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        val anchor = vm.indexOf(
            "com.openminis.app.distribution.contract.DistributionSurfaceContract.line(")
        val before = vm.indexOf(
            "com.openminis.app.diagnostics.contract.DiagnosticsSurfaceContract.line(",
            anchor)
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board19 surface line", at > anchor)
            assertTrue("$fq must precede the board20 diagnostics line", at < before)
        }
    }

    @Test fun `boards 18 to 20 evidence lines are untouched`() {
        for (fq in listOf(
            "com.openminis.app.backup.contract.BackupScorecard.line()",
            "com.openminis.app.distribution.contract.DistributionSurfaceContract.line(",
            "com.openminis.app.distribution.contract.DistributionResiduePolicy",
            "com.openminis.app.distribution.contract.ReleaseIdentityGuard",
            "com.openminis.app.distribution.contract.InstallSurfaceGuard",
            "com.openminis.app.diagnostics.contract.DiagnosticsSurfaceContract.line(",
        )) assertTrue(fq, vm.contains(fq))
    }

    @Test fun `the comment precision fix is in place`() {
        assertTrue(vm.contains("these six log lines (seven source lines)"))
        assertFalse(vm.contains("these four lines make the 28-capability"))
    }

    @Test fun `the ten new objects are pure JVM`() {
        for (rel in listOf(
            "distribution/contract/DistributionResidueScan.kt",
            "distribution/contract/DistributionAuditCalibration.kt",
            "distribution/contract/ResidueReferenceCounter.kt",
            "distribution/contract/InstallSurfaceMutationHarness.kt",
            "distribution/contract/ReleaseAssetChecklist.kt",
            "distribution/contract/VersionIdentitySourceOfTruth.kt",
            "distribution/contract/DistributionAuditBridge.kt",
            "distribution/contract/DistributionCapabilityProbe.kt",
            "distribution/contract/DistributionScorecard.kt",
        )) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports androidx", s.contains("import androidx."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has board19-2 version",
                s.contains("POLICY_VERSION = \"board19-2\""))
        }
    }

    @Test fun `the shipped 28 row contract and its version are not rewritten`() {
        val s = ProductionSources.read(
            "distribution/contract/DistributionSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board19-1\""))
        assertTrue(s.contains("const val PROVIDED_COUNT = 20"))
        assertTrue(s.contains("const val PARTIAL_COUNT = 2"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertTrue(DistributionAuditCalibration.contractSelfConsistent())
        assertFalse(DistributionAuditCalibration.releaseIdentityMirrorMatchesGradle())
    }

    @Test fun `no updater no new dependency and no deletion was introduced`() {
        assertEquals(254, VersionIdentitySourceOfTruth.GRADLE_VERSION_CODE)
        assertEquals("2.2.23", VersionIdentitySourceOfTruth.GRADLE_VERSION_NAME)
        assertEquals(250, ReleaseIdentityGuard.VERSION_CODE)
        val vmText = vm
        assertFalse("no PackageInstaller call site should appear in the loop",
            vmText.contains("PackageInstaller("))
        assertFalse("no AppUpdateManager call site should appear in the loop",
            vmText.contains("AppUpdateManager("))
        for (rel in listOf(
            "distribution/contract/DistributionResidueScan.kt",
            "distribution/contract/ReleaseAssetChecklist.kt",
        )) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel must not import androidx.work",
                s.contains("import androidx.work"))
        }
        assertEquals(0, DistributionResidueScan.REMOVAL_LIST_SIZE)
    }

    @Test fun `no distribution content enters the security boundary`() {
        for (line in DistributionAuditBridge.shippedEvidenceLines()) {
            assertFalse(DistributionAuditBridge.hasValue(line, "trace_id"))
            assertTrue(line.contains("\"security_boundary\":false"))
        }
    }
}
