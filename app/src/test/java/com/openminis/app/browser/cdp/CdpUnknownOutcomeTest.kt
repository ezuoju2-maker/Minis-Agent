package com.openminis.app.browser.cdp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Board 06 recheck: a timeout is NOT "never sent". Every case below is a
 * fail-able fault injection: weakening `unknown`, `mayResend` or `sent` back
 * to the old behaviour makes the corresponding assertion go red.
 */
class CdpUnknownOutcomeTest {

    @Test
    fun `a timeout marks the command unknown without a disconnect`() {
        val l = CdpInflightLedger { 100L }
        l.sent(7, "Page.navigate")
        val u = l.unknown(7, "timeout")
        assertEquals(listOf(7), u.ids)
        assertEquals(CdpInflightLedger.State.UNKNOWN_OUTCOME,
            l.snapshot().single { it.id == 7 }.state)
        assertFalse(l.mayRetry(7))
        val r = l.reconcile(emptySet())
        assertEquals(1, r.timedOutUnknown)
        assertEquals(listOf(7), r.unknownIds)
    }

    @Test
    fun `an untracked effectful command is never resendable`() {
        val l = CdpInflightLedger { 100L }
        assertFalse(l.mayResend(999, effectful = true))
        assertTrue(l.mayResend(999, effectful = false))
        l.unknown(999, "send-rejected")
        assertEquals(1, l.reconcile(emptySet()).untrackedUnknown)
        assertFalse(l.mayResend(999, effectful = false))
    }

    @Test
    fun `an acked effectful command is still never resendable`() {
        val l = CdpInflightLedger { 100L }
        l.sent(3, "Input.dispatchKeyEvent")
        assertTrue(l.acked(3))
        assertTrue("legacy mayRetry is a state check, not a send permission",
            l.mayRetry(3))
        assertFalse("a confirmed click must not be sent twice",
            l.mayResend(3, effectful = true))
        assertTrue(l.mayResend(3, effectful = false))
    }

    @Test
    fun `an id reused while in flight is shadowed not silently overwritten`() {
        val l = CdpInflightLedger { 100L }
        l.sent(5, "Page.navigate")
        l.sent(5, "Runtime.evaluate")
        val r = l.reconcile(emptySet())
        assertEquals(1, r.duplicateIds)
        assertEquals(1, r.shadowedInFlight)
        assertEquals(1, l.snapshot().size)
    }

    @Test
    fun `a late reply after timeout is a divergence not a normal ack`() {
        val l = CdpInflightLedger { 100L }
        l.sent(11, "Page.navigate")
        l.unknown(11, "timeout")
        assertTrue(l.lateAck(11))
        val r = l.reconcile(setOf(11))
        assertEquals(1, r.lateAcks)
        assertEquals(1, r.timedOutUnknown)
        assertFalse(l.mayResend(11, effectful = true))
    }

    @Test
    fun `the unknown line forbids replay and carries the reason`() {
        val l = CdpInflightLedger { 100L }
        val u = l.unknown(4, "timeout")
        val line = l.line(u)
        val j = org.json.JSONObject(line)
        assertEquals("cdp-unknown", j.getString("event"))
        assertEquals("timeout", j.getString("reason"))
        assertEquals(1, j.getInt("unknown_outcome"))
        assertFalse(j.getBoolean("replay_allowed"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `one thousand interleavings never resend a mutating command`() {
        val l = CdpInflightLedger { 1L }
        var resends = 0
        for (id in 1..1000) {
            l.sent(id, "Page.navigate")
            when (id % 4) {
                0 -> { /* still in flight */ }
                1 -> l.acked(id)
                2 -> l.unknown(id, "timeout")
                3 -> l.disconnect("injected close")
            }
            if (l.mayResend(id, effectful = true)) resends++
        }
        assertEquals("MUTATING resend count must be exactly zero", 0, resends)
        assertTrue(l.reconcile(emptySet()).timedOutUnknown > 0)
    }
}
