package com.openminis.app.mcp

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class McpInflightLedgerTest {

    private lateinit var ledger: McpInflightLedger.Ledger

    @Before
    fun setup() {
        ledger = McpInflightLedger.Ledger(clock = { 1_000L })
        McpInflightLedger.shared.reset()
    }

    @Test
    fun `isError is a delivered tool result not a transport failure`() {
        val l = McpInflightLedger
        assertFalse(
            "UNKNOWN outcome must never replay",
            l.replayAllowed(DeviceOutcomePolicy.SideEffect.READ_ONLY,
                McpInflightLedger.Outcome.UNKNOWN_OUTCOME, true, ""),
        )
        assertTrue(
            "isError is delivered and may be corrected with a NEW rpc id",
            l.replayAllowed(DeviceOutcomePolicy.SideEffect.READ_ONLY,
                McpInflightLedger.Outcome.IS_ERROR, true, ""),
        )
        assertFalse(
            "reusing the old rpc id is forbidden",
            l.replayAllowed(DeviceOutcomePolicy.SideEffect.READ_ONLY,
                McpInflightLedger.Outcome.IS_ERROR, false, ""),
        )
    }

    @Test
    fun `unknown and destructive effects are never replayable`() {
        val l = McpInflightLedger
        for (effect in listOf(
            DeviceOutcomePolicy.SideEffect.UNKNOWN,
            DeviceOutcomePolicy.SideEffect.DESTRUCTIVE,
        )) {
            assertFalse(l.replayAllowed(effect, McpInflightLedger.Outcome.OK, true, "k"))
        }
        assertFalse(l.replayAllowed(DeviceOutcomePolicy.SideEffect.IDEMPOTENT,
            McpInflightLedger.Outcome.OK, true, ""))
        assertTrue(l.replayAllowed(DeviceOutcomePolicy.SideEffect.IDEMPOTENT,
            McpInflightLedger.Outcome.OK, true, "business-key"))
    }

    @Test
    fun `a tool call settles on ok isError cancelled or protocol error`() {
        ledger.sent("r1", "s", "tools/call", DeviceOutcomePolicy.SideEffect.READ_ONLY)
        ledger.sent("r2", "s", "tools/call", DeviceOutcomePolicy.SideEffect.READ_ONLY)
        ledger.sent("r3", "s", "tools/call", DeviceOutcomePolicy.SideEffect.IDEMPOTENT)
        ledger.sent("r4", "s", "tools/call", DeviceOutcomePolicy.SideEffect.READ_ONLY)
        assertTrue(ledger.ok("r1"))
        assertTrue(ledger.isError("r2"))
        assertTrue(ledger.cancelled("r3"))
        assertTrue(ledger.protocolError("r4"))
        assertEquals(McpInflightLedger.State.ACKED, ledger.snapshot().first { it.rpcId == "r1" }.state)
        assertEquals(McpInflightLedger.Outcome.IS_ERROR,
            ledger.snapshot().first { it.rpcId == "r2" }.outcome)
        assertEquals(1, ledger.stats().isErrorResults)
        assertFalse(ledger.ok("r1"))
    }

    @Test
    fun `a disconnect turns every pending call into UNKNOWN_OUTCOME`() {
        ledger.sent("a", "s", "tools/call", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        ledger.sent("b", "s", "tools/call", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        ledger.sent("c", "s", "tools/call", DeviceOutcomePolicy.SideEffect.READ_ONLY)
        ledger.ok("c")
        val d = ledger.disconnect("stream-dropped")
        assertEquals(2, d.unknownCount)
        assertTrue(d.unknownIds.containsAll(listOf("a", "b")))
        assertEquals(1, ledger.stats().acked)
        assertEquals(2, ledger.stats().unknown)
        assertFalse(ledger.mayReplay("a", newRpcId = true, idempotencyKey = "k"))
    }

    @Test
    fun `a late ack is reported and does not change the settled state`() {
        ledger.sent("a", "s", "tools/call", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        ledger.disconnect("stream-dropped")
        assertTrue(ledger.lateAck("a"))
        assertFalse(ledger.ok("a"))
        assertEquals(1, ledger.stats().lateAcks)
        assertEquals(McpInflightLedger.State.UNKNOWN_OUTCOME,
            ledger.snapshot().first { it.rpcId == "a" }.state)
    }

    @Test
    fun `reconciliation reports both refusal and allowed control rates`() {
        ledger.sent("pending", "s", "tools/call", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        ledger.sent("ok", "s", "tools/call", DeviceOutcomePolicy.SideEffect.READ_ONLY)
        ledger.ok("ok")
        ledger.disconnect("stream-dropped")
        val r = ledger.reconcile(setOf("ghost-rpc"))
        assertEquals(1, r.unknownIds.size)
        assertEquals(listOf("ghost-rpc"), r.orphanRpcIds)
        assertTrue(r.replayRefusals > 0)
        assertTrue(
            "allowed control must be > 0 or the report is a tautology",
            r.replayAllowedWithNewId > 0,
        )
        assertEquals(2, r.replayRefusals + r.replayAllowedWithNewId)
        assertTrue(ledger.mayReplay("ok", newRpcId = true, idempotencyKey = "k"))
        assertFalse(ledger.mayReplay("pending", newRpcId = true, idempotencyKey = "k"))
    }

    @Test
    fun `an isError result may be corrected only with a new rpc id`() {
        ledger.sent("r1", "s", "tools/call", DeviceOutcomePolicy.SideEffect.READ_ONLY)
        assertTrue(ledger.isError("r1"))
        assertFalse(ledger.mayReplay("r1", newRpcId = false, idempotencyKey = ""))
        assertTrue(ledger.mayReplay("r1", newRpcId = true, idempotencyKey = ""))
    }

    @Test
    fun `the shared ledger line reports both rates`() {
        val l = McpInflightLedger.shared
        l.sent("a", "s", "tools/call", DeviceOutcomePolicy.SideEffect.READ_ONLY)
        l.ok("a")
        l.sent("b", "s", "tools/call", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        l.unknown("b", "stream-dropped")
        val line = McpInflightLedger.line()
        assertTrue(line.startsWith("{\"event\":\"mcp-inflight-ledger\""))
        assertTrue(line.contains("\"inflight_sent\":2"))
        assertTrue(line.contains("\"inflight_acked\":1"))
        assertTrue(line.contains("\"inflight_unknown\":1"))
        assertTrue(line.contains("\"replay_refusals\":1"))
        assertTrue(line.contains("\"replay_allowed_with_new_id\":1"))
        assertTrue(line.contains("jvm-ledger-no-live-streamable-http-session"))
        assertTrue(line.length < 600)
    }
}
