package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SandboxExecutionContractTest {

    @Test
    fun `the seccomp policy no longer owns a second signal table`() {
        val s = ProductionSources.read("sandbox/SeccompFallbackPolicy.kt")
        assertTrue(s.contains("ShellTermination.SECCOMP_FATAL_SIGNALS.keys"))
        assertTrue(s.contains("ShellTermination.seccompSignalName"))
        assertTrue(s.contains("fun shouldRetryWithoutSeccomp("))
        assertTrue(s.contains("EARLY_DEATH_MS"))
    }

    @Test
    fun `the taxonomy is the single code table`() {
        val s = ProductionSources.read("sandbox/ShellTermination.kt")
        assertTrue(s.contains("enum class TerminationReason"))
        assertTrue(s.contains("SECCOMP_FATAL_SIGNALS"))
        assertTrue(s.contains("fun classify("))
        assertTrue(s.contains("supervisorInitiated"))
        assertEquals(TerminationReason.SUCCESS.wire, "success")
        assertEquals(TerminationReason.START_REJECTED.wire, "start_rejected")
    }

    @Test
    fun `the budget references the timeout policy rather than duplicating it`() {
        val s = ProductionSources.read("sandbox/ExecutionBudget.kt")
        assertTrue(s.contains("ShellTimeoutPolicy.DEFAULT_TIMEOUT_MS"))
        assertTrue(s.contains("fun clampStepMs("))
        assertTrue(s.contains("fun forCommand("))
        assertTrue(s.contains("BoundedOutputAccumulator.DEFAULT_CAP_BYTES"))
    }

    @Test
    fun `the cancelled exit constant matches the fresh shell`() {
        val fresh = ProductionSources.read("sandbox/FreshProcessShell.kt")
        assertTrue(fresh.contains("const val CANCELLED_EXIT = 130"))
        assertEquals(130, ShellTermination.CANCELLED_EXIT)
        val exec = ProductionSources.read("sandbox/ShellExecutor.kt")
        assertTrue("124 is the shared timeout code", exec.contains("exitCode = 124"))
        assertEquals(124, ShellTermination.TIMEOUT_EXIT)
    }

    @Test
    fun `the docs state the PRoot limits and the remaining gaps`() {
        val f = listOf(File("../docs/sandbox-execution.md"), File("docs/sandbox-execution.md"))
            .firstOrNull { it.isFile } ?: return
        val d = f.readText()
        for (marker in listOf(
            "## The four surfaces", "## One budget, one deadline",
            "## One termination vocabulary", "## Audit record",
            "## What PRoot does not guarantee", "## Known gaps",
            "No PID namespace", "BoundedOutputAccumulator", "SandboxAuditLine",
            "not yet wired", "ExecutionBudget",
        )) {
            assertTrue("docs/sandbox-execution.md missing $marker", d.contains(marker))
        }
    }

    @Test
    fun `architecture and roadmap point at the execution contract`() {
        val a = listOf(File("../docs/architecture.md"), File("docs/architecture.md"))
            .firstOrNull { it.isFile }?.readText().orEmpty()
        if (a.isNotEmpty()) {
            assertTrue(a.contains("docs/sandbox-execution.md"))
            assertTrue(a.contains("ExecutionBudget"))
        }
        val r = listOf(File("../docs/roadmap.md"), File("docs/roadmap.md"))
            .firstOrNull { it.isFile }?.readText().orEmpty()
        if (r.isNotEmpty()) {
            assertTrue(r.contains("sandbox-execution.md"))
            assertTrue(r.contains("SandboxAuditLine"))
        }
    }
}
