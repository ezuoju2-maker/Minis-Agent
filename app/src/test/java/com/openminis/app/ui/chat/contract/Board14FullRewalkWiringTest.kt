package com.openminis.app.ui.chat.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board14FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.ui.chat.contract.UiFramePacingBridge.audit()",
        "com.openminis.app.ui.chat.contract.UiLiveRegionWiring.audit()",
        "com.openminis.app.ui.chat.contract.UiSavedStatePlan.audit()",
        "com.openminis.app.ui.chat.contract.UiRecompositionEvidence.audit()",
        "com.openminis.app.ui.chat.contract.UiContractCalibration.line()",
        "com.openminis.app.ui.chat.contract.UiAuditBridge.line()",
        "com.openminis.app.ui.chat.contract.UiCapabilityProbe.line()",
        "com.openminis.app.ui.chat.contract.UiScorecard.line()",
    )

    @Test fun `the loop emits all eight board14 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        val anchor = vm.indexOf(
            "com.openminis.app.ui.chat.contract.UiSurfaceContract.line(")
        val before = vm.indexOf(
            "com.openminis.app.i18n.contract.LanguageSurfaceContract.line(", anchor)
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board14 surface line", at > anchor)
            assertTrue("$fq must precede the board15 language line", at < before)
        }
    }

    @Test fun `boards 06 to 13 evidence lines are untouched`() {
        for (fq in listOf(
            "com.openminis.app.web.BrowserAuditBridge.line()",
            "com.openminis.app.memory.guard.MemoryScorecard.line()",
            "com.openminis.app.provider.contract.ModelAccessScorecard.line()",
            "com.openminis.app.data.session.contract.SessionScorecard.line()",
            "com.openminis.app.ui.chat.contract.UiSurfaceContract.line(",
            "com.openminis.app.i18n.contract.LanguageSurfaceContract.line(",
        )) assertTrue(fq, vm.contains(fq))
    }

    @Test fun `the eight new objects are pure JVM`() {
        for (rel in listOf(
            "ui/chat/contract/UiFramePacingBridge.kt",
            "ui/chat/contract/UiLiveRegionWiring.kt",
            "ui/chat/contract/UiSavedStatePlan.kt",
            "ui/chat/contract/UiRecompositionEvidence.kt",
            "ui/chat/contract/UiContractCalibration.kt",
            "ui/chat/contract/UiAuditBridge.kt",
            "ui/chat/contract/UiCapabilityProbe.kt",
            "ui/chat/contract/UiScorecard.kt",
        )) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has no board14-2 version", s.contains("POLICY_VERSION = \"board14-2\""))
        }
    }

    @Test fun `the shipped 23 row contract is not rewritten`() {
        val s = ProductionSources.read("ui/chat/contract/UiSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board14-1\""))
        assertTrue(s.contains("const val PROVIDED_COUNT = 15"))
        assertTrue(s.contains("const val PARTIAL_COUNT = 2"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertTrue(UiContractCalibration.contractSelfConsistent())
    }

    @Test fun `the three shipped guards stay on source`() {
        for (rel in listOf(
            "ui/chat/contract/StreamFrameBudget.kt",
            "ui/chat/contract/StreamA11yGuard.kt",
            "ui/chat/contract/UiStateRecoveryGuard.kt",
        )) {
            val s = ProductionSources.read(rel)
            assertTrue("$rel keeps board14-1", s.contains("POLICY_VERSION = \"board14-1\""))
        }
        val screen = ProductionSources.read("ui/chat/ChatScreen.kt")
        assertTrue(screen.contains("sample(120L)"))
        assertTrue(screen.contains("sample(80L)"))
    }

    @Test fun `the calibrations do not rewrite the shipped gates`() {
        assertTrue(UiAuditBridge.shippedEvidenceLines().all {
            !UiAuditBridge.hasValue(it, "trace_id") })
        assertFalse(UiAuditBridge.hasValue(
            "{\"event\":\"ui-x\",\"chain_seq\":null}", "chain_seq"))
    }
}
