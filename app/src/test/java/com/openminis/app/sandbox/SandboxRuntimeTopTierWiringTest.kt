package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Board-05 runtime evidence must be wired into production, not only tested. */
class SandboxRuntimeTopTierWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val coordinator: String by lazy { ProductionSources.read("sandbox/ExecutionCoordinator.kt") }
    private val runAudit: String by lazy { ProductionSources.read("sandbox/SandboxRunAudit.kt") }
    private val auditLine: String by lazy { ProductionSources.read("sandbox/SandboxAuditLine.kt") }
    private val acceptance: String by lazy { ProductionSources.read("sandbox/SandboxRuntimeAcceptance.kt") }

    @Test
    fun `every sandbox execution publishes its structured line before the trace event`() {
        assertTrue(runAudit.contains("SandboxChainBridge.publish(report.auditLine)"))
        val publishAt = runAudit.indexOf("SandboxChainBridge.publish(report.auditLine)")
        val emitAt = runAudit.indexOf("val event = log.emit(")
        assertTrue("publish must precede emit", publishAt >= 0 && emitAt > publishAt)
        assertTrue(runAudit.contains("resource = f.resource"))
        assertTrue(auditLine.contains("resource: String? = null"))
        assertFalse(auditLine.contains("command: String"))
    }

    @Test
    fun `the coordinator attaches a monotonic resource proxy to every audit fact`() {
        assertTrue(coordinator.contains("SandboxResourceMeter.proxy(durationMs, stdout, stderr).json()"))
        assertTrue(coordinator.contains("val (traceId, spanId) = SandboxRunAudit.correlate()"))
    }

    @Test
    fun `the event sink chains the sandbox digest instead of a thin summary`() {
        assertTrue(vm.contains("SandboxChainBridge.take()"))
        assertTrue(vm.contains("sandboxExtras?.resultHash"))
        assertTrue(vm.contains("sandboxExtras?.outcome"))
        assertTrue(vm.contains("sandboxExtras?.coverage"))
        assertTrue(vm.contains("sandboxExtras?.decisionInputs"))
        assertTrue(vm.contains("sandboxExtras?.guardrailPolicy"))
        assertTrue(vm.contains("AuditChain.headAnchor(chainLines)"))
        assertTrue(vm.contains("verifyAnchored(persisted.take(anchor.eventCount), anchor)"))
    }

    @Test
    fun `the run emits both board scorecards once per run`() {
        assertTrue(vm.contains("com.openminis.app.observability.SecurityAcceptance.line()"))
        assertTrue(vm.contains("com.openminis.app.sandbox.SandboxRuntimeEvidence.line()"))
    }

    @Test
    fun `the acceptance ledger exposes the offload plan and dimension coverage`() {
        for (marker in listOf(
            "fun offloadPlan(", "fun dimensionCoverage(", "wasi_readonly_tools",
            "vpnservice_egress", "microvm_offload", "jvm_evidence_passed",
            "device_required_checks", "offload_paths",
        )) assertTrue("acceptance missing $marker", acceptance.contains(marker))
        assertTrue(acceptance.contains("POLICY_VERSION = \"board05-2\""))
    }

    @Test
    fun `the new objects stay pure JVM`() {
        for (path in listOf(
            "sandbox/SandboxResourceMeter.kt", "sandbox/SandboxChainBridge.kt",
            "sandbox/SandboxRuntimeEvidence.kt",
        )) {
            val src = ProductionSources.read(path)
            assertFalse("$path imports Android", src.contains("import android"))
            assertFalse("$path imports org.json", src.contains("import org.json"))
        }
    }

    @Test
    fun `the five new production objects expose their whole contract`() {
        val resource = ProductionSources.read("sandbox/SandboxResourceMeter.kt")
        for (m in listOf("data class Limits(", "data class Snapshot(", "class Meter(",
            "fun proxy(", "fun measured(", "fun line(")) {
            assertTrue("resource missing $m", resource.contains(m))
        }
        val bridge = ProductionSources.read("sandbox/SandboxChainBridge.kt")
        for (m in listOf("fun fromAuditLine(", "fun publish(", "fun take(", "AuditChain.hash(line)")) {
            assertTrue("bridge missing $m", bridge.contains(m))
        }
        val harness = ProductionSources.read("sandbox/SandboxRuntimeEvidence.kt")
        for (m in listOf("fun evidence(", "fun report(", "fun line(", "DEVICE_REQUIRED",
            "simulated", "not-measured")) {
            assertTrue("harness missing $m", harness.contains(m))
        }
    }
}
