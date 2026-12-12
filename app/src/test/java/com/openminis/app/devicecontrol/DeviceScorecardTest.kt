package com.openminis.app.devicecontrol

import com.openminis.app.sandbox.RuntimeScorecard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceScorecardTest {

    @Test
    fun `weights sum to one hundred and engineering dimensions to ninety four`() {
        assertEquals(11, DeviceScorecard.Dim.ALL.size)
        assertEquals(100, DeviceScorecard.Dim.WEIGHT_SUM)
        assertEquals(94, DeviceScorecard.Dim.ENGINEERING_WEIGHT_SUM)
    }

    @Test
    fun `board07 evidence covers ten of eleven dimensions`() {
        assertEquals(10, DeviceScorecard.BOARD07_EVIDENCE.size)
        assertFalse(DeviceScorecard.Dim.D9 in DeviceScorecard.BOARD07_EVIDENCE)
        for (d in DeviceScorecard.Dim.ALL) {
            if (d != DeviceScorecard.Dim.D9) assertTrue(d in DeviceScorecard.BOARD07_EVIDENCE)
        }
    }

    @Test
    fun `the shipped build recomputes 9_193 strict and 9_244 normalised`() {
        val v = DeviceScorecard.evaluate()
        assertEquals(9.193, v.weighted, 0.001)
        assertEquals(9.244, v.normalisedWeighted, 0.001)
        assertEquals(8.4, v.minDimension, 0.0)
        assertEquals(8.6, v.minEngineeringDimension, 0.0)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("oem_api33_compat_static"))
        assertTrue(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.deviceFingerprintPresent)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_FINGERPRINT"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
        assertTrue(v.capReasons.any { it.startsWith("PLATFORM_HARD_CEILING") })
    }

    @Test
    fun `a fingerprint does not lift the OEM platform ceiling`() {
        val v = DeviceScorecard.evaluate(DeviceScorecard.Dim.ALL, "test-fingerprint-only")
        assertEquals(8.4, v.minDimension, 0.0)
        assertTrue(v.deviceFingerprintPresent)
        assertTrue(v.evidenceComplete)
        assertTrue(v.claim9Pass)
        assertFalse("OEM fragmentation is a platform ceiling, not a missing fingerprint", v.strictClaim9Pass)
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test
    fun `one missing engineering dimension breaks the primary claim`() {
        val v = DeviceScorecard.evaluate(
            DeviceScorecard.BOARD07_EVIDENCE - DeviceScorecard.Dim.D3,
            null,
        )
        assertEquals(2, v.evidenceMissing.size)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.normalisedWeighted < RuntimeScorecard.CLAIM_THRESHOLD)
    }

    @Test
    fun `components only recomputes to 3_11`() {
        val v = DeviceScorecard.evaluate(emptySet(), null)
        assertEquals(3.11, v.weighted, 0.005)
        assertEquals(2.0, v.minDimension, 0.0)
        assertEquals(11, v.evidenceMissing.size)
        assertEquals(3.11, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
    }

    @Test
    fun `only the device dimension is excluded not the two lowest scores`() {
        // The research suggested /86 (excluding both low dimensions). This
        // implementation excludes only D9, producing the conservative 9.244.
        val v = DeviceScorecard.evaluate()
        assertEquals(94, DeviceScorecard.Dim.ENGINEERING_WEIGHT_SUM)
        assertTrue(v.normalisedWeighted < 9.31)
        assertTrue(v.normalisedWeighted >= 9.0)
    }

    @Test
    fun `the scorecard reuses board05 constants`() {
        assertEquals(9.0, RuntimeScorecard.CLAIM_THRESHOLD, 0.0)
        assertEquals(8.5, RuntimeScorecard.SHORTBOARD_MIN, 0.0)
        assertEquals(8.9, RuntimeScorecard.CAP_NO_EVIDENCE, 0.0)
        assertEquals(8.4, RuntimeScorecard.D8_NO_DEVICE_CEILING, 0.0)
    }

    @Test
    fun `the weighted score is an independent recomputation of the table`() {
        val v = DeviceScorecard.evaluate()
        val manual = DeviceScorecard.Dim.ALL.sumOf { d ->
            d.weight.toDouble() * v.scores.getValue(d)
        } / 100.0
        assertEquals(manual, v.weighted, 1e-9)
        assertEquals(v.scores.values.min(), v.minDimension, 0.0)
    }

    @Test
    fun `the startup line reports both views and the platform ceiling`() {
        val line = DeviceScorecard.line()
        assertTrue(line.startsWith("{\"event\":\"device-scorecard\""))
        assertTrue(line.contains("\"dimensions\":11"))
        assertTrue(line.contains("\"weight_sum\":100"))
        assertTrue(line.contains("\"engineering_weight_sum\":94"))
        assertTrue(line.contains("\"evidence_present\":10"))
        assertTrue(line.contains("\"evidence_missing\":1"))
        assertTrue(line.contains("\"weighted\":9.193"))
        assertTrue(line.contains("\"normalised_weighted\":9.244"))
        assertTrue(line.contains("\"capped_score\":8.900"))
        assertTrue(line.contains("\"claim_9_pass\":true"))
        assertTrue(line.contains("\"strict_claim_9_pass\":false"))
        assertTrue(line.contains("\"platform_hard_ceiling\":true"))
        assertTrue(line.contains("normalised-engineering-evidence-not-device-measurement"))
        assertTrue(line.contains("oem-fragmentation-is-a-platform-ceiling-not-a-missing-fingerprint"))
        assertTrue(line.contains("only-device-dimension-excluded-94-not-86"))
        assertTrue(line.length < 1100)
    }
}
