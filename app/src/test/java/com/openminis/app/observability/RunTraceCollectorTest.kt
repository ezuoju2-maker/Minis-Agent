package com.openminis.app.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunTraceCollectorTest {

    private fun wired(): Pair<TraceLog, RunTraceCollector> {
        val log = TraceLog()
        val collector = RunTraceCollector("s1", clock = { 1_000L })
        log.addSink(collector::onEvent)
        return log to collector
    }

    @Test
    fun `an event becomes a child of a TURN root as it arrives`() {
        val (log, collector) = wired()
        log.emit(3, "tool", "shell_execute", 12L, true, "ok")
        val spans = collector.snapshot()
        assertEquals(2, spans.size)
        val root = spans.first { it.kind == SpanKind.TURN }
        val child = spans.first { it.kind == SpanKind.TOOL }
        assertTrue(root.isRoot)
        assertEquals(root.spanId, child.parentSpanId)
        assertEquals(SpanStatus.OK, child.status)
        assertEquals("shell_execute", child.attributes["tool_name"])
        assertNotNull(child.endEpochMs)
    }

    @Test
    fun `a failed event becomes an ERROR span with a whitelisted error type`() {
        val (log, collector) = wired()
        log.emit(1, "guard", "secret", 0L, false, "refused")
        val child = collector.snapshot().first { it.kind == SpanKind.GUARD }
        assertEquals(SpanStatus.ERROR, child.status)
        assertEquals("guard_denied", child.errorType)
        assertTrue(child.events.any { it.name == "exception" })
    }

    @Test
    fun `events of different turns share a root per turn`() {
        val (log, collector) = wired()
        log.emit(1, "tool", "a", 1L, true)
        log.emit(1, "tool", "b", 1L, true)
        log.emit(2, "tool", "c", 1L, true)
        val spans = collector.snapshot()
        assertEquals(2, spans.count { it.kind == SpanKind.TURN })
        assertEquals(3, spans.count { it.kind == SpanKind.TOOL })
        assertTrue(spans.filter { it.kind == SpanKind.TOOL }.all { it.parentSpanId != null })
    }

    @Test
    fun `sampling off produces no spans at all`() {
        val log = TraceLog()
        val collector = RunTraceCollector("s", SamplingPolicy.ALWAYS_OFF, clock = { 1L })
        log.addSink(collector::onEvent)
        log.emit(1, "tool", "a", 1L, true)
        collector.onUsage(TokenUsage(inputTokens = 5))
        assertEquals(0, collector.spanCount)
        assertFalse(collector.sampledFlag)
    }

    @Test
    fun `usage becomes a MODEL span with token attributes`() {
        val collector = RunTraceCollector("s", clock = { 5L })
        collector.onUsage(
            TokenUsage(inputTokens = 10, outputTokens = 4, cacheReadTokens = 2),
            model = "gpt-x", provider = "openai",
        )
        val spans = collector.snapshot()
        val model = spans.first { it.kind == SpanKind.MODEL }
        assertEquals("10", model.attributes["input_tokens"])
        assertEquals("4", model.attributes["output_tokens"])
        assertEquals("2", model.attributes["cache_read_tokens"])
        assertEquals("gpt-x", model.attributes["model"])
        assertEquals(SpanStatus.OK, model.status)
    }

    @Test
    fun `repeated streaming usage collapses into one span`() {
        val collector = RunTraceCollector("s", clock = { 5L })
        val tokens = TokenUsage(inputTokens = 10, outputTokens = 4)
        collector.onUsage(tokens)
        collector.onUsage(tokens)
        assertEquals(1, collector.snapshot().count { it.kind == SpanKind.MODEL })
    }

    @Test
    fun `free text summaries are redacted before they become attributes`() {
        val (log, collector) = wired()
        log.emit(1, "tool", "x", 1L, true, "key sk-abcdefghijklmnopqrstuvwxyz")
        val child = collector.snapshot().first { it.kind == SpanKind.TOOL }
        val summary = child.attributes["minis.summary"] ?: ""
        assertFalse(summary.contains("sk-abcdefghijklmnopqrstuvwxyz"))
        assertTrue(summary.contains("<secret>"))
    }

    @Test
    fun `addSink preserves the primary sink when setSink is reinstalled`() {
        val log = TraceLog()
        val primary = mutableListOf<String>()
        val observer = mutableListOf<String>()
        log.setSink { primary.add(it.name) }
        log.addSink { observer.add(it.name) }
        log.emit(1, "tool", "a", 1L, true)
        log.setSink { primary.add("new:" + it.name) }
        log.emit(1, "tool", "b", 1L, true)
        assertEquals(listOf("a", "new:b"), primary)
        assertEquals(listOf("a", "b"), observer)
    }

    @Test
    fun `an observer exception cannot break the primary sink`() {
        val log = TraceLog()
        var seen = 0
        log.setSink { seen++ }
        log.addSink { throw IllegalStateException("collector down") }
        log.addSink { seen += 10 }
        log.emit(1, "tool", "a", 1L, true)
        assertEquals(11, seen)
    }

    @Test
    fun `OTLP export carries real parents and an operation name`() {
        val (log, collector) = wired()
        log.emit(1, "tool", "shell_execute", 3L, true)
        val json = collector.flush()
        assertTrue(json.contains("\"parentSpanId\""))
        assertTrue(json.contains("execute_tool"))
        assertTrue(json.contains("agent_turn"))
    }

    @Test
    fun `endRun closes every turn root`() {
        val (log, collector) = wired()
        log.emit(1, "tool", "a", 1L, true)
        collector.endRun()
        val roots = collector.snapshot().filter { it.kind == SpanKind.TURN }
        assertTrue(roots.isNotEmpty())
        assertTrue(roots.all { it.endEpochMs != null && it.status == SpanStatus.OK })
    }

    @Test
    fun `span budget is bounded and drops are counted`() {
        val log = TraceLog()
        val collector = RunTraceCollector("s", clock = { 1L }, maxSpans = 3)
        log.addSink(collector::onEvent)
        repeat(10) { log.emit(1, "tool", "n$it", 1L, true) }
        assertEquals(3, collector.spanCount)
        assertTrue(collector.droppedSpans > 0)
    }

    @Test
    fun `installLiveCollector is idempotent and replaces the session collector`() {
        val first = RunTraceCollector("s-a", clock = { 1L })
        val second = RunTraceCollector("s-b", clock = { 1L })
        TraceLog.installLiveCollector(first)
        TraceLog.installLiveCollector(second)
        assertEquals(second, TraceLog.liveCollector())
        TraceLog.shared.emit(1, "tool", "x", 1L, true)
        assertTrue(second.spanCount > 0)
        assertEquals(0, first.spanCount)
        assertNotNull(TraceLog.exportLiveOtlpJson())
    }
}
