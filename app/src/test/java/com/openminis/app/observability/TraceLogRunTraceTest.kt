package com.openminis.app.observability

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TraceLogRunTraceTest {

    private fun populated(): TraceLog = TraceLog().apply {
        emit(1, "tool", "shell", 120, true, "ok")
        emit(1, "tool", "file_read", 5, false, "denied /etc")
        emit(2, "guard", "file_write", 0, false, "blocked")
        emit(2, "tool", "file_write", 8, true, "ok")
    }

    @Test
    fun `flat events become a turn tree`() {
        val t = populated().toRunTrace("s1", 1_000L)
        assertEquals(6, t.size) // 2 turns + 4 events
        assertEquals(2, t.roots().size)
        assertTrue(t.roots().all { it.kind == SpanKind.TURN })
        val turn1 = t.roots().first { it.attributes["turn"] == "1" }
        assertEquals(2, t.childrenOf(turn1.spanId).size)
        assertTrue(t.childrenOf(turn1.spanId).all { it.parentSpanId == turn1.spanId })
    }

    @Test
    fun `failed events become error spans with a whitelisted type`() {
        val t = populated().toRunTrace("s1", 1_000L)
        val failed = t.snapshot().filter { it.status == SpanStatus.ERROR }
        assertEquals(2, failed.size)
        assertTrue(failed.all { it.errorType != null })
        assertEquals("tool_error", failed.first { it.name.contains("file_read") }.errorType)
        assertEquals("guard_denied", failed.first { it.kind == SpanKind.GUARD }.errorType)
        assertTrue(failed.all { it.events.any { n -> n.name == "exception" } })
    }

    @Test
    fun `durations become non overlapping timestamps`() {
        val t = populated().toRunTrace("s1", 1_000L)
        val events = t.snapshot().filter { !it.isRoot }
        for (i in 1 until events.size) {
            assertTrue(
                "event $i starts before the previous one ended",
                events[i - 1].endEpochMs!! <= events[i].startEpochMs,
            )
        }
        assertEquals(1_000L, t.roots().first().startEpochMs)
    }

    @Test
    fun `the OTLP run export has real parents and valid JSON`() {
        val log = populated()
        val json = log.exportOtlpRunJson("s1", 1_000L)
        val root = JSONObject(json)
        val arr = root.getJSONArray("resourceSpans").getJSONObject(0)
            .getJSONArray("scopeSpans").getJSONObject(0).getJSONArray("spans")
        val list = (0 until arr.length()).map { arr.getJSONObject(it) }
        assertEquals(6, list.size)
        val roots = list.filter { !it.has("parentSpanId") }
        assertEquals(2, roots.size)
        assertTrue(list.filter { it.has("parentSpanId") }.all { it.getString("parentSpanId").length == 16 })
    }

    @Test
    fun `the legacy exports are unchanged`() {
        val log = populated()
        val lines = log.toNdjson().trim().lines()
        assertEquals(4, lines.size)
        assertTrue(lines.all { it.startsWith("{") && it.endsWith("}") })
        val legacy = com.openminis.app.observability.otlp.OtlpTrace.toOtlpJson(log.since(0), "s1", 1_000L)
        assertTrue(legacy.contains("resourceSpans"))
    }

    @Test
    fun `the ring buffer bound carries into the trace`() {
        val log = TraceLog(maxEvents = 2)
        repeat(5) { log.emit(1, "tool", "n$it", 1, true) }
        val t = log.toRunTrace("s1", 1_000L)
        assertEquals(3, t.size) // 1 turn + 2 events
        assertFalse(t.toNdjson().contains("n0"))
    }

    @Test
    fun `fromLegacyEvents matches the bridge`() {
        val events = listOf(
            TraceEvent(1, 1, "tool", "a", 10, true, "ok"),
            TraceEvent(2, 1, "guard", "b", 5, false, "denied"),
        )
        val viaBridge = TraceLog().let { l ->
            events.forEach { e -> l.emit(e.turn, e.kind, e.name, e.durationMs, e.ok, e.summary) }
            l.toRunTrace("s1", 1_000L).snapshot()
        }
        val viaOtlp = com.openminis.app.observability.otlp.OtlpTrace.fromLegacyEvents(events, "s1", 1_000L)
        assertEquals(viaBridge.size, viaOtlp.size)
        assertEquals(viaBridge.map { it.kind }, viaOtlp.map { it.kind })
        assertEquals(viaBridge.map { it.status }, viaOtlp.map { it.status })
    }
}
