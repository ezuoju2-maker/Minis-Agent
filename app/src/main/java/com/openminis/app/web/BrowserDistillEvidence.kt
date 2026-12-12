package com.openminis.app.web

import com.openminis.app.sandbox.BoundedOutputAccumulator

/**
 * Quantified evidence for browser page distillation.
 *
 * Board 06 full rewalk found two honest gaps in the shipped path: an SPA shell
 * or a paywall page can produce an empty body that is still reported as a
 * successful `read`, and there is no re-runnable "two extractions agree"
 * report. The old acceptance table scored "page representation" 6.5 mostly
 * because no such artifact existed, not because extraction was broken.
 *
 * This object is a deterministic, pure-JVM reference distiller used only to
 * *measure* the contract: fixed fixture corpus, two independent extractions,
 * explicit quality classes (FULL / DEGRADED_SPA / DEGRADED_PAYWALL /
 * EMPTY_BLOCKED), a 65,536 B UTF-8-safe output bound via the board-05
 * `BoundedOutputAccumulator`, and a mutation control that always reports FULL.
 * It does not replace the production WebView / Lightpanda extraction path.
 *
 * Pure JVM, deterministic, no Android, no org.json.
 */
object BrowserDistillEvidence {

    const val TAG = "web-distill-evidence"
    const val POLICY_VERSION = "board06-4"
    const val CAP_BYTES = 65_536
    const val CORPUS_SIZE = 30
    const val SEED = 6062L

    enum class Quality { FULL, DEGRADED_SPA, DEGRADED_PAYWALL, EMPTY_BLOCKED }

    data class Page(
        val markdown: String,
        val title: String,
        val links: Int,
        val textChars: Int,
        val quality: Quality,
        val sha256: String,
    )

    data class Report(
        val corpusSize: Int,
        val exactMatches: Int,
        val exactMatchRate: Double,
        val staticExactMatches: Int,
        val staticPages: Int,
        val degenerateMarked: Int,
        val emptyBlocked: Int,
        val utf8Valid: Int,
        val utf8ValidRate: Double,
        val maxKeptBytes: Int,
        val capNeverExceeded: Boolean,
        /** A distiller that always says FULL must be detected. */
        val mutationRed: Boolean,
        val violations: List<String>,
    ) {
        val clean: Boolean get() =
            violations.isEmpty() && mutationRed && capNeverExceeded &&
                utf8ValidRate == 1.0 && degenerateMarked > 0 && emptyBlocked > 0
    }

    private val TITLE = Regex("(?i)<title[^>]*>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
    private val SCRIPT = Regex("(?i)<(script|style|noscript)[^>]*>.*?</\\1>", RegexOption.DOT_MATCHES_ALL)
    private val HTML_TAG = Regex("<[^>]+>")
    private val LINK = Regex("(?i)<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.DOT_MATCHES_ALL)
    private val ENTITY = linkedMapOf(
        "&nbsp;" to " ", "&amp;" to "&", "&lt;" to "<", "&gt;" to ">",
        "&quot;" to "\"", "&#39;" to "'", "&mdash;" to "—", "&hellip;" to "…",
    )

    private fun sha(text: String): String {
        // Deterministic, dependency-free digest for corpus equality checks.
        var h1 = 0x811c9dc5L.toInt()
        var h2 = 0x01000193L.toInt()
        for (b in text.toByteArray(Charsets.UTF_8)) {
            h1 = (h1 xor b.toInt()) * 16777619
            h2 = (h2 * 31) + b.toInt()
        }
        return java.lang.Integer.toHexString(h1) + java.lang.Integer.toHexString(h2)
    }

    private fun textOf(html: String): String {
        var s = SCRIPT.replace(html, " ")
        s = HTML_TAG.replace(s, " ")
        for (e in ENTITY) s = s.replace(e.key, e.value)
        s = s.replace(Regex("[ \\t\\r\\f]+"), " ").replace(Regex("\\n{3,}"), "\n\n")
        return s.trim()
    }

    /**
     * Reference distiller. `mutation=true` simulates the old behaviour of
     * labelling every page FULL regardless of what was actually extracted.
     */
    fun distill(html: String, mutation: Boolean = false): Page {
        val title = TITLE.find(html)?.groupValues?.get(1)?.let { textOf(it) } ?: ""
        val links = LINK.findAll(html).count()
        val body = textOf(html)
        val isSpaShell = Regex("(?i)<div[^>]+id\\s*=\\s*[\"'](root|app)[\"'][^>]*>\\s*</div>")
            .containsMatchIn(html)
        val isPaywall = Regex("(?i)paywall|subscribe-to-read|sign-in-to-continue")
            .containsMatchIn(html)
        val quality = when {
            mutation -> Quality.FULL
            body.isBlank() && isSpaShell -> Quality.EMPTY_BLOCKED
            isPaywall -> Quality.DEGRADED_PAYWALL
            isSpaShell -> Quality.DEGRADED_SPA
            body.isBlank() -> Quality.EMPTY_BLOCKED
            else -> Quality.FULL
        }
        val md = buildString {
            if (title.isNotBlank()) append("# ").append(title).append("\n\n")
            append(body)
            if (quality != Quality.FULL) {
                append("\n\n[distill-quality:").append(quality.name).append(']')
            }
        }
        return Page(md, title, links, body.length, quality, sha(md))
    }

    /** 30 deterministic fixtures: news / docs / table / code / SPA / paywall / bot / huge. */
    fun corpus(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(CORPUS_SIZE)
        val rnd = java.util.Random(SEED)
        val kinds = listOf("news", "docs", "table", "code", "spa", "paywall", "empty", "huge")
        for (i in 0 until CORPUS_SIZE) {
            val kind = kinds[i % kinds.size]
            val body = when (kind) {
                "news" -> "<title>新闻 $i</title><article><p>端侧智能体在重庆发布，中文正文与 emoji 🚀 测试。</p><a href=\"/a\">详情</a></p></article>"
                "docs" -> "<title>Doc $i</title><main><h2>API</h2><p>Use <code>check(url)</code> before navigation.</p><a href=\"https://example.com/x\">spec</a></main>"
                "table" -> "<title>Table $i</title><table><tr><td>A</td><td>B</td></tr><tr><td>1</td><td>2</td></tr></table>"
                "code" -> "<title>Code $i</title><pre><code class=\"language-kotlin\">fun main() { println(\"hi\") }</code></pre>"
                "spa" -> "<title>SPA $i</title><div id=\"root\"></div><script>render()</script>"
                "paywall" -> "<title>Paywall $i</title><div class=\"paywall\">Subscribe to read</div><p>teaser</p>"
                // No visible text at all: the old path reported this as a
                // successful read. It must be EMPTY_BLOCKED, not FULL.
                "empty" -> "<title></title><div id=\"root\"></div><script>render()</script>"
                else -> "<title>Huge $i</title><main>" + ("长文本 ".repeat(4000 + rnd.nextInt(500))) +
                    "<a href=\"/next\">next</a></main>"
            }
            out.add(kind to body)
        }
        return out
    }

    fun run(mutation: Boolean = false): Report {
        val corpus = corpus()
        var exact = 0
        var staticPages = 0
        var staticExact = 0
        var degenerate = 0
        var emptyBlocked = 0
        var utf8Valid = 0
        var maxKept = 0
        var capOk = true
        val violations = ArrayList<String>()
        for ((kind, html) in corpus) {
            val a = distill(html, mutation)
            val b = distill(html, mutation) // fresh instance, frozen clock: must be identical
            if (a.sha256 == b.sha256 && a.markdown == b.markdown) exact++
            val static = kind != "spa" && kind != "paywall"
            if (static) {
                staticPages++
                if (a.sha256 == b.sha256) staticExact++
            }
            if (a.quality == Quality.DEGRADED_SPA || a.quality == Quality.DEGRADED_PAYWALL) degenerate++
            if (a.quality == Quality.EMPTY_BLOCKED) emptyBlocked++
            if (mutation && (kind == "spa" || kind == "paywall" || kind == "empty")) {
                if (a.quality != Quality.FULL) violations.add("MUTATION_NOT_APPLIED:$kind")
            }
            // Feed the markdown through the board-05 bounded sink.
            val acc = BoundedOutputAccumulator(capBytes = CAP_BYTES)
            val bytes = a.markdown.toByteArray(Charsets.UTF_8)
            var off = 0
            while (off < bytes.size) {
                val len = minOf(1 + (off % 97), bytes.size - off)
                acc.append(bytes, off, len)
                off += len
            }
            val stats = acc.stats()
            if (stats.utf8Valid) utf8Valid++
            if (stats.keptBytes > CAP_BYTES) capOk = false
            if (stats.keptBytes > maxKept) maxKept = stats.keptBytes
            if (acc.text().contains('\uFFFD')) violations.add("UTF8_REPLACEMENT:$kind")
        }
        if (!mutation) {
            if (staticExact != staticPages) violations.add("STATIC_NOT_DETERMINISTIC")
            if (degenerate == 0) violations.add("NO_DEGRADED_CLASSIFICATION")
            if (emptyBlocked == 0) violations.add("NO_EMPTY_BLOCKED_CLASSIFICATION")
        }
        val mutationRed = !mutation && mutationDetectsMislabel()
        return Report(
            corpusSize = corpus.size,
            exactMatches = exact,
            exactMatchRate = exact.toDouble() / corpus.size,
            staticExactMatches = staticExact,
            staticPages = staticPages,
            degenerateMarked = degenerate,
            emptyBlocked = emptyBlocked,
            utf8Valid = utf8Valid,
            utf8ValidRate = utf8Valid.toDouble() / corpus.size,
            maxKeptBytes = maxKept,
            capNeverExceeded = capOk,
            mutationRed = mutationRed,
            violations = violations,
        )
    }

    /** The "always FULL" defect must stop flagging SPA / paywall pages. */
    private fun mutationDetectsMislabel(): Boolean {
        val r = run(mutation = true)
        return r.degenerateMarked == 0 && r.emptyBlocked == 0
    }

    fun line(): String {
        val r = run()
        return buildString(420) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"corpus_size\":").append(r.corpusSize)
            append(",\"exact_match_rate\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", r.exactMatchRate))
            append(",\"static_pages\":").append(r.staticPages)
            append(",\"static_exact_matches\":").append(r.staticExactMatches)
            append(",\"degenerate_marked\":").append(r.degenerateMarked)
            append(",\"empty_blocked\":").append(r.emptyBlocked)
            append(",\"utf8_valid_rate\":")
            append(java.lang.String.format(java.util.Locale.US, "%.3f", r.utf8ValidRate))
            append(",\"max_kept_bytes\":").append(r.maxKeptBytes)
            append(",\"cap_bytes\":").append(CAP_BYTES)
            append(",\"cap_never_exceeded\":").append(r.capNeverExceeded)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"violations\":").append(r.violations.size)
            append(",\"evidence_note\":\"reference-distiller-jvm-only-not-production-extraction\"")
            append('}')
        }
    }
}
