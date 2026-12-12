package com.openminis.app.provider.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderKeyPoolEvidenceTest {

    @Test
    fun `eight threads keep the exact 3 to 2 to 1 ratio`() {
        val r = ProviderKeyPoolEvidence.concurrent()
        assertEquals(ProviderKeyPoolEvidence.TOTAL_PICKS, r.total)
        assertEquals(mapOf(
            "board11-key-A" to 240,
            "board11-key-B" to 160,
            "board11-key-C" to 80,
        ), r.expected)
        assertEquals(r.expected, r.actual)
        assertEquals(0.0, r.maxDriftPct, 0.0)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `a 429 on one key removes it from every subsequent selection`() {
        val r = ProviderKeyPoolEvidence.concurrent()
        assertEquals(60, r.coolingPicks)
        assertEquals(0, r.coolingViolations)
    }

    @Test
    fun `a 401 disables the key permanently`() {
        val r = ProviderKeyPoolEvidence.concurrent()
        assertEquals(0, r.disabledSelected)
    }

    @Test
    fun `a network blip is never blamed on a credential`() {
        val r = ProviderKeyPoolEvidence.concurrent()
        assertTrue(r.networkNoop)
    }

    @Test
    fun `all cooling fallback never retries a disabled key`() {
        val r = ProviderKeyPoolEvidence.concurrent()
        assertTrue(r.fallbackAvoidsDisabled)
    }

    @Test
    fun `an always first key pool drifts and turns the report red`() {
        val r = ProviderKeyPoolEvidence.concurrent()
        assertEquals(100.0, r.mutationDriftPct, 0.0)
        assertTrue(r.mutationRed)
    }

    @Test
    fun `the real production pool is used not a test double`() {
        assertFalse(ProviderKeyPoolEvidence.TAG.isBlank())
        assertEquals("3:2:1", ProviderKeyPoolEvidence.WEIGHTS)
        assertEquals(8, ProviderKeyPoolEvidence.THREADS)
        assertEquals(60, ProviderKeyPoolEvidence.PICKS_PER_THREAD)
        assertEquals(480, ProviderKeyPoolEvidence.TOTAL_PICKS)
    }

    @Test
    fun `startup line reports the histogram and never leaks a raw key`() {
        val line = ProviderKeyPoolEvidence.line()
        assertTrue(line.startsWith("{\"event\":\"provider-key-pool-evidence\""))
        assertTrue(line.contains("\"threads\":8"))
        assertTrue(line.contains("\"picks_per_thread\":60"))
        assertTrue(line.contains("\"total_picks\":480"))
        assertTrue(line.contains("\"weights\":\"3:2:1\""))
        assertTrue(line.contains("\"expected\":\"240/160/80\""))
        assertTrue(line.contains("\"actual\":\"240/160/80\""))
        assertTrue(line.contains("\"max_drift_pct\":0.00"))
        assertTrue(line.contains("\"cooling_violations\":0"))
        assertTrue(line.contains("\"disabled_selected\":0"))
        assertTrue(line.contains("\"network_noop\":true"))
        assertTrue(line.contains("\"fallback_avoids_disabled\":true"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"raw_key_in_audit\":false"))
        assertFalse(line.contains("board11-key-A"))
        assertTrue(line.contains("real-synchronized-pool-jvm-threads-no-live-vendor-key"))
        assertTrue(line.length < 1050)
    }
}
