package com.openminis.app.i18n.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board15FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.i18n.contract.ReplyLanguageVerifier.audit()",
        "com.openminis.app.i18n.contract.ReplyLanguagePolicyGuard.line()",
        "com.openminis.app.i18n.contract.BidiDirectionPolicy.audit()",
        "com.openminis.app.i18n.contract.ReplyLanguageCatalog.audit()",
        "com.openminis.app.i18n.contract.ScriptProfileSampler.audit()",
        "com.openminis.app.i18n.contract.LanguageContractCalibration.line()",
        "com.openminis.app.i18n.contract.LanguageAuditBridge.line()",
        "com.openminis.app.i18n.contract.LanguageCapabilityProbe.line()",
        "com.openminis.app.i18n.contract.LanguageScorecard.line()",
    )

    @Test fun `the loop emits all nine board15 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        val anchor = vm.indexOf(
            "com.openminis.app.i18n.contract.LanguageSurfaceContract.line(")
        val before = vm.indexOf(
            "com.openminis.app.scheduled.contract.ScheduledTaskSurfaceContract.line(", anchor)
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board15 surface line", at > anchor)
            assertTrue("$fq must precede the board16 scheduled line", at < before)
        }
    }

    @Test fun `boards 06 to 14 evidence lines are untouched`() {
        for (fq in listOf(
            "com.openminis.app.web.BrowserAuditBridge.line()",
            "com.openminis.app.memory.guard.MemoryScorecard.line()",
            "com.openminis.app.provider.contract.ModelAccessScorecard.line()",
            "com.openminis.app.data.session.contract.SessionScorecard.line()",
            "com.openminis.app.ui.chat.contract.UiSurfaceContract.line(",
            "com.openminis.app.ui.chat.contract.UiScorecard.line()",
            "com.openminis.app.i18n.contract.LanguageSurfaceContract.line(",
        )) assertTrue(fq, vm.contains(fq))
    }

    @Test fun `the nine new objects are pure JVM`() {
        for (rel in listOf(
            "i18n/contract/ReplyLanguageVerifier.kt",
            "i18n/contract/ReplyLanguagePolicyGuard.kt",
            "i18n/contract/BidiDirectionPolicy.kt",
            "i18n/contract/ReplyLanguageCatalog.kt",
            "i18n/contract/ScriptProfileSampler.kt",
            "i18n/contract/LanguageContractCalibration.kt",
            "i18n/contract/LanguageAuditBridge.kt",
            "i18n/contract/LanguageCapabilityProbe.kt",
            "i18n/contract/LanguageScorecard.kt",
        )) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has board15-2 version", s.contains("POLICY_VERSION = \"board15-2\""))
        }
    }

    @Test fun `the shipped 24 row contract is not rewritten`() {
        val s = ProductionSources.read("i18n/contract/LanguageSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board15-1\""))
        assertTrue(s.contains("const val PROVIDED_COUNT = 16"))
        assertTrue(s.contains("const val PARTIAL_COUNT = 2"))
        assertTrue(s.contains("const val ABSENT_COUNT = 6"))
        assertTrue(LanguageContractCalibration.contractSelfConsistent())
    }

    @Test fun `the shipped language guards stay on source`() {
        for (rel in listOf(
            "i18n/contract/ReplyLanguageGuard.kt",
            "i18n/contract/BidiLanguageGuard.kt",
            "i18n/contract/ScriptLanguageDetector.kt",
            "i18n/LocaleWrap.kt",
        )) {
            val s = ProductionSources.read(rel)
            if (rel.contains("/contract/")) {
                assertTrue("$rel keeps board15-1", s.contains("POLICY_VERSION = \"board15-1\""))
            }
        }
        val soul = ProductionSources.read("agent/SoulStore.kt")
        assertTrue(soul.contains("com.openminis.app.i18n.contract.ReplyLanguageGuard"))
        assertTrue(soul.contains("directive(soulLang)"))
        assertTrue(soul.contains("fun identitySection("))
    }

    @Test fun `no language decision enters the security boundary`() {
        assertTrue(ReplyLanguagePolicyGuard.inspect("ToolGate.kt",
            ReplyLanguagePolicyGuard.poisonedFixture()).isNotEmpty())
        assertFalse(LanguageAuditBridge.hasValue(
            "{\"event\":\"language-x\",\"chain_seq\":null}", "chain_seq"))
        for (line in LanguageAuditBridge.shippedEvidenceLines()) {
            assertFalse(LanguageAuditBridge.hasValue(line, "trace_id"))
        }
    }
}
