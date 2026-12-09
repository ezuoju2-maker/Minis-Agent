package com.openminis.app.tools

import com.openminis.app.ProductionSources
import org.junit.Assert.assertTrue
import org.junit.Test

/** Domain routing must stay on the real tool_search path, not only in unit tests. */
class ToolSearchWiringTest {

    private val search: String by lazy { ProductionSources.read("tools/ToolSearchTool.kt") }
    private val index: String by lazy { ProductionSources.read("tools/DomainToolIndex.kt") }
    private val catalog: String by lazy { ProductionSources.read("tools/ToolCatalog.kt") }

    @Test
    fun `tool_search appends a domain hint on hits and misses`() {
        val occurrences = search.windowed("DomainToolIndex.hintFor(query)".length)
            .count { it == "DomainToolIndex.hintFor(query)" }
        assertTrue("expected two call sites, got $occurrences", occurrences == 2)
        assertTrue(search.contains("if (hint.isNotEmpty()) append('\\n').append(hint)"))
    }

    @Test
    fun `the shipped index keeps its audit and two level lookup`() {
        assertTrue(index.contains("fun audit()"))
        assertTrue(index.contains("fun domains("))
        assertTrue(index.contains("fun search("))
        assertTrue(index.contains("fun hintFor("))
        assertTrue(index.contains("enum class Status") && index.contains("INDEX_ONLY"))
    }

    @Test
    fun `the existing shipped registry is still the source of tool names`() {
        assertTrue(catalog.contains("object ToolCatalog"))
        assertTrue(catalog.contains("val BUILT_IN"))
    }
}
