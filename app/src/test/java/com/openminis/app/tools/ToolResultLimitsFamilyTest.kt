package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The budget table is written in families; real registry names must resolve to them. */
class ToolResultLimitsFamilyTest {

    @Test
    fun `the registry memory tools no longer fall through to DEFAULT`() {
        for (name in listOf("memory_write", "memory_get", "memory_fact", "memory-foo")) {
            val m = ToolResultLimits.match(name)
            assertEquals("$name rule", "memory", m?.rule)
            assertEquals("$name source", "family", m?.source)
            assertEquals(12_000, ToolResultLimits.charBudget(name))
            assertTrue("$name must not be DEFAULT", ToolResultLimits.forTool(name) != ToolResultLimits.DEFAULT)
        }
    }

    @Test
    fun `the session and history tools resolve to the sessions budget`() {
        for (name in listOf("history_search", "history_read", "session_goal", "minis-sessions-cli")) {
            assertEquals("$name rule", "sessions", ToolResultLimits.ruleFor(name))
            assertEquals(14_000, ToolResultLimits.charBudget(name))
        }
    }

    @Test
    fun `browser variants resolve to the browser budget`() {
        assertEquals("browser_use", ToolResultLimits.ruleFor("browser_headless"))
        assertEquals(20_000, ToolResultLimits.charBudget("browser_headless"))
        assertEquals("exact", ToolResultLimits.match("browser_use")?.source)
    }

    @Test
    fun `the grep and glob families resolve without breaking their legacy names`() {
        assertEquals("grep", ToolResultLimits.ruleFor("file_search"))
        assertEquals(12_000, ToolResultLimits.charBudget("file_search"))
        assertEquals("glob", ToolResultLimits.ruleFor("file_find"))
        assertEquals(8_000, ToolResultLimits.charBudget("file_find"))
        assertTrue(ToolResultLimits.charBudget("grep") < ToolResultLimits.charBudget("file_read"))
        assertTrue(ToolResultLimits.charBudget("glob") < ToolResultLimits.charBudget("file_read"))
    }

    @Test
    fun `an exact table key always wins over a family prefix`() {
        assertEquals("shell_execute", ToolResultLimits.ruleFor("shell_execute"))
        assertEquals("exact", ToolResultLimits.match("shell_execute")?.source)
        assertEquals(40_000, ToolResultLimits.charBudget("shell_execute"))
    }

    @Test
    fun `an unknown tool is explicitly reported as default`() {
        assertEquals("default", ToolResultLimits.ruleFor("some_future_tool"))
        assertEquals(ToolResultLimits.DEFAULT, ToolResultLimits.forTool("some_future_tool"))
        assertEquals(null, ToolResultLimits.match("some_future_tool"))
    }

    @Test
    fun `the ndjson line names the rule so a fallthrough cannot hide`() {
        val family = ToolResultLimits.line(7, "memory_write")
        assertTrue(family.contains("\"rule\":\"memory\""))
        assertTrue(family.contains("\"source\":\"family\""))
        assertTrue(family.contains("\"max_chars\":12000"))
        val fallback = ToolResultLimits.line(8, "some_future_tool")
        assertTrue(fallback.contains("\"rule\":\"default\""))
        assertTrue(fallback.contains("\"source\":\"default\""))
        for (l in listOf(family, fallback)) {
            assertTrue(l.startsWith("{"))
            assertTrue(l.endsWith("}"))
            assertFalse(l.contains("\n"))
        }
    }
}
