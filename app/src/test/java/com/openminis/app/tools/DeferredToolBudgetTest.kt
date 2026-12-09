package com.openminis.app.tools

import com.openminis.app.data.model.AgentToolDefinition
import com.openminis.app.data.model.AgentToolParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeferredToolBudgetTest {

    private fun def(name: String, descLen: Int = 120) = AgentToolDefinition(
        name = name,
        description = "x".repeat(descLen),
        parameters = mapOf("query" to AgentToolParam("string", "A search query")),
        required = listOf("tool_title"),
    )

    private fun catalogDefs() = listOf("tool_search", "mcp_call", "file_read", "repo_map", "memory_get", "file_write", "file_edit", "apply_patch", "shell_execute", "browser_use")
        .map { def(it, 400) }

    @Test
    fun `estimate grows with the definition`() {
        assertTrue(DeferredToolBudget.estimate(def("a", 20)) < DeferredToolBudget.estimate(def("a", 2000)))
        assertTrue(DeferredToolBudget.estimate(def("a", 20)) > 0)
    }

    @Test
    fun `a small schema share keeps every definition`() {
        val p = DeferredToolBudget.plan(catalogDefs(), window = 1_000_000)
        assertFalse(p.triggered)
        assertTrue(p.deferred.isEmpty())
        assertEquals(p.tools, p.visible.size)
        assertEquals(0, p.savedTokens)
        assertTrue(p.ratio < DeferredToolBudget.DEFAULT_THRESHOLD)
    }

    @Test
    fun `a large schema share triggers deferral`() {
        val p = DeferredToolBudget.plan(catalogDefs(), window = 8_000)
        assertTrue(p.triggered)
        assertTrue(p.deferred.isNotEmpty())
        assertTrue(p.savedTokens > 0)
        assertTrue(p.ratio > DeferredToolBudget.DEFAULT_THRESHOLD)
    }

    @Test
    fun `discovery tools always stay resident`() {
        val p = DeferredToolBudget.plan(catalogDefs(), window = 4_000)
        assertTrue("tool_search in visible", "tool_search" in p.visible)
        assertTrue("mcp_call in visible", "mcp_call" in p.visible)
        assertFalse("tool_search in deferred", "tool_search" in p.deferred)
    }

    @Test
    fun `AUTO tier tools are kept before ASK tier tools`() {
        val p = DeferredToolBudget.plan(catalogDefs(), window = 12_000)
        assertTrue(p.triggered)
        assertTrue("file_read (AUTO) should stay resident", "file_read" in p.visible)
        assertTrue("shell_execute (ASK) should be deferred first", "shell_execute" in p.deferred)
    }

    @Test
    fun `no definition is lost`() {
        val defs = catalogDefs()
        val p = DeferredToolBudget.plan(defs, window = 5_000)
        val all = (p.visible + p.deferred).toSet()
        assertEquals(defs.map { it.name }.toSet(), all)
        assertEquals(defs.size, p.visible.size + p.deferred.size)
    }

    @Test
    fun `planning is deterministic and the output is name sorted`() {
        val defs = catalogDefs()
        val a = DeferredToolBudget.plan(defs, 5_000)
        val b = DeferredToolBudget.plan(defs, 5_000)
        assertEquals(a, b)
        assertEquals(a.visible.sorted(), a.visible)
        assertEquals(a.deferred.sorted(), a.deferred)
    }

    @Test
    fun `a lower threshold defers more`() {
        val defs = catalogDefs()
        val loose = DeferredToolBudget.plan(defs, 8_000, threshold = 0.10)
        val tight = DeferredToolBudget.plan(defs, 8_000, threshold = 0.02)
        assertTrue(tight.deferredCount >= loose.deferredCount)
        assertTrue(tight.savedTokens >= loose.savedTokens)
    }

    @Test
    fun `saved tokens equal the estimate of the deferred tail`() {
        val defs = catalogDefs()
        val p = DeferredToolBudget.plan(defs, 5_000)
        val expected = defs.filter { it.name in p.deferred }.sumOf { DeferredToolBudget.estimate(it) }
        assertEquals(expected, p.savedTokens)
    }

    @Test
    fun `input list is not modified`() {
        val defs = catalogDefs()
        val before = defs.map { it.name }
        DeferredToolBudget.plan(defs, 4_000)
        assertEquals(before, defs.map { it.name })
    }

    @Test
    fun `line is one parseable NDJSON object`() {
        val p = DeferredToolBudget.plan(catalogDefs(), 8_000)
        val line = DeferredToolBudget.line(3, p)
        assertTrue(line.startsWith("{") && line.endsWith("}"))
        assertFalse(line.contains("\n"))
        val json = org.json.JSONObject(line)
        assertEquals(3, json.getInt("turn"))
        assertEquals(p.tools, json.getInt("tools"))
        assertEquals(p.triggered, json.getBoolean("triggered"))
        assertEquals(p.deferredCount, json.getInt("deferred"))
    }

    @Test
    fun `a non-positive window is rejected`() {
        try {
            DeferredToolBudget.plan(catalogDefs(), 0)
            org.junit.Assert.fail("window = 0 must be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message?.isNotBlank() == true)
        }
    }
}
