package com.openminis.app.observability.otlp

import com.openminis.app.observability.RunSpan
import com.openminis.app.observability.RunTrace
import com.openminis.app.observability.SpanKind
import com.openminis.app.observability.TraceIds
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OtlpRunTraceTest {

    private fun spans(json: String): List<JSONObject> {
        val arr = JSONObject(json).getJSONArray("resourceSpans")
            .getJSONObject(0).getJSONArray("scopeSpans").getJSONObject(0)
            .getJSONArray("spans")
        return (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    private fun tree(): RunTrace {
        val t = RunTrace(traceId = TraceIds.forSession("otlp"), sessionId = "otlp", clock = { 1_000L })
        val root = t.startSpan("turn 1", SpanKind.TURN, atEpochMs = 1_000)
        val tool = root.child("shell", SpanKind.TOOL, mapOf("tool_name" to "shell", "model" to "m1"), atEpochMs = 1_010)
        tool.fail("tool_error", "denied", atEpochMs = 1_050)
        val retry = tool.retry("429", atEpochMs = 1_060)
        retry.succeed(atEpochMs = 1_080)
        root.succeed(atEpochMs = 1_100)
        return t
    }

    @Test
    fun `every span becomes one OTLP span`() {
        val t = tree()
        assertEquals(t.size, spans(OtlpTrace.toOtlpJson(t.snapshot())).size)
    }

    @Test
    fun `root omits parentSpanId and children carry the real one`() {
        val list = spans(OtlpTrace.toOtlpJson(tree().snapshot()))
        assertFalse(list[0].has("parentSpanId"))
        assertEquals(list[0].getString("spanId"), list[1].getString("parentSpanId"))
        assertEquals(list[1].getString("spanId"), list[2].getString("parentSpanId"))
        assertEquals(32, list[0].getString("traceId").length)
        assertTrue(list.all { it.getString("spanId").length == 16 })
    }

    @Test
    fun `timestamps are the recorded start and end not a synthetic cursor`() {
        val list = spans(OtlpTrace.toOtlpJson(tree().snapshot()))
        assertEquals(1_000L * 1_000_000L, list[0].getString("startTimeUnixNano").toLong())
        assertEquals(1_100L * 1_000_000L, list[0].getString("endTimeUnixNano").toLong())
        assertTrue(list[0].getString("startTimeUnixNano").toLong() <= list[1].getString("startTimeUnixNano").toLong())
        assertEquals(1_010L * 1_000_000L, list[1].getString("startTimeUnixNano").toLong())
    }

    @Test
    fun `failed spans carry error status and error type`() {
        val list = spans(OtlpTrace.toOtlpJson(tree().snapshot()))
        assertEquals(2, list[1].getJSONObject("status").getInt("code"))
        assertEquals("tool_error", list[1].getJSONObject("status").getString("message"))
        assertEquals(1, list[2].getJSONObject("status").getInt("code"))
    }

    @Test
    fun `gen ai attributes are emitted from the span kind and whitelist`() {
        val json = OtlpTrace.toOtlpJson(tree().snapshot())
        assertTrue(json.contains("gen_ai.operation.name"))
        assertTrue(json.contains("execute_tool"))
        assertTrue(json.contains("gen_ai.tool.name"))
        assertTrue(json.contains("shell"))
        assertTrue(json.contains("gen_ai.request.model"))
        assertTrue(json.contains("error.type"))
        assertTrue(json.contains("minis.retry_count"))
        assertTrue(json.contains("agent_turn"))
    }

    @Test
    fun `an empty trace still produces a valid envelope`() {
        val json = OtlpTrace.toOtlpJson(emptyList<RunSpan>())
        assertTrue(JSONObject(json).has("resourceSpans"))
        assertEquals(0, spans(json).size)
    }

    @Test
    fun `legacy flat exporter still works after the additive overload`() {
        val legacy = com.openminis.app.observability.TraceEvent(
            seq = 1, turn = 0, kind = "tool", name = "file_read",
            durationMs = 12, ok = true, summary = "ok",
        )
        val json = OtlpTrace.toOtlpJson(listOf(legacy), "s1", 1_700_000_000_000L)
        assertEquals(1, spans(json).size)
        assertTrue(json.contains("gen_ai.tool.name"))
    }
}
