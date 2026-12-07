package com.openminis.app.memory.retrieval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRetrievalTest {

    private val now = 1_760_000_000_000L
    private val day = 86_400_000L

    private fun doc(id: String, text: String, ageDays: Long = 0, global: Boolean = false) =
        MemoryRetrieval.Doc(
            id = id, label = id.substringBefore('#'), text = text,
            updatedAtMs = now - ageDays * day,
            importance = if (global) MemoryRetrieval.GLOBAL_IMPORTANCE else MemoryRetrieval.DAILY_IMPORTANCE,
            global = global,
        )

    @Test
    fun `a daily log is split into timestamped entries`() {
        val text = "<!-- 2026-12-07 10:30:00 -->\n## Prefs\ndark theme\n\n" +
            "<!-- 2026-12-07 11:00:00 -->\n## Notes\nDocker deploy\n"
        val parts = MemoryRetrieval.splitEntries("2026-12-07.md", text, now)
        assertEquals(2, parts.size)
        assertEquals("2026-12-07.md#0", parts[0].id)
        assertTrue(parts[0].text.contains("dark theme"))
        assertTrue(parts[1].text.contains("Docker deploy"))
        assertTrue(parts[1].updatedAtMs > parts[0].updatedAtMs)
    }

    @Test
    fun `a file without markers is one doc and GLOBAL carries higher importance`() {
        val parts = MemoryRetrieval.splitEntries("GLOBAL.md", "always use Kotlin", now, global = true)
        assertEquals(1, parts.size)
        assertTrue(parts[0].global)
        assertEquals(MemoryRetrieval.GLOBAL_IMPORTANCE, parts[0].importance, 0.0001)
        assertEquals(MemoryRetrieval.DAILY_IMPORTANCE,
            MemoryRetrieval.splitEntries("2026-12-07.md", "plain text", now).single().importance, 0.0001)
    }

    @Test
    fun `blank or marker-only content produces no docs`() {
        assertTrue(MemoryRetrieval.splitEntries("a.md", "   ", now).isEmpty())
    }

    @Test
    fun `relevance is IDF weighted and an exact phrase adds a boost`() {
        val docs = listOf(
            doc("a#0", "User prefers dark theme in the editor"),
            doc("b#0", "Theme is dark today but unrelated otherwise"),
            doc("c#0", "服务部署在阿里云，使用容器编排"),
        )
        val exact = MemoryRetrieval.relevance("dark theme", docs[0], docs)
        val split = MemoryRetrieval.relevance("dark theme", docs[1], docs)
        val none = MemoryRetrieval.relevance("dark theme", docs[2], docs)
        assertTrue(exact > split)
        assertEquals(0.0, none, 0.0001)
    }

    @Test
    fun `chinese queries match through tokens and bigrams`() {
        val docs = listOf(
            doc("a#0", "用户偏好深色主题，界面字号调大"),
            doc("b#0", "项目部署在阿里云服务器上"),
        )
        assertTrue(MemoryRetrieval.relevance("深色主题", docs[0], docs) >
            MemoryRetrieval.relevance("深色主题", docs[1], docs))
    }

    @Test
    fun `recency decays with a 30 day half life`() {
        assertEquals(1.0, MemoryRetrieval.recency(now, now), 0.0001)
        assertEquals(0.5, MemoryRetrieval.recency(now - 30 * day, now), 0.0001)
        assertEquals(0.25, MemoryRetrieval.recency(now - 60 * day, now), 0.0001)
        assertEquals(1.0, MemoryRetrieval.recency(now + day, now), 0.0001)
        assertEquals(0.5, MemoryRetrieval.recency(0L, now), 0.0001)
    }

    @Test
    fun `rank is stable and deterministic`() {
        val docs = listOf(
            doc("b#0", "dark theme mode", 1),
            doc("a#0", "dark theme preference", 0),
            doc("c#0", "unrelated deployment", 2),
        )
        val a = MemoryRetrieval.rank("dark theme", docs, now)
        val b = MemoryRetrieval.rank("dark theme", docs, now)
        assertEquals(a.map { it.doc.id }, b.map { it.doc.id })
        assertTrue(a.zipWithNext().all { (x, y) -> x.score >= y.score })
    }

    @Test
    fun `a blank query ranks everything by recency and importance`() {
        val docs = listOf(
            doc("daily#0", "old note", 60),
            doc("GLOBAL#0", "global note", 60, global = true),
            doc("new#0", "fresh note", 0),
        )
        val ranked = MemoryRetrieval.rank("", docs, now, requireRelevance = false)
        assertEquals(3, ranked.size)
        assertTrue(ranked.all { it.relevance == 0.0 })
        assertEquals("new#0", ranked.first().doc.id)
        assertTrue(ranked.indexOfFirst { it.doc.id == "GLOBAL#0" } <
            ranked.indexOfFirst { it.doc.id == "daily#0" })
    }

    @Test
    fun `equal relevance lets importance decide`() {
        val docs = listOf(
            doc("daily#0", "alpha note", 0),
            doc("GLOBAL#0", "alpha note", 0, global = true),
        )
        val ranked = MemoryRetrieval.rank("alpha", docs, now)
        assertEquals("GLOBAL#0", ranked.first().doc.id)
    }

    @Test
    fun `a query with no lexical overlap is filtered out`() {
        val docs = listOf(doc("a#0", "dark theme"), doc("b#0", "docker deploy"))
        assertEquals(1, MemoryRetrieval.rank("dark theme", docs, now).size)
        assertEquals("a#0", MemoryRetrieval.rank("dark theme", docs, now).single().doc.id)
    }

    @Test
    fun `the provenance line is single line parseable json`() {
        val d = doc("a#0", "dark theme")
        val s = MemoryRetrieval.score("dark theme", d, listOf(d), now)
        val line = MemoryRetrieval.line("dark theme", s)
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"id\":\"a#0\""))
        assertTrue(line.contains("\"relevance\":"))
        assertTrue(line.contains("\"recency\":"))
        assertTrue(line.contains("\"importance\":"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `the golden evaluator reports recall and mrr`() {
        val docs = listOf(
            doc("mem-dark-theme#0", "用户偏好深色主题，界面字号偏大"),
            doc("mem-deploy#0", "服务部署在阿里云，使用 Docker 与 Nginx"),
            doc("mem-review#0", "每周三下午三点技术评审会，会议室在三楼"),
            doc("mem-voice#0", "语音输入走讯飞接口，失败重试三次后降级"),
            doc("mem-backup#0", "备份到 WebDAV，每天凌晨两点自动执行"),
        )
        val golden = listOf(
            "深色主题" to "mem-dark-theme#0",
            "Docker 部署" to "mem-deploy#0",
            "技术评审会 三楼" to "mem-review#0",
            "讯飞 重试" to "mem-voice#0",
            "WebDAV 备份" to "mem-backup#0",
        )
        val eval = MemoryRetrieval.evaluate(golden, docs, now, k = 3)
        assertEquals(5, eval.cases)
        assertEquals(5, eval.hits)
        assertEquals(1.0, eval.recallAtK, 0.0001)
        assertTrue("mrr=${eval.mrr}", eval.mrr >= 0.9)
        assertEquals(1, eval.rankOf("深色主题"))
        assertEquals(3, eval.k)
    }

    @Test
    fun `a missed golden case is reported as rank zero`() {
        val docs = listOf(doc("a#0", "dark theme"))
        val eval = MemoryRetrieval.evaluate(listOf("nonexistent" to "a#0"), docs, now)
        assertEquals(0, eval.hits)
        assertEquals(0.0, eval.recallAtK, 0.0001)
        assertEquals(0, eval.rankOf("nonexistent"))
    }

    @Test
    fun `weights must be non negative and non zero`() {
        try {
            MemoryRetrieval.Weights(relevance = -1.0)
            org.junit.Assert.fail("negative weight should be rejected")
        } catch (_: IllegalArgumentException) { }
        try {
            MemoryRetrieval.Weights(0.0, 0.0, 0.0)
            org.junit.Assert.fail("all-zero weights should be rejected")
        } catch (_: IllegalArgumentException) { }
    }
}
