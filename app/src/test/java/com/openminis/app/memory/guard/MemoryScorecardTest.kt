package com.openminis.app.memory.guard

import com.openminis.app.sandbox.RuntimeScorecard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryScorecardTest {

    @Test
    fun `weights sum to one hundred with ten engineering dimensions`() {
        assertEquals(11, MemoryScorecard.Dim.ALL.size)
        assertEquals(100, MemoryScorecard.Dim.WEIGHT_SUM)
        assertEquals(10, MemoryScorecard.Dim.ENGINEERING.size)
        assertFalse(MemoryScorecard.Dim.D7 in MemoryScorecard.Dim.ENGINEERING)
        assertEquals(10, MemoryScorecard.BOARD10_EVIDENCE.size)
        assertEquals(4.0, MemoryScorecard.COMPONENTS_FLOOR, 0.0)
    }

    @Test
    fun `the shipped build recomputes 9_375 primary and 8_9 secondary`() {
        val v = MemoryScorecard.evaluate()
        assertEquals(9.375, v.weighted, 0.001)
        assertEquals(8.4, v.minDimension, 0.0)
        assertEquals(9.2, v.minEngineeringDimension, 0.0)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("ondevice_real_device_trace"))
        assertTrue(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.realDeviceEvidence)
        assertFalse("D7 is a NO_DEVICE gap, not an OEM permanent ceiling",
            v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_TRACE"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
        assertFalse(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test
    fun `one real device trace lifts the strict view legitimately`() {
        val v = MemoryScorecard.evaluate(realDeviceEvidence = true)
        assertEquals(9.5, v.weighted, 0.001)
        assertEquals(9.2, v.minDimension, 0.0)
        assertEquals(9.5, v.cappedScore, 0.001)
        assertTrue(v.evidenceComplete)
        assertTrue(v.claim9Pass)
        assertTrue("unlike board 07, the device ceiling is liftable",
            v.strictClaim9Pass)
        assertTrue(v.capReasons.isEmpty())
        assertFalse(v.platformHardCeiling)
        assertFalse(v.noDeviceCeiling)
    }

    @Test
    fun `declared only recomputes to 3_24`() {
        val v = MemoryScorecard.evaluate(emptySet())
        assertEquals(3.24, v.weighted, 0.005)
        assertEquals(2.0, v.minDimension, 0.0)
        assertEquals(3.24, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.weighted <= MemoryScorecard.COMPONENTS_FLOOR)
    }

    @Test
    fun `the old per dimension assumptions recompute to 7_24 not 8_14`() {
        assertEquals(7.24, MemoryScorecard.oldAssumedWeighted(), 0.005)
        assertTrue(MemoryScorecard.oldAssumedWeighted() < 8.14)
    }

    @Test
    fun `one missing engineering dimension breaks the primary claim`() {
        val v = MemoryScorecard.evaluate(
            MemoryScorecard.BOARD10_EVIDENCE - MemoryScorecard.Dim.D3)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.weighted < RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING_EVIDENCE") })
    }

    @Test
    fun `no renormalisation - all eleven dimensions stay in the primary score`() {
        val v = MemoryScorecard.evaluate()
        assertEquals(100, MemoryScorecard.Dim.WEIGHT_SUM)
        assertTrue(v.weighted < 9.6)
        assertTrue(v.weighted >= 9.0)
        val manual = MemoryScorecard.Dim.ALL.sumOf { d ->
            d.weight.toDouble() * v.scores.getValue(d)
        } / 100.0
        assertEquals(manual, v.weighted, 1e-9)
    }

    @Test
    fun `the scorecard reuses board05 constants`() {
        assertEquals(9.0, RuntimeScorecard.CLAIM_THRESHOLD, 0.0)
        assertEquals(8.5, RuntimeScorecard.SHORTBOARD_MIN, 0.0)
        assertEquals(8.9, RuntimeScorecard.CAP_NO_EVIDENCE, 0.0)
        assertEquals(8.4, RuntimeScorecard.D8_NO_DEVICE_CEILING, 0.0)
    }

    @Test
    fun `startup line reports both views and the ceiling scope`() {
        val line = MemoryScorecard.line()
        assertTrue(line.startsWith("{\"event\":\"memory-scorecard\""))
        assertTrue(line.contains("\"dimensions\":11"))
        assertTrue(line.contains("\"weight_sum\":100"))
        assertTrue(line.contains("\"engineering_dimensions\":10"))
        assertTrue(line.contains("\"evidence_missing\":1"))
        assertTrue(line.contains("\"weighted_all_11\":9.375"))
        assertTrue(line.contains("\"min_dimension\":8.4"))
        assertTrue(line.contains("\"min_engineering_dimension\":9.2"))
        assertTrue(line.contains("\"capped_score\":8.900"))
        assertTrue(line.contains("\"claim_9_pass\":true"))
        assertTrue(line.contains("\"strict_claim_9_pass\":false"))
        assertTrue(line.contains("\"platform_hard_ceiling\":false"))
        assertTrue(line.contains("\"no_device_ceiling\":true"))
        assertTrue(line.contains("\"old_assumed_weighted\":7.240"))
        assertTrue(line.contains("full-11-dimension-weighted-no-renormalisation-same-as-board08-09"))
        assertTrue(line.contains("D7-is-NO_DEVICE_EVIDENCE-not-OEM-permanent-strict-view-can-turn-true"))
        assertTrue(line.contains("contradicts-its-own-9.50-row"))
        assertTrue(line.length < 1250)
    }
}
