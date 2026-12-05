package com.openminis.app.provider

import com.openminis.app.data.model.LLMError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Random

class RetryPolicyTest {

    @Test
    fun `retry-after in seconds wins`() {
        assertEquals(3_000L, RetryPolicy.retryAfterMs(mapOf("retry-after" to "3"), null))
    }

    @Test
    fun `retry-after-ms wins over retry-after`() {
        val headers = mapOf("Retry-After" to "3", "retry-after-ms" to "250")
        assertEquals(250L, RetryPolicy.retryAfterMs(headers, null))
    }

    @Test
    fun `retry-after as http date is converted to a delta`() {
        val now = 1_700_000_000_000L
        val at = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(now + 5_000), ZoneOffset.UTC)
            .format(DateTimeFormatter.RFC_1123_DATE_TIME)
        assertEquals(5_000L, RetryPolicy.retryAfterMs(mapOf("retry-after" to at), null, now))
    }

    @Test
    fun `grpc retryDelay in the body is understood`() {
        val body = """{"error":{"code":429,"details":[{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"12.5s"}]}}"""
        assertEquals(12_500L, RetryPolicy.retryAfterMs(emptyMap(), body))
    }

    @Test
    fun `hints are clamped`() {
        assertEquals(60_000L, RetryPolicy.retryAfterMs(mapOf("retry-after" to "99999"), null))
    }

    @Test
    fun `backoff is bounded and non-negative`() {
        val random = Random(42)
        for (attempt in 1..6) {
            val d = RetryPolicy.delayMs(attempt, null, random)
            assertTrue("attempt $attempt gave $d", d in 1..8_000L)
        }
    }

    @Test
    fun `server hint overrides backoff`() {
        assertEquals(4_000L, RetryPolicy.delayMs(1, 4_000L, Random(1)))
    }

    @Test
    fun `status classification`() {
        listOf(408, 409, 425, 429, 500, 503, 529).forEach {
            assertTrue("$it should retry", RetryPolicy.isRetryableStatus(it))
        }
        listOf(400, 401, 403, 404, 413, 422, 501).forEach {
            assertTrue("$it should not retry", !RetryPolicy.isRetryableStatus(it))
        }
        assertTrue(!RetryPolicy.isRetryableStatus(null))
    }

    @Test
    fun `transient and rate limited errors are retried, auth and quota are not`() {
        assertNotNull(RetryPolicy.retryDelayFor(1, LLMError.TransientError("overloaded", 529)))
        assertNotNull(RetryPolicy.retryDelayFor(1, LLMError.RateLimited(2_000L)))
        assertNotNull(RetryPolicy.retryDelayFor(1, LLMError.NetworkError(java.io.IOException("reset"))))
        assertNull(RetryPolicy.retryDelayFor(1, LLMError.InvalidApiKey()))
        assertNull(RetryPolicy.retryDelayFor(1, LLMError.ProviderError("insufficient_quota", 429)))
        assertNull(RetryPolicy.retryDelayFor(1, LLMError.ProviderError("bad request", 400)))
    }

    @Test
    fun `quota wording in chinese also stops retries`() {
        assertNull(RetryPolicy.retryDelayFor(1, LLMError.ProviderError("余额不足，请充值", 402)))
    }
}
