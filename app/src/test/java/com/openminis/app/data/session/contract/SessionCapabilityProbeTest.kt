package com.openminis.app.data.session.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCapabilityProbeTest {

    private val O = SessionCapabilityProbe

    @Test fun `the fact matrix has 24 distinct keys`() {
        assertEquals(O.FACTS_COUNT, O.facts.size)
        assertEquals(O.facts.size, O.facts.map { it.key }.toSet().size)
        assertEquals(6, O.PLATFORM_FACTS_COUNT)
        assertEquals(6, O.ABSENT_CAPABILITIES_COUNT)
        assertEquals(8, O.NOT_SUITABLE_COUNT)
        assertEquals(4, O.NO_DEVICE_COUNT)
    }

    @Test fun `counts agree with the three state groups`() {
        val (a, d, ab) = O.counts()
        assertEquals(6, a)
        assertEquals(6, d)
        assertEquals(12, ab)
        assertEquals(O.facts.size, a + d + ab)
    }

    @Test fun `no sentinel minus one or null without a declared reason`() {
        assertTrue(O.invariants().isEmpty())
        for (f in O.facts) {
            if (f.value == null) {
                assertTrue(f.reason, f.reason != null)
                assertEquals(RuntimeEvidenceLedger.EvidenceClass.DECLARED, f.evidenceClass)
                assertFalse(f.defaultEnabled)
            }
        }
    }

    @Test fun `no fact is marked measured without a device trace`() {
        assertEquals(0, O.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
        assertEquals(0, O.facts.count {
            it.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE })
    }

    @Test fun `a tampered fact is caught by the invariants`() {
        val bad = O.facts.first().copy(value = "-1")
        assertTrue(O.invariants(listOf(bad)).any { it.startsWith("MINUS_ONE_SENTINEL") })
        val nulled = O.facts.first().copy(value = null, reason = null)
        assertTrue(O.invariants(listOf(nulled)).any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = O.disabledState()
        assertEquals(O.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertEquals(0, d.sqlWriteCount)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationTokenReads > 0)
    }

    @Test fun `the gate only fires when enabled and intended`() {
        assertFalse(O.gate(false, true))
        assertFalse(O.gate(true, false))
        assertTrue(O.gate(true, true))
    }

    @Test fun `the line is parseable NDJSON`() {
        val j = JSONObject(O.line())
        assertEquals("session-capability-probe", j.getString("event"))
        assertEquals("board13-2", j.getString("policy_version"))
        assertEquals(24, j.getInt("facts"))
        assertEquals(6, j.getInt("available"))
        assertEquals(6, j.getInt("degraded"))
        assertEquals(12, j.getInt("absent"))
        assertEquals("14/2/6", j.getString("surface_contract"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertEquals(O.DISABLED_TICKS, j.getInt("disabled_ticks"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }
}
