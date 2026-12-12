package com.openminis.app.data.session.contract

import com.openminis.app.sandbox.RuntimeScorecard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionScorecardTest {

    private val O = SessionScorecard

    @Test fun `nine dimensions sum to one hundred with seven engineering dims`() {
        assertEquals(9, SessionScorecard.Dim.ALL.size)
        assertEquals(100, SessionScorecard.Dim.WEIGHT_SUM)
        assertEquals(7, O.ENGINEERING.size)
        assertFalse(SessionScorecard.Dim.D6 in O.ENGINEERING)
        assertFalse(SessionScorecard.Dim.D8 in O.ENGINEERING)
        assertEquals(9, O.BOARD13_EVIDENCE.size)
        assertEquals(RuntimeScorecard.CLAIM_THRESHOLD, 9.0, 0.0)
    }

    @Test fun `the shipped build recomputes 8_80 with no 9 plus claim`() {
        val v = O.evaluate()
        assertEquals(8.80, v.weighted, 0.001)
        assertEquals(2.5, v.minDimension, 0.0)
        assertEquals(7.5, v.minEngineeringDimension, 0.0)
        assertEquals(8.80, v.cappedScore, 0.001)
        assertEquals(15.0 / 22.0, v.capabilityRate, 0.0001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("real_device_trace"))
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.realDeviceEvidence)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_TRACE"))
        assertTrue(v.capReasons.contains("PERMANENT_HARD_CEILING_D8"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
        assertFalse(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test fun `even a full device trace cannot lift the strict view past 8_85`() {
        val v = O.evaluate(realDeviceEvidence = true)
        assertEquals(8.85, v.weighted, 0.001)
        assertEquals(8.85, v.cappedScore, 0.001)
        assertEquals(2.5, v.minDimension, 0.0)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.capReasons.contains("PERMANENT_HARD_CEILING_D8"))
        assertFalse(v.capReasons.contains("NO_DEVICE_TRACE"))
    }

    @Test fun `the three recomputable scenarios agree with the research CSV`() {
        assertEquals(8.85, O.withEvidenceWeighted(), 0.001)
        assertEquals(4.35, O.declaredOnlyWeighted(), 0.001)
        assertEquals(8.85, O.FULL_EVIDENCE_SCENARIO, 0.0)
        assertEquals(4.35, O.DECLARED_ONLY_SCENARIO, 0.0)
        assertEquals(2.175, O.CONSERVATIVE_SCENARIO, 0.0)
        assertEquals(0.5 * O.DECLARED_ONLY_SCENARIO, O.CONSERVATIVE_SCENARIO, 0.0001)
    }

    @Test fun `declared only breaks both claims`() {
        val v = O.evaluate(emptySet())
        assertEquals(4.35, v.weighted, 0.005)
        assertEquals(4.35, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertEquals(10, v.evidenceMissing.size)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test fun `one missing engineering dimension adds a cap reason`() {
        val v = O.evaluate(O.BOARD13_EVIDENCE - SessionScorecard.Dim.D3)
        assertTrue(v.capReasons.any { it.contains("canonical_order_and_idempotency") })
        assertTrue(v.weighted < 8.80)
    }

    @Test fun `the normalised view is printed but explicitly not claimed`() {
        val v = O.evaluate()
        assertEquals(790.0 / 82.0, v.engineeringNormalised, 0.001)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(O.line().contains("\"renormalised_not_claimed\":true"))
    }

    @Test fun `the line is parseable NDJSON with all three views`() {
        val j = JSONObject(O.line())
        assertEquals("session-scorecard", j.getString("event"))
        assertEquals("board13-2", j.getString("policy_version"))
        assertEquals(9, j.getInt("dimensions"))
        assertEquals(100, j.getInt("weight_sum"))
        assertEquals(7, j.getInt("engineering_dimensions"))
        assertEquals(8.80, j.getDouble("weighted_all_9"), 0.001)
        assertEquals(9.634, j.getDouble("engineering_normalised"), 0.001)
        assertEquals(0.682, j.getDouble("capability_rate"), 0.001)
        assertEquals(8.85, j.getDouble("full_evidence_scenario"), 0.0)
        assertFalse(j.getBoolean("claim_9_pass"))
        assertFalse(j.getBoolean("strict_claim_9_pass"))
        assertTrue(j.getBoolean("platform_hard_ceiling"))
        assertTrue(j.getBoolean("no_device_ceiling"))
        assertTrue(j.getBoolean("renormalised_not_claimed"))
        assertTrue(j.getString("honesty_note").contains("below-9.0"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the ceiling classification is encoded in the dimensions`() {
        assertEquals(SessionScorecard.CeilingType.HARD_CEILING, SessionScorecard.Dim.D8.ceilingType)
        assertEquals(SessionScorecard.CeilingType.MIXED, SessionScorecard.Dim.D6.ceilingType)
        assertEquals(SessionScorecard.CeilingType.HARD_FULL, SessionScorecard.Dim.D1.ceilingType)
        assertEquals(SessionScorecard.CeilingType.SOFT, SessionScorecard.Dim.D9.ceilingType)
        assertEquals(2.5, SessionScorecard.Dim.D8.withEvidence, 0.0)
        assertEquals(7.5, SessionScorecard.Dim.D5.withEvidence, 0.0)
    }

    @Test fun `the primary note keeps the boards 08 to 12 no renormalisation rule`() {
        assertTrue(O.line().contains("strict-all-9-weighted-no-renormalisation-same-as-board08-12"))
        assertTrue(O.line().contains("board13-v15-migration-and-DAO-rewire-not-claimed"))
    }
}
