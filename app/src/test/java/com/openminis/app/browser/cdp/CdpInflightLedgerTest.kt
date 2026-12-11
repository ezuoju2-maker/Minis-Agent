package com.openminis.app.browser.cdp

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CdpInflightLedgerTest {

    @Test
    fun `a sent command is acked once and stays replayable`() {
        val ledger = CdpInflightLedger { 1_000L }
        ledger.sent(7, "Page.navigate")
        assertTrue(ledger.acked(7))
        assertFalse(ledger.acked(7))
        assertTrue(ledger.mayRetry(7))
        assertEquals(CdpInflightLedger.State.ACKED, ledger.snapshot().single().state)
    }

    @Test
    fun `disconnect marks unanswered commands as unknown and forbids replay`() {
        val ledger = CdpInflightLedger { 2_000L }
        ledger.sent(1, "Page.navigate")
        ledger.sent(2, "Runtime.evaluate")
        ledger.sent(3, "Input.dispatchKeyEvent")
        ledger.acked(2)
        val d = ledger.disconnect("websocket closed")
        assertEquals(listOf(1, 3), d.unknownIds)
        assertEquals(2, d.unknownCount)
        assertFalse(ledger.mayRetry(1))
        assertFalse(ledger.mayRetry(3))
        assertTrue(ledger.mayRetry(2))
        val json = org.json.JSONObject(ledger.line(d))
        assertEquals("cdp-inflight", json.getString("event"))
        assertEquals(2, json.getInt("unknown_outcome"))
        assertFalse(json.getBoolean("replay_allowed"))
        assertFalse(ledger.line(d).contains("\n"))
        assertEquals(d, ledger.lastDisconnect())
    }

    @Test
    fun `a late ack after disconnect is recorded as a divergence`() {
        val ledger = CdpInflightLedger { 3_000L }
        ledger.sent(11, "Page.navigate")
        ledger.disconnect("closed")
        assertFalse(ledger.acked(11))
        val r = ledger.reconcile(setOf(11))
        assertEquals(1, r.lateAcks)
        assertEquals(listOf(11), r.unknownIds)
        assertEquals(0, r.orphanIds.size)
        assertEquals(0, r.duplicateIds)
        val json = org.json.JSONObject(ledger.line(r))
        assertEquals(1, json.getInt("late_acks"))
        assertFalse(json.getBoolean("replay_allowed"))
    }

    @Test
    fun `reconcile reports server ids we never sent`() {
        val ledger = CdpInflightLedger { 4_000L }
        ledger.sent(1, "Page.navigate")
        ledger.acked(1)
        val r = ledger.reconcile(setOf(1, 99, 100))
        assertEquals(listOf(99, 100), r.orphanIds)
        assertEquals(0, r.unknownIds.size)
        assertEquals(0, r.lateAcks)
    }

    @Test
    fun `duplicate command ids are counted not hidden`() {
        val ledger = CdpInflightLedger { 5_000L }
        ledger.sent(5, "Page.navigate")
        ledger.sent(5, "Page.navigate")
        val r = ledger.reconcile(emptySet())
        assertEquals(1, r.duplicateIds)
        assertEquals(1, ledger.snapshot().size)
    }

    @Test
    fun `a thousand deterministic interleavings stay consistent`() {
        var now = 0L
        val ledger = CdpInflightLedger { now++ }
        for (id in 1..1000) {
            ledger.sent(id, "Page.navigate")
            if (id % 3 != 0) ledger.acked(id)
        }
        val d = ledger.disconnect("injected close")
        val unknown = d.unknownIds.toSet()
        for (id in 1..1000) {
            assertEquals(id % 3 == 0, id in unknown)
            assertEquals(id % 3 != 0, ledger.mayRetry(id))
        }
        assertEquals(333, d.unknownCount)
        assertEquals(1000, ledger.snapshot().size)
    }

    @Test
    fun `the ledger stays pure JVM and the client wires every transition`() {
        val ledger = ProductionSources.read("browser/cdp/CdpInflightLedger.kt")
        assertFalse(ledger.contains("import android."))
        assertTrue(ledger.contains("fun disconnect("))
        val client = ProductionSources.read("browser/cdp/CdpClient.kt")
        assertTrue(client.contains("ledger.sent(id, method)"))
        assertTrue(client.contains("ledger.acked(id)"))
        assertTrue(client.contains("ledger.disconnect(reason)"))
        assertTrue(client.contains("fun reconcile(remoteIds: Set<Int>)"))
    }
}
