package com.openminis.app.memory.retrieval

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * One scoring model for every memory recall path.
 *
 * Before this, recall quality depended on which door the model happened to use:
 * `memory_get` on daily logs was a strict AND of keywords inside a ±2-line window,
 * with no ranking at all (files were visited in reverse-name order, first match
 * wins, output capped by arrival). Structured facts had their own confidence,
 * occurrence and half-life decay. Two vocabularies, no way to say which recall
 * was better, and no golden set to catch a regression.
 *
 * Generative Agents (Park et al.) gives the shared vocabulary: recency,
 * relevance, importance. This object implements it as one pure-JVM scorer over
 * memory *entries* (not whole files), with an IDF-weighted lexical coverage for
 * relevance (IDF-weighted coverage plus an exact-phrase bonus), exponential
 * half-life decay for recency, and a caller-supplied importance. It also ships a tiny golden-set evaluator so a retrieval change
 * can be measured (recall@k / MRR) instead of argued about.
 *
 * What this is not: the relevance signal is lexical (tokens + CJK bigrams), not
 * a semantic embedding. "remote work" will not match "distributed workforce"
 * here. An embedding model is deliberately not bundled into an on-device app;
 * the missing semantic leg is documented in docs/context-engineering.md.
 *
 * Pure JVM: no Android, no org.json. Stable ordering keeps per-query recall out
 * of the cached prefix by construction (results are appended after stable text).
 */
object MemoryRetrieval {

    const val TAG = "memory-retrieval"
    const val DEFAULT_HALF_LIFE_DAYS = 30.0
    const val GLOBAL_IMPORTANCE = 0.9
    const val DAILY_IMPORTANCE = 0.5
    const val COVERAGE_WEIGHT = 0.85

    data class Doc(
        val id: String,
        val label: String,
        val text: String,
        val updatedAtMs: Long,
        val importance: Double = DAILY_IMPORTANCE,
        val global: Boolean = false,
    )

    data class Weights(
        val relevance: Double = 0.62,
        val recency: Double = 0.23,
        val importance: Double = 0.15,
    ) {
        init {
            require(relevance >= 0.0 && recency >= 0.0 && importance >= 0.0)
            require(relevance + recency + importance > 0.0)
        }
    }

    data class Scored(
        val doc: Doc,
        val score: Double,
        val relevance: Double,
        val recency: Double,
        val importance: Double,
    )

    data class Eval(
        val k: Int,
        val cases: Int,
        val hits: Int,
        val recallAtK: Double,
        val mrr: Double,
        val perCase: List<Triple<String, String, Int>>,
    ) {
        /** Rank of the expected id (0 = not found in top-k), for CI assertions. */
        fun rankOf(query: String): Int = perCase.firstOrNull { it.first == query }?.third ?: 0
    }

    private val ENTRY_MARKER = Regex("""<!--\s*(\d{4}-\d{2}-\d{2}[^>]*)-->\s*\n?""")

    /** Precomputed once per rank() call; a shared SimpleDateFormat would not be thread-safe. */
    private fun buildIndex(docs: List<Doc>): LexIndex {
        val terms = docs.associate { it.id to MemoryTokens.of(it.text).toSet() }
        val flat = docs.associate { it.id to it.text.lowercase(Locale.US) }
        val df = HashMap<String, Int>()
        for (ts in terms.values) for (t in ts) df[t] = (df[t] ?: 0) + 1
        return LexIndex(terms, flat, df, docs.size.toDouble().coerceAtLeast(1.0))
    }

    /**
     * A daily log is a stack of timestamped entries; a whole file is too coarse
     * a retrieval unit. Fall back to one doc for files without markers (GLOBAL.md).
     */
    fun splitEntries(label: String, content: String, fileMs: Long, global: Boolean = false): List<Doc> {
        if (content.isBlank()) return emptyList()
        val imp = if (global) GLOBAL_IMPORTANCE else DAILY_IMPORTANCE
        val matches = ENTRY_MARKER.findAll(content).toList()
        if (matches.isEmpty()) {
            return listOf(Doc("$label#0", label, content.trim(), fileMs, imp, global))
        }
        val out = ArrayList<Doc>(matches.size)
        matches.forEachIndexed { i, m ->
            val start = m.range.last + 1
            val end = matches.getOrNull(i + 1)?.range?.first ?: content.length
            val body = content.substring(start.coerceAtMost(content.length), end.coerceAtMost(content.length)).trim()
            if (body.isEmpty()) return@forEachIndexed
            val ts = parseEntryTime(m.groupValues[1].trim()) ?: fileMs
            out.add(Doc("$label#$i", label, body, ts, imp, global))
        }
        return out
    }

    private class LexIndex(
        val terms: Map<String, Set<String>>,
        val flat: Map<String, String>,
        val df: Map<String, Int>,
        val n: Double,
    )

    private fun parseEntryTime(raw: String): Long? = runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(raw)?.time
    }.getOrNull()

    /** IDF-weighted lexical coverage; CJK bigrams come from MemoryTokens. */
    fun relevance(query: String, doc: Doc, docs: List<Doc>): Double =
        relevanceWith(query, doc, buildIndex(docs))

    private fun relevanceWith(query: String, doc: Doc, ix: LexIndex): Double {
        val qTerms = MemoryTokens.of(query).distinct()
        if (qTerms.isEmpty()) return 0.0
        val mine = ix.terms[doc.id].orEmpty()
        var got = 0.0
        var total = 0.0
        for (t in qTerms) {
            val d = ix.df[t] ?: 0
            val idf = kotlin.math.ln(1.0 + (ix.n - d + 0.5) / (d + 0.5))
            total += idf
            if (t in mine) got += idf
        }
        if (total <= 0.0) return 0.0
        val coverage = got / total
        // The phrase bonus gets its own 15% slice. Adding it on top of a coverage
        // that is already 1.0 and then clamping to 1.0 made it a no-op: a document
        // with all query tokens scattered ranked exactly like the exact phrase.
        val flat = query.trim().lowercase(Locale.US)
        val phrase = if (flat.length >= 2 && ix.flat[doc.id]?.contains(flat) == true) 0.15 else 0.0
        return (COVERAGE_WEIGHT * coverage + phrase).coerceIn(0.0, 1.0)
    }

    /** Exponential trace decay; future/clock-skewed timestamps are treated as fresh. */
    fun recency(updatedAtMs: Long, nowMs: Long, halfLifeDays: Double = DEFAULT_HALF_LIFE_DAYS): Double {
        if (updatedAtMs <= 0L || halfLifeDays <= 0.0) return 0.5
        val days = (nowMs - updatedAtMs) / 86_400_000.0
        if (days <= 0.0) return 1.0
        return java.lang.Math.pow(0.5, days / halfLifeDays).coerceIn(0.0, 1.0)
    }

    fun score(
        query: String,
        doc: Doc,
        docs: List<Doc>,
        nowMs: Long,
        weights: Weights = Weights(),
        halfLifeDays: Double = DEFAULT_HALF_LIFE_DAYS,
    ): Scored = scoreWith(query, doc, buildIndex(docs), nowMs, weights, halfLifeDays)

    private fun scoreWith(
        query: String,
        doc: Doc,
        ix: LexIndex,
        nowMs: Long,
        weights: Weights,
        halfLifeDays: Double,
    ): Scored {
        val r = relevanceWith(query, doc, ix)
        val c = recency(doc.updatedAtMs, nowMs, halfLifeDays)
        val i = doc.importance.coerceIn(0.0, 1.0)
        val sc = weights.relevance * r + weights.recency * c + weights.importance * i
        return Scored(doc, sc, r, c, i)
    }

    /** Stable: score desc, then id asc. Two identical queries return the same list. */
    fun rank(
        query: String,
        docs: List<Doc>,
        nowMs: Long,
        weights: Weights = Weights(),
        halfLifeDays: Double = DEFAULT_HALF_LIFE_DAYS,
        requireRelevance: Boolean = true,
    ): List<Scored> {
        if (docs.isEmpty()) return emptyList()
        val ix = buildIndex(docs)
        val scored = docs.map { scoreWith(query, it, ix, nowMs, weights, halfLifeDays) }
        val kept = if (requireRelevance && MemoryTokens.of(query).isNotEmpty()) {
            scored.filter { it.relevance > 0.0 }
        } else scored
        return kept.sortedWith(
            compareByDescending<Scored> { it.score }.thenBy { it.doc.id },
        )
    }

    /** Provenance-friendly one-liner; the score is visible without dumping the corpus. */
    fun line(query: String, s: Scored): String = buildString(200) {
        append("{\"query\":\"").append(esc(query.take(80))).append('"')
        append(",\"id\":\"").append(esc(s.doc.id)).append('"')
        append(",\"score\":").append(String.format(Locale.US, "%.4f", s.score))
        append(",\"relevance\":").append(String.format(Locale.US, "%.4f", s.relevance))
        append(",\"recency\":").append(String.format(Locale.US, "%.4f", s.recency))
        append(",\"importance\":").append(String.format(Locale.US, "%.4f", s.importance))
        append(",\"global\":").append(s.doc.global)
        append('}')
    }

    /**
     * Golden-set evaluation. A retrieval change that drops recall@3 or MRR is a
     * regression even if every individual scorer test still passes.
     */
    fun evaluate(
        golden: List<Pair<String, String>>,
        docs: List<Doc>,
        nowMs: Long,
        k: Int = 3,
        weights: Weights = Weights(),
    ): Eval {
        var hits = 0
        var reciprocal = 0.0
        val cases = ArrayList<Triple<String, String, Int>>(golden.size)
        for ((query, expected) in golden) {
            val top = rank(query, docs, nowMs, weights).take(k)
            val pos = top.indexOfFirst { it.doc.id == expected }
            val rank = if (pos >= 0) pos + 1 else 0
            if (rank > 0) {
                hits++
                reciprocal += 1.0 / rank
            }
            cases.add(Triple(query, expected, rank))
        }
        val n = golden.size.coerceAtLeast(1)
        return Eval(k, golden.size, hits, hits.toDouble() / n, reciprocal / n, cases)
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
