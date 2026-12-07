package com.openminis.app.data.repository

import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The model-facing `memory_get` path. Files are written directly (no
 * writeMemory) so the test stays free of Android Log calls and exercises only
 * the retrieval routing.
 */
class MemoryRepositoryRetrievalTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun repo(): MemoryRepository = MemoryRepository(File(tmp.root, "memory"))

    private fun write(name: String, content: String) {
        val dir = File(tmp.root, "memory")
        dir.mkdirs()
        File(dir, name).apply { setLastModified(System.currentTimeMillis()) }.writeText(content)
    }

    @Test
    fun `recall ranks the best entry first instead of the newest filename`() {
        // Old file has the exact phrase (phrase boost); new file has the same
        // tokens scattered. The pre-change implementation visited files in
        // reverse-name order, so the new file would have been emitted first.
        write("2026-12-05.md",
            "<!-- 2026-12-05 10:00:00 -->\n## Prefs\nUser prefers dark theme in the editor\n")
        write("2026-12-07.md",
            "<!-- 2026-12-07 10:00:00 -->\n## Notes\nTheme is dark today\n")
        val out = repo().getMemory("dark theme", "daily")
        assertTrue(out.contains("[memory_get]"))
        assertTrue(out.contains("score "))
        assertTrue(out.contains("rel "))
        assertTrue(out.contains("rec "))
        assertTrue(out.contains("imp "))
        assertTrue("expected the better-ranked older entry first, got:\n$out",
            out.indexOf("[2026-12-05.md]") < out.indexOf("[2026-12-07.md]") ||
            !out.contains("[2026-12-07.md]"))
    }

    @Test
    fun `GLOBAL entries are searchable only in all scope and carry higher importance`() {
        write("GLOBAL.md", "Always prefer dark theme in every project")
        write("2026-12-07.md", "<!-- 2026-12-07 10:00:00 -->\n## Note\ndark theme draft\n")
        val all = repo().getMemory("dark theme", "all")
        assertTrue(all.contains("[GLOBAL.md]"))
        assertTrue(all.contains("global"))
        assertTrue(all.contains("imp 0.90"))
        val daily = repo().getMemory("dark theme", "daily")
        assertTrue(!daily.contains("[GLOBAL.md]"))
    }

    @Test
    fun `a blank query is a ranked dump not an arbitrary head slice`() {
        write("2026-12-06.md", "<!-- 2026-12-06 10:00:00 -->\n## A\nfirst note\n")
        write("2026-12-07.md", "<!-- 2026-12-07 10:00:00 -->\n## B\nsecond note\n")
        val out = repo().getMemory("", "daily")
        assertTrue(out.contains("[memory_get]"))
        assertTrue(out.contains("blank query"))
        assertTrue(out.contains("first note"))
        assertTrue(out.contains("second note"))
    }

    @Test
    fun `a miss says so and lists the keywords`() {
        write("2026-12-07.md", "<!-- 2026-12-07 10:00:00 -->\n## A\ndark theme\n")
        val out = repo().getMemory("zzzznotpresent", "all")
        assertTrue(out.contains("No matches found for keywords"))
        assertTrue(out.contains("zzzznotpresent"))
    }

    @Test
    fun `an unknown timestamp falls back to the file time`() {
        write("2026-12-07.md", "<!-- not-a-date -->\n## A\ndark theme note\n")
        val out = repo().getMemory("dark theme", "daily")
        assertTrue(out.contains("dark theme note"))
        assertTrue(out.contains("rec "))
    }

    @Test
    fun `the byte cap still emits a clipped first hit and a truncation note`() {
        val big = "dark theme " + "x".repeat(40_000)
        write("2026-12-07.md", "<!-- 2026-12-07 10:00:00 -->\n## Big\n$big\n")
        val out = repo().getMemory("dark theme", "daily")
        assertTrue(out.contains("dark theme"))
        assertTrue("expected a truncation note, got ${out.take(200)}", out.contains("Truncated"))
    }

    @Test
    fun `no memory files is reported cleanly`() {
        val out = repo().getMemory("anything", "all")
        assertTrue(out.contains("No memory files found"))
    }
}
