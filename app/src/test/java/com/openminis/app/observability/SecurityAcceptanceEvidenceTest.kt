package com.openminis.app.observability

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scorecard must label self-checks as self-checks and measure real gaps. */
class SecurityAcceptanceEvidenceTest {

    @Test
    fun `the contract self-check is separated from the measured event gap`() {
        val r = SecurityAcceptance.report()
        assertTrue(SecurityAcceptance.fieldCoverage().values.all { it == 1.0 })
        assertEquals(28, r.legacyCoverage.total)
        assertEquals(6, r.legacyCoverage.present)
        assertFalse(r.legacyCoverage.complete)
        assertTrue(r.clean)
    }

    @Test
    fun `the guard order evidence is replayed and clean`() {
        val r = SecurityAcceptance.report()
        assertEquals(1_000, r.guardOrder.pairedCalls)
        assertEquals(1_000, r.guardOrder.ordered)
        assertTrue(r.guardOrderClean)
        assertTrue(r.guardOrder.reasons.toString(), r.guardOrder.clean)
    }

    @Test
    fun `the guard order evidence can fail when the stream is corrupted`() {
        val bad = GuardOrderEvidence.replay(
            GuardOrderEvidence.synthetic(
                runs = 100, fault = GuardOrderEvidence.Fault.MISSING_GUARD, faultAt = 40,
            ),
        )
        assertFalse(bad.clean)
        assertEquals(1, bad.missingGuard)
    }

    @Test
    fun `the line reports the evidence provenance and the field gap`() {
        val o = JSONObject(SecurityAcceptance.line())
        assertEquals("security-acceptance", o.getString("event"))
        assertEquals("board04-3", o.getString("policy_version"))
        assertTrue(o.getBoolean("contract_coverage_is_self_check"))
        assertEquals(28, o.getInt("wide_event_fields"))
        assertEquals(6, o.getInt("legacy_event_fields_present"))
        assertEquals(0.21, o.getDouble("legacy_field_coverage"), 0.0001)
        assertEquals(1_000, o.getInt("guard_order_checked"))
        assertTrue(o.getBoolean("guard_order_clean"))
        assertEquals(0, o.getInt("guard_order_violations"))
        assertTrue(o.getBoolean("synthetic"))
        assertTrue(o.getBoolean("model_free"))
        assertTrue(o.getBoolean("clean"))
    }

    @Test
    fun `the legacy helper is deterministic over one thousand calls`() {
        val first = SecurityAcceptance.legacyEventCoverage()
        repeat(1_000) {
            val c = SecurityAcceptance.legacyEventCoverage()
            assertEquals(first.present, c.present)
            assertEquals(first.missing, c.missing)
            assertEquals(first.percent, c.percent)
        }
    }

    @Test
    fun `race injection is documented as a closed identity`() {
        // guardSeq=2i+1, effectSeq=2i+2, effectStarted=guardDuration+1 — the
        // three values are constructed together, so this can never detect a
        // real reordering. GuardOrderEvidence is the checkable replacement.
        val (checked, guardFirst) = SecurityAcceptance.raceInjection()
        assertEquals(1_000, checked)
        assertEquals(checked, guardFirst)
    }
}
