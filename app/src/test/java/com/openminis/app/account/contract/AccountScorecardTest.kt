package com.openminis.app.account.contract

import com.openminis.app.sandbox.RuntimeScorecard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountScorecardTest {

    @Test
    fun `weights sum to one hundred with ten engineering dimensions`() {
        assertEquals(11, AccountScorecard.Dim.ALL.size)
        assertEquals(100, AccountScorecard.Dim.WEIGHT_SUM)
        assertEquals(10, AccountScorecard.Dim.ENGINEERING.size)
        assertFalse(AccountScorecard.Dim.D11 in AccountScorecard.Dim.ENGINEERING)
        assertEquals(10, AccountScorecard.BOARD12_EVIDENCE.size)
        assertEquals(4.0, AccountScorecard.COMPONENTS_FLOOR, 0.0)
    }

    @Test
    fun `the shipped build recomputes 9_264 primary and 8_9 secondary`() {
        val v = AccountScorecard.evaluate()
        assertEquals(9.264, v.weighted, 0.001)
        assertEquals(8.4, v.minDimension, 0.0)
        assertEquals(9.2, v.minEngineeringDimension, 0.0)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(2, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("real_device_trace"))
        assertTrue(v.evidenceMissing.contains("real_account_replay"))
        assertTrue(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.realDeviceEvidence)
        assertFalse(v.realAccountReplay)
        assertFalse(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.noRealCredentialCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_TRACE"))
        assertTrue(v.capReasons.contains("NO_REAL_ACCOUNT_REPLAY"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
        assertFalse(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test
    fun `one device trace plus one account replay lifts the strict view`() {
        val v = AccountScorecard.evaluate(
            realDeviceEvidence = true, realAccountReplay = true)
        assertEquals(9.312, v.weighted, 0.001)
        assertEquals(9.0, v.minDimension, 0.0)
        assertEquals(9.312, v.cappedScore, 0.001)
        assertTrue(v.evidenceComplete)
        assertTrue(v.claim9Pass)
        assertTrue(v.strictClaim9Pass)
        assertTrue(v.capReasons.isEmpty())
        assertFalse(v.platformHardCeiling)
        assertFalse(v.noDeviceCeiling)
        assertFalse(v.noRealCredentialCeiling)
    }

    @Test
    fun `declared only recomputes to 3_24`() {
        val v = AccountScorecard.evaluate(emptySet())
        assertEquals(3.24, v.weighted, 0.005)
        assertEquals(3.24, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.weighted <= AccountScorecard.COMPONENTS_FLOOR)
        assertEquals(3.24, AccountScorecard.declaredOnlyWeighted(), 0.005)
    }

    @Test
    fun `7_20 is a conservative fold of the shipped 21 gaps not an old self assessment`() {
        assertEquals(7.20, AccountScorecard.oldAssumedWeighted(), 0.005)
        assertTrue(AccountScorecard.line().contains(
            "no-prior-score-existed-7.20-is-a-conservative-fold-not-a-historical-self-assessment"))
    }

    @Test
    fun `one missing engineering dimension breaks the primary claim`() {
        val v = AccountScorecard.evaluate(
            AccountScorecard.BOARD12_EVIDENCE - AccountScorecard.Dim.D7)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.weighted < RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING_EVIDENCE") })
    }

    @Test
    fun `no renormalisation - all eleven dimensions stay in the primary score`() {
        val v = AccountScorecard.evaluate()
        assertEquals(100, AccountScorecard.Dim.WEIGHT_SUM)
        assertTrue(v.weighted < 9.5)
        assertTrue(v.weighted >= 9.0)
        val manual = AccountScorecard.Dim.ALL.sumOf { d ->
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
    fun `startup line reports both views and every honesty note`() {
        val line = AccountScorecard.line()
        assertTrue(line.startsWith("{\"event\":\"account-scorecard\""))
        assertTrue(line.contains("\"dimensions\":11"))
        assertTrue(line.contains("\"weight_sum\":100"))
        assertTrue(line.contains("\"engineering_dimensions\":10"))
        assertTrue(line.contains("\"evidence_missing\":2"))
        assertTrue(line.contains("\"weighted_all_11\":9.264"))
        assertTrue(line.contains("\"min_dimension\":8.4"))
        assertTrue(line.contains("\"min_engineering_dimension\":9.2"))
        assertTrue(line.contains("\"capped_score\":8.900"))
        assertTrue(line.contains("\"claim_9_pass\":true"))
        assertTrue(line.contains("\"strict_claim_9_pass\":false"))
        assertTrue(line.contains("\"platform_hard_ceiling\":false"))
        assertTrue(line.contains("\"no_device_ceiling\":true"))
        assertTrue(line.contains("\"no_real_credential_ceiling\":true"))
        assertTrue(line.contains("\"declared_only_weighted\":3.240"))
        assertTrue(line.contains("\"old_contract_conservative_fold\":7.200"))
        assertTrue(line.contains("\"full_evidence_scenario\":9.312"))
        assertTrue(line.contains("full-11-dimension-weighted-no-renormalisation-same-as-board08-11"))
        assertTrue(line.contains("D2-NO_REAL_CREDENTIAL-D11-NO_DEVICE-no-OEM-permanent-ceiling-strict-can-turn-true"))
        assertTrue(line.contains("board11-four-contracts-implemented-here-boards-13-24-not-touched"))
        assertTrue(line.length < 1400)
    }
}
