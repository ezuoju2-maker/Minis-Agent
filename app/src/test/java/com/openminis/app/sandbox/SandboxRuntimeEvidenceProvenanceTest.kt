package com.openminis.app.sandbox

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scorecard must say which numbers are measured, declared or falsifiable. */
class SandboxRuntimeEvidenceProvenanceTest {

    @Test
    fun `the evidence line stays bounded parseable NDJSON`() {
        val line = SandboxRuntimeEvidence.line()
        assertTrue("line too long: ${line.length}", line.length < 900)
        assertFalse(line.contains("\n"))
        assertEquals(1, line.count { it == '{' })
        assertTrue(line.endsWith("}"))
    }

    @Test
    fun `the line reports the six declaration-only tokens`() {
        val o = JSONObject(SandboxRuntimeEvidence.line())
        assertEquals(6, o.getInt("declared_tokens"))
        assertEquals("declaration", o.getString("declared_source"))
        val e = SandboxRuntimeEvidence.evidence()
        for (t in SandboxRuntimeProbe.DECLARED_ONLY) {
            assertTrue("$t must remain in qualifiers", e.has(t))
        }
    }

    @Test
    fun `the line reports four detectable fault families`() {
        val o = JSONObject(SandboxRuntimeEvidence.line())
        assertEquals(4, o.getInt("probe_faults_detected"))
        assertEquals(200, o.getInt("probe_pinned_allowed"))
        assertEquals(0, o.getInt("probe_rebinding_misses"))
        assertEquals(0, o.getInt("probe_linear_violations"))
    }

    @Test
    fun `the line reports the real wide event gap instead of 14 of 28`() {
        val o = JSONObject(SandboxRuntimeEvidence.line())
        assertEquals(28, o.getInt("wide_event_required"))
        assertEquals(2, o.getInt("sandbox_exec_fields"))
        assertEquals(6, o.getInt("chain_fields"))
        assertTrue(o.getInt("sandbox_exec_fields") < o.getInt("chain_fields"))
    }

    @Test
    fun `the original honest fields are unchanged`() {
        val o = JSONObject(SandboxRuntimeEvidence.line())
        assertEquals("sandbox-runtime-evidence", o.getString("event"))
        assertEquals("board05-3", o.getString("policy_version"))
        assertTrue(o.getBoolean("simulated"))
        assertEquals(25, o.getInt("checks"))
        assertEquals(0, o.getInt("failed"))
        assertTrue(o.getInt("jvm_evidence_passed") >= 15)
        assertTrue(o.getInt("not_measured") >= 1)
        assertFalse(o.getBoolean("evidence_complete"))
        assertFalse(o.getBoolean("can_claim_9"))
        assertEquals("1,2,7,9", o.getString("gap_dimensions"))
    }

    @Test
    fun `the acceptance line no longer contradicts the harness simulated tag`() {
        val r = SandboxRuntimeAcceptance.evaluate(SandboxRuntimeEvidence.evidence())
        val o = JSONObject(SandboxRuntimeAcceptance.line(r))
        assertEquals("board05-2", o.getString("policy_version"))
        assertTrue(o.getBoolean("simulated_evidence"))
        assertEquals(3, o.getInt("offload_paths"))
        assertFalse(o.getBoolean("can_claim_9"))
    }

    @Test
    fun `the ledger verdict and device fields stay honest after the probe`() {
        val e = SandboxRuntimeEvidence.evidence()
        val r = SandboxRuntimeAcceptance.evaluate(e)
        assertEquals(0, r.failed)
        assertTrue(r.verdict.startsWith("incomplete-evidence"))
        assertEquals(-1, e.auditFieldsMissing)
        assertEquals(-1, e.pssPeakMib)
        assertEquals(-1L, e.spillBytes)
        assertFalse(e.has("ci_green"))
    }

    @Test
    fun `the harness numbers are unchanged by the probe delegation`() {
        val e = SandboxRuntimeEvidence.evidence()
        assertEquals(10_000, e.timeoutInjections)
        assertEquals(0, e.residualProcesses)
        assertEquals(0, e.linearizabilityViolations)
        assertEquals(1_000, e.dnsRebindBlocked)
        assertEquals(100, e.sha256DriftBlocked)
        assertEquals(0, e.pathOutsideRoot)
        assertEquals(0, e.tarWriteOutsideRoot)
        assertEquals(100_000, e.utf8FuzzPass)
    }
}
