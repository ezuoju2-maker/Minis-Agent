package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResultLimitsTest {

    @Test
    fun `unknown tools get the default budget`() {
        assertEquals(ToolResultLimits.DEFAULT, ToolResultLimits.forTool("some_future_tool"))
    }

    @Test
    fun `listings are capped tighter than file reads`() {
        assertTrue(ToolResultLimits.charBudget("glob") < ToolResultLimits.charBudget("file_read"))
        assertTrue(ToolResultLimits.charBudget("grep") < ToolResultLimits.charBudget("file_read"))
    }

    @Test
    fun `shell keeps room for build logs`() {
        assertTrue(ToolResultLimits.charBudget("shell_execute") >= 32_000)
        assertTrue(ToolResultLimits.forTool("shell_execute").maxLines >= 200)
    }

    @Test
    fun `every explicit budget is within the sane range`() {
        for (name in listOf("shell_execute", "file_read", "grep", "glob", "browser_use", "memory")) {
            val limit = ToolResultLimits.forTool(name)
            assertTrue("$name lines", limit.maxLines in 50..600)
            assertTrue("$name chars", limit.maxChars in 4_000..64_000)
        }
    }
}
