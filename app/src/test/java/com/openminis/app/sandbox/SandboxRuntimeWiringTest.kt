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
    fun `fresh stdout is bounded while it is read`() {
        val s = ProductionSources.read("sandbox/FreshProcessShell.kt")
        for (marker in listOf(
            "val stdoutCapture = BoundedOutputAccumulator()",
            "stdoutCapture.append(text)",
            "output.insert(0, stdoutCapture.text())",
            "lastStdoutStats = stdoutCapture.stats()",
            "lastStderrStats = stderrDrain?.stats()",
            "fun stdoutStats(): StreamStats?",
            "fun stderrStats(): StreamStats?",
        )) {
            assertTrue("FreshProcessShell missing $marker", s.contains(marker))
        }
        assertFalse("the unbounded append must be gone", s.contains("output.append(text)"))
        // Existing contracts must survive the extraction.
        assertTrue(s.contains("Pair(output.toString(), exitCode)"))
        assertTrue(s.contains("if (n < 0) break"))
        assertTrue(s.contains("process.waitFor(REAP_GRACE_MS"))
    }

    @Test
    fun `the coordinator consumes the shared budget`() {
        val s = ProductionSources.read("sandbox/ExecutionCoordinator.kt")
        for (marker in listOf(
            "ExecutionBudget.DEFAULT.forCommand(command)",
            "val startedAt = System.currentTimeMillis()",
            "budget.clampStepMs(timeout, startedAt, startTime)",
            "timeout = effectiveTimeout",
            "budget, startedAt",
        )) {
            assertTrue("ExecutionCoordinator missing $marker", s.contains(marker))
        }
    }

    @Test
    fun `one audit line is emitted per execution`() {
        val s = ProductionSources.read("sandbox/ExecutionCoordinator.kt")
        for (marker in listOf(
            "private fun emitAudit(", "SandboxRunAudit.emit(facts)",
            "AppLogger.info(SandboxAuditLine.EVENT, line)",
            "queuedMs = outcome.queuedMs", "startRejected = true",
            "strategy = SandboxRunAudit.FRESH", "stdoutStats = lastStdout",
            "com.openminis.app.observability.TraceLog.liveCollector()",
        )) {
            assertTrue("ExecutionCoordinator missing $marker", s.contains(marker))
        }
        assertTrue(s.contains("executionStrategy == ShellExecutionStrategy.FRESH_PROCESS"))
        assertTrue(s.indexOf("val lease = acquireShellLease") > s.indexOf("executionStrategy == ShellExecutionStrategy.FRESH_PROCESS"))
    }

    @Test
    fun `the audit bridge is pure JVM`() {
        val s = ProductionSources.read("sandbox/SandboxRunAudit.kt")
        assertTrue(s.startsWith("package com.openminis.app.sandbox"))
        assertFalse(s.contains("import android."))
        assertTrue(s.contains("TraceLog.record("))
        assertFalse(s.contains("command: String,")) // facts carry no command text
    }

    @Test
    fun `docs record board 13 and keep the pinned literals`() {
        val f = doc("sandbox-execution.md") ?: return
        val s = f.readText()
        for (marker in listOf(
            "## The four surfaces", "## One budget, one deadline",
            "## One termination vocabulary", "## Audit record",
            "## What PRoot does not guarantee", "## Known gaps",
            "No PID namespace", "BoundedOutputAccumulator", "SandboxAuditLine",
            "not yet wired", "ExecutionBudget", "board 13",
            "Live audit emission", "SandboxRunAudit",
        )) {
            assertTrue("docs/sandbox-execution.md missing $marker", s.contains(marker))
        }
    }

    @Test
    fun `roadmap and architecture point at board 13`() {
        val r = doc("roadmap.md")?.readText().orEmpty()
        if (r.isNotEmpty()) {
            assertTrue(r.contains("board 13"))
            assertTrue(r.contains("SandboxAuditLine"))
            assertTrue(r.contains("sandbox-execution.md"))
        }
        val a = doc("architecture.md")?.readText().orEmpty()
        if (a.isNotEmpty()) {
            assertTrue(a.contains("ExecutionBudget"))
            assertTrue(a.contains("docs/sandbox-execution.md"))
            assertTrue(a.contains("SandboxRunAudit"))
        }
    }
}
