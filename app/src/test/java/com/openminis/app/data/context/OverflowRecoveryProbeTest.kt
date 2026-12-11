package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverflowRecoveryProbeTest {

    @Test
    fun `a retry must actually shrink the outbound view`() {
        val v = OverflowRecoveryProbe.judge(10_000L, 8_999L)
        assertTrue(v.retry)
        assertEquals(1_001L, v.freedTokens)
        assertEquals("shrank", v.reason)
    }

    @Test
    fun `an inflated or barely smaller view is not retried`() {
        val inflated = OverflowRecoveryProbe.judge(10_000L, 9_000L)
        assertFalse(inflated.retry)
        assertEquals("inflated-or-no-shrink", inflated.reason)
        val tiny = OverflowRecoveryProbe.judge(10_000L, 9_800L)
        assertFalse(tiny.retry)
        assertEquals("freed-too-little", tiny.reason)
        val grew = OverflowRecoveryProbe.judge(10_000L, 12_000L)
        assertFalse(grew.retry)
    }

    @Test
    fun `no baseline is never a retry`() {
        val v = OverflowRecoveryProbe.judge(0L, 0L)
        assertFalse(v.retry)
        assertEquals("no-baseline", v.reason)
    }

    @Test
    fun `dropping the post-heal re-measure would retry a useless heal`() {
        val naive = 9_000L < 10_000L
        assertTrue("defect fixture must be able to fail", naive)
        assertFalse(OverflowRecoveryProbe.judge(10_000L, 9_000L).retry)
    }

    @Test
    fun `the verdict writes one parseable ndjson line`() {
        val line = OverflowRecoveryProbe.line(OverflowRecoveryProbe.judge(10_000L, 8_000L))
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"reason\":\"shrank\""))
        assertTrue(line.contains("\"retry\":true"))
    }
}
