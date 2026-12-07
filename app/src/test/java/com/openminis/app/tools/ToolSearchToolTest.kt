package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSearchToolTest {

    @Test
    fun `the definition is registered under its own name`() {
        val d = ToolSearchTool.definition()
        assertEquals("tool_search", d.name)
        assertTrue(d.parameters.containsKey("query"))
        assertEquals(listOf("tool_title", "query"), d.required)
    }

    @Test
    fun `a query returns named capabilities`() {
        val r = ToolSearchTool.execute("""{"tool_title":"Find a tool","query":"schedule reminder"}""")
        assertTrue(r.success)
        assertTrue(r.output.contains("matching"))
        assertTrue(r.output.contains("minis-scheduled"))
        assertEquals("Find a tool", r.toolTitle)
    }

    @Test
    fun `a miss still hands back the full index`() {
        val r = ToolSearchTool.execute("""{"query":"zzzz not a capability"}""")
        assertTrue(r.success)
        assertTrue(r.output.contains("No built-in capability matched"))
        assertTrue(r.output.contains("Capability index"))
        assertTrue(r.output.contains("shell_execute"))
    }

    @Test
    fun `an empty query is an error`() {
        val r = ToolSearchTool.execute("""{"query":"  "}""")
        assertFalse(r.success)
        assertTrue(r.output.contains("query is required"))
    }

    @Test
    fun `malformed json is handled`() {
        val r = ToolSearchTool.execute("not-json")
        assertFalse(r.success)
        assertEquals("Find a capability", r.toolTitle)
    }

    @Test
    fun `limit is honoured`() {
        val r = ToolSearchTool.execute("""{"query":"tool","limit":1}""")
        assertTrue(r.success)
        val bullets = r.output.lines().count { it.startsWith("- ") }
        assertTrue("expected one bullet, got $bullets", bullets <= 1)
    }

    @Test
    fun `the tool is in the shipped registry`() {
        assertTrue(ToolCatalog.findUnregistered(listOf("tool_search")).isEmpty())
        assertEquals(ToolCatalog.Category.META, ToolCatalog.entry("tool_search")?.category)
    }
}
