package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Board 05 corrections must be reachable from production, not just tests. */
class SandboxBoard05WiringTest {

    private val harness: String by lazy { ProductionSources.read("sandbox/SandboxRuntimeEvidence.kt") }
    private val probe: String by lazy { ProductionSources.read("sandbox/SandboxRuntimeProbe.kt") }
    private val acceptance: String by lazy { ProductionSources.read("sandbox/SandboxRuntimeAcceptance.kt") }
    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    @Test
    fun `the four closed identities are delegated to the probe`() {
        for (marker in listOf(
            "SandboxRuntimeProbe.processGroupModel(10_000)",
            "SandboxRuntimeProbe.linearizabilityCheck(",
            "SandboxRuntimeProbe.rebindingSet(1_000)",
            "SandboxRuntimeProbe.driftSet(100)",
        )) assertTrue("harness missing $marker", harness.contains(marker))
        assertFalse("the old constant rebinding IP must be gone",
            harness.contains("169.254.169.254"))
        assertFalse("the old 17-domain style identity must be gone",
            harness.contains("val pgids = HashSet<Int>(10_000)"))
    }

    @Test
    fun `declaration only tokens are no longer literal true`() {
        assertTrue(harness.contains("SandboxRuntimeProbe.declaredTokens()"))
        assertTrue(harness.contains("SandboxRuntimeProbe.DECLARED_ONLY"))
        assertFalse("no hardcoded true qualifier",
            harness.contains("\"pacing_ok\", true") ||
                harness.contains("\"lock_complete\", true") ||
                harness.contains("\"egress_advisory_declared\", true"))
    }

    @Test
    fun `the scorecard measures real lines instead of quoting 14 of 28`() {
        assertFalse(harness.contains("14/28"))
        assertTrue(harness.contains("SandboxRuntimeProbe.proof("))
        assertTrue(harness.contains("SandboxAuditLine.build("))
        for (marker in listOf(
            "declared_tokens", "declared_source", "probe_faults_detected",
            "sandbox_exec_fields", "chain_fields", "wide_event_required",
        )) assertTrue("line missing $marker", harness.contains(marker))
    }

    @Test
    fun `the probe stays pure JVM and exposes its whole contract`() {
        assertFalse("no Android import", probe.contains("import android."))
        assertFalse("no org.json import", probe.contains("import org.json"))
        for (marker in listOf(
            "val DECLARED_ONLY", "fun processGroupModel(", "fun linearizabilityCheck(",
            "fun rebindingSet(", "fun pinnedControlSet(", "fun driftSet(",
            "fun wideEventCoverage(", "fun legacyChainCoverage(",
            "fun faultFamiliesDetected(", "fun proof(",
        )) assertTrue("probe missing $marker", probe.contains(marker))
    }

    @Test
    fun `the acceptance line agrees that the evidence is simulated`() {
        assertTrue(acceptance.contains("const val SIMULATED_EVIDENCE = true"))
        assertTrue(acceptance.contains("append(SIMULATED_EVIDENCE)"))
        assertFalse(acceptance.contains("const val SIMULATED_EVIDENCE = false"))
        assertTrue(acceptance.contains("POLICY_VERSION = \"board05-2\""))
    }

    @Test
    fun `the run still emits the sandbox evidence scorecard once`() {
        assertTrue(vm.contains("com.openminis.app.sandbox.SandboxRuntimeEvidence.line()"))
        assertEquals(1, vm.split("SandboxRuntimeEvidence.line()").size - 1)
        assertTrue(vm.contains("com.openminis.app.observability.SecurityAcceptance.line()"))
    }

    @Test
    fun `the probe is cross wired to the board 04 field contract`() {
        assertTrue(probe.contains("AuditIntegrity.eventFieldCoverage(ndjsonLine)"))
        assertTrue(probe.contains("AuditIntegrity.LEGACY_CHAIN_FIELDS"))
        assertTrue(probe.contains("AuditChain.hash("))
    }
}
