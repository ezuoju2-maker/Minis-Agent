package com.openminis.app.auth

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A Qoder login must stay usable when the model catalogs are down, and the SSE parser must
 * accept both the enveloped and the plain OpenAI shape. Before this, a failed catalog showed
 * zero models (so nothing could be selected) and a plain payload parsed to null (so an entire
 * answer was dropped and surfaced as "empty turn").
 */
class QoderCatalogAndStreamTest {

    @Test
    fun `the fallback catalog is never empty and covers every alias`() {
        val models = QoderApi.fallbackModels()
        assertTrue("fallback must offer something selectable", models.size >= 5)
        assertEquals(models.size, models.distinctBy { it.id }.size)
        assertTrue("agent loop sends tools, so every entry must claim tool support", models.all { it.tools })
        val aliases = models.map { it.id }
        assertTrue(aliases.contains("qwen3.8-flash"))
        assertTrue(aliases.contains("kimi-k2.7-code"))
    }

    @Test
    fun `a plain openai payload parses without the envelope`() {
        val payload = JSONObject()
            .put("choices", org.json.JSONArray().put(
                JSONObject().put("delta", JSONObject().put("content", "直接返回"))))
            .toString()
        val delta = QoderApi.parseChatDelta(payload)
        assertEquals("直接返回", delta?.content)
    }

    @Test
    fun `finish reason is carried through`() {
        val payload = JSONObject()
            .put("choices", org.json.JSONArray().put(
                JSONObject().put("finish_reason", "tool_calls")))
            .toString()
        val delta = QoderApi.parseChatDelta(payload)
        assertEquals("tool_calls", delta?.finishReason)
    }

    @Test
    fun `tool call fragments survive the envelope`() {
        val inner = JSONObject()
            .put("code", "0")
            .put("choices", org.json.JSONArray().put(JSONObject().put("delta", JSONObject()
                .put("tool_calls", org.json.JSONArray().put(JSONObject()
                    .put("index", 0)
                    .put("id", "call_1")
                    .put("function", JSONObject()
                        .put("name", "shell_execute")
                        .put("arguments", "{\"command\":\"ls")))))))
        val envelope = JSONObject().put("statusCodeValue", 200).put("body", inner.toString()).toString()
        val delta = QoderApi.parseChatDelta(envelope)
        val tc = delta?.toolCalls?.optJSONObject(0)
        assertEquals("call_1", tc?.optString("id"))
        assertEquals("{\"command\":\"ls", tc?.optJSONObject("function")?.optString("arguments"))
    }
}
