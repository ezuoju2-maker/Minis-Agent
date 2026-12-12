package com.openminis.app.devicecontrol

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board07FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val svc: String by lazy { ProductionSources.read("accessibility/MinisAccessibilityService.kt") }
    private val journal: String by lazy { ProductionSources.read("devicecontrol/ActionJournal.kt") }
    private val rubric: String by lazy { ProductionSources.read("devicecontrol/DeviceControlRubric.kt") }

    @Test
    fun `the loop emits all five new board07 evidence lines`() {
        for (name in listOf(
            "DeviceActionEvidence", "DeviceOutcomePolicy", "DeviceCapabilityProbe",
            "DeviceAuditBridge", "DeviceScorecard",
        )) {
            assertTrue(
                "$name not wired into ChatViewModel",
                vm.contains("com.openminis.app.devicecontrol.$name.line()"),
            )
        }
        val after = vm.indexOf("com.openminis.app.web.BrowserScorecard.line()")
        assertTrue(vm.indexOf("DeviceActionEvidence.line()") > after)
        assertTrue(vm.indexOf("DeviceScorecard.line()") > after)
        // Board 06 lines are untouched.
        assertTrue(vm.contains("com.openminis.app.web.BrowserUrlEvidence.line()"))
        assertTrue(vm.contains("com.openminis.app.web.BrowserAuditBridge.line()"))
    }

    @Test
    fun `the host service records every gesture lifecycle transition`() {
        for (token in listOf(
            "gestureLedger", ".sent(", ".acked(gestureId)", ".cancelled(gestureId)",
            ".unknown(gestureId", ".disconnect(\"service-unbind\")",
            ".disconnect(\"service-destroy\")", ".reconcile(emptySet())",
        )) {
            assertTrue("missing $token", svc.contains(token))
        }
        // The screenshot path stays on API 30 takeScreenshot, not the API 34
        // global action: the shipped code never used the wrong constant.
        assertFalse(svc.contains("GLOBAL_ACTION_TAKE_SCREENSHOT"))
        assertTrue(svc.contains("takeScreenshot(displayId"))
    }

    @Test
    fun `ActionJournal carries correlation and replay fields`() {
        for (key in listOf(
            "trace_id", "span_id", "session_id", "chain_seq", "event_hash",
            "evidence_class", "runtime_class", "side_effect", "replay_allowed",
        )) {
            assertTrue("missing $key", journal.contains(key))
        }
        assertTrue(journal.contains("fun replayAllowed(r: Record)"))
        assertTrue(journal.contains("fun verifyReplay()"))
        assertTrue(journal.contains("fun exportBridged("))
        assertTrue(journal.contains("DeviceAuditBridge.attach("))
        assertTrue(journal.contains("bareLine"))
    }

    @Test
    fun `the five new objects are pure JVM`() {
        for (name in listOf(
            "DeviceActionEvidence", "DeviceOutcomePolicy", "DeviceAuditBridge",
            "DeviceCapabilityProbe", "DeviceScorecard",
        )) {
            val src = ProductionSources.read("devicecontrol/$name.kt")
            assertFalse("$name has an Android import", src.contains("import android."))
            assertFalse("$name has an org.json import", src.contains("import org.json"))
        }
    }

    @Test
    fun `the old 12 dimension rubric is still shipped as historical evidence`() {
        assertTrue(rubric.contains("object DeviceControlRubric"))
        assertTrue(rubric.contains("deviceOnly"))
    }

    @Test
    fun `the new objects keep the quantified contracts`() {
        assertTrue(ProductionSources.read("devicecontrol/DeviceActionEvidence.kt")
            .contains("FULL_SUITE_SAMPLES = 10_000"))
        assertTrue(ProductionSources.read("devicecontrol/DeviceActionEvidence.kt")
            .contains("legacyKeyCollisions"))
        assertTrue(ProductionSources.read("devicecontrol/DeviceOutcomePolicy.kt")
            .contains("UNKNOWN_OUTCOME"))
        assertTrue(ProductionSources.read("devicecontrol/DeviceAuditBridge.kt")
            .contains("BrowserAuditBridge.backref"))
        assertTrue(ProductionSources.read("devicecontrol/DeviceCapabilityProbe.kt")
            .contains("RuntimeEvidenceLedger"))
        assertTrue(ProductionSources.read("devicecontrol/DeviceScorecard.kt")
            .contains("RuntimeScorecard.CAP_NO_EVIDENCE"))
    }

    @Test
    fun `end to end both scorecard views are reported honestly`() {
        val a = DeviceActionEvidence.actionability(samples = 500)
        val r = DeviceActionEvidence.reorder()
        val b = DeviceAuditBridge.backref(rows = 200)
        val probe = DeviceCapabilityProbe.line()
        val score = DeviceScorecard.line()
        assertTrue(a.clean)
        assertTrue(r.clean)
        assertTrue(b.clean)
        assertTrue(probe.contains("\"invariant_violations\":0"))
        assertTrue(score.contains("\"claim_9_pass\":true"))
        assertFalse(score.contains("\"strict_claim_9_pass\":true"))
        assertTrue(score.contains("\"platform_hard_ceiling\":true"))
    }

    @Test
    fun `the five startup lines are bounded single line NDJSON`() {
        val lines = listOf(
            DeviceActionEvidence.line(),
            DeviceOutcomePolicy.line(),
            DeviceCapabilityProbe.line(),
            DeviceAuditBridge.line(rows = 50),
            DeviceScorecard.line(),
        )
        for (l in lines) {
            assertFalse(l.contains("\n"))
            assertTrue(l.startsWith("{") && l.endsWith("}"))
            assertTrue(l.length < 1200)
        }
        assertEquals(5, lines.size)
    }
}
