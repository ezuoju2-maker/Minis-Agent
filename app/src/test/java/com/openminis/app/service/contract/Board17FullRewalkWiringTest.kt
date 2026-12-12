package com.openminis.app.service.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board17FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.service.contract.ServiceTestInventory.audit()",
        "com.openminis.app.service.contract.FgsNotificationSafetyPolicy.audit()",
        "com.openminis.app.service.contract.ServiceContractCalibration.line()",
        "com.openminis.app.service.contract.FgsStartDecisionLedger.audit()",
        "com.openminis.app.service.contract.ClockRearmLedger.audit()",
        "com.openminis.app.service.contract.NotificationChannelRegistry.audit()",
        "com.openminis.app.service.contract.HandoffExecutionPlan.audit()",
        "com.openminis.app.service.contract.ServiceAuditBridge.line()",
        "com.openminis.app.service.contract.ServiceCapabilityProbe.line()",
        "com.openminis.app.service.contract.ServiceScorecard.line()",
    )

    @Test fun `the loop emits all ten board17 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        val anchor = vm.indexOf(
            "com.openminis.app.service.contract.ForegroundServiceSurfaceContract.line(")
        val before = vm.indexOf(
            "com.openminis.app.backup.contract.BackupSurfaceContract.line(", anchor)
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board17 surface line", at > anchor)
            assertTrue("$fq must precede the board18 backup line", at < before)
        }
    }

    @Test fun `boards 16 to 18 evidence lines are untouched`() {
        for (fq in listOf(
            "com.openminis.app.scheduled.contract.ScheduledScorecard.line()",
            "com.openminis.app.scheduled.contract.ScheduledAuditBridge.line()",
            "com.openminis.app.service.contract.ForegroundServiceSurfaceContract.line(",
            "com.openminis.app.service.contract.NotificationCapabilityGuard",
            "com.openminis.app.service.contract.ForegroundServiceStartPolicy",
            "com.openminis.app.service.contract.SystemBroadcastRecoveryGuard",
            "com.openminis.app.backup.contract.BackupSurfaceContract.line(",
        )) assertTrue(fq, vm.contains(fq))
    }

    @Test fun `the ten new objects are pure JVM`() {
        for (rel in listOf(
            "service/contract/ServiceTestInventory.kt",
            "service/contract/FgsNotificationSafetyPolicy.kt",
            "service/contract/ServiceContractCalibration.kt",
            "service/contract/FgsStartDecisionLedger.kt",
            "service/contract/ClockRearmLedger.kt",
            "service/contract/NotificationChannelRegistry.kt",
            "service/contract/HandoffExecutionPlan.kt",
            "service/contract/ServiceAuditBridge.kt",
            "service/contract/ServiceCapabilityProbe.kt",
            "service/contract/ServiceScorecard.kt",
        )) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has board17-2 version", s.contains("POLICY_VERSION = \"board17-2\""))
        }
    }

    @Test fun `the shipped 26 row contract is not rewritten`() {
        val s = ProductionSources.read(
            "service/contract/ForegroundServiceSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board17-1\""))
        assertTrue(s.contains("const val PROVIDED_COUNT = 18"))
        assertTrue(s.contains("const val PARTIAL_COUNT = 2"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertTrue(s.contains("const val EXISTING_SERVICE_TESTS = 342"))
        assertTrue(ServiceContractCalibration.contractSelfConsistent())
    }

    @Test fun `no WorkManager dependency was introduced`() {
        val s = ProductionSources.read("service/contract/HandoffExecutionPlan.kt")
        assertFalse("decision layer must not import androidx.work",
            s.contains("import androidx.work"))
        assertFalse("decision layer must not call NotificationManager",
            s.contains("NotificationManager"))
        val vmText = vm
        assertTrue(vmText.contains("com.openminis.app.service.contract.HandoffExecutionPlan.audit()"))
    }

    @Test fun `no notification content enters the security boundary`() {
        assertFalse(ServiceAuditBridge.hasValue(
            "{\"event\":\"service-x\",\"chain_seq\":null}", "chain_seq"))
        for (line in ServiceAuditBridge.shippedEvidenceLines()) {
            assertFalse(ServiceAuditBridge.hasValue(line, "trace_id"))
            assertTrue(line.contains("\"security_boundary\":false"))
        }
    }
}
