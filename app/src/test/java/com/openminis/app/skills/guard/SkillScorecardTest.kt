package com.openminis.app.skills.guard

import com.openminis.app.sandbox.RuntimeScorecard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillScorecardTest {

    @Test
    fun `weights sum to one hundred with ten engineering dimensions`() {
        assertEquals(11, SkillScorecard.Dim.ALL.size)
        assertEquals(100, SkillScorecard.Dim.WEIGHT_SUM)
        assertEquals(10, SkillScorecard.Dim.ENGINEERING.size)
        assertFalse(SkillScorecard.Dim.D5 in SkillScorecard.Dim.ENGINEERING)
        assertEquals(10, SkillScorecard.BOARD09_EVIDENCE.size)
        assertEquals(4.0, SkillScorecard.COMPONENTS_FLOOR, 0.0)
    }

    @Test
    fun `the shipped build recomputes 9_16 primary and 8_9 secondary`() {
        val v = SkillScorecard.evaluate()
        assertEquals(9.16, v.weighted, 0.001)
        assertEquals(8.4, v.minDimension, 0.0)
        assertEquals(9.0, v.minEngineeringDimension, 0.0)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(2, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("supply_chain_real_keystore_root"))
        assertTrue(v.evidenceMissing.contains("mobile_adaptation_real_device_trace"))
        assertTrue(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.keystoreRootEvidence)
        assertFalse(v.realDeviceEvidence)
        assertFalse("board 09 has no OEM platform hard ceiling", v.platformHardCeiling)
        assertTrue(v.capReasons.contains("NO_REAL_KEYSTORE_SIGNING_ROOT"))
        assertTrue(v.capReasons.contains("NO_DEVICE_TRACE"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test
    fun `a real keystore root and device trace lift the strict view legitimately`() {
        val v = SkillScorecard.evaluate(
            keystoreRootEvidence = true, realDeviceEvidence = true)
        assertEquals(9.25, v.weighted, 0.001)
        assertEquals(9.0, v.minDimension, 0.0)
        assertEquals(9.25, v.cappedScore, 0.001)
        assertTrue(v.evidenceComplete)
        assertTrue(v.claim9Pass)
        assertTrue("board 09 evidence gaps are closable unlike board 07's OEM ceiling",
            v.strictClaim9Pass)
        assertTrue(v.capReasons.isEmpty())
        assertFalse(v.platformHardCeiling)
    }

    @Test
    fun `declared only recomputes to 6_10`() {
        val v = SkillScorecard.evaluate(emptySet())
        assertEquals(6.10, v.weighted, 0.005)
        assertEquals(5.0, v.minDimension, 0.0)
        assertEquals(6.10, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
    }

    @Test
    fun `one missing engineering dimension breaks the primary claim`() {
        val v = SkillScorecard.evaluate(SkillScorecard.BOARD09_EVIDENCE - SkillScorecard.Dim.D3)
        assertEquals(3, v.evidenceMissing.size)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.weighted < RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING_EVIDENCE") })
    }

    @Test
    fun `no renormalisation - all eleven dimensions stay in the primary score`() {
        val v = SkillScorecard.evaluate()
        assertEquals(100, SkillScorecard.Dim.WEIGHT_SUM)
        assertTrue(v.weighted < 9.5)
        assertTrue(v.weighted >= 9.0)
        val manual = SkillScorecard.Dim.ALL.sumOf { d ->
            d.weight.toDouble() * v.scores.getValue(d)
        } / 100.0
        assertEquals(manual, v.weighted, 1e-9)
    }

    @Test
    fun `the stricter reading with D8 also at 8_4 still caps at 8_9`() {
        // Both readings are documented in the acceptance doc, not silently
        // unified: dropping D8 to 8.4 gives 9.10, still >= 9.0, still 8.9.
        val scores = SkillScorecard.Dim.ALL.associateWith { d ->
            if (d == SkillScorecard.Dim.D8) 8.4 else {
                if (d == SkillScorecard.Dim.D5) 8.4 else d.withEvidence
            }
        }
        val weighted = SkillScorecard.Dim.ALL.sumOf { d ->
            d.weight.toDouble() * scores.getValue(d)
        } / 100.0
        assertEquals(9.10, weighted, 0.001)
        assertTrue(weighted >= RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(8.4 < RuntimeScorecard.SHORTBOARD_MIN)
    }

    @Test
    fun `the scorecard reuses board05 constants`() {
        assertEquals(9.0, RuntimeScorecard.CLAIM_THRESHOLD, 0.0)
        assertEquals(8.5, RuntimeScorecard.SHORTBOARD_MIN, 0.0)
        assertEquals(8.9, RuntimeScorecard.CAP_NO_EVIDENCE, 0.0)
        assertEquals(8.4, RuntimeScorecard.D8_NO_DEVICE_CEILING, 0.0)
    }

    @Test
    fun `the startup line reports both views and the ceiling scope`() {
        val line = SkillScorecard.line()
        assertTrue(line.startsWith("{\"event\":\"skill-scorecard\""))
        assertTrue(line.contains("\"dimensions\":11"))
        assertTrue(line.contains("\"weight_sum\":100"))
        assertTrue(line.contains("\"engineering_dimensions\":10"))
        assertTrue(line.contains("\"evidence_missing\":2"))
        assertTrue(line.contains("\"weighted_all_11\":9.160"))
        assertTrue(line.contains("\"min_dimension\":8.4"))
        assertTrue(line.contains("\"min_engineering_dimension\":9.0"))
        assertTrue(line.contains("\"capped_score\":8.900"))
        assertTrue(line.contains("\"claim_9_pass\":true"))
        assertTrue(line.contains("\"strict_claim_9_pass\":false"))
        assertTrue(line.contains("\"platform_hard_ceiling\":false"))
        assertTrue(line.contains("full-11-dimension-weighted-no-renormalisation-same-as-board08"))
        assertTrue(line.contains("no-real-keystore-root-and-no-device-trace-are-evidence-gaps-not-architecture-gaps"))
        assertTrue(line.contains("no-oem-platform-hard-ceiling-unlike-board07-strict-view-can-turn-true"))
        assertTrue(line.length < 1200)
    }
}
