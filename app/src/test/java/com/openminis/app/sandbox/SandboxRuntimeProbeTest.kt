package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every evidence family must be able to fail, not just return a constant. */
class SandboxRuntimeProbeTest {

    @Test
    fun `all four fault families are detected`() {
        assertEquals(4, SandboxRuntimeProbe.faultFamiliesDetected())
    }

    @Test
    fun `process groups are clean by default and residual on an orphan fault`() {
        val clean = SandboxRuntimeProbe.processGroupModel(1_000)
        assertEquals(0, clean.residual)
        assertTrue(clean.clean)
        val broken = SandboxRuntimeProbe.processGroupModel(1_000, injectOrphans = 5)
        assertEquals(5, broken.residual)
        assertEquals(5, broken.injectedOrphans)
        assertFalse(broken.clean)
    }

    @Test
    fun `a reordered linearizability history is detected`() {
        val clean = SandboxRuntimeProbe.linearizabilityCheck(
            SandboxRuntimeProbe.linearizableOps(10_000),
        )
        assertEquals(0, clean.violations)
        assertTrue(clean.clean)
        val broken = SandboxRuntimeProbe.linearizabilityCheck(
            SandboxRuntimeProbe.linearizableOps(10_000, reorderAt = 5_000),
        )
        assertTrue("reorder must be visible: ${broken.violations}", broken.violations > 0)
        assertFalse(broken.clean)
    }

    @Test
    fun `a rebinding bypass is detected and legitimate pins are allowed`() {
        val clean = SandboxRuntimeProbe.rebindingSet(1_000)
        assertEquals(1_000, clean.blocked)
        assertEquals(0, clean.misses)
        assertTrue(clean.clean)
        val broken = SandboxRuntimeProbe.rebindingSet(200, bypassAt = 10)
        assertEquals(1, broken.misses)
        assertEquals(1, broken.injectedBypasses)
        assertFalse(broken.clean)
        val control = SandboxRuntimeProbe.pinnedControlSet(200)
        assertEquals(200, control.allowed)
        assertEquals(0, control.falseRejects)
        assertTrue(control.clean)
    }

    @Test
    fun `a blind drift detector misses every altered asset`() {
        val clean = SandboxRuntimeProbe.driftSet(100)
        assertEquals(100, clean.unchangedMatched)
        assertEquals(100, clean.changedDetected)
        assertEquals(0, clean.misses)
        assertTrue(clean.clean)
        val broken = SandboxRuntimeProbe.driftSet(20, blindDetector = true)
        assertEquals(20, broken.misses)
        assertFalse(broken.clean)
    }

    @Test
    fun `a real sandbox exec line has only two wide event fields`() {
        val line = SandboxAuditLine.build(
            executable = "minis-cap", strategy = "fresh_process",
            termination = ShellTermination.classify(0), durationMs = 1L,
        )
        val c = SandboxRuntimeProbe.wideEventCoverage(line)
        assertEquals(2, c.present)
        assertEquals(28, c.total)
        assertEquals(26, c.missing.size)
        assertFalse(c.complete)
        assertTrue(c.missing.contains("tool_schema_sha256"))
    }

    @Test
    fun `the shipped chain shape has six wide event fields`() {
        val c = SandboxRuntimeProbe.legacyChainCoverage()
        assertEquals(6, c.present)
        assertEquals(28, c.total)
        assertEquals(22, c.missing.size)
        assertFalse(c.complete)
    }

    @Test
    fun `the declared token set is explicit and stable`() {
        assertEquals(6, SandboxRuntimeProbe.DECLARED_ONLY.size)
        assertEquals(SandboxRuntimeProbe.DECLARED_ONLY, SandboxRuntimeProbe.declaredTokens())
        assertTrue("egress_advisory_declared" in SandboxRuntimeProbe.DECLARED_ONLY)
        assertTrue("lock_complete" in SandboxRuntimeProbe.DECLARED_ONLY)
    }

    @Test
    fun `the whole proof is clean and internally consistent`() {
        val p = SandboxRuntimeProbe.proof(
            SandboxAuditLine.build(
                executable = "minis-cap", strategy = "fresh_process",
                termination = ShellTermination.classify(0), durationMs = 1L,
            ),
        )
        assertTrue(p.clean)
        assertEquals(10_000, p.processGroups.groups)
        assertEquals(100_000, p.linearizability.ops)
        assertEquals(1_000, p.rebinding.total)
        assertEquals(200, p.pinnedControl.total)
        assertEquals(100, p.drift.total)
        assertEquals(2, p.sandboxExecCoverage.present)
        assertEquals(6, p.legacyChainCoverage.present)
        assertEquals(6, p.declaredTokens)
        assertEquals(4, p.faultFamiliesDetected)
    }

    @Test
    fun `the proof is deterministic over repeated calls`() {
        val line = SandboxAuditLine.build(
            executable = "minis-cap", strategy = "fresh_process",
            termination = ShellTermination.classify(0), durationMs = 1L,
        )
        val a = SandboxRuntimeProbe.proof(line)
        repeat(20) {
            val b = SandboxRuntimeProbe.proof(line)
            assertEquals(a.processGroups.residual, b.processGroups.residual)
            assertEquals(a.linearizability.violations, b.linearizability.violations)
            assertEquals(a.rebinding.blocked, b.rebinding.blocked)
            assertEquals(a.drift.changedDetected, b.drift.changedDetected)
            assertEquals(a.sandboxExecCoverage.present, b.sandboxExecCoverage.present)
            assertEquals(a.legacyChainCoverage.present, b.legacyChainCoverage.present)
            assertEquals(a.faultFamiliesDetected, b.faultFamiliesDetected)
        }
    }

    @Test
    fun `thirty seeded linearizable histories stay clean`() {
        repeat(30) { i ->
            val ops = SandboxRuntimeProbe.linearizableOps(500 + i * 11, seed = 7000L + i)
            val r = SandboxRuntimeProbe.linearizabilityCheck(ops)
            assertTrue("seed $i: ${r.violations}", r.clean)
        }
    }
}
