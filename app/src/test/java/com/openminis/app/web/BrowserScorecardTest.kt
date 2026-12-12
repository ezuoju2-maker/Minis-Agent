package com.openminis.app.web

import com.openminis.app.sandbox.RuntimeScorecard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserScorecardTest {

    @Test
    fun `weights sum to exactly one hundred and engineering dimensions to ninety`() {
        assertEquals(11, BrowserScorecard.Dim.ALL.size)
        assertEquals(100, BrowserScorecard.Dim.WEIGHT_SUM)
        assertEquals(90, BrowserScorecard.Dim.ENGINEERING_WEIGHT_SUM)
    }

    @Test
    fun `board06 evidence covers ten of eleven dimensions`() {
        assertEquals(10, BrowserScorecard.BOARD06_EVIDENCE.size)
        assertFalse(BrowserScorecard.Dim.D8 in BrowserScorecard.BOARD06_EVIDENCE)
        for (d in BrowserScorecard.Dim.ALL) {
            if (d != BrowserScorecard.Dim.D8) assertTrue(d in BrowserScorecard.BOARD06_EVIDENCE)
        }
    }

    @Test
    fun `the shipped build recomputes 9_22 strict and 9_31 normalised`() {
        val v = BrowserScorecard.evaluate()
        assertEquals(9.22, v.weighted, 0.005)
        assertEquals(9.31, v.normalisedWeighted, 0.005)
        assertEquals(8.4, v.minDimension, 0.0)
        assertEquals(9.0, v.minEngineeringDimension, 0.0)
        assertEquals(8.9, v.cappedScore, 0.005)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("device_authenticity"))
        assertTrue(v.claim9Pass)
        assertFalse("strict view must stay capped without a device", v.strictClaim9Pass)
        assertFalse(v.deviceFingerprintPresent)
        assertTrue(v.capReasons.contains("NO_DEVICE_FINGERPRINT"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test
    fun `with a device fingerprint the strict view also clears nine`() {
        val v = BrowserScorecard.evaluate(BrowserScorecard.Dim.ALL, "test-fingerprint-only")
        assertEquals(9.28, v.weighted, 0.005)
        assertEquals(9.0, v.minDimension, 0.0)
        assertTrue(v.evidenceComplete)
        assertTrue(v.capReasons.isEmpty())
        assertTrue(v.claim9Pass)
        assertTrue(v.strictClaim9Pass)
        assertTrue(v.deviceFingerprintPresent)
    }

    @Test
    fun `one missing engineering dimension breaks the primary claim`() {
        val v = BrowserScorecard.evaluate(
            BrowserScorecard.BOARD06_EVIDENCE - BrowserScorecard.Dim.D2,
            null,
        )
        assertEquals(2, v.evidenceMissing.size)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.normalisedWeighted < RuntimeScorecard.CLAIM_THRESHOLD)
    }

    @Test
    fun `components only recomputes to 3_42`() {
        val v = BrowserScorecard.evaluate(emptySet(), null)
        assertEquals(3.42, v.weighted, 0.005)
        assertEquals(11, v.evidenceMissing.size)
        assertEquals(3.42, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
    }

    @Test
    fun `the short board rule fires on the device dimension`() {
        val v = BrowserScorecard.evaluate()
        assertTrue(v.minDimension < RuntimeScorecard.SHORTBOARD_MIN)
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
        assertFalse(v.strictClaim9Pass)
    }

    @Test
    fun `the scorecard reuses board05 constants instead of inventing new ones`() {
        assertEquals(9.0, RuntimeScorecard.CLAIM_THRESHOLD, 0.0)
        assertEquals(8.5, RuntimeScorecard.SHORTBOARD_MIN, 0.0)
        assertEquals(8.9, RuntimeScorecard.CAP_NO_EVIDENCE, 0.0)
        assertEquals(8.4, RuntimeScorecard.D8_NO_DEVICE_CEILING, 0.0)
    }

    @Test
    fun `the startup line reports both views without hiding either`() {
        val line = BrowserScorecard.line()
        assertTrue(line.startsWith("{\"event\":\"web-scorecard\""))
        assertTrue(line.contains("\"dimensions\":11"))
        assertTrue(line.contains("\"weight_sum\":100"))
        assertTrue(line.contains("\"engineering_weight_sum\":90"))
        assertTrue(line.contains("\"evidence_present\":10"))
        assertTrue(line.contains("\"evidence_missing\":1"))
        assertTrue(line.contains("\"weighted\":9.220"))
        assertTrue(line.contains("\"normalised_weighted\":9.311"))
        assertTrue(line.contains("\"capped_score\":8.900"))
        assertTrue(line.contains("\"claim_9_pass\":true"))
        assertTrue(line.contains("\"strict_claim_9_pass\":false"))
        assertTrue(line.contains("NO_DEVICE_FINGERPRINT"))
        assertTrue(line.contains("normalised-engineering-evidence-not-device-measurement"))
        assertTrue(line.contains("strict-view-capped-8_9-without-device"))
        assertTrue(line.length < 1000)
    }

    @Test
    fun `weighted is an independent recomputation of the dimension table`() {
        val v = BrowserScorecard.evaluate()
        val manual = BrowserScorecard.Dim.ALL.sumOf { d ->
            d.weight.toDouble() * v.scores.getValue(d)
        } / 100.0
        assertEquals(manual, v.weighted, 1e-9)
        assertEquals(v.scores.values.min(), v.minDimension, 0.0)
    }
}
