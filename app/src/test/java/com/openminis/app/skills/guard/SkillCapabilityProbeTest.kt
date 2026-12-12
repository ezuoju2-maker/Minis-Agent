package com.openminis.app.skills.guard

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillCapabilityProbeTest {

    @Test
    fun `platform facts match the independently verified standard`() {
        assertEquals("2025-12-18", SkillCapabilityProbe.OPEN_STANDARD_DATE)
        assertEquals(2, SkillCapabilityProbe.REQUIRED_FRONTMATTER_FIELDS)
        assertEquals(4, SkillCapabilityProbe.PLATFORM_FACTS.size)
        assertTrue(SkillCapabilityProbe.PLATFORM_FACTS.any {
            it.second == "never-an-authorisation-boundary" })
        assertTrue(SkillCapabilityProbe.PLATFORM_FACTS.any {
            it.second == "transport-only-not-activation" })
    }

    @Test
    fun `the three source states are degraded and never default enabled`() {
        val f = SkillCapabilityProbe.facts
        assertEquals(3, SkillCapabilityProbe.SOURCE_STATES.size)
        for ((key, reason) in SkillCapabilityProbe.SOURCE_STATES) {
            val fact = f.first { it.key == key }
            assertEquals(SkillCapabilityProbe.State.DEGRADED, fact.state)
            assertFalse("$key must not be on by default", fact.defaultEnabled)
            assertEquals(reason, fact.reason)
        }
    }

    @Test
    fun `unsuitable paths are absent with a reason and never default enabled`() {
        val f = SkillCapabilityProbe.facts
        assertEquals(8, SkillCapabilityProbe.NOT_SUITABLE.size)
        for ((key, reason) in SkillCapabilityProbe.NOT_SUITABLE) {
            val fact = f.first { it.key == key }
            assertEquals(SkillCapabilityProbe.State.ABSENT, fact.state)
            assertFalse(fact.defaultEnabled)
            assertEquals(reason, fact.reason)
        }
    }

    @Test
    fun `unmeasured fields are null with NO_DEVICE not minus one`() {
        val f = SkillCapabilityProbe.facts
        val unmeasured = f.filter { it.value == null && it.reason == SkillCapabilityProbe.NO_DEVICE }
        assertEquals(10, unmeasured.size)
        assertTrue(unmeasured.all { it.runtimeClass == null })
        assertFalse(f.any { it.value == "-1" })
        assertEquals(0, f.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED
        })
    }

    @Test
    fun `facts have no invariant violations`() {
        val f = SkillCapabilityProbe.facts
        assertEquals(25, f.size)
        val (available, degraded, absent) = SkillCapabilityProbe.counts(f)
        assertEquals(4, available)
        assertEquals(3, degraded)
        assertEquals(18, absent)
        assertTrue(
            "violations: ${SkillCapabilityProbe.invariants(f)}",
            SkillCapabilityProbe.invariants(f).isEmpty(),
        )
    }

    @Test
    fun `invariants catch forbidden combinations`() {
        val base = SkillCapabilityProbe.facts.first()
        val bad = base.copy(
            state = SkillCapabilityProbe.State.ABSENT,
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.MEASURED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
            defaultEnabled = true,
        )
        val v = SkillCapabilityProbe.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("ABSENT_MARKED_MEASURED") })
        assertTrue(v.any { it.startsWith("MEASURED_WITHOUT_DEVICE_CLASS") })
        assertTrue(v.any { it.startsWith("ABSENT_BUT_DEFAULT_ENABLED") })
        assertTrue(SkillCapabilityProbe.invariants(listOf(base.copy(value = "-1")))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        assertTrue(SkillCapabilityProbe.invariants(
            listOf(base.copy(value = null, reason = null)))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test
    fun `the default off gate proves zero side effects over 10k ticks`() {
        val r = SkillCapabilityProbe.disabledState()
        assertEquals(SkillCapabilityProbe.DISABLED_TICKS, r.ticks)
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
        assertFalse(SkillCapabilityProbe.gate(false, true))
        assertTrue(SkillCapabilityProbe.gate(true, true))
        assertFalse(SkillCapabilityProbe.gate(true, false))
    }

    @Test
    fun `the startup line reports the three states and the disabled proof`() {
        val line = SkillCapabilityProbe.line()
        assertTrue(line.startsWith("{\"event\":\"skill-capability-probe\""))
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
        assertTrue(line.contains("declared-static-matrix-jvm-gate-model-no-device-measurement"))
        assertTrue(line.length < 1000)
    }
}
