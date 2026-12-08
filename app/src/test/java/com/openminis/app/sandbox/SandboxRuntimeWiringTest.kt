package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SandboxRuntimeWiringTest {

    private fun doc(name: String): File? = listOf(
        File("../docs/$name"), File("docs/$name"),
    ).firstOrNull { it.isFile }

    @Test
    fun `ExecutionCoordinator creates one runtime budget clock`() {
        val s = ProductionSources.read("sandbox/ExecutionCoordinator.kt")
        assertTrue(s.contains("SandboxBudgetClock.forTimeout("))
        assertTrue(s.contains("budgetClock.clampTimeout(") || s.contains("budgetClock.clampStepMs("))
        assertTrue(s.contains("budgetClock"))
    }

    @Test
    fun `the seccomp retry draws from the remaining budget`() {
        val s = ProductionSources.read("sandbox/ExecutionCoordinator.kt")
        assertTrue(s.contains("val retryTimeout = budgetClock.clampStepMs(timeout)"))
        assertTrue(s.contains("attempt(retryTimeout, noSeccomp = true)"))
        assertTrue(s.contains("retryTimeout > 0L"))
    }

    @Test
    fun `every execution path emits one live audit record`() {
        val s = ProductionSources.read("sandbox/ExecutionCoordinator.kt")
        assertTrue(s.contains("SandboxRunAudit.emit("))
        assertTrue(s.contains("SandboxRunAudit.TAG"))
        assertTrue(s.contains("SandboxRunAudit.executableNameOf("))
        assertTrue(s.contains("SandboxRunAudit.correlate("))
        // fresh, warm, rejection and queue-timeout all call the shared helper
        assertTrue(s.trim().split("emitAudit(").size - 1 >= 4)
    }

    @Test
    fun `fresh stdout is bounded while it is read`() {
        val s = ProductionSources.read("sandbox/FreshProcessShell.kt")
        assertTrue(s.contains("val stdoutCapture = BoundedOutputAccumulator()"))
        assertTrue(s.contains("stdoutCapture.append(text)"))
        assertTrue(s.contains("fun stdoutStats()"))
        assertTrue(s.contains("fun stderrStats()"))
        val ec = ProductionSources.read("sandbox/ExecutionCoordinator.kt")
        assertTrue(ec.contains("shell.stdoutStats()"))
        assertTrue(ec.contains("shell.stderrStats()"))
        assertTrue(ec.contains("stdout = lastStdoutStats"))
        assertTrue(ec.contains("stderr = lastStderrStats"))
    }

    @Test
    fun `CI surfaces Kotlin compile errors`() {
        val f = listOf(
            File("../.github/workflows/android.yml"),
            File(".github/workflows/android.yml"),
        ).firstOrNull { it.isFile } ?: return
        val s = f.readText()
        assertTrue(s.contains("Surface Kotlin compile errors"))
        assertTrue(s.contains("set -o pipefail"))
    }

    @Test
    fun `the new objects are pure JVM`() {
        for (rel in listOf("sandbox/SandboxBudgetClock.kt", "sandbox/SandboxRunAudit.kt")) {
            val s = ProductionSources.read(rel)
            assertTrue(rel, s.startsWith("package com.openminis.app.sandbox"))
            assertFalse(rel, s.contains("import android."))
        }
    }

    @Test
    fun `docs describe the live audit and the runtime clock`() {
        val f = doc("sandbox-execution.md") ?: return
        val s = f.readText()
        for (marker in listOf(
            "## Live audit and the runtime budget clock",
            "SandboxRunAudit", "SandboxBudgetClock", "runtime budget clock",
            "### Bounded stdout capture", "SandboxBoundedCaptureTest",
            "## Known gaps", "not yet wired",
            "## The four surfaces", "## One budget, one deadline",
            "## One termination vocabulary", "## Audit record",
            "## What PRoot does not guarantee", "No PID namespace",
            "BoundedOutputAccumulator", "SandboxAuditLine", "ExecutionBudget",
        )) {
            assertTrue("docs/sandbox-execution.md missing $marker", s.contains(marker))
        }
    }

    @Test
    fun `architecture and roadmap record the live audit`() {
        val a = doc("architecture.md")?.readText().orEmpty()
        if (a.isNotEmpty()) {
            assertTrue(a.contains("SandboxRunAudit"))
            assertTrue(a.contains("docs/sandbox-execution.md"))
            assertTrue(a.contains("ExecutionBudget"))
        }
        val r = doc("roadmap.md")?.readText().orEmpty()
        if (r.isNotEmpty()) {
            assertTrue(r.contains("SandboxAuditLine"))
            assertTrue(r.contains("SandboxAuditLine"))
            assertTrue(r.contains("sandbox-execution.md"))
        }
    }
}
