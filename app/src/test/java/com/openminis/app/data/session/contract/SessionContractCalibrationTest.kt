package com.openminis.app.data.session.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionContractCalibrationTest {

    private val O = SessionContractCalibration

    @Test fun `there are exactly five calibrated lines`() {
        assertEquals(5, O.ROWS.size)
        assertEquals(5, O.ROWS.map { it.item }.toSet().size)
    }

    @Test fun `every row names a claim a fact a gate and a source file`() {
        for (r in O.ROWS) {
            assertTrue(r.shippedClaim.isNotBlank())
            assertTrue(r.calibratedFact.isNotBlank())
            assertTrue(r.gate.isNotBlank())
            assertTrue(r.sourceFile.endsWith(".kt"))
        }
    }

    @Test fun `four gates map onto the shipped 44 and one is a new finding`() {
        val gates = SessionSurfaceContract.requiredGates()
        assertEquals(4, O.shippedGates().size)
        assertEquals(1, O.newGates().size)
        assertEquals("jsonl_shard_overwrite_gap", O.newGates().single())
        for (g in O.shippedGates()) assertTrue(g, gates.contains(g))
    }

    @Test fun `the silent skip calibration names the size gate`() {
        val r = O.ROWS.first { it.item == SessionContractCalibration.Item.LEDGER_SILENT_SKIP }
        assertTrue(r.calibratedFact.contains("silently"))
        assertTrue(r.sourceFile.contains("ChatRepository"))
    }

    @Test fun `the order calibration names the REPLACE strategy`() {
        val r = O.ROWS.first { it.item == SessionContractCalibration.Item.ORDER_GUARD_ONLY_ALLOCATE }
        assertTrue(r.calibratedFact.contains("REPLACE"))
    }

    @Test fun `promotion requires explicit evidence`() {
        assertEquals(SessionContractCalibration.GateState.DECLARED,
            O.state(SessionContractCalibration.Item.FORK_REORDERS_SORT))
        assertEquals(SessionContractCalibration.GateState.EVIDENCE_READY,
            O.state(SessionContractCalibration.Item.LEDGER_SILENT_SKIP))
        assertEquals(SessionContractCalibration.GateState.PROMOTED,
            O.state(SessionContractCalibration.Item.FORK_REORDERS_SORT, setOf("parent_session_fork_gap")))
    }

    @Test fun `the line is parseable NDJSON and keeps the shipped version`() {
        val j = JSONObject(O.line())
        assertEquals("session-contract-calibration", j.getString("event"))
        assertEquals("board13-2", j.getString("policy_version"))
        assertEquals("board13-1", j.getString("shipped_policy"))
        assertEquals(5, j.getInt("calibrations"))
        assertEquals(4, j.getInt("mapped_shipped_gates"))
        assertEquals(1, j.getInt("new_gates"))
        assertEquals(0, j.getInt("promoted"))
        assertEquals(3, j.getInt("evidence_ready"))
        assertEquals(2, j.getInt("declared"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `a supplied evidence set raises the promoted count`() {
        val j = JSONObject(O.line(setOf("dao_not_rewired", "fsync_rename_gap")))
        assertEquals(2, j.getInt("promoted"))
    }
}
