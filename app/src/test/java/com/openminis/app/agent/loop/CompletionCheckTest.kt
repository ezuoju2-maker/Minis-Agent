package com.openminis.app.agent.loop

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompletionCheckTest {

    private fun ok(name: String) = CompletionCheck.ToolOutcome(name, failed = false)
    private fun bad(name: String) = CompletionCheck.ToolOutcome(name, failed = true)

    @Test
    fun `success claim over two failed results asks for verification`() {
        val recent = listOf(ok("file_read"), bad("shell_execute"), bad("shell_execute"))
        assertTrue(CompletionCheck.needsVerification("All done — the build is fixed.", recent))
    }

    @Test
    fun `success claim with healthy results is accepted`() {
        val recent = listOf(bad("shell_execute"), ok("shell_execute"), ok("file_read"))
        assertFalse(CompletionCheck.needsVerification("Done, tests pass.", recent))
    }

    @Test
    fun `a single transient failure does not block the answer`() {
        val recent = listOf(bad("shell_execute"), ok("shell_execute"), ok("shell_execute"))
        assertFalse(CompletionCheck.needsVerification("Finished, the file is written.", recent))
    }

    @Test
    fun `an answer that admits failure is not second-guessed`() {
        val recent = listOf(bad("shell_execute"), bad("shell_execute"))
        assertFalse(
            CompletionCheck.needsVerification("Done with what worked; the build failed with a linker error.", recent),
        )
    }

    @Test
    fun `no tool results means nothing to cross-check`() {
        assertFalse(CompletionCheck.needsVerification("Done — all finished.", emptyList()))
    }

    @Test
    fun `chinese success claim over failures is caught`() {
        val recent = listOf(bad("shell_execute"), bad("apply_patch"))
        assertTrue(CompletionCheck.needsVerification("已经完成，问题修复了。", recent))
    }

    @Test
    fun `the nudge names the failing tools`() {
        val text = CompletionCheck.nudge(listOf(ok("file_read"), bad("shell_execute"), bad("apply_patch")))
        assertTrue(text.contains("shell_execute"))
        assertTrue(text.contains("apply_patch"))
        assertTrue(text.contains("Do not claim success"))
    }
}
