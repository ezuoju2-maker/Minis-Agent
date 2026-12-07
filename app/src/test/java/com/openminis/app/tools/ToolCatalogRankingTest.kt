package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCatalogRankingTest {

    @Test
    fun `filler words are removed from a natural-language query`() {
        assertEquals(listOf("extract", "pdf"), ToolCatalog.terms("how do i extract pdf"))
        assertEquals(listOf("pdf"), ToolCatalog.terms("a PDF, please"))
        assertTrue(ToolCatalog.terms("a").isEmpty())
        assertTrue(ToolCatalog.terms("  ").isEmpty())
    }

    @Test
    fun `a conversational query now resolves`() {
        val hits = ToolCatalog.search("how do i extract text from a pdf")
        assertTrue(hits.any { it.name == "shell_execute" })
    }

    @Test
    fun `a nonsense query is still a miss`() {
        assertTrue(ToolCatalog.search("zzzz nonexistent").isEmpty())
        assertTrue(ToolCatalog.search("zzzz not a capability").isEmpty())
    }

    @Test
    fun `name matches rank above tag-only matches`() {
        val ranked = ToolCatalog.searchRanked("shell_execute")
        assertEquals("shell_execute", ranked.first().entry.name)
    }

    @Test
    fun `ranking is descending and stable across calls`() {
        val a = ToolCatalog.searchRanked("tool", 20)
        val b = ToolCatalog.searchRanked("tool", 20)
        assertEquals(a.map { it.entry.name to it.score }, b.map { it.entry.name to it.score })
        assertTrue(a.zipWithNext().all { (x, y) -> x.score >= y.score })
    }

    @Test
    fun `limit and legacy search stay compatible`() {
        assertTrue(ToolCatalog.search("tool", 2).size <= 2)
        assertTrue(ToolCatalog.search("schedule reminder").any { it.name == "minis-scheduled" })
        assertTrue(ToolCatalog.search("extract pdf").isNotEmpty())
    }

    @Test
    fun `the tool_search result exposes tier and relevance`() {
        val r = ToolSearchTool.execute("""{"query":"schedule reminder"}""")
        assertTrue(r.success)
        assertTrue(r.output.contains("[tier="))
        assertTrue(r.output.contains("relevance="))
    }
}
