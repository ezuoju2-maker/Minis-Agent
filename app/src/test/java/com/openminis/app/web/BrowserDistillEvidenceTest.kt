package com.openminis.app.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserDistillEvidenceTest {

    @Test
    fun `the 30 page corpus report is clean`() {
        val r = BrowserDistillEvidence.run()
        assertEquals(BrowserDistillEvidence.CORPUS_SIZE, r.corpusSize)
        assertEquals(1.0, r.exactMatchRate, 0.0)
        assertEquals(r.staticPages, r.staticExactMatches)
        assertTrue(r.degenerateMarked > 0)
        assertTrue(r.emptyBlocked > 0)
        assertEquals(1.0, r.utf8ValidRate, 0.0)
        assertTrue(r.capNeverExceeded)
        assertTrue(r.mutationRed)
        assertTrue("violations: ${r.violations}", r.violations.isEmpty())
        assertTrue(r.clean)
    }

    @Test
    fun `an SPA shell is DEGRADED not FULL`() {
        val p = BrowserDistillEvidence.distill(
            "<title>SPA</title><div id=\"root\"></div><script>render()</script>",
        )
        assertEquals(BrowserDistillEvidence.Quality.DEGRADED_SPA, p.quality)
        assertTrue(p.markdown.contains("distill-quality"))
    }

    @Test
    fun `a page with no visible text is EMPTY_BLOCKED not a successful read`() {
        val p = BrowserDistillEvidence.distill(
            "<title></title><div id=\"root\"></div><script>render()</script>",
        )
        assertEquals(BrowserDistillEvidence.Quality.EMPTY_BLOCKED, p.quality)
        assertFalse(p.markdown.contains("distill-quality:FULL"))
    }

    @Test
    fun `a paywall page is DEGRADED`() {
        val p = BrowserDistillEvidence.distill(
            "<title>P</title><div class=\"paywall\">Subscribe to read</div>",
        )
        assertEquals(BrowserDistillEvidence.Quality.DEGRADED_PAYWALL, p.quality)
    }

    @Test
    fun `two fresh extractions of the same page are byte identical`() {
        for ((_, html) in BrowserDistillEvidence.corpus()) {
            val a = BrowserDistillEvidence.distill(html)
            val b = BrowserDistillEvidence.distill(html)
            assertEquals(a.sha256, b.sha256)
            assertEquals(a.markdown, b.markdown)
            assertEquals(a.quality, b.quality)
        }
    }

    @Test
    fun `always FULL mutation stops flagging degenerate pages`() {
        val r = BrowserDistillEvidence.run(mutation = true)
        assertEquals(0, r.degenerateMarked)
        assertEquals(0, r.emptyBlocked)
        assertFalse(r.mutationRed)
        assertFalse(r.clean)
    }

    @Test
    fun `the huge page stays within the 65536 byte cap and stays valid UTF-8`() {
        val html = "<title>Huge</title><main>" + "中文🚀 ".repeat(30_000) + "</main>"
        val p = BrowserDistillEvidence.distill(html)
        val acc = com.openminis.app.sandbox.BoundedOutputAccumulator(
            capBytes = BrowserDistillEvidence.CAP_BYTES,
        )
        val bytes = p.markdown.toByteArray(Charsets.UTF_8)
        acc.append(bytes)
        val stats = acc.stats()
        assertTrue(stats.truncated)
        assertTrue(stats.utf8Valid)
        assertTrue(stats.keptBytes <= BrowserDistillEvidence.CAP_BYTES)
        assertFalse(acc.text().contains('\uFFFD'))
    }

    @Test
    fun `the startup line reports the corpus and the mutation control`() {
        val line = BrowserDistillEvidence.line()
        assertTrue(line.startsWith("{\"event\":\"web-distill-evidence\""))
        assertTrue(line.contains("\"corpus_size\":30"))
        assertTrue(line.contains("\"exact_match_rate\":1.000"))
        assertTrue(line.contains("\"cap_bytes\":65536"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"violations\":0"))
        assertTrue(line.contains("reference-distiller-jvm-only-not-production-extraction"))
        assertTrue(line.length < 700)
    }
}
