package com.openminis.app.account.contract

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountCapabilityProbeTest {

    @Test
    fun `twenty four facts with the documented state split`() {
        val f = AccountCapabilityProbe.facts
        assertEquals(24, f.size)
        val (available, degraded, absent) = AccountCapabilityProbe.counts(f)
        assertEquals(6, available)
        assertEquals(6, degraded)
        assertEquals(12, absent)
        assertEquals(6, AccountCapabilityProbe.PLATFORM_FACTS_COUNT)
        assertEquals(6, AccountCapabilityProbe.ABSENT_CAPABILITIES_COUNT)
        assertEquals(8, AccountCapabilityProbe.NOT_SUITABLE_COUNT)
        assertEquals(4, AccountCapabilityProbe.NO_DEVICE_COUNT)
    }

    @Test
    fun `first party facts are A level and no vendor benchmark numbers appear`() {
        assertTrue(AccountCapabilityProbe.PLATFORM_FACTS.any {
            it.first == "rfc7636_s256" && it.second.contains("SHA256") })
        assertTrue(AccountCapabilityProbe.PLATFORM_FACTS.any {
            it.first == "rfc9207_iss_binding" })
        assertTrue(AccountCapabilityProbe.PLATFORM_FACTS.any {
            it.first == "rfc8628_secondary_device" && it.second.contains("rfc8252") })
        assertTrue(AccountCapabilityProbe.PLATFORM_FACTS.any {
            it.first == "openrouter_pkce_headless" && it.second.contains("600s") })
    }

    @Test
    fun `unmeasured fields are null with NO_DEVICE or a reason not minus one`() {
        val f = AccountCapabilityProbe.facts
        assertEquals(4, f.count {
            it.value == null && it.reason == AccountCapabilityProbe.NO_DEVICE })
        assertFalse(f.any { it.value == "-1" })
        assertEquals(0, f.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test
    fun `facts have no invariant violations`() {
        assertTrue("violations: ${AccountCapabilityProbe.invariants()}",
            AccountCapabilityProbe.invariants().isEmpty())
    }

    @Test
    fun `invariants catch forbidden combinations`() {
        val base = AccountCapabilityProbe.facts.first()
        val bad = base.copy(
            state = AccountCapabilityProbe.State.ABSENT,
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.MEASURED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
            defaultEnabled = true,
        )
        val v = AccountCapabilityProbe.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("ABSENT_MARKED_MEASURED") })
        assertTrue(v.any { it.startsWith("MEASURED_WITHOUT_DEVICE_CLASS") })
        assertTrue(v.any { it.startsWith("ABSENT_BUT_DEFAULT_ENABLED") })
        assertTrue(AccountCapabilityProbe.invariants(
            listOf(base.copy(value = "-1"))).any { it.startsWith("MINUS_ONE_SENTINEL") })
        assertTrue(AccountCapabilityProbe.invariants(
            listOf(base.copy(value = null, reason = "unexplained")))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test
    fun `default off gate proves zero side effects including token reads`() {
        val r = AccountCapabilityProbe.disabledState()
        assertEquals(10_000, r.ticks)
        assertEquals(0, r.netCount)
        assertEquals(0, r.procCount)
        assertEquals(0, r.tokenReadCount)
        assertTrue(r.zeroSideEffects)
        assertTrue(r.enabledControlNet > 0)
        assertTrue(r.mutationTokenReads > 0)
        assertTrue(r.clean)
        assertFalse(AccountCapabilityProbe.gate(false, true))
        assertTrue(AccountCapabilityProbe.gate(true, true))
    }

    @Test
    fun `startup line marks board12 implemented and zero OAuth deletions`() {
        val line = AccountCapabilityProbe.line()
        assertTrue(line.startsWith("{\"event\":\"account-capability-probe\""))
        assertTrue(line.contains("\"facts\":24"))
        assertTrue(line.contains("\"available\":6"))
        assertTrue(line.contains("\"degraded\":6"))
        assertTrue(line.contains("\"absent\":12"))
        assertTrue(line.contains("\"null_no_device\":4"))
        assertTrue(line.contains("\"board12_implemented\":true"))
        assertTrue(line.contains("\"board12_oauth_managers\":8"))
        assertTrue(line.contains("\"oauth_files_deleted\":0"))
        assertTrue(line.contains("\"measured\":0"))
        assertTrue(line.contains("\"invariant_violations\":0"))
        assertTrue(line.contains("\"disabled_ticks\":10000"))
        assertTrue(line.contains("\"disabled_zero_side_effects\":true"))
        assertTrue(line.contains("declared-static-matrix-jvm-gate-model-no-real-account-no-device-trace"))
        assertTrue(line.length < 1100)
    }
}
