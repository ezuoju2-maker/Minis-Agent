package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeEvidenceLedgerTest {

    private fun defaultFields() =
        RuntimeEvidenceLedger.fromRunEvidence(SandboxRuntimeAcceptance.RunEvidence())

    @Test
    fun `the projection covers every numeric field of RunEvidence`() {
        val fields = defaultFields()
        assertTrue("expected > 45 numeric fields, got ${fields.size}", fields.size > 45)
        assertTrue(fields.any { it.name == "timeout_injections" })
        assertTrue(fields.any { it.name == "budget_exhausted_rate" })
        assertEquals(fields.size, fields.distinctBy { it.name }.size)
    }

    @Test
    fun `minus one becomes null and DECLARED with NO_DEVICE reason`() {
        val f = defaultFields().first { it.name == "residual_processes" }
        assertTrue(f.value == null)
        assertEquals(RuntimeEvidenceLedger.EvidenceClass.DECLARED, f.evidenceClass)
        assertEquals(RuntimeEvidenceLedger.NO_DEVICE, f.reason)
        assertTrue(f.missing)
        assertFalse(f.measured)
    }

    @Test
    fun `a JVM harness value is SIMULATED and never MEASURED`() {
        val fields = defaultFields()
        val zero = fields.first { it.name == "timeout_injections" }
        assertEquals(0L, zero.value)
        assertEquals(RuntimeEvidenceLedger.EvidenceClass.SIMULATED, zero.evidenceClass)
        assertEquals(0, fields.count { it.measured })
        assertTrue(fields.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.SIMULATED } > 0)
    }

    @Test
    fun `the three classes add up to the field count`() {
        val r = RuntimeEvidenceLedger.report(defaultFields())
        assertEquals(r.total, r.measured + r.declared + r.simulated)
        assertTrue(r.declared > 0)
        assertTrue(r.simulated > 0)
        assertEquals(r.declared, r.noDevice)
        assertTrue(r.clean)
        assertFalse(r.fingerprintPresent)
    }

    @Test
    fun `a real device run with a fingerprint produces MEASURED fields`() {
        val fields = RuntimeEvidenceLedger.fromRunEvidence(
            SandboxRuntimeAcceptance.RunEvidence(),
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.DEVICE,
            deviceFingerprint = "test-fingerprint-only",
        )
        val zero = fields.first { it.name == "timeout_injections" }
        assertEquals(RuntimeEvidenceLedger.EvidenceClass.MEASURED, zero.evidenceClass)
        assertEquals("test-fingerprint-only", zero.deviceFingerprint)
        // The default RunEvidence still has -1 / NO_DEVICE fields; keeping
        // NO_DEVICE on a DEVICE run is correctly flagged by the invariant.
        // Only the projected MEASURED field must be clean on its own.
        assertTrue(RuntimeEvidenceLedger.invariants(listOf(zero)).isEmpty())
        assertTrue(RuntimeEvidenceLedger.invariants(fields)
            .any { it.startsWith("NO_DEVICE_INCONSISTENT") })
    }

    @Test
    fun `MEASURED without a fingerprint is detected`() {
        val bad = RuntimeEvidenceLedger.Field(
            "x", 1L,
            RuntimeEvidenceLedger.EvidenceClass.MEASURED,
            RuntimeEvidenceLedger.RuntimeClass.JVM,
        )
        val v = RuntimeEvidenceLedger.invariants(listOf(bad))
        assertTrue(v.contains("MEASURED_WITHOUT_FINGERPRINT:x"))
        assertFalse(v.contains("SIMULATED_ON_DEVICE:x"))
    }

    @Test
    fun `DEVICE without a fingerprint is detected`() {
        val bad = RuntimeEvidenceLedger.Field(
            "x", 1L,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED,
            RuntimeEvidenceLedger.RuntimeClass.DEVICE,
        )
        assertTrue(RuntimeEvidenceLedger.invariants(listOf(bad))
            .contains("DEVICE_WITHOUT_FINGERPRINT:x"))
    }

    @Test
    fun `SIMULATED on DEVICE is detected`() {
        val bad = RuntimeEvidenceLedger.Field(
            "x", 1L,
            RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
            RuntimeEvidenceLedger.RuntimeClass.DEVICE,
            deviceFingerprint = "fp",
        )
        assertTrue(RuntimeEvidenceLedger.invariants(listOf(bad))
            .contains("SIMULATED_ON_DEVICE:x"))
    }

    @Test
    fun `a null MEASURED value is detected`() {
        val bad = RuntimeEvidenceLedger.Field(
            "x", null,
            RuntimeEvidenceLedger.EvidenceClass.MEASURED,
            RuntimeEvidenceLedger.RuntimeClass.DEVICE,
            deviceFingerprint = "fp",
        )
        assertTrue(RuntimeEvidenceLedger.invariants(listOf(bad))
            .contains("NULL_MEASURED:x"))
    }

    @Test
    fun `NO_DEVICE with a non null value is detected`() {
        val bad = RuntimeEvidenceLedger.Field(
            "x", 7L,
            RuntimeEvidenceLedger.EvidenceClass.DECLARED,
            RuntimeEvidenceLedger.RuntimeClass.JVM,
            reason = RuntimeEvidenceLedger.NO_DEVICE,
        )
        assertTrue(RuntimeEvidenceLedger.invariants(listOf(bad))
            .contains("NO_DEVICE_INCONSISTENT:x"))
    }

    @Test
    fun `measured helper produces a clean field`() {
        val f = RuntimeEvidenceLedger.measured("page_size", 16_384L, "fp-device", "bytes")
        assertEquals(RuntimeEvidenceLedger.EvidenceClass.MEASURED, f.evidenceClass)
        assertEquals(RuntimeEvidenceLedger.RuntimeClass.DEVICE, f.runtimeClass)
        assertTrue(RuntimeEvidenceLedger.invariants(listOf(f)).isEmpty())
    }

    @Test
    fun `the startup line reports three way counts without leaking values`() {
        val line = RuntimeEvidenceLedger.line()
        assertTrue(line.startsWith("{\"event\":\"runtime-evidence\""))
        assertTrue(line.contains("\"runtime_class\":\"jvm\""))
        assertTrue(line.contains("\"measured\":0"))
        assertTrue(line.contains("\"minus_one_sentinel_removed\":true"))
        assertTrue(line.contains("\"evidence_and_runtime_class_separated\":true"))
        assertTrue(line.contains("\"invariant_violations\":0"))
        assertFalse(line.contains("residual_processes"))
        assertTrue(line.length < 600)
    }
}
