package com.openminis.app.provider.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderCapabilityProbeTest {

    @Test
    fun `platform facts are first party and no vendor benchmark figures appear`() {
        assertEquals(2025, ProviderCapabilityProbe.OWASP_LLM_YEAR)
        assertEquals(4, ProviderCapabilityProbe.PLATFORM_FACTS.size)
        assertTrue(ProviderCapabilityProbe.PLATFORM_FACTS.any {
            it.second.contains("response.failed") })
        assertTrue(ProviderCapabilityProbe.PLATFORM_FACTS.any {
            it.second.contains("per-deployment-cooldown") })
        assertTrue(ProviderCapabilityProbe.PLATFORM_FACTS.any {
            it.second.contains("two") || it.second.contains("provider-level") })
        assertTrue(ProviderCapabilityProbe.line().contains(
            "no-real-vendor-key-no-device-trace"))
    }

    @Test
    fun `nine declared capabilities stay degraded not measured`() {
        assertEquals(9, ProviderCapabilityProbe.CAPABILITY_FACTS.size)
        for ((key, reason) in ProviderCapabilityProbe.CAPABILITY_FACTS) {
            val f = ProviderCapabilityProbe.facts.first { it.key == key }
            assertEquals(ProviderCapabilityProbe.State.DEGRADED, f.state)
            assertEquals(RuntimeEvidenceLedger.EvidenceClass.DECLARED, f.evidenceClass)
            assertEquals(null, f.value)
            assertEquals(reason, f.reason)
            assertFalse("$key must not be on by default", f.defaultEnabled)
        }
    }

    @Test
    fun `unsuitable paths are absent with reasons and never default enabled`() {
        assertEquals(8, ProviderCapabilityProbe.NOT_SUITABLE.size)
        assertTrue(ProviderCapabilityProbe.NOT_SUITABLE.any { it.first == "oauth_token_pool" })
        assertTrue(ProviderCapabilityProbe.NOT_SUITABLE.any {
            it.first == "active_capability_probe_default_on" })
        for ((key, reason) in ProviderCapabilityProbe.NOT_SUITABLE) {
            val f = ProviderCapabilityProbe.facts.first { it.key == key }
            assertEquals(ProviderCapabilityProbe.State.ABSENT, f.state)
            assertFalse(f.defaultEnabled)
            assertEquals(reason, f.reason)
        }
    }

    @Test
    fun `board12 wiring contract is written but explicitly not implemented`() {
        assertEquals(4, ProviderCapabilityProbe.BOARD12_CONTRACT_ITEMS)
        assertEquals(4, ProviderCapabilityProbe.BOARD12_CONTRACT.size)
        assertTrue(ProviderCapabilityProbe.BOARD12_CONTRACT.any {
            it.contains("CredentialProvider.provide") })
        assertTrue(ProviderCapabilityProbe.BOARD12_CONTRACT.any {
            it.contains("CredentialInvalidated") })
        assertTrue(ProviderCapabilityProbe.BOARD12_CONTRACT.any {
            it.contains("first 8 bytes of SHA-256") })
        val line = ProviderCapabilityProbe.line()
        assertTrue(line.contains("\"board12_contract_items\":4"))
        assertTrue(line.contains("\"board12_implemented\":false"))
        assertFalse(line.contains("\"board12_implemented\":true"))
    }

    @Test
    fun `unmeasured fields are null with NO_DEVICE not minus one`() {
        val f = ProviderCapabilityProbe.facts
        assertEquals(4, f.count {
            it.value == null && it.reason == ProviderCapabilityProbe.NO_DEVICE })
        assertFalse(f.any { it.value == "-1" })
        assertEquals(0, f.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test
    fun `facts have no invariant violations`() {
        val f = ProviderCapabilityProbe.facts
        assertEquals(25, f.size)
        val (available, degraded, absent) = ProviderCapabilityProbe.counts(f)
        assertEquals(4, available)
        assertEquals(9, degraded)
        assertEquals(12, absent)
        assertTrue("violations: ${ProviderCapabilityProbe.invariants(f)}",
            ProviderCapabilityProbe.invariants(f).isEmpty())
    }

    @Test
    fun `invariants catch forbidden combinations`() {
        val base = ProviderCapabilityProbe.facts.first()
        val bad = base.copy(
            state = ProviderCapabilityProbe.State.ABSENT,
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.MEASURED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
            defaultEnabled = true,
        )
        val v = ProviderCapabilityProbe.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("ABSENT_MARKED_MEASURED") })
        assertTrue(v.any { it.startsWith("MEASURED_WITHOUT_DEVICE_CLASS") })
        assertTrue(v.any { it.startsWith("ABSENT_BUT_DEFAULT_ENABLED") })
        assertTrue(ProviderCapabilityProbe.invariants(
            listOf(base.copy(value = "-1"))).any { it.startsWith("MINUS_ONE_SENTINEL") })
        assertTrue(ProviderCapabilityProbe.invariants(
            listOf(base.copy(value = null, reason = "unexplained")))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test
    fun `default off gate proves zero side effects over 10k ticks`() {
        val r = ProviderCapabilityProbe.disabledState()
        assertEquals(ProviderCapabilityProbe.DISABLED_TICKS, r.ticks)
        assertEquals(0, r.netCount)
        assertEquals(0, r.procCount)
        assertEquals(0, r.keystoreReadCount)
        assertTrue(r.zeroSideEffects)
        assertTrue(r.enabledControlNet > 0)
        assertEquals(r.enabledControlNet, r.mutationNet)
        assertTrue(r.clean)
        assertFalse(ProviderCapabilityProbe.gate(false, true))
        assertTrue(ProviderCapabilityProbe.gate(true, true))
    }

    @Test
    fun `startup line reports all states and the surface contract`() {
        val line = ProviderCapabilityProbe.line()
        assertTrue(line.startsWith("{\"event\":\"provider-capability-probe\""))
        assertTrue(line.contains("\"facts\":25"))
        assertTrue(line.contains("\"available\":4"))
        assertTrue(line.contains("\"degraded\":9"))
        assertTrue(line.contains("\"absent\":12"))
        assertTrue(line.contains("\"platform_facts\":4"))
        assertTrue(line.contains("\"declared_capabilities\":9"))
        assertTrue(line.contains("\"not_suitable\":8"))
        assertTrue(line.contains("\"null_no_device\":4"))
        assertTrue(line.contains("\"surface_contract\":\"15/4/1\""))
        assertTrue(line.contains("\"board12_implemented\":false"))
        assertTrue(line.contains("\"measured\":0"))
        assertTrue(line.contains("\"invariant_violations\":0"))
        assertTrue(line.contains("\"disabled_ticks\":10000"))
        assertTrue(line.contains("\"disabled_zero_side_effects\":true"))
        assertTrue(line.contains("\"simulated_evidence\":true"))
        assertTrue(line.length < 1100)
    }
}
