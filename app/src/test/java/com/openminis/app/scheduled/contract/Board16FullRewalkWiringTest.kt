package com.openminis.app.scheduled.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board16FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.scheduled.contract.ScheduledRunOutcomePolicy.audit()",
        "com.openminis.app.scheduled.contract.MisfireLedger.audit()",
        "com.openminis.app.scheduled.contract.ScheduledZonePolicy.audit()",
        "com.openminis.app.scheduled.contract.RRuleLiteExpander.audit()",
        "com.openminis.app.scheduled.contract.ScheduleSloProbe.line()",
        "com.openminis.app.scheduled.contract.ScheduledContractCalibration.line()",
        "com.openminis.app.scheduled.contract.ScheduledAuditBridge.line()",
        "com.openminis.app.scheduled.contract.ScheduledCapabilityProbe.line()",
        "com.openminis.app.scheduled.contract.ScheduledScorecard.line()",
    )

    @Test fun `the loop emits all nine board16 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        val anchor = vm.indexOf(
            "com.openminis.app.scheduled.contract.ScheduledTaskSurfaceContract.line(")
        val before = vm.indexOf(
            "com.openminis.app.service.contract.ForegroundServiceSurfaceContract.line(", anchor)
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board16 surface line", at > anchor)
            assertTrue("$fq must precede the board17 service line", at < before)
        }
    }

    @Test fun `boards 15 to 17 evidence lines are untouched`() {
        for (fq in listOf(
            "com.openminis.app.i18n.contract.LanguageScorecard.line()",
            "com.openminis.app.i18n.contract.LanguageSurfaceContract.line(",
            "com.openminis.app.scheduled.contract.ScheduledTaskSurfaceContract.line(",
            "com.openminis.app.scheduled.contract.RecurrenceGuard",
            "com.openminis.app.scheduled.contract.ScheduledRunReliabilityGuard",
            "com.openminis.app.service.contract.ForegroundServiceSurfaceContract.line(",
        )) assertTrue(fq, vm.contains(fq))
    }

    @Test fun `the eight new objects are pure JVM`() {
        for (rel in listOf(
            "scheduled/contract/ScheduledRunOutcomePolicy.kt",
            "scheduled/contract/MisfireLedger.kt",
            "scheduled/contract/ScheduledZonePolicy.kt",
            "scheduled/contract/RRuleLiteExpander.kt",
            "scheduled/contract/ScheduleSloProbe.kt",
            "scheduled/contract/ScheduledContractCalibration.kt",
            "scheduled/contract/ScheduledAuditBridge.kt",
            "scheduled/contract/ScheduledCapabilityProbe.kt",
            "scheduled/contract/ScheduledScorecard.kt",
        )) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has board16-2 version", s.contains("POLICY_VERSION = \"board16-2\""))
        }
    }

    @Test fun `the shipped 25 row contract is not rewritten`() {
        val s = ProductionSources.read("scheduled/contract/ScheduledTaskSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board16-1\""))
        assertTrue(s.contains("const val PROVIDED_COUNT = 17"))
        assertTrue(s.contains("const val PARTIAL_COUNT = 2"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertTrue(s.contains("const val EXISTING_SCHEDULED_TESTS = 145"))
        assertTrue(ScheduledContractCalibration.contractSelfConsistent())
    }

    @Test fun `board 17 owns foreground service and notification boundaries`() {
        val s = ProductionSources.read("service/contract/ForegroundServiceSurfaceContract.kt")
        assertTrue(s.contains("object ForegroundServiceSurfaceContract"))
        val guard = ProductionSources.read("scheduled/contract/ScheduledRunOutcomePolicy.kt")
        assertFalse("scheduled decision layer must not start a foreground service",
            guard.contains("startForeground"))
        assertFalse("scheduled decision layer must not create a notification channel",
            guard.contains("NotificationChannel"))
    }

    @Test fun `no run outcome enters the security boundary`() {
        assertFalse(ScheduledAuditBridge.hasValue(
            "{\"event\":\"scheduled-x\",\"chain_seq\":null}", "chain_seq"))
        for (line in ScheduledAuditBridge.shippedEvidenceLines()) {
            assertFalse(ScheduledAuditBridge.hasValue(line, "trace_id"))
            assertTrue(line.contains("\"security_boundary\":false"))
        }
    }
}
