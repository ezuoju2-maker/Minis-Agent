package com.openminis.app.backup.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board18FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.backup.contract.BackupProducerReopenVerifier.audit()",
        "com.openminis.app.backup.contract.RestoreAtomicityPlan.audit()",
        "com.openminis.app.backup.contract.BackupTelemetrySchema.line()",
        "com.openminis.app.backup.contract.BackupContractCalibration.line()",
        "com.openminis.app.backup.contract.BackupContentPolicy.audit()",
        "com.openminis.app.backup.contract.ImportReplayGuard.audit()",
        "com.openminis.app.backup.contract.SingleFileImportPolicy.audit()",
        "com.openminis.app.backup.contract.BackupAuditBridge.line()",
        "com.openminis.app.backup.contract.BackupCapabilityProbe.line()",
        "com.openminis.app.backup.contract.BackupScorecard.line()",
    )

    @Test fun `the loop emits all ten board18 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        val anchor = vm.indexOf(
            "com.openminis.app.backup.contract.BackupSurfaceContract.line(")
        val before = vm.indexOf(
            "com.openminis.app.distribution.contract.DistributionSurfaceContract.line(",
            anchor)
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board18 surface line", at > anchor)
            assertTrue("$fq must precede the board19 distribution line", at < before)
        }
    }

    @Test fun `boards 17 to 19 evidence lines are untouched`() {
        for (fq in listOf(
            "com.openminis.app.service.contract.ServiceScorecard.line()",
            "com.openminis.app.service.contract.ServiceAuditBridge.line()",
            "com.openminis.app.backup.contract.BackupSurfaceContract.line(",
            "com.openminis.app.backup.contract.BackupExtractionPolicy",
            "com.openminis.app.backup.contract.BackupMigrationBoundaryGuard",
            "com.openminis.app.backup.contract.BackupRestoreConsistencyGuard",
            "com.openminis.app.distribution.contract.DistributionSurfaceContract.line(",
        )) assertTrue(fq, vm.contains(fq))
    }

    @Test fun `the ten new objects are pure JVM`() {
        for (rel in listOf(
            "backup/contract/BackupProducerReopenVerifier.kt",
            "backup/contract/RestoreAtomicityPlan.kt",
            "backup/contract/BackupTelemetrySchema.kt",
            "backup/contract/BackupContractCalibration.kt",
            "backup/contract/BackupContentPolicy.kt",
            "backup/contract/ImportReplayGuard.kt",
            "backup/contract/SingleFileImportPolicy.kt",
            "backup/contract/BackupAuditBridge.kt",
            "backup/contract/BackupCapabilityProbe.kt",
            "backup/contract/BackupScorecard.kt",
        )) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has board18-2 version", s.contains("POLICY_VERSION = \"board18-2\""))
        }
    }

    @Test fun `the shipped 27 row contract is not rewritten`() {
        val s = ProductionSources.read("backup/contract/BackupSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board18-1\""))
        assertTrue(s.contains("const val PROVIDED_COUNT = 19"))
        assertTrue(s.contains("const val PARTIAL_COUNT = 2"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertTrue(s.contains("const val BACKUP_PRODUCTION_FILES = 48"))
        assertTrue(BackupContractCalibration.contractSelfConsistent())
    }

    @Test fun `no WorkManager dependency or second import entry was introduced`() {
        for (rel in listOf(
            "backup/contract/RestoreAtomicityPlan.kt",
            "backup/contract/SingleFileImportPolicy.kt",
        )) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel must not import androidx.work",
                s.contains("import androidx.work"))
            assertFalse("$rel must not call NotificationManager",
                s.contains("NotificationManager"))
        }
        assertTrue(ProductionSources.read(
            "backup/contract/SingleFileImportPolicy.kt").contains("installed_in_ui=false"))
    }

    @Test fun `no backup content enters the security boundary`() {
        assertFalse(BackupAuditBridge.hasValue(
            "{\"event\":\"backup-x\",\"chain_seq\":null}", "chain_seq"))
        for (line in BackupAuditBridge.shippedEvidenceLines()) {
            assertFalse(BackupAuditBridge.hasValue(line, "trace_id"))
            assertTrue(line.contains("\"security_boundary\":false"))
        }
    }
}
