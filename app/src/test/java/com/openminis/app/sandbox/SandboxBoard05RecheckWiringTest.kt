package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board 05 recheck fixes must sit on the shipped paths, not only in tests. */
class SandboxBoard05RecheckWiringTest {

    @Test
    fun `the timeout policy classifies the real execution surface`() {
        val s = ProductionSources.read("sandbox/ShellTimeoutPolicy.kt")
        assertTrue(s.contains("CommandIntent.splitSegments(trimmed)"))
        assertTrue(s.contains("CommandIntent.stripWrappers(argv).first"))
        assertTrue(s.contains("substringAfterLast('/')"))
    }

    @Test
    fun `the warm shell bounds output while it arrives`() {
        val s = ProductionSources.read("sandbox/PersistentShell.kt")
        assertTrue(s.contains("val capture: BoundedOutputAccumulator"))
        assertTrue(s.contains("cb.capture.append(visible)"))
        assertTrue(s.contains("fun stdoutStats()"))
        assertFalse("unbounded StringBuilder must be gone", s.contains("val output: StringBuilder = StringBuilder()"))
    }

    @Test
    fun `both execution strategies use the outcome policy`() {
        val s = ProductionSources.read("sandbox/ExecutionCoordinator.kt")
        assertTrue(s.contains("decorateOutput(truncated, exitCode, lastStdoutStats, seccompFallback)"))
        assertTrue(s.contains("decorateOutput(truncated, exitCode, warmStats)"))
        assertTrue(s.contains("stdout = warmStats"))
        assertTrue(s.contains("RuntimeOutcomePolicy.TAG"))
    }

    @Test
    fun `the outcome policy stays pure JVM`() {
        val s = ProductionSources.read("sandbox/RuntimeOutcomePolicy.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        for (marker in listOf("fun fromExit(", "fun render(", "fun line(", "fun invariants(",
            "const val POLICY_VERSION = \"board05-3\"")) {
            assertTrue("missing $marker", s.contains(marker))
        }
    }

    @Test
    fun `the accumulator repairs a cut tail at the byte layer`() {
        val s = ProductionSources.read("sandbox/BoundedOutputAccumulator.kt")
        assertTrue(s.contains("lead in 0xF0..0xF4 -> 4"))
        assertTrue(s.contains("if (to - i < needed) to = i"))
    }
}
