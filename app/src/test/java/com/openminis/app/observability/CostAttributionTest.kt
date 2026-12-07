package com.openminis.app.observability

import com.openminis.app.data.model.LLMUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CostAttributionTest {

    private fun usage() = LLMUsage(
        inputTokens = 100,
        outputTokens = 20,
        cacheCreationInputTokens = 5,
        cacheReadInputTokens = 7,
        latestContextTokens = 132,
        reasoningTokens = 3,
        cacheReported = true,
    )

    @Test
    fun `usage maps to the safe attribute names`() {
        val a = CostAttribution.from(usage()).attributes()
        assertEquals("100", a["input_tokens"])
        assertEquals("20", a["output_tokens"])
        assertEquals("7", a["cache_read_tokens"])
        assertEquals("5", a["cache_write_tokens"])
        assertEquals("3", a["reasoning_tokens"])
        assertEquals("132", a["context_tokens"])
        assertEquals("132", a["total_tokens"])
    }

    @Test
    fun `null and negative values are zero`() {
        assertEquals(TokenUsage.ZERO, CostAttribution.from(null))
        val a = CostAttribution.from(LLMUsage(inputTokens = -9, outputTokens = -3))
        assertEquals("0", a.attributes()["input_tokens"])
        assertEquals("0", a.attributes()["output_tokens"])
    }

    @Test
    fun `optional provider fields default to zero`() {
        val a = CostAttribution.from(LLMUsage(inputTokens = 3, outputTokens = 4))
        assertEquals("0", a.attributes()["cache_read_tokens"])
        assertEquals("0", a.attributes()["reasoning_tokens"])
        assertEquals("7", a.attributes()["total_tokens"])
    }

    @Test
    fun `pricing is caller supplied and computed in micros`() {
        val pricing = TokenPricing(
            inputPerMillionMicros = 1_000_000L,
            outputPerMillionMicros = 2_000_000L,
            cacheReadPerMillionMicros = 500_000L,
        )
        val tokens = TokenUsage(inputTokens = 2, outputTokens = 3, cacheReadTokens = 4)
        assertEquals(2L + 6L + 2L, CostAttribution.estimatedMicros(tokens, pricing))
    }

    @Test
    fun `zero usage costs zero and no price table is built in`() {
        val pricing = TokenPricing(9_000_000L, 9_000_000L)
        assertEquals(0L, pricing.estimateMicros(TokenUsage.ZERO))
        assertTrue(TokenUsage.ZERO.attributes()["total_tokens"] == "0")
    }

    @Test
    fun `identical usage has an identical dedup key`() {
        assertEquals(CostAttribution.from(usage()).key(), CostAttribution.from(usage()).key())
        assertTrue(CostAttribution.from(usage()).key() != TokenUsage.ZERO.key())
    }
}
