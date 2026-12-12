package com.openminis.app.mcp

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpCapabilityProbeTest {

    @Test
    fun `all five final revisions are recorded with the right era`() {
        val v = McpCapabilityProbe.SUPPORTED_VERSIONS
        assertEquals(5, v.size)
        assertEquals("modern", v.first { it.first == "2026-07-28" }.second)
        assertEquals(4, v.count { it.second == "legacy" })
        assertTrue(v.any { it.first == "2025-03-26" })
    }

    @Test
    fun `unsuitable paths are absent with a reason and never default enabled`() {
        val f = McpCapabilityProbe.facts
        assertEquals(7, McpCapabilityProbe.NOT_SUITABLE.size)
        for ((key, reason) in McpCapabilityProbe.NOT_SUITABLE) {
            val fact = f.first { it.key == key }
            assertEquals(McpCapabilityProbe.State.ABSENT, fact.state)
            assertFalse("$key must not be on the default surface", fact.defaultEnabled)
            assertEquals(reason, fact.reason)
        }
    }

    @Test
    fun `unmeasured fields are null with NO_DEVICE not minus one`() {
        val f = McpCapabilityProbe.facts
        val unmeasured = f.filter { it.value == null && it.reason == McpCapabilityProbe.NO_DEVICE }
        assertEquals(10, unmeasured.size)
        assertTrue(unmeasured.all { it.runtimeClass == null })
        assertFalse(f.any { it.value == "-1" })
        assertEquals(0, f.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED
        })
    }

    @Test
    fun `facts have no invariant violations`() {
        val f = McpCapabilityProbe.facts
        assertEquals(22, f.size)
        val (available, degraded, absent) = McpCapabilityProbe.counts(f)
        assertEquals(5, available)
        assertEquals(0, degraded)
        assertEquals(17, absent)
        assertTrue(
            "violations: ${McpCapabilityProbe.invariants(f)}",
            McpCapabilityProbe.invariants(f).isEmpty(),
        )
    }

    @Test
    fun `invariants catch forbidden combinations`() {
        val base = McpCapabilityProbe.facts.first()
        val bad = base.copy(
            state = McpCapabilityProbe.State.ABSENT,
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.MEASURED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
            defaultEnabled = true,
        )
        val v = McpCapabilityProbe.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("ABSENT_MARKED_MEASURED") })
        assertTrue(v.any { it.startsWith("MEASURED_WITHOUT_DEVICE_CLASS") })
        assertTrue(v.any { it.startsWith("ABSENT_BUT_DEFAULT_ENABLED") })
        assertTrue(
            McpCapabilityProbe.invariants(listOf(base.copy(value = "-1")))
                .any { it.startsWith("MINUS_ONE_SENTINEL") },
        )
        assertTrue(
            McpCapabilityProbe.invariants(listOf(base.copy(value = null, reason = null)))
                .any { it.startsWith("NULL_WITHOUT_REASON") },
        )
    }

    @Test
    fun `the default off gate proves zero side effects over 10k ticks`() {
        val r = McpCapabilityProbe.disabledState()
        assertEquals(McpCapabilityProbe.DISABLED_TICKS, r.ticks)
        assertEquals(0, r.netCount)
        assertEquals(0, r.procCount)
        assertEquals(0, r.keystoreReadCount)
        assertTrue(r.zeroSideEffects)
        assertTrue("enabled control must move the counter", r.enabledControlNet > 0)
        assertTrue("no-gate mutation must move the counter", r.mutationNet > 0)
        assertEquals(r.enabledControlNet, r.mutationNet)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `the gate is falsifiable by replacing its body with return true`() {
        // The gate is the tested path: flipping it would make the disabled
        // counters non-zero and clean false, so "all zero" is not a tautology.
        assertFalse(McpCapabilityProbe.gate(false, true))
        assertTrue(McpCapabilityProbe.gate(true, true))
        assertFalse(McpCapabilityProbe.gate(true, false))
    }

    @Test
    fun `the startup line reports the three states and the disabled proof`() {
        val line = McpCapabilityProbe.line()
        assertTrue(line.startsWith("{\"event\":\"mcp-capability-probe\""))
        assertTrue(line.contains("\"facts\":22"))
        assertTrue(line.contains("\"available\":5"))
        assertTrue(line.contains("\"degraded\":0"))
        assertTrue(line.contains("\"absent\":17"))
        assertTrue(line.contains("\"supported_versions\":5"))
        assertTrue(line.contains("\"not_suitable\":7"))
        assertTrue(line.contains("\"null_no_device\":10"))
        assertTrue(line.contains("\"measured\":0"))
        assertTrue(line.contains("\"invariant_violations\":0"))
        assertTrue(line.contains("\"disabled_ticks\":10000"))
        assertTrue(line.contains("\"disabled_zero_side_effects\":true"))
        assertTrue(line.contains("\"simulated_evidence\":true"))
        assertTrue(line.contains("declared-static-matrix-jvm-gate-model-no-device-measurement"))
        assertTrue(line.length < 900)
    }
}
