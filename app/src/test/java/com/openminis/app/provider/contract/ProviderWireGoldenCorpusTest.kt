package com.openminis.app.provider.contract

import com.openminis.app.data.model.LLMError
import com.openminis.app.provider.HttpErrorClassifier
import com.openminis.app.provider.contract.ProviderWireContract.FinishReason
import com.openminis.app.provider.contract.ProviderWireContract.Wire
import com.openminis.app.usage.ProviderUsageParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Board 11: one request/response corpus replayed across the four wire dialects.
 * The point is not that each adapter can parse its own shape, but that the
 * same four facts — input tokens, cached tokens, finish reason and error class
 * — normalise identically no matter which wire delivered them.
 */
class ProviderWireGoldenCorpusTest {

    private val C = ProviderWireContract

    private fun load(name: String): JSONObject {
        val stream = javaClass.classLoader?.getResourceAsStream("provider-corpus/$name")
            ?: error("missing corpus fixture: $name")
        return stream.bufferedReader().use { JSONObject(it.readText()) }
    }

    private fun chunkOf(wire: Wire, usage: JSONObject) = when (wire) {
        Wire.CHAT_COMPLETIONS -> ProviderUsageParser.openAIChat(usage)
        Wire.RESPONSES -> ProviderUsageParser.openAIResponses(usage)
        Wire.ANTHROPIC -> ProviderUsageParser.anthropic(usage)
        Wire.GEMINI -> ProviderUsageParser.gemini(usage)
    }

    @Test fun `every dialect normalises the same usage facts`() {
        for (name in FIXTURES) {
            val doc = load("$name.json")
            val wire = Wire.valueOf(doc.getString("wire"))
            val chunk = chunkOf(wire, doc.getJSONObject("usage"))
            val expected = doc.getJSONObject("expected")
            assertEquals("$name input", expected.getLong("input"), chunk.input)
            assertEquals("$name output", expected.getLong("output"), chunk.output)
            if (expected.isNull("cache_read")) {
                assertNull("$name cache_read", chunk.cacheRead)
            } else {
                assertEquals("$name cache_read", expected.getLong("cache_read"), chunk.cacheRead)
            }
            if (expected.isNull("cache_write")) {
                assertNull("$name cache_write", chunk.cacheWrite)
            } else {
                assertEquals("$name cache_write", expected.getLong("cache_write"), chunk.cacheWrite)
            }
            if (expected.isNull("reasoning")) {
                assertNull("$name reasoning", chunk.reasoning)
            } else {
                assertEquals("$name reasoning", expected.getLong("reasoning"), chunk.reasoning)
            }
            assertEquals("$name context", expected.getLong("context"), chunk.contextTokens)
        }
    }

    @Test fun `one finish vocabulary keeps the vendor value`() {
        for (name in FIXTURES) {
            val doc = load("$name.json")
            val wire = Wire.valueOf(doc.getString("wire"))
            val finish = doc.getJSONObject("finish")
            val env = C.postflight(
                wire = wire,
                providerReason = finish.getString("provider"),
                providerPath = finish.getString("path"),
                inputIncludesCacheAlreadySubtracted = true,
            )
            assertEquals("$name reason", FinishReason.valueOf(finish.getString("normalized")), env.reason)
            assertEquals("$name raw", finish.getString("provider"), env.providerReason)
            assertEquals("$name path", finish.getString("path"), env.providerPath)
            assertEquals("$name ref", 16, env.rawRef.length)
        }
    }

    @Test fun `double count risk follows the dialect not the adapter`() {
        for (name in FIXTURES) {
            val doc = load("$name.json")
            val wire = Wire.valueOf(doc.getString("wire"))
            val env = C.postflight(wire, "stop", "test", inputIncludesCacheAlreadySubtracted = false)
            val expectsRisk = wire != Wire.ANTHROPIC
            assertEquals("$name risk", expectsRisk, env.doubleCountRisk)
        }
    }

    @Test fun `error taxonomy is identical across the three wires`() {
        for (wire in HttpErrorClassifier.Wire.values()) {
            val rate = HttpErrorClassifier.classify(429, "", null, wire, "x")
            assertTrue("$wire 429", rate is LLMError.RateLimited)
            val server = HttpErrorClassifier.classify(503, "busy", null, wire, "x")
            assertTrue("$wire 503", server is LLMError.TransientError)
            assertEquals("$wire 503", 503, server.statusCode)
            val auth = HttpErrorClassifier.classify(401, "", null, wire, "x")
            assertTrue("$wire 401", auth is LLMError.InvalidApiKey)
        }
    }

    @Test fun `the corpus covers all four dialects`() {
        val wires = FIXTURES.map { Wire.valueOf(load("$it.json").getString("wire")) }.toSet()
        assertEquals(Wire.values().toSet(), wires)
        assertEquals(4, FIXTURES.size)
    }

    @Test fun `a cached openai prompt is not billed twice`() {
        val chat = chunkOf(Wire.CHAT_COMPLETIONS, load("openai-chat.json").getJSONObject("usage"))
        val responses = chunkOf(Wire.RESPONSES, load("openai-responses.json").getJSONObject("usage"))
        val gemini = chunkOf(Wire.GEMINI, load("gemini.json").getJSONObject("usage"))
        for ((label, chunk) in listOf("chat" to chat, "responses" to responses, "gemini" to gemini)) {
            assertEquals("$label input excludes cache", 100L, chunk.input)
            assertEquals("$label cache", 20L, chunk.cacheRead)
        }
        assertFalse(chat.cacheKeyPresent.not())
    }

    private companion object {
        val FIXTURES = listOf("openai-chat", "openai-responses", "anthropic", "gemini")
    }
}
