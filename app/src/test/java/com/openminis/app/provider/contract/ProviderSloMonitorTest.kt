package com.openminis.app.provider.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ProviderSloMonitorTest {

    @Before
    fun setUp() {
        ProviderSloMonitor.reset()
    }

    @Test fun `empty window is all zeros`() {
        val s = ProviderSloMonitor.snapshot("openai/gpt")
        assertEquals(0, s.samples)
        assertEquals(0.0, s.successRate, 0.0)
        assertEquals(0L, s.p95TtftMs)
        assertEquals(0L, s.tokensPerSuccess)
    }

    @Test fun `p50 and p95 use nearest rank`() {
        for (i in 1..20) {
            ProviderSloMonitor.record(
                "openai/gpt", ttftMs = i * 100L, totalMs = i * 200L,
                success = true, inputTokens = 100, outputTokens = 50,
            )
        }
        val s = ProviderSloMonitor.snapshot("openai/gpt")
        assertEquals(20, s.samples)
        assertEquals(1_000L, s.p50TtftMs)
        assertEquals(1_900L, s.p95TtftMs)
        assertEquals(1.0, s.successRate, 0.0)
        assertEquals(150L, s.tokensPerSuccess)
    }

    @Test fun `window is bounded to 96 samples`() {
        for (i in 1..150) {
            ProviderSloMonitor.record("p", ttftMs = i.toLong(), totalMs = i.toLong(), success = true)
        }
        assertEquals(ProviderSloMonitor.WINDOW, ProviderSloMonitor.snapshot("p").samples)
    }

    @Test fun `p95 ttft alert fires above the threshold`() {
        repeat(8) { ProviderSloMonitor.record("slow", ttftMs = 20_000, totalMs = 21_000, success = true) }
        val kinds = ProviderSloMonitor.alerts("slow").map { it.kind }
        assertTrue(kinds.contains(ProviderSloMonitor.AlertKind.TTFT_P95))
    }

    @Test fun `success rate alert fires under eighty percent`() {
        repeat(4) { ProviderSloMonitor.record("flaky", 500, 800, success = false, errorClass = "TransientError") }
        repeat(4) { ProviderSloMonitor.record("flaky", 500, 800, success = true) }
        val kinds = ProviderSloMonitor.alerts("flaky").map { it.kind }
        assertTrue(kinds.contains(ProviderSloMonitor.AlertKind.SUCCESS_RATE))
    }

    @Test fun `three error classes raise the diversity alert`() {
        ProviderSloMonitor.record("mixed", 500, 900, success = false, errorClass = "RateLimited")
        ProviderSloMonitor.record("mixed", 500, 900, success = false, errorClass = "TransientError")
        ProviderSloMonitor.record("mixed", 500, 900, success = false, errorClass = "ProviderError")
        repeat(3) { ProviderSloMonitor.record("mixed", 500, 900, success = true) }
        val kinds = ProviderSloMonitor.alerts("mixed").map { it.kind }
        assertTrue(kinds.contains(ProviderSloMonitor.AlertKind.ERROR_DIVERSITY))
    }

    @Test fun `cache collapse is measured between window halves`() {
        repeat(4) {
            ProviderSloMonitor.record(
                "cache", 800, 1_000, success = true,
                inputTokens = 2_000, outputTokens = 100, cachedInputTokens = 1_600,
            )
        }
        repeat(4) {
            ProviderSloMonitor.record(
                "cache", 800, 1_000, success = true,
                inputTokens = 2_000, outputTokens = 100, cachedInputTokens = 200,
            )
        }
        val alert = ProviderSloMonitor.alerts("cache")
            .firstOrNull { it.kind == ProviderSloMonitor.AlertKind.CACHE_COLLAPSE }
        assertTrue("cache collapse should fire", alert != null)
        assertEquals(0.70, alert!!.value, 0.001)
    }

    @Test fun `no alert before the minimum sample count`() {
        repeat(3) { ProviderSloMonitor.record("quiet", 30_000, 31_000, success = false, errorClass = "X") }
        assertTrue(ProviderSloMonitor.alerts("quiet").isEmpty())
    }

    @Test fun `line is parseable and carries no prompt or key`() {
        ProviderSloMonitor.record("openai/gpt", 900, 1_200, true, 1_000, 200, 400)
        val json = JSONObject(ProviderSloMonitor.line(ProviderSloMonitor.snapshot("openai/gpt")))
        assertEquals("provider-slo", json.getString("event"))
        assertEquals("board11-2", json.getString("policy_version"))
        assertEquals(1, json.getInt("samples"))
        assertFalse(json.getBoolean("security_boundary"))
        val text = json.toString()
        assertFalse(text.contains("sk-"))
        assertFalse(text.contains("\n"))
    }

    @Test fun `alert line keeps the value and threshold`() {
        repeat(8) { ProviderSloMonitor.record("slow", 20_000, 21_000, true) }
        val alert = ProviderSloMonitor.alerts("slow").first()
        val json = JSONObject(ProviderSloMonitor.alertLine(alert))
        assertEquals("provider-slo-alert", json.getString("event"))
        assertEquals("ttft_p95", json.getString("kind"))
        assertTrue(json.getDouble("value") > json.getDouble("threshold"))
    }
}
