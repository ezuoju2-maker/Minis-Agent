package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainToolIndexTest {

    @Test
    fun `the domain catalogue passes every static audit rule`() {
        val a = DomainToolIndex.audit()
        assertTrue("audit problems: ${a.problems}", a.clean)
        assertEquals(24, a.entries)
        assertEquals(17, a.domains)
        assertEquals(7, a.wired)
        assertEquals(17, a.indexOnly)
        assertEquals(18, a.offline)
    }

    @Test
    fun `every row carries the eleven required fields plus a real schema hash`() {
        for (row in DomainToolIndex.ENTRIES) {
            assertTrue(row.name, Regex("^[a-z][a-z0-9_]{2,47}$").matches(row.name))
            assertTrue(row.name, row.description.length in 40..240)
            assertTrue(row.name, row.inputSchema.contains("additionalProperties=false"))
            assertTrue(row.name, row.version.isNotBlank())
            assertTrue(row.name, row.capabilities.isNotEmpty())
            assertTrue(row.name, row.timeoutMs in 1..30_000)
            assertTrue(row.name, row.maxOutputBytes in 1..4096)
            assertTrue(row.name, Regex("^[0-9a-f]{64}$").matches(row.schemaSha256))
            if (row.status == DomainToolIndex.Status.WIRED) {
                assertTrue(row.name, row.primaryTool.isNotEmpty())
            } else {
                assertTrue(row.name, row.shellFallback.isNotEmpty())
            }
            if (row.backend == DomainToolIndex.Backend.EXTERNAL) {
                assertFalse(row.name, row.offline)
            }
        }
    }

    @Test
    fun `read is never BLOCK and destructive is never SAFE`() {
        for (row in DomainToolIndex.ENTRIES) {
            assertFalse(row.name, row.sideEffect == DomainToolIndex.SideEffect.READ &&
                row.risk == DomainToolIndex.Risk.BLOCK)
            assertFalse(row.name, row.sideEffect == DomainToolIndex.SideEffect.DESTRUCTIVE &&
                row.risk == DomainToolIndex.Risk.SAFE)
        }
    }

    @Test
    fun `entries are name ordered and unique`() {
        val names = DomainToolIndex.ENTRIES.map { it.name }
        assertEquals(names.sorted(), names)
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun `schema hash is reproducible and changes with the schema`() {
        val row = DomainToolIndex.ENTRIES.first()
        assertEquals(row.schemaSha256, DomainToolIndex.sha256(row.canonical()))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            DomainToolIndex.sha256("abc"),
        )
        assertTrue(row.schemaSha256 != DomainToolIndex.sha256(row.canonical() + "x"))
    }

    @Test
    fun `first level resolves natural language to a domain`() {
        assertTrue(DomainToolIndex.domains("extract text from a pdf").contains(DomainToolIndex.Domain.PDF_DOCUMENT))
        assertTrue(DomainToolIndex.domains("transcribe voice audio").contains(DomainToolIndex.Domain.SPEECH_TO_TEXT))
        assertTrue(DomainToolIndex.domains("query a csv table").contains(DomainToolIndex.Domain.DATA_TABLE))
        assertTrue(DomainToolIndex.domains("zzzz unknown domain").isEmpty())
        assertTrue(DomainToolIndex.domains("a").isEmpty())
    }

    @Test
    fun `second level search is deterministic and obeys the limit`() {
        val a = DomainToolIndex.search("pdf", 5)
        val b = DomainToolIndex.search("pdf", 5)
        assertEquals(a.map { it.entry.name to it.score }, b.map { it.entry.name to it.score })
        assertTrue(a.isNotEmpty())
        assertTrue(a.size <= 5)
        assertTrue(DomainToolIndex.search("pdf", 1).size == 1)
        assertTrue(DomainToolIndex.search("zzzz no such thing").isEmpty())
    }

    @Test
    fun `search ranks an exact name above a tag mention`() {
        val hits = DomainToolIndex.search("sqlite", 5)
        assertEquals("sqlite_readonly_query", hits.first().entry.name)
    }

    @Test
    fun `a wired row recommends a callable tool`() {
        val hint = DomainToolIndex.hintFor("apply a code patch hunk")
        assertTrue(hint.startsWith("Domain hint: "))
        assertTrue(hint.contains("call apply_patch") || hint.contains("call repo_map") ||
            hint.contains("call github") || hint.contains("call read_image") ||
            hint.contains("call browser_") || hint.contains("call minis-scheduled"))
        assertTrue(hint.length <= 220)
    }

    @Test
    fun `an index only row recommends an explicit shell fallback`() {
        val hint = DomainToolIndex.hintFor("extract text from pdf page")
        assertTrue(hint, hint.contains("pdf_document") || hint.contains("pdf_page_extract"))
        assertTrue(hint, hint.contains("shell fallback:"))
    }

    @Test
    fun `a no match query produces no hint`() {
        assertEquals("", DomainToolIndex.hintFor("zzzz not a capability"))
    }

    @Test
    fun `jsonl export is one canonical line per row`() {
        val lines = DomainToolIndex.toJsonl().trimEnd().lines()
        assertEquals(24, lines.size)
        assertEquals(DomainToolIndex.ENTRIES.map { it.canonical() }, lines)
        lines.forEach { assertFalse(it.contains("\n")) }
    }

    @Test
    fun `the wired tool names exist in the shipped registry`() {
        for (row in DomainToolIndex.ENTRIES.filter { it.status == DomainToolIndex.Status.WIRED }) {
            assertTrue(
                "wired domain tool ${row.name} points at ${row.primaryTool} which is not registered",
                ToolCatalog.findUnregistered(listOf(row.primaryTool)).isEmpty(),
            )
        }
    }
}
