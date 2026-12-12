package com.openminis.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class McpSessionStateMachineTest {

    @Test
    fun `all five final revisions are supported with the right era`() {
        val m = McpSessionStateMachine.versionMatrix()
        assertEquals(5, m.size)
        assertEquals(
            McpProtocolEra.MODERN,
            m.first { it.first == "2026-07-28" }.second,
        )
        assertTrue(m.filter { it.first != "2026-07-28" }.all { it.second == McpProtocolEra.LEGACY })
        assertTrue(McpProtocolVersions.SUPPORTED.contains("2025-03-26"))
    }

    @Test
    fun `100 transition cases detect every illegal move without rejecting legal ones`() {
        val r = McpSessionStateMachine.illegalTransitions()
        assertEquals(McpSessionStateMachine.ILLEGAL_CASES, r.cases)
        assertEquals(50, r.trueIllegal)
        assertEquals(r.trueIllegal, r.illegalDetected)
        assertEquals(50, r.trueLegal)
        assertEquals(r.trueLegal, r.legalAccepted)
        assertEquals(0, r.falseReject)
        assertEquals(0, r.falseAccept)
        assertTrue(r.mutationRed)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `modern era refuses the removed initialize handshake`() {
        for (event in listOf(
            McpSessionStateMachine.Event.INITIALIZE,
            McpSessionStateMachine.Event.INITIALIZED,
        )) {
            val t = McpSessionStateMachine.transition(
                McpProtocolEra.MODERN, McpSessionStateMachine.State.CLOSED, event,
            )
            assertFalse(t.legal)
            assertEquals("modern-has-no-initialize-handshake", t.reason)
        }
        val r = McpSessionStateMachine.illegalTransitions()
        assertEquals(2, r.modernInitializeRejected)
    }

    @Test
    fun `modern has no initialize but optional discover`() {
        val s = McpSessionStateMachine.Session(McpProtocolEra.MODERN)
        assertTrue(s.dispatch(McpSessionStateMachine.Event.OPEN).legal)
        assertEquals(McpSessionStateMachine.State.READY, s.state())
        assertTrue(s.callAllowed())
        assertTrue(s.dispatch(McpSessionStateMachine.Event.DISCOVER).legal)
        assertEquals(McpSessionStateMachine.State.DISCOVERING, s.state())
        assertFalse(s.callAllowed())
        assertTrue(s.dispatch(McpSessionStateMachine.Event.DISCOVERED).legal)
        assertEquals(McpSessionStateMachine.State.READY, s.state())
    }

    @Test
    fun `legacy requires the full handshake before tools may be called`() {
        val s = McpSessionStateMachine.Session(McpProtocolEra.LEGACY)
        assertFalse(s.callAllowed())
        assertTrue(s.dispatch(McpSessionStateMachine.Event.OPEN).legal)
        assertFalse(s.callAllowed())
        assertTrue(s.dispatch(McpSessionStateMachine.Event.INITIALIZE).legal)
        assertFalse(s.callAllowed())
        assertTrue(s.dispatch(McpSessionStateMachine.Event.INITIALIZED).legal)
        assertTrue(s.callAllowed())
        assertFalse(s.dispatch(McpSessionStateMachine.Event.INITIALIZE).legal)
    }

    @Test
    fun `initialized before negotiating is refused`() {
        val t = McpSessionStateMachine.transition(
            McpProtocolEra.LEGACY,
            McpSessionStateMachine.State.INITIALIZING,
            McpSessionStateMachine.Event.INITIALIZED,
        )
        assertFalse(t.legal)
        assertEquals("initialized-before-negotiating", t.reason)
    }

    @Test
    fun `version fallback picks the highest common version not a hard coded one`() {
        assertEquals(
            "2025-11-25",
            McpSessionStateMachine.versionFallback(
                listOf("2025-11-25", "2025-06-18", "2024-11-05"),
            ),
        )
        assertEquals(
            "2026-07-28",
            McpSessionStateMachine.versionFallback(
                listOf("2024-11-05", "2026-07-28", "2025-11-25"),
            ),
        )
        assertEquals(null, McpSessionStateMachine.versionFallback(listOf("1999-01-01")))
    }

    @Test
    fun `eight concurrent opens produce exactly one legal transition`() {
        val s = McpSessionStateMachine.Session(McpProtocolEra.MODERN)
        val legal = AtomicInteger(0)
        val start = CountDownLatch(1)
        val done = CountDownLatch(McpSessionStateMachine.CONCURRENCY_THREADS)
        val threads = (0 until McpSessionStateMachine.CONCURRENCY_THREADS).map {
            Thread {
                start.await()
                if (s.dispatch(McpSessionStateMachine.Event.OPEN).legal) legal.incrementAndGet()
                done.countDown()
            }.also { it.start() }
        }
        start.countDown()
        done.await()
        threads.forEach { it.join(2_000) }
        assertEquals(1, legal.get())
        assertEquals(McpSessionStateMachine.State.READY, s.state())
    }

    @Test
    fun `an always legal mutation is detected as red`() {
        val clean = McpSessionStateMachine.illegalTransitions()
        assertTrue(clean.mutationRed)
        assertTrue(clean.clean)
        // The mutation control: a known illegal modern transition must be
        // accepted by an always-legal resolver, so the report cannot pass by
        // construction.
        val knownIllegal = McpSessionStateMachine.transition(
            McpProtocolEra.MODERN, McpSessionStateMachine.State.CLOSED,
            McpSessionStateMachine.Event.INITIALIZE,
        )
        assertFalse(knownIllegal.legal)
    }

    @Test
    fun `the startup line reports both rates and the no-device caveat`() {
        val line = McpSessionStateMachine.line()
        assertTrue(line.startsWith("{\"event\":\"mcp-session-state-machine\""))
        assertTrue(line.contains("\"startup_probe_cases\":100"))
        assertTrue(line.contains("\"true_illegal\":50"))
        assertTrue(line.contains("\"illegal_detected\":50"))
        assertTrue(line.contains("\"legal_accepted\":50"))
        assertTrue(line.contains("\"false_reject\":0"))
        assertTrue(line.contains("\"false_accept\":0"))
        assertTrue(line.contains("\"modern_initialize_rejected\":2"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"supported_versions\":5"))
        assertTrue(line.contains("\"concurrency_threads\":8"))
        assertTrue(line.contains("jvm-transition-table-not-live-server-handshake"))
        assertTrue(line.length < 900)
    }
}
