package com.openminis.app.provider

import com.openminis.app.data.model.LLMError
import okhttp3.Headers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpErrorClassifierTest {

    private val wires = HttpErrorClassifier.Wire.values().toList()

    private fun classify(
        status: Int,
        wire: HttpErrorClassifier.Wire = HttpErrorClassifier.Wire.OPENAI,
        body: String = """{"error":{"message":"upstream failure"}}""",
        detail: String = "[$status] upstream failure",
        headers: Headers? = null,
    ): LLMError = HttpErrorClassifier.classify(status, body, headers, wire, detail)

    @Test
    fun `auth failures are invalid key on every wire`() {
        for (wire in wires) for (status in listOf(401, 403)) {
            assertTrue("$wire/$status", classify(status, wire) is LLMError.InvalidApiKey)
        }
    }

    @Test
    fun `429 is a rate limit on every wire and carries the server hint`() {
        val h = Headers.Builder().add("retry-after-ms", "250").build()
        for (wire in wires) {
            val e = classify(429, wire, headers = h)
            assertTrue("$wire", e is LLMError.RateLimited)
            assertEquals(250L, e.retryAfterHintMs!!)
            assertEquals(429, e.statusCode!!)
            assertFalse("429 is not a 5xx server error", e.isHttpServerError)
        }
    }

    @Test
    fun `every 5xx except 501 is transient on every wire`() {
        for (wire in wires) for (status in listOf(500, 502, 503, 504, 505, 520, 522, 524, 529)) {
            val e = classify(status, wire)
            assertTrue("$wire/$status became ${e.javaClass.simpleName}", e is LLMError.TransientError)
            assertEquals(status, e.statusCode!!)
            assertEquals(status, e.httpServerErrorStatus!!)
            assertTrue("$wire/$status must engage group fallback", e.isHttpServerError)
            assertNotNull("$wire/$status must be retried", RetryPolicy.retryDelayFor(1, e))
        }
    }

    @Test
    fun `501 stays permanent on every wire`() {
        for (wire in wires) {
            val e = classify(501, wire)
            assertTrue(e is LLMError.ProviderError)
            assertFalse(RetryPolicy.isRetryableStatus(501))
        }
    }

    @Test
    fun `4xx other than auth and 429 stays permanent but still retryable via status`() {
        for (wire in wires) for (status in listOf(400, 404, 408, 409, 413, 422, 425)) {
            val e = classify(status, wire)
            assertTrue("$wire/$status became ${e.javaClass.simpleName}", e is LLMError.ProviderError)
            assertEquals(status, e.statusCode!!)
            assertFalse(e.isHttpServerError)
        }
        // The deliberate two-channel design: the loop retries these via
        // isRetryableStatus(statusCode), and isFallbackable switches model later.
        for (status in listOf(408, 409, 425)) {
            val e = classify(status)
            assertNotNull("$status must still be retried by the loop", RetryPolicy.retryDelayFor(1, e))
            assertTrue("$status must still be fallbackable", e.isFallbackable)
        }
    }

    @Test
    fun `openai 503 no_available_providers is a permanent model switch`() {
        val body = """{"error":{"message":"no_available_providers for this model"}}"""
        val e = classify(503, HttpErrorClassifier.Wire.OPENAI, body, "[503] no_available_providers")
        assertTrue(e is LLMError.ProviderError)
        assertEquals(503, e.httpServerErrorStatus!!)
        assertTrue(e.isHttpServerError)
        assertFalse(e.isRetryable)
        // The same body on another wire is an ordinary transient 503.
        val g = classify(503, HttpErrorClassifier.Wire.GEMINI, body)
        assertTrue(g is LLMError.TransientError)
    }

    @Test
    fun `model_not_found is also a permanent 503 on openai`() {
        val e = classify(503, HttpErrorClassifier.Wire.OPENAI,
            """{"error":{"message":"model_not_found"}}""")
        assertTrue(e is LLMError.ProviderError)
    }

    @Test
    fun `classification agrees with the loop policy for the whole 5xx range`() {
        for (status in 500..599) {
            val e = classify(status)
            val expectedTransient = RetryPolicy.isRetryableStatus(status)
            assertEquals("status $status", expectedTransient, e is LLMError.TransientError)
        }
    }

    @Test
    fun `the adapter detail is never rewritten by the classifier`() {
        val openai = classify(400, HttpErrorClassifier.Wire.OPENAI,
            """{"error":{"message":"max_tokens too large"}}""", "[400] max_tokens too large")
        assertTrue((openai as LLMError.ProviderError).detail.startsWith("[400]"))
        val anthropic = classify(400, HttpErrorClassifier.Wire.ANTHROPIC,
            """{"error":{"type":"invalid_request_error","message":"too long"}}""",
            "[invalid_request_error] too long")
        assertTrue((anthropic as LLMError.ProviderError).detail.startsWith("[invalid_request_error]"))
        val gemini = classify(522, HttpErrorClassifier.Wire.GEMINI,
            "<html>522</html>", "Gemini API error 522: <html>522</html>")
        assertTrue((gemini as LLMError.TransientError).detail.startsWith("Gemini API error 522"))
    }

    @Test
    fun `retry-after headers are honoured on transient statuses too`() {
        val h = Headers.Builder().add("Retry-After", "3").build()
        val e = classify(503, headers = h)
        assertEquals(3_000L, e.retryAfterHintMs!!)
    }

    @Test
    fun `the trace line is single line NDJSON with stable categories`() {
        val line = HttpErrorClassifier.line(
            HttpErrorClassifier.Wire.GEMINI, 522, classify(522, HttpErrorClassifier.Wire.GEMINI),
        )
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertFalse(line.contains("\n"))
        assertTrue(line.contains("\"wire\":\"gemini\""))
        assertTrue(line.contains("\"status\":522"))
        assertTrue(line.contains("\"category\":\"transient\""))
        assertTrue(line.contains("\"server_error\":true"))
        assertEquals("permanent", HttpErrorClassifier.category(classify(400)))
        assertEquals("rate-limit", HttpErrorClassifier.category(classify(429)))
        assertEquals("auth", HttpErrorClassifier.category(classify(401)))
    }

    @Test
    fun `the permanent 503 markers are a public constant`() {
        assertTrue(HttpErrorClassifier.OPENAI_PERMANENT_503_MARKERS.contains("no_available_providers"))
        assertTrue(HttpErrorClassifier.OPENAI_PERMANENT_503_MARKERS.contains("model_not_found"))
    }
}
