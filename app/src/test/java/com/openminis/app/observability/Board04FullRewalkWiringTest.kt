package com.openminis.app.observability

import com.openminis.app.ProductionSources
import com.openminis.app.agent.approval.APPROVAL_TOKEN_POLICY_VERSION
import com.openminis.app.agent.approval.ApprovalCoordinator
import com.openminis.app.agent.approval.ApprovalMode
import com.openminis.app.agent.approval.CommandRisk
import com.openminis.app.agent.approval.Resolution
import com.openminis.app.agent.approval.Submission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board04FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val coordinator: String by lazy {
        ProductionSources.read("agent/approval/ApprovalCoordinator.kt")
    }
    private val gate: String by lazy { ProductionSources.read("observability/ShadowRuleGate.kt") }
    private val fieldGate: String by lazy { ProductionSources.read("observability/AuditFieldGate.kt") }

    @Test
    fun `the loop emits both new audit lines`() {
        assertTrue(vm.contains("com.openminis.app.observability.ShadowRuleGate.line()"))
        assertTrue(vm.contains("com.openminis.app.observability.AuditFieldGate.line()"))
        assertTrue(vm.contains("com.openminis.app.tools.PreinstalledToolDirectory.line()"))
    }

    @Test
    fun `every real chain line is measured before it is written`() {
        val marker = "com.openminis.app.observability.AuditFieldGate.record(chained.line)"
        assertTrue(vm.contains(marker))
        val at = vm.indexOf(marker)
        val write = vm.indexOf("chainFile.appendText(chained.line", at)
        assertTrue("record must precede the write", write > at)
    }

    @Test
    fun `the approval claim outcome is emitted after every resolve`() {
        val resolve = "approvalCoordinator.resolve(pending, mode, System.currentTimeMillis())"
        val claim = "AppLogger.info(TAG_STREAM, approvalCoordinator.line())"
        assertTrue(vm.contains(resolve))
        assertTrue(vm.contains(claim))
        assertTrue(vm.indexOf(claim) > vm.indexOf(resolve))
    }

    @Test
    fun `the registered token is the only authority in production source`() {
        assertTrue(coordinator.contains("val registered = open.remove(pending.id)"))
        assertTrue(coordinator.contains("val command = registered.command"))
        assertTrue(coordinator.contains("if (!matches(registered, pending))"))
        assertTrue(coordinator.contains("@Synchronized"))
        assertTrue(coordinator.contains("APPROVAL_TOKEN_POLICY_VERSION"))
        assertTrue(coordinator.contains("argsHash"))
        // The old anti-pattern approved the caller-supplied command.
        assertFalse(coordinator.contains("Resolution.Approved(pending.command"))
    }

    @Test
    fun `the shadow gate separates facts truth and enforcement`() {
        assertTrue(gate.contains("decision_shadow_enforced"))
        assertTrue(gate.contains("fun review("))
        assertTrue(gate.contains("fun evaluate("))
        assertTrue(gate.contains("fun promote("))
        assertTrue(gate.contains("engineering-initial-needs-recalibration"))
        assertFalse("no Android import", gate.contains("import android."))
        assertFalse("no org.json import", gate.contains("import org.json"))
    }

    @Test
    fun `the field gate states that enforcement is deliberately off`() {
        assertTrue(fieldGate.contains("const val ENFORCED = false"))
        assertTrue(fieldGate.contains("producer-still-emits-legacy-14-field-line"))
        assertTrue(fieldGate.contains("AuditIntegrity.REQUIRED_FIELDS"))
        assertFalse("no Android import", fieldGate.contains("import android."))
        assertFalse("no org.json import", fieldGate.contains("import org.json"))
    }

    @Test
    fun `a tampered token is refused end to end`() {
        val c = ApprovalCoordinator()
        val p = (c.submit("rm -rf build", CommandRisk.WARN, 1_000L) as Submission.NeedsUser).pending
        assertEquals(APPROVAL_TOKEN_POLICY_VERSION, p.tokenVersion)
        val r = c.resolve(p.copy(command = "rm -rf /"), ApprovalMode.ALLOW_SESSION, 1_100L)
        assertTrue(r is Resolution.Denied)
        assertEquals(1, c.claimConflicts())
        assertTrue(c.line().contains("\"conflicts\":1"))
    }

    @Test
    fun `a clean promotion needs real reviews and a seven day shadow window`() {
        ShadowRuleGate.reset()
        assertFalse(ShadowRuleGate.promote("wiring-rule").promotable)
        assertEquals(ShadowRuleGate.State.SHADOW, ShadowRuleGate.stateOf("wiring-rule"))
        assertTrue(ShadowRuleGate.line().contains("\"decision_shadow_enforced\":false"))
    }
}
