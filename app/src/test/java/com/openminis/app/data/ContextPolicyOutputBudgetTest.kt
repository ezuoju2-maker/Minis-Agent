package com.openminis.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The trigger has to reserve room for the reply, and the size of that room is the
 * model's output ceiling, not a constant. These cases lock both halves: the numbers
 * the app shipped with for an 8K ceiling, and the earlier trigger a larger ceiling
 * must produce.
 */
class ContextPolicyOutputBudgetTest {

    private val defaultCeiling = 8_192

    @Test
    fun `an 8K ceiling keeps every shipped threshold`() {
        val p200 = ContextPolicy.forContextWindow(200_000, defaultCeiling)
        assertEquals(160_000, p200.offloadThreshold)
        assertEquals(140_000, p200.offloadTarget)
        assertEquals(180_000, p200.compactThreshold)

        val p100 = ContextPolicy.forContextWindow(100_000, defaultCeiling)
        assertEquals(80_000, p100.offloadThreshold)
        assertEquals(70_000, p100.offloadTarget)
        assertEquals(90_000, p100.compactThreshold)

        val p48 = ContextPolicy.forContextWindow(48_000, defaultCeiling)
        assertEquals(38_000, p48.offloadThreshold)
        assertEquals(33_000, p48.offloadTarget)
        assertEquals(0, p48.compactThreshold)
        assertTrue(p48.exhaustedOnly)
    }

    @Test
    fun `the default argument is the 8K ceiling`() {
        assertEquals(
            ContextPolicy.forContextWindow(200_000, defaultCeiling),
            ContextPolicy.forContextWindow(200_000),
        )
    }

    @Test
    fun `a 32K ceiling moves every trigger 24K earlier`() {
        val p200 = ContextPolicy.forContextWindow(200_000, 32_768)
        assertEquals(135_424, p200.offloadThreshold)
        assertEquals(115_424, p200.offloadTarget)
        assertEquals(155_424, p200.compactThreshold)
    }

    @Test
    fun `a 32K ceiling on a small window still leaves an ordered ladder`() {
        // 48K sits in the exhausted-only tier, which reserves 10K below the window.
        val p48 = ContextPolicy.forContextWindow(48_000, 32_768)
        assertEquals(13_424, p48.offloadThreshold)
        assertEquals(8_424, p48.offloadTarget)
        assertEquals(0, p48.compactThreshold)
    }

    @Test
    fun `offload precedes compaction and both precede the window`() {
        val ceilings = listOf(4_096, 8_192, 16_384, 32_768, 65_536)
        val windows = listOf(32_000, 48_000, 64_000, 100_000, 128_000, 200_000, 1_000_000)
        for (w in windows) {
            for (c in ceilings) {
                val p = ContextPolicy.forContextWindow(w, c)
                val label = "window=$w ceiling=$c"
                if (p.compactThreshold > 0) {
                    assertTrue("$label: compact must stay inside the window", p.compactThreshold < w)
                    assertTrue(
                        "$label: offload must fire before compaction",
                        p.offloadThreshold <= p.compactThreshold,
                    )
                }
                if (p.offloadThreshold > 0) {
                    assertTrue("$label: offload target must be smaller", p.offloadTarget < p.offloadThreshold)
                    assertTrue("$label: offload target must stay positive", p.offloadTarget >= 1_000)
                }
            }
        }
    }

    @Test
    fun `the earlier trigger is what makes the run compact sooner`() {
        val shipped = ContextPolicy.forContextWindow(200_000, defaultCeiling)
        val wide = ContextPolicy.forContextWindow(200_000, 32_768)
        assertEquals(ContextPolicy.CheckResult.OK, shipped.check(170_000, 200_000))
        assertEquals(ContextPolicy.CheckResult.NEEDS_COMPACT, wide.check(170_000, 200_000))
    }

    @Test
    fun `a tiny window stays exhausted-only whatever the ceiling says`() {
        val p = ContextPolicy.forContextWindow(8_192, 32_768)
        assertEquals(0, p.compactThreshold)
        assertEquals(0, p.offloadThreshold)
        assertTrue(p.exhaustedOnly)
        assertTrue(!p.manualCompactAllowed)
    }

    @Test
    fun `a user cap is a cost ceiling and keeps its own trigger`() {
        // Compacting earlier than a cap the user asked for would defeat the cap.
        assertEquals(
            ContextPolicy.forUserCap(128_000),
            ContextPolicy.forUserCap(128_000),
        )
        assertEquals(108_800, ContextPolicy.forUserCap(128_000).compactThreshold)
    }
}
