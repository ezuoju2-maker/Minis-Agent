package com.openminis.app.devicecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DeviceOutcomePolicyTest {

    @Before
    fun resetSharedLedger() {
        DeviceOutcomePolicy.gestureLedger.reset()
    }

    @Test
    fun `actions are classified into four side effect tiers`() {
        assertEquals(
            DeviceOutcomePolicy.SideEffect.READ_ONLY,
            DeviceOutcomePolicy.classify("ui dump", "safe"),
        )
        assertEquals(
            DeviceOutcomePolicy.SideEffect.IDEMPOTENT,
            DeviceOutcomePolicy.classify("input text", "safe"),
        )
        assertEquals(
            DeviceOutcomePolicy.SideEffect.UNKNOWN,
            DeviceOutcomePolicy.classify("gesture path", "safe"),
        )
        assertEquals(
            DeviceOutcomePolicy.SideEffect.DESTRUCTIVE,
            DeviceOutcomePolicy.classify("tap id", "dangerous"),
        )
    }

    @Test
    fun `UNKNOWN DESTRUCTIVE and missing idempotency keys are never replayable`() {
        val p = DeviceOutcomePolicy
        assertFalse(p.replayAllowed(DeviceOutcomePolicy.SideEffect.UNKNOWN, ActionCode.OK, "k"))
        assertFalse(p.replayAllowed(DeviceOutcomePolicy.SideEffect.DESTRUCTIVE, ActionCode.OK, "k"))
        assertFalse(p.replayAllowed(DeviceOutcomePolicy.SideEffect.READ_ONLY, ActionCode.UNKNOWN, ""))
        assertFalse(p.replayAllowed(DeviceOutcomePolicy.SideEffect.IDEMPOTENT, ActionCode.GESTURE_CANCELLED, "k"))
        assertFalse(p.replayAllowed(DeviceOutcomePolicy.SideEffect.IDEMPOTENT, ActionCode.OK, ""))
        assertTrue(p.replayAllowed(DeviceOutcomePolicy.SideEffect.READ_ONLY, ActionCode.OK, ""))
        assertTrue(p.replayAllowed(DeviceOutcomePolicy.SideEffect.IDEMPOTENT, ActionCode.OK, "business-key"))
    }

    @Test
    fun `invariants catch an impossible replay flag`() {
        val bad = DeviceOutcomePolicy.Decision(
            DeviceOutcomePolicy.SideEffect.UNKNOWN, ActionCode.OK, "", true,
        )
        val v = DeviceOutcomePolicy.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("UNKNOWN_OR_DESTRUCTIVE_REPLAY_ALLOWED") })
        val good = DeviceOutcomePolicy.decide("ui dump", "safe", ActionCode.OK)
        assertTrue(DeviceOutcomePolicy.invariants(listOf(good)).isEmpty())
    }

    @Test
    fun `a gesture settles on completed or cancelled`() {
        val l = DeviceGestureLedger()
        val a = l.sent("simple", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        val b = l.sent("pinch", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        assertTrue(l.acked(a))
        assertTrue(l.cancelled(b))
        assertEquals(DeviceGestureLedger.State.ACKED, l.snapshot().first { it.id == a }.state)
        assertEquals(DeviceGestureLedger.State.CANCELLED, l.snapshot().first { it.id == b }.state)
    }

    @Test
    fun `a timeout becomes UNKNOWN_OUTCOME and is never replayable`() {
        val l = DeviceGestureLedger()
        val id = l.sent("simple", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        assertTrue(l.unknown(id, "gesture-callback-timeout"))
        assertFalse(l.mayReplay(id))
        assertEquals(1, l.stats().unknown)
        assertEquals(1, l.stats().replayRefusals)
    }

    @Test
    fun `a disconnect turns every pending gesture into UNKNOWN_OUTCOME`() {
        val l = DeviceGestureLedger()
        l.sent("a", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        l.sent("b", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        val done = l.sent("c", DeviceOutcomePolicy.SideEffect.READ_ONLY)
        l.acked(done)
        val d = l.disconnect("service-unbind")
        assertEquals(2, d.unknownCount)
        assertEquals(1, l.stats().acked)
        assertEquals(2, l.stats().unknown)
    }

    @Test
    fun `a late ack is reported and does not change the settled state`() {
        val l = DeviceGestureLedger()
        val id = l.sent("a", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        l.disconnect("service-unbind")
        assertTrue(l.lateAck(id))
        assertFalse(l.acked(id))
        assertEquals(1, l.stats().lateAcks)
        assertEquals(DeviceGestureLedger.State.UNKNOWN_OUTCOME, l.snapshot().first { it.id == id }.state)
    }

    @Test
    fun `reconciliation reports both refusals and allowed controls`() {
        val l = DeviceGestureLedger()
        val pending = l.sent("pending", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        val acked = l.sent("acked", DeviceOutcomePolicy.SideEffect.READ_ONLY)
        l.acked(acked)
        l.disconnect("service-unbind")
        val r = l.reconcile(setOf("ghost-id"))
        assertEquals(1, r.unknownIds.size)
        assertTrue(r.unknownIds.contains(pending))
        assertEquals(listOf("ghost-id"), r.orphanIds)
        assertTrue(r.replayRefusals > 0)
        assertTrue("allowed control must be > 0 or the report is a tautology", r.replayAllowedOnAcked > 0)
        assertTrue(l.mayReplay(acked))
        assertFalse(l.mayReplay(pending))
    }

    @Test
    fun `ActionJournal stores the replay decision and detects a forged flag`() {
        val j = ActionJournal()
        val r = j.record(
            "t1", "tap id", "n1", "dangerous", "fp1", ActionCode.OK, 5L,
            effect = DeviceOutcomePolicy.SideEffect.DESTRUCTIVE,
        )
        assertFalse(j.replayAllowed(r))
        assertTrue(r.replayAllowed == false)
        assertTrue(j.verifyReplay().isEmpty())
        val forged = r.copy(replayAllowed = true)
        assertTrue("a forged flag must be detected", j.replayAllowed(forged).not())
    }

    @Test
    fun `the shared ledger line reports the double rate`() {
        val l = DeviceOutcomePolicy.gestureLedger
        val a = l.sent("acked", DeviceOutcomePolicy.SideEffect.READ_ONLY)
        l.acked(a)
        val b = l.sent("pending", DeviceOutcomePolicy.SideEffect.UNKNOWN)
        l.unknown(b, "timeout")
        val line = DeviceOutcomePolicy.line()
        assertTrue(line.startsWith("{\"event\":\"device-outcome-policy\""))
        assertTrue(line.contains("\"inflight_sent\":2"))
        assertTrue(line.contains("\"inflight_acked\":1"))
        assertTrue(line.contains("\"inflight_unknown\":1"))
        assertTrue(line.contains("\"replay_refusals\":1"))
        assertTrue(line.contains("\"replay_allowed_on_acked\":1"))
        assertTrue(line.contains("jvm-ledger-no-device-dispatch"))
        assertTrue(line.length < 500)
    }
}
