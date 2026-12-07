package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCatalogTest {

    private fun actualNames(): Set<String> {
        val out = LinkedHashSet<String>()
        for (skills in listOf(false, true)) {
            for (helper in listOf(false, true)) {
                for (browser in listOf(false, true)) {
                    for (vision in listOf(false, true)) {
                        for (userAsk in listOf(false, true)) {
                            AgentTools.makeAgentTools(
                                supportsImageInput = vision,
                                visionGroupConfigured = vision,
                                memoryEnabled = true,
                                isHelper = helper,
                                delegateEnabled = true,
                                browserEnabled = browser,
                                userAskExposed = userAsk,
                                skillsAvailable = skills,
                            ).forEach { out.add(it.name) }
                        }
                    }
                }
            }
        }
        return out
    }

    @Test
    fun `every shipped tool is registered`() {
        val missing = ToolCatalog.findUnregistered(actualNames())
        assertTrue("unregistered tools: $missing", missing.isEmpty())
    }

    @Test
    fun `mcp runtime tools are covered by the gateway`() {
        assertEquals(
            emptyList<String>(),
            ToolCatalog.findUnregistered(listOf("mcp__notion__search", "mcp_call")),
        )
        assertNotNull(ToolCatalog.entry("mcp_call"))
    }

    @Test
    fun `no duplicate registrations`() {
        assertEquals(ToolCatalog.BUILT_IN.size, ToolCatalog.BUILT_IN.map { it.name }.toSet().size)
    }

    @Test
    fun `every entry has a description and a tier`() {
        for (e in ToolCatalog.BUILT_IN) {
            assertTrue(e.name, e.summary.length > 12)
            assertTrue(e.name, e.tags.isNotBlank())
            assertNotNull(e.risk)
        }
    }

    @Test
    fun `the registry covers the main capability domains`() {
        val covered = ToolCatalog.categoriesCovered()
        for (c in listOf(
            ToolCatalog.Category.FILE, ToolCatalog.Category.SHELL, ToolCatalog.Category.BROWSER,
            ToolCatalog.Category.MEMORY, ToolCatalog.Category.SKILL, ToolCatalog.Category.MCP,
            ToolCatalog.Category.AGENT, ToolCatalog.Category.TASK, ToolCatalog.Category.DIAG,
            ToolCatalog.Category.CONFIG, ToolCatalog.Category.VISION, ToolCatalog.Category.DEVICE,
            ToolCatalog.Category.META,
        )) {
            assertTrue("missing category $c", covered.contains(c))
        }
    }

    @Test
    fun `search matches across domains and requires all terms`() {
        val hits = ToolCatalog.search("pdf")
        assertTrue(hits.any { it.name == "minis-sandbox" } || hits.any { it.name == "shell_execute" })
        assertTrue(ToolCatalog.search("extract pdf").isNotEmpty())
        assertTrue(ToolCatalog.search("zzzz nonexistent").isEmpty())
    }

    @Test
    fun `search respects the limit`() {
        val all = ToolCatalog.search("tool", 20)
        assertTrue(all.size <= 20)
        assertTrue(ToolCatalog.search("tool", 2).size <= 2)
    }

    @Test
    fun `a blank query returns nothing`() {
        assertTrue(ToolCatalog.search("  ").isEmpty())
        assertTrue(ToolCatalog.search("a").isEmpty())
    }

    @Test
    fun `the index is compact and stable`() {
        val a = ToolCatalog.promptIndex()
        assertEquals(a, ToolCatalog.promptIndex())
        assertTrue(a.length < 3000)
        assertTrue(a.contains("Capability index"))
        assertTrue(a.contains("shell_execute"))
    }

    @Test
    fun `ndjson reports counts`() {
        val line = ToolCatalog.ndjson()
        assertTrue(line.contains("\"tools\""))
        assertTrue(line.contains("\"categories\""))
        assertFalse(line.contains("\n"))
    }
}
