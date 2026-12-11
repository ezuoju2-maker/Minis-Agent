package com.openminis.app.provider

import com.openminis.app.ProductionSources
import com.openminis.app.data.model.LLMError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Board 11: an SSE failure and the equivalent HTTP status must produce the
 * same `LLMError` shape, or model-group fallback behaves differently depending
 * on how the provider delivered the failure.
 */
class ProviderStreamErrorParityTest {

    private fun error(code: String, message: String = "upstream detail"): LLMError =
        StreamErrorMapper.toError(code, message)

    @Test fun `server_error becomes a 500 transient like HTTP 500`() {
        val stream = error("server_error")
        assertTrue(stream is LLMError.TransientError)
        assertEquals(500, stream.statusCode)
        assertTrue(stream.isHttpServerError)

        val http = HttpErrorClassifier.classify(
            status = 500, body = "busy", headers = null,
            wire = HttpErrorClassifier.Wire.OPENAI, detail = "busy",
        )
        assertEquals(http.javaClass, stream.javaClass)
        assertEquals(http.statusCode, stream.statusCode)
        assertEquals(http.isHttpServerError, stream.isHttpServerError)
    }

    @Test fun `rate_limit_exceeded becomes RateLimited with the vendor detail`() {
        val stream = error("rate_limit_exceeded", "slow down")
        assertTrue(stream is LLMError.RateLimited)
        assertEquals(429, stream.statusCode)
        assertTrue((stream as LLMError.RateLimited).detail.contains("rate_limit_exceeded"))
        assertTrue(stream.message!!.contains("slow down"))
    }

    @Test fun `overloaded and capacity codes are 503`() {
        for (code in listOf("overloaded_error", "model_overloaded", "capacity_exceeded")) {
            val e = error(code)
            assertTrue("$code", e is LLMError.TransientError)
            assertEquals("$code", 503, e.statusCode)
        }
    }

    @Test fun `grpc resource exhausted is a 429 rate limit`() {
        val e = error("RESOURCE_EXHAUSTED")
        assertTrue(e is LLMError.RateLimited)
        assertEquals(429, e.statusCode)
    }

    @Test fun `quota is terminal 429 and still fallbackable`() {
        val e = error("insufficient_quota")
        assertTrue(e is LLMError.ProviderError)
        assertEquals(429, e.statusCode)
        assertTrue(e.isFallbackable)
        assertFalse(e.isRetryable)
    }

    @Test fun `context overflow is a 400 provider error`() {
        val e = error("context_length_exceeded")
        assertTrue(e is LLMError.ProviderError)
        assertEquals(400, e.statusCode)
        assertTrue((e as LLMError.ProviderError).detail.contains("context_length_exceeded"))
    }

    @Test fun `auth maps to InvalidApiKey`() {
        val e = error("invalid_api_key")
        assertTrue(e is LLMError.InvalidApiKey)
        assertNull(e.statusCode)
        assertTrue(e.isFallbackable)
    }

    @Test fun `unknown code stays a provider error without inventing a status`() {
        val e = error("some_new_vendor_code")
        assertTrue(e is LLMError.ProviderError)
        assertNull(e.statusCode)
    }

    @Test fun `the Responses stream is wired to the mapper`() {
        val src = ProductionSources.read("provider/openai/OpenAIProvider.kt")
        assertTrue(src.contains("type == \"response.failed\" || type == \"error\""))
        assertTrue(src.contains("StreamErrorMapper"))
        assertFalse(src.contains("if (code == \"server_error\""))
        assertTrue(src.contains("streamErrorOf(event)"))
    }

    @Test fun `the Anthropic stream already carries its own status`() {
        val src = ProductionSources.read("provider/anthropic/AnthropicProvider.kt")
        assertTrue(src.contains("\"overloaded_error\""))
        assertTrue(src.contains("httpStatus = 529"))
        assertTrue(src.contains("\"rate_limit_error\" -> LLMError.RateLimited()"))
    }

    @Test fun `mapper stays pure JVM`() {
        val src = ProductionSources.read("provider/StreamErrorMapper.kt")
        assertFalse(src.contains("import android."))
        assertFalse(src.contains("import org.json"))
        assertFalse(src.contains("import okhttp"))
        assertTrue(src.contains("ProviderWireContract.classifyStreamError"))
    }
}
