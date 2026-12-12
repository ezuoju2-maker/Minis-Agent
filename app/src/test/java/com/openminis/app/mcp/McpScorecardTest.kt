package com.openminis.app.mcp

import com.openminis.app.sandbox.RuntimeScorecard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpScorecardTest {

    @Test
    fun `weights sum to one hundred with nine engineering dimensions`() {
        assertEquals(11, McpScorecard.Dim.ALL.size)
        assertEquals(100, McpScorecard.Dim.WEIGHT_SUM)
        assertEquals(9, McpScorecard.Dim.ENGINEERING.size)
        assertFalse(McpScorecard.Dim.D4 in McpScorecard.Dim.ENGINEERING)
        assertFalse(McpScorecard.Dim.D5 in McpScorecard.Dim.ENGINEERING)
        assertEquals(9, McpScorecard.BOARD08_EVIDENCE.size)
    }

    @Test
    fun `the shipped build recomputes 9_22 primary and 8_9 secondary`() {
        val v = McpScorecard.evaluate()
        assertEquals(9.22, v.weighted, 0.001)
        assertEquals(8.4, v.minDimension, 0.0)
        assertEquals(9.2, v.minEngineeringDimension, 0.0)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(2, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("authorization_real_as_interop"))
        assertTrue(v.evidenceMissing.contains("transport_real_device_loopback"))
        assertTrue(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.realAsEvidence)
        assertFalse(v.realDeviceEvidence)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.capReasons.contains("NO_REAL_AS_INTEROP"))
        assertTrue(v.capReasons.contains("NO_DEVICE_LOOPBACK_EVIDENCE"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test
    fun `real AS plus device evidence lifts the strict view legitimately`() {
        val v = McpScorecard.evaluate(realAsEvidence = true, realDeviceEvidence = true)
        assertEquals(9.28, v.weighted, 0.001)
        assertEquals(8.6, v.minDimension, 0.0)
        assertEquals(9.28, v.cappedScore, 0.001)
        assertTrue(v.evidenceComplete)
        assertTrue(v.claim9Pass)
        assertTrue("board 08 evidence gaps are closable unlike board 07's OEM ceiling", v.strictClaim9Pass)
        assertTrue(v.capReasons.isEmpty())
        assertTrue(v.platformHardCeiling)
    }

    @Test
    fun `one missing engineering dimension breaks the primary claim`() {
        val v = McpScorecard.evaluate(McpScorecard.BOARD08_EVIDENCE - McpScorecard.Dim.D3)
        assertEquals(3, v.evidenceMissing.size)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.weighted < RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING_EVIDENCE") })
    }

    @Test
    fun `components only recomputes to 2_95`() {
        val v = McpScorecard.evaluate(emptySet())
        assertEquals(2.95, v.weighted, 0.005)
        assertEquals(2.0, v.minDimension, 0.0)
        assertEquals(2.95, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
    }

    @Test
    fun `no renormalisation - all eleven dimensions stay in the primary score`() {
        // An /80 renormalisation excluding both constrained dimensions would
        // give 9.50. Reporting the full 11-dimension 9.22 is deliberately
        // more conservative (board 07 already rejected multi-dim exclusion).
        val v = McpScorecard.evaluate()
        assertEquals(100, McpScorecard.Dim.WEIGHT_SUM)
        assertTrue(v.weighted < 9.5)
        assertTrue(v.weighted >= 9.0)
        val manual = McpScorecard.Dim.ALL.sumOf { d ->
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
    fun `the startup line reports both views and the ceiling scope`() {
        val line = McpScorecard.line()
        assertTrue(line.startsWith("{\"event\":\"mcp-scorecard\""))
        assertTrue(line.contains("\"dimensions\":11"))
        assertTrue(line.contains("\"weight_sum\":100"))
        assertTrue(line.contains("\"engineering_dimensions\":9"))
        assertTrue(line.contains("\"evidence_missing\":2"))
        assertTrue(line.contains("\"weighted_all_11\":9.220"))
        assertTrue(line.contains("\"min_dimension\":8.4"))
        assertTrue(line.contains("\"min_engineering_dimension\":9.2"))
        assertTrue(line.contains("\"capped_score\":8.900"))
        assertTrue(line.contains("\"claim_9_pass\":true"))
        assertTrue(line.contains("\"strict_claim_9_pass\":false"))
        assertTrue(line.contains("\"platform_hard_ceiling\":true"))
        assertTrue(line.contains("full-11-dimension-weighted-no-renormalisation-deliberately-conservative"))
        assertTrue(line.contains("no-real-AS-and-no-device-loopback-are-evidence-gaps-not-architecture-gaps"))
        assertTrue(line.contains("platform-ceiling-applies-to-proot-guest-stdio-secondary-path-only"))
        assertTrue(line.length < 1200)
    }
}
