package com.openminis.app.data.session.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board13FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    private val wired = listOf(
        "com.openminis.app.data.session.contract.SessionWriteGate.audit()",
        "com.openminis.app.data.session.contract.SessionRequestReconstructionGate.audit()",
        "com.openminis.app.data.session.contract.SessionDurabilityPlan.line()",
        "com.openminis.app.data.session.contract.SessionForkLineage.audit()",
        "com.openminis.app.data.session.contract.SessionRetentionPolicy.audit()",
        "com.openminis.app.data.session.contract.SessionReplicaCarrier.line()",
        "com.openminis.app.data.session.contract.SessionContractCalibration.line()",
        "com.openminis.app.data.session.contract.SessionAuditBridge.line()",
        "com.openminis.app.data.session.contract.SessionCapabilityProbe.line()",
        "com.openminis.app.data.session.contract.SessionScorecard.line()",
    )

    @Test fun `the loop emits all ten board13 evidence lines`() {
        for (fq in wired) assertTrue("$fq not wired into ChatViewModel", vm.contains(fq))
        // The board-12 eight-line block lives at a LATER point in this very
        // long ViewModel; the ten board-13 lines sit immediately after the
        // board-13 surface-contract line and before the board-14 UI line.
        val anchor = vm.indexOf(
            "com.openminis.app.data.session.contract.SessionSurfaceContract.line(")
        val before = vm.indexOf(
            "com.openminis.app.ui.chat.contract.UiSurfaceContract.line(", anchor)
        assertTrue(anchor > 0)
        assertTrue(before > anchor)
        for (fq in wired) {
            val at = vm.indexOf(fq)
            assertTrue("$fq must follow the board13 surface line", at > anchor)
            assertTrue("$fq must precede the board14 UI line", at < before)
        }
    }

    @Test fun `boards 06 to 12 send path wiring is untouched`() {
        for (fq in listOf(
            "com.openminis.app.web.BrowserAuditBridge.line()",
            "com.openminis.app.memory.guard.MemoryScorecard.line()",
            "com.openminis.app.provider.contract.ModelAccessScorecard.line()",
            "com.openminis.app.account.contract.AccountScorecard.line()",
            "com.openminis.app.data.session.contract.SessionSurfaceContract.line(",
        )) assertTrue(fq, vm.contains(fq))
    }

    @Test fun `the ten new objects are pure JVM`() {
        for (rel in listOf(
            "data/session/contract/SessionWriteGate.kt",
            "data/session/contract/SessionRequestReconstructionGate.kt",
            "data/session/contract/SessionDurabilityPlan.kt",
            "data/session/contract/SessionForkLineage.kt",
            "data/session/contract/SessionRetentionPolicy.kt",
            "data/session/contract/SessionReplicaCarrier.kt",
            "data/session/contract/SessionContractCalibration.kt",
            "data/session/contract/SessionAuditBridge.kt",
            "data/session/contract/SessionCapabilityProbe.kt",
            "data/session/contract/SessionScorecard.kt",
        )) {
            val s = ProductionSources.read(rel)
            assertFalse("$rel imports android", s.contains("import android."))
            assertFalse("$rel imports org.json", s.contains("import org.json"))
            assertTrue("$rel has no policy version", s.contains("POLICY_VERSION = \"board13-2\""))
        }
    }

    @Test fun `the shipped 22 row contract is not rewritten`() {
        val s = ProductionSources.read("data/session/contract/SessionSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board13-1\""))
        assertTrue(s.contains("const val DB_VERSION = 14"))
        assertTrue(s.contains("const val PROVIDED_COUNT = 14"))
        assertEquals("board13-1", SessionSurfaceContract.POLICY_VERSION)
        assertEquals(44, SessionSurfaceContract.requiredGates().size)
    }

    @Test fun `the shipped Room and DAO contracts are still on source`() {
        val db = ProductionSources.read("data/db/AppDatabase.kt")
        assertTrue(db.contains("version = 14"))
        assertTrue(db.contains("MIGRATION_14_13"))
        val dao = ProductionSources.read("data/db/ChatDao.kt")
        assertTrue(dao.contains("fun nextSortOrder("))
        assertTrue(dao.contains("OnConflictStrategy.REPLACE"))
        assertTrue(dao.contains("fun loadMessagesPage("))
        val repo = ProductionSources.read("data/repository/ChatRepository.kt")
        assertTrue(repo.contains("fun appendMessage("))
        assertTrue(repo.contains("SQLiteBlobTooBigException"))
        assertTrue(repo.contains("fun interruptedSessionIds("))
    }

    @Test fun `the gate calibrations map onto real shipped gates`() {
        assertEquals(5, SessionContractCalibration.ROWS.size)
        assertEquals(4, SessionContractCalibration.shippedGates().size)
        assertEquals(1, SessionContractCalibration.newGates().size)
        assertTrue(SessionAuditBridge.shippedEvidenceLines().all {
            !SessionAuditBridge.hasValue(it, "trace_id") })
    }
}
