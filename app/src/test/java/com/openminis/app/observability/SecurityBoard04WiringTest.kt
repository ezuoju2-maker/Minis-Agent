package com.openminis.app.observability

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Board 04 corrections must be reachable from production, not just tests. */
class SecurityBoard04WiringTest {

    private val integrity: String by lazy { ProductionSources.read("observability/AuditIntegrity.kt") }
    private val scorecard: String by lazy { ProductionSources.read("observability/SecurityAcceptance.kt") }
    private val order: String by lazy { ProductionSources.read("observability/GuardOrderEvidence.kt") }
    private val gate: String by lazy { ProductionSources.read("agent/guard/ExecutionGate.kt") }
    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }

    @Test
    fun `real events are measured against the wide event contract`() {
        assertTrue(integrity.contains("fun eventFieldCoverage("))
        assertTrue(integrity.contains("JSONObject(ndjsonLine)"))
        assertTrue(scorecard.contains("fun legacyEventCoverage("))
        assertTrue(scorecard.contains("AuditIntegrity.eventFieldCoverage(line)"))
    }

    @Test
    fun `the head anchor comment matches the shipped wiring`() {
        assertFalse("the stale 'not yet written' comment must be gone",
            integrity.contains("does not yet write a head anchor file"))
        assertTrue(integrity.contains("head anchor IS now written"))
        assertTrue(vm.contains("\"audit-head.json\""))
        assertTrue(vm.contains("verifyAnchored("))
    }

    @Test
    fun `the scorecard replays a checkable guard order stream`() {
        assertTrue(scorecard.contains("fun guardOrderEvidence("))
        assertTrue(scorecard.contains("GuardOrderEvidence.replay("))
        assertTrue(scorecard.contains("contract_coverage_is_self_check"))
        assertTrue(scorecard.contains("guard_order_clean"))
        assertFalse(scorecard.contains("proving the guard record precedes"))
    }

    @Test
    fun `the order evidence object stays pure JVM`() {
        assertFalse("no Android import", order.contains("import android."))
        assertFalse("no org.json import", order.contains("import org.json"))
        assertTrue(order.contains("object GuardOrderEvidence"))
        assertTrue(order.contains("fun replay("))
    }

    @Test
    fun `the execution receipt discloses deferred path policy`() {
        assertTrue(gate.contains("fun hasPathArg("))
        assertTrue(gate.contains("pathPolicyDeferred"))
        assertTrue(gate.contains("path_policy_deferred"))
        assertTrue(gate.contains("path_arg_present"))
        assertTrue(vm.contains("preflightValidateToolCall(name, args, agentTools) already ran"))
        assertTrue(vm.contains("PathAccessPolicy.evaluate runs later"))
    }

    @Test
    fun `the scorecard is still emitted once per run`() {
        assertTrue(vm.contains("com.openminis.app.observability.SecurityAcceptance.line()"))
        assertEquals(1, vm.split("SecurityAcceptance.line()").size - 1)
    }
}
