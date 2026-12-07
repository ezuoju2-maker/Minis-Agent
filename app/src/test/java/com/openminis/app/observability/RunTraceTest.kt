package com.openminis.app.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunTraceTest {

    private fun trace(maxSpans: Int = 4096) = RunTrace(
        traceId = TraceIds.forSession("unit"),
        sessionId = "unit",
        clock = { 1_000L },
        maxSpans = maxSpans,
    )

    @Test
    fun `children carry the real parent span id`() {
        val t = trace()
        val root = t.startSpan("turn 1", SpanKind.TURN, atEpochMs = 1_000)
        val tool = root.child("shell", SpanKind.TOOL, mapOf("tool_name" to "shell"))
        val model = root.child("chat", SpanKind.MODEL, mapOf("model" to "m1"))
        root.succeed(atEpochMs = 2_000)
        val spans = t.snapshot()
        assertEquals(3, spans.size)
        assertTrue(spans[0].isRoot)
        assertNull(spans[0].parentSpanId)
        assertEquals(spans[0].spanId, spans[1].parentSpanId)
        assertEquals(spans[0].spanId, spans[2].parentSpanId)
        assertNotEquals(tool.spanId, model.spanId)
        assertEquals(1, t.roots().size)
        assertEquals(2, t.childrenOf(root.spanId).size)
    }

    @Test
    fun `a retry is a child of the retried span and increments its count`() {
        val t = trace()
        val tool = t.startSpan("shell", SpanKind.TOOL, atEpochMs = 1_000)
        val r1 = tool.retry("429", atEpochMs = 1_100).succeed(atEpochMs = 1_200)
        val r2 = tool.retry("503", atEpochMs = 1_300).fail("server_error", atEpochMs = 1_400)
        tool.succeed(atEpochMs = 1_500)
        val spans = t.snapshot()
        assertEquals(3, spans.size)
        assertEquals(2, spans[0].retryCount)
        assertEquals(SpanKind.RETRY, spans[1].kind)
        assertEquals(SpanKind.RETRY, spans[2].kind)
        assertEquals(spans[0].spanId, spans[1].parentSpanId)
        assertEquals(spans[0].spanId, spans[2].parentSpanId)
        assertEquals("1", spans[1].attributes["retry_count"])
        assertEquals(SpanStatus.ERROR, spans[2].status)
        assertEquals("server_error", spans[2].errorType)
    }

    @Test
    fun `failure sets an error type and an exception note`() {
        val t = trace()
        val h = t.startSpan("file_write", SpanKind.TOOL, atEpochMs = 1_000)
        h.fail("permission_denied", "cannot write /etc/hosts", atEpochMs = 1_050).succeed(atEpochMs = 1_100)
        val s = t.snapshot()[0]
        assertEquals(SpanStatus.ERROR, s.status)
        assertEquals("permission_denied", s.errorType)
        assertEquals("error", s.attributes["status"])
        assertEquals(1, s.events.size)
        assertEquals("exception", s.events[0].name)
        assertEquals("cannot write /etc/hosts", s.events[0].attributes["exception.message"])
        assertEquals(50L, s.durationMs)
    }

    @Test
    fun `succeed after fail never clears the error status`() {
        val t = trace()
        val h = t.startSpan("guard", SpanKind.GUARD)
        h.fail("guard_denied")
        h.succeed()
        assertEquals(SpanStatus.ERROR, t.snapshot()[0].status)
    }

    @Test
    fun `the span budget drops instead of throwing`() {
        val t = trace(maxSpans = 2)
        val a = t.startSpan("a", SpanKind.TOOL)
        val b = t.startSpan("b", SpanKind.TOOL)
        val c = t.startSpan("c", SpanKind.TOOL)
        c.succeed().fail("ignored").note("still no-op").child("d", SpanKind.TOOL).retry("x")
        assertEquals(2, t.size)
        assertTrue("drops must be counted, never thrown", t.droppedSpans >= 1)
        assertEquals("", c.spanId)
        assertTrue(a.spanId.isNotEmpty())
        assertTrue(b.spanId.isNotEmpty())
    }

    @Test
    fun `ndjson is one parseable line per span with explicit parents`() {
        val t = trace()
        val root = t.startSpan("turn 1", SpanKind.TURN, atEpochMs = 1_000)
        val child = root.child("echo \"hi\"", SpanKind.TOOL, atEpochMs = 1_010)
        child.succeed(atEpochMs = 1_020)
        root.succeed(atEpochMs = 1_030)
        val lines = t.toNdjson().trim().lines()
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.startsWith("{") && it.endsWith("}") })
        assertTrue(lines[0].contains("\"parent_span_id\":null"))
        assertTrue(lines[1].contains("\"parent_span_id\":\""))
        assertTrue(lines[1].contains("\\\"hi\\\""))
        assertTrue(lines[1].contains("\"retry_count\":0"))
    }

    @Test
    fun `a snapshot is immutable even though the live span changes`() {
        val t = trace()
        val h = t.startSpan("a", SpanKind.TOOL)
        val before = t.snapshot()
        h.fail("boom")
        val after = t.snapshot()
        assertEquals(SpanStatus.UNSET, before[0].status)
        assertEquals(SpanStatus.ERROR, after[0].status)
    }

    @Test
    fun `concurrent spans keep unique ids`() {
        val t = trace(maxSpans = 10_000)
        val threads = (0 until 8).map { n ->
            Thread { repeat(50) { i -> t.startSpan("s$n-$i", SpanKind.TOOL, atEpochMs = 1_000L + i) } }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(400, t.size)
        assertEquals(400, t.snapshot().map { it.spanId }.toSet().size)
        assertEquals(400, t.snapshot().map { it.seq }.toSet().size)
    }

    @Test
    fun `context returns a valid W3C identity for the run`() {
        val t = trace()
        t.startSpan("turn 1", SpanKind.TURN)
        val c = t.context()
        assertEquals(t.traceId, c.traceId)
        assertTrue(TraceIds.isSpanId(c.spanId))
        assertEquals(55, c.toTraceparent().length)
    }
}
