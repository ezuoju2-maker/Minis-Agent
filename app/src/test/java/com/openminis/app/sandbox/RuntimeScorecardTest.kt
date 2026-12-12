package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeScorecardTest {

    private val fullEvidence = RuntimeScorecard.Dim.ALL

    @Test
    fun `weights sum to exactly one hundred`() {
        assertEquals(11, RuntimeScorecard.Dim.ALL.size)
        assertEquals(100, RuntimeScorecard.Dim.WEIGHT_SUM)
    }

    @Test
    fun `with full evidence and a device fingerprint the ceiling recomputes to 9_16`() {
        val v = RuntimeScorecard.evaluate(fullEvidence, "test-fingerprint-only")
        assertEquals(9.16, v.weighted, 0.005)
        assertEquals(8.5, v.minDimension, 0.0)
        assertEquals(11, v.evidencePresent)
        assertTrue(v.evidenceComplete)
        assertTrue(v.capReasons.isEmpty())
        assertTrue(v.deviceFingerprintPresent)
        assertTrue(v.claim9Pass)
        assertEquals(9.16, v.cappedScore, 0.005)
    }

    @Test
    fun `D2 never exceeds the 8_5 isolation ceiling`() {
        val v = RuntimeScorecard.evaluate(fullEvidence, "test-fingerprint-only")
        assertEquals(8.5, v.scores[RuntimeScorecard.Dim.D2]!!, 0.0)
        assertTrue(v.scores[RuntimeScorecard.Dim.D2]!! <= RuntimeScorecard.D2_CEILING)
    }

    @Test
    fun `no device fingerprint caps D8 and the whole board at 8_9`() {
        val v = RuntimeScorecard.evaluate(fullEvidence, null)
        assertEquals(8.4, v.scores[RuntimeScorecard.Dim.D8]!!, 0.0)
        assertTrue(v.capReasons.contains("NO_DEVICE_FINGERPRINT"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
        assertEquals(8.9, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.deviceFingerprintPresent)
    }

    @Test
    fun `one missing dimension caps the whole board at 8_9`() {
        val v = RuntimeScorecard.evaluate(fullEvidence - RuntimeScorecard.Dim.D6, "fp")
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("audit_chain_bridge"))
        assertTrue(v.capReasons.any { it.startsWith("MISSING_EVIDENCE") })
        // 8.9 is a CAP (an upper bound), not a floor: with D6 missing the
        // weighted score itself is 8.512, so min(weighted, 8.9) is 8.512.
        assertTrue(v.cappedScore <= RuntimeScorecard.CAP_NO_EVIDENCE)
        assertTrue(v.cappedScore < RuntimeScorecard.CLAIM_THRESHOLD)
        assertFalse(v.claim9Pass)
    }

    @Test
    fun `components only recomputes to 3_49`() {
        val v = RuntimeScorecard.evaluate(emptySet(), null)
        assertEquals(3.49, v.weighted, 0.005)
        assertEquals(11, v.evidenceMissing.size)
        assertEquals(0, v.evidencePresent)
        assertEquals(3.49, v.cappedScore, 0.005) // min(3.49, 8.9)
        assertTrue(v.cappedScore <= RuntimeScorecard.CAP_NO_EVIDENCE)
        assertFalse(v.claim9Pass)
    }

    @Test
    fun `the shipped build honestly reports only three evidence backed dimensions`() {
        assertEquals(3, RuntimeScorecard.BOARD05_EVIDENCE.size)
        val v = RuntimeScorecard.evaluate(RuntimeScorecard.BOARD05_EVIDENCE, null)
        assertEquals(3, v.evidencePresent)
        assertEquals(8, v.evidenceMissing.size)
        assertFalse(v.claim9Pass)
        // Only 3/11 dimensions have a re-runnable artifact: weighted 4.564.
        // 8.9 is the cap, not the score; both are below 9.0.
        assertTrue(v.cappedScore <= RuntimeScorecard.CAP_NO_EVIDENCE)
        assertTrue(v.cappedScore < RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.weighted < RuntimeScorecard.CLAIM_THRESHOLD)
    }

    @Test
    fun `the startup line never claims nine without evidence and device`() {
        val line = RuntimeScorecard.line()
        assertTrue(line.startsWith("{\"event\":\"runtime-scorecard\""))
        assertTrue(line.contains("\"dimensions\":11"))
        assertTrue(line.contains("\"weight_sum\":100"))
        assertTrue(line.contains("\"evidence_present\":3"))
        assertTrue(line.contains("\"evidence_missing\":8"))
        assertTrue(line.contains("\"claim_9_pass\":false"))
        assertTrue(line.contains("\"device_fingerprint_present\":false"))
        assertTrue(line.contains("NO_DEVICE_FINGERPRINT"))
        assertTrue(line.contains("\"engineering_ceiling_with_full_evidence\":9.16"))
        assertTrue(line.contains("\"ceiling_note\":\"engineering-ceiling-not-measured\""))
        assertTrue(line.contains("PRoot-is-compatibility-layer-android-sandbox-is-boundary"))
        assertTrue(line.length < 900)
    }

    @Test
    fun `weighted is an independent recomputation of the dimension table`() {
        val v = RuntimeScorecard.evaluate(fullEvidence, "fp")
        val manual = RuntimeScorecard.Dim.ALL.sumOf { d ->
            d.weight.toDouble() * v.scores.getValue(d)
        } / 100.0
        assertEquals(manual, v.weighted, 1e-9)
        assertEquals(v.scores.values.min(), v.minDimension, 0.0)
    }

    @Test
    fun `the short board rule fires on any dimension below 8_5`() {
        val v = RuntimeScorecard.evaluate(fullEvidence, null)
        assertTrue(v.minDimension < RuntimeScorecard.SHORTBOARD_MIN)
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
        assertFalse(v.claim9Pass)
    }
}
