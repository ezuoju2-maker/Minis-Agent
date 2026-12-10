package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The declared golden-set size must follow the real domain table. */
class ToolRoutePlannerGoldenShapeTest {

    @Test
    fun `the golden set is exactly the declared 364 cases`() {
        val set = ToolRoutePlanner.goldenSet()
        assertEquals(364, ToolRoutePlanner.goldenSetSize())
        assertEquals(ToolRoutePlanner.goldenSetSize(), set.size)
        assertEquals(18 * 18 + 40, set.size)
    }

    @Test
    fun `every routing domain contributes templates to the golden set`() {
        val covered = ToolRoutePlanner.goldenSet().map { it.second }.toSet()
        assertEquals(ToolRoutePlanner.Domain.values().toSet(), covered)
        assertEquals(18, covered.size)
    }

    @Test
    fun `recall stays perfect and routing stays deterministic`() {
        assertEquals(1.0, ToolRoutePlanner.recallAtK(), 0.0001)
        val queries = listOf(
            "extract text from a pdf document",
            "run nuclei scan against the target",
            "convert 10 km to mi",
            "something completely unrelated to any tool",
            "",
        )
        for (q in queries) {
            assertTrue("query '$q' must be deterministic", ToolRoutePlanner.deterministic(q))
        }
    }

    @Test
    fun `an unknown query falls back to tool_search instead of a shell guess`() {
        val r = ToolRoutePlanner.route("zzzz qqqq")
        assertTrue(r.fallback)
        assertTrue(r.command.contains("tool_search"))
        assertFalseShell(r.command)
    }

    private fun assertFalseShell(command: String) {
        assertTrue(
            "fallback must not propose a shell command: $command",
            !command.contains("shell_execute"),
        )
    }
}
