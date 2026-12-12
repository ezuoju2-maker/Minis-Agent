package com.openminis.app.memory.guard

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryCapabilityProbeTest {

    @Test
    fun `platform facts match the independently verified sources`() {
        assertEquals(2024, MemoryCapabilityProbe.COALA_YEAR)
        assertEquals(2025, MemoryCapabilityProbe.MINJA_YEAR)
        assertEquals(3, MemoryCapabilityProbe.SOURCE_STATES)
        assertEquals(4, MemoryCapabilityProbe.PLATFORM_FACTS.size)
        assertTrue(MemoryCapabilityProbe.PLATFORM_FACTS.any {
            it.second == "working-episodic-semantic-procedural" })
        assertTrue(MemoryCapabilityProbe.PLATFORM_FACTS.any {
            it.second == "bridging-steps-plus-progressive-shortening" })
        assertTrue(MemoryCapabilityProbe.PLATFORM_FACTS.any {
            it.second == "mem0-zep-graphiti-real-but-self-reported-not-our-evidence" })
        // No unverified MINJA / vendor success rates are asserted anywhere.
        assertTrue(MemoryCapabilityProbe.line().contains(
            "no-device-measurement-no-vendor-rates"))
    }

    @Test
    fun `the three source states are degraded and never default enabled`() {
        val f = MemoryCapabilityProbe.facts
        assertEquals(3, MemoryCapabilityProbe.SOURCE_FACTS.size)
        for ((key, reason) in MemoryCapabilityProbe.SOURCE_FACTS) {
            val fact = f.first { it.key == key }
            assertEquals(MemoryCapabilityProbe.State.DEGRADED, fact.state)
            assertFalse("$key must not be on by default", fact.defaultEnabled)
            assertEquals(reason, fact.reason)
        }
    }

    @Test
    fun `unsuitable paths are absent with a reason and never default enabled`() {
        val f = MemoryCapabilityProbe.facts
        assertEquals(8, MemoryCapabilityProbe.NOT_SUITABLE.size)
        for ((key, reason) in MemoryCapabilityProbe.NOT_SUITABLE) {
            val fact = f.first { it.key == key }
            assertEquals(MemoryCapabilityProbe.State.ABSENT, fact.state)
            assertFalse(fact.defaultEnabled)
            assertEquals(reason, fact.reason)
        }
    }

    @Test
    fun `unmeasured fields are null with NO_DEVICE not minus one`() {
        val f = MemoryCapabilityProbe.facts
        val unmeasured = f.filter { it.value == null && it.reason == MemoryCapabilityProbe.NO_DEVICE }
        assertEquals(10, unmeasured.size)
        assertTrue(unmeasured.all { it.runtimeClass == null })
        assertFalse(f.any { it.value == "-1" })
        assertEquals(0, f.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED
        })
    }

    @Test
    fun `facts have no invariant violations`() {
        val f = MemoryCapabilityProbe.facts
        assertEquals(25, f.size)
        val (available, degraded, absent) = MemoryCapabilityProbe.counts(f)
        assertEquals(4, available)
        assertEquals(3, degraded)
        assertEquals(18, absent)
        assertTrue(
            "violations: ${MemoryCapabilityProbe.invariants(f)}",
            MemoryCapabilityProbe.invariants(f).isEmpty(),
        )
    }

    @Test
    fun `invariants catch forbidden combinations`() {
        val base = MemoryCapabilityProbe.facts.first()
        val bad = base.copy(
            state = MemoryCapabilityProbe.State.ABSENT,
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.MEASURED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
            defaultEnabled = true,
        )
        val v = MemoryCapabilityProbe.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("ABSENT_MARKED_MEASURED") })
        assertTrue(v.any { it.startsWith("MEASURED_WITHOUT_DEVICE_CLASS") })
        assertTrue(v.any { it.startsWith("ABSENT_BUT_DEFAULT_ENABLED") })
        assertTrue(MemoryCapabilityProbe.invariants(listOf(base.copy(value = "-1")))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        assertTrue(MemoryCapabilityProbe.invariants(
            listOf(base.copy(value = null, reason = null)))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test
    fun `the default off gate proves zero side effects over 10k ticks`() {
        val r = MemoryCapabilityProbe.disabledState()
        assertEquals(MemoryCapabilityProbe.DISABLED_TICKS, r.ticks)
        assertEquals(0, r.netCount)
        assertEquals(0, r.procCount)
        assertEquals(0, r.keystoreReadCount)
        assertTrue(r.zeroSideEffects)
        assertTrue(r.enabledControlNet > 0)
        assertTrue(r.mutationNet > 0)
        assertEquals(r.enabledControlNet, r.mutationNet)
        assertTrue(r.clean)
    }

    @Test
    fun `the gate is falsifiable by replacing its body with return true`() {
        assertFalse(MemoryCapabilityProbe.gate(false, true))
        assertTrue(MemoryCapabilityProbe.gate(true, true))
        assertFalse(MemoryCapabilityProbe.gate(true, false))
    }

    @Test
    fun `startup line reports the three states and the disabled proof`() {
        val line = MemoryCapabilityProbe.line()
        assertTrue(line.startsWith("{\"event\":\"memory-capability-probe\""))
        assertTrue(line.contains("\"facts\":25"))
        assertTrue(line.contains("\"available\":4"))
        assertTrue(line.contains("\"degraded\":3"))
        assertTrue(line.contains("\"absent\":18"))
        assertTrue(line.contains("\"platform_facts\":4"))
        assertTrue(line.contains("\"source_states\":3"))
        assertTrue(line.contains("\"not_suitable\":8"))
        assertTrue(line.contains("\"null_no_device\":10"))
        assertTrue(line.contains("\"measured\":0"))
        assertTrue(line.contains("\"keystore_root_present\":false"))
        assertTrue(line.contains("\"invariant_violations\":0"))
        assertTrue(line.contains("\"disabled_ticks\":10000"))
        assertTrue(line.contains("\"disabled_zero_side_effects\":true"))
        assertTrue(line.contains("\"simulated_evidence\":true"))
        assertTrue(line.contains("no-device-measurement-no-vendor-rates"))
        assertTrue(line.length < 1050)
    }
}
