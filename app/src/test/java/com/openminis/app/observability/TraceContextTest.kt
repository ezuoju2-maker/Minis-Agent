package com.openminis.app.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraceContextTest {

    @Test
    fun `a root context has W3C widths`() {
        val c = TraceContext.root()
        assertEquals(32, c.traceId.length)
        assertEquals(16, c.spanId.length)
        assertTrue(TraceIds.isTraceId(c.traceId))
        assertTrue(TraceIds.isSpanId(c.spanId))
        val h = c.toTraceparent()
        assertEquals(55, h.length)
        assertEquals(4, h.split('-').size)
        assertTrue(h.endsWith("-01"))
    }

    @Test
    fun `traceparent round trips including sampling`() {
        val c = TraceContext(
            "4bf92f3577b34da6a3ce929d0e0e4736",
            "00f067aa0ba902b7",
            sampled = false,
        )
        val header = c.toTraceparent()
        assertEquals("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-00", header)
        val parsed = TraceContext.parseTraceparent(header)
        assertEquals(c.traceId, parsed!!.traceId)
        assertEquals(c.spanId, parsed.spanId)
        assertFalse(parsed.sampled)
    }

    @Test
    fun `upper case hex is accepted and normalised`() {
        val parsed = TraceContext.parseTraceparent(
            "00-4BF92F3577B34DA6A3CE929D0E0E4736-00F067AA0BA902B7-01",
        )
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", parsed!!.traceId)
        assertEquals("00f067aa0ba902b7", parsed.spanId)
        assertTrue(parsed.sampled)
    }

    @Test
    fun `a child keeps the trace identity and sampling but gets a new span id`() {
        val root = TraceContext.root(sampled = false)
        val child = root.child()
        assertEquals(root.traceId, child.traceId)
        assertNotEquals(root.spanId, child.spanId)
        assertFalse(child.sampled)
        assertTrue(TraceIds.isSpanId(child.spanId))
    }

    @Test
    fun `invalid traceparents are rejected`() {
        val good = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        val bad = listOf(
            null,
            "",
            "ff-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
            "01-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
            "00-00000000000000000000000000000000-00f067aa0ba902b7-01",
            "00-4bf92f3577b34da6a3ce929d0e0e4736-0000000000000000-01",
            "00-4bf92f3577b34da6a3ce929d0e0e473-00f067aa0ba902b7-01",
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b-01",
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-0g",
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-1",
            good + "-extra",
        )
        for (h in bad) {
            assertNull("should reject [$h]", TraceContext.parseTraceparent(h))
        }
    }

    @Test
    fun `flags other than the sampled bit do not change the decision`() {
        val parsed = TraceContext.parseTraceparent(
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-03",
        )
        assertTrue(parsed!!.sampled)
        assertEquals("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01", parsed.toTraceparent())
    }

    @Test
    fun `a session trace id is deterministic and valid`() {
        val a = TraceIds.forSession("s1")
        val b = TraceIds.forSession("s1")
        assertEquals(a, b)
        assertEquals(32, a.length)
        assertTrue(TraceIds.isTraceId(a))
    }
}
