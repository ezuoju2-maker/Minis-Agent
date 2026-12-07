package com.openminis.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpTaskLedgerTest {

    @Test
    fun `terminal states are final`() {
        val t = McpTaskLedger()
        assertTrue(t.create("a"))
        assertTrue(t.update("a", McpTaskLedger.State.INPUT_REQUIRED, listOf("q")))
        assertTrue(t.respond("a"))
        assertEquals(McpTaskLedger.State.WORKING, t.get("a")!!.state)
        assertTrue(t.update("a", McpTaskLedger.State.COMPLETED))
        assertFalse(t.update("a", McpTaskLedger.State.WORKING))
    }

    @Test
    fun `cancel from working`() {
        val t = McpTaskLedger()
        t.create("a")
        assertTrue(t.cancel("a"))
        assertEquals(McpTaskLedger.State.CANCELLED, t.get("a")!!.state)
        assertTrue(t.get("a")!!.state.terminal)
    }

    @Test
    fun `polling backoff is bounded`() {
        val t = McpTaskLedger(maxPollMs = 5_000L)
        t.create("a", pollIntervalMs = 1_000L)
        val delays = (0 until 8).map { t.pollDelayMs("a") }
        assertEquals(1_000L, delays[0])
        assertTrue(delays.all { it <= 5_000L })
        assertEquals(5_000L, delays.last())
    }

    @Test
    fun `the store is bounded and evicts a terminal task first`() {
        val t = McpTaskLedger(maxTasks = 2)
        assertTrue(t.create("a"))
        assertTrue(t.create("b"))
        assertFalse(t.create("c"))
        t.update("a", McpTaskLedger.State.COMPLETED)
        assertTrue(t.create("c"))
        assertEquals(2, t.size())
    }

    @Test
    fun `unknown tasks never throw`() {
        val t = McpTaskLedger()
        assertFalse(t.update("missing", McpTaskLedger.State.WORKING))
        assertFalse(t.respond("missing"))
        assertEquals(null, t.get("missing"))
        assertEquals(0L, t.pollDelayMs("missing"))
    }
}
