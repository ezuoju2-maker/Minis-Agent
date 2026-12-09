package com.openminis.app.data.repository

import com.openminis.app.logging.AppLogger
import com.openminis.app.memory.retrieval.HybridMemoryIndex
import com.openminis.app.memory.retrieval.MemoryTokens
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

class MemoryFactRepository(private val memoryDir: File) {

    data class Fact(
        val subject: String,
        val predicate: String,
        val value: String,
        val confidence: Float = 0.5f,
        val occurrences: Int = 1,
        val createdAt: Long = System.currentTimeMillis(),
        val updatedAt: Long = System.currentTimeMillis(),
        val sourceSessionId: String = "",
        /** Board 10: a fact is allowed to change. Keep the old values instead of silently erasing them. */
        val revision: Int = 1,
        val priorValues: List<String> = emptyList(),
        val supersededAt: Long = 0L,
    ) {
        val key: String get() = "${subject.lowercase(Locale.US)}\u0000${predicate.lowercase(Locale.US)}"
    }

    /**
     * The old `upsert` broke value ties with string length, so a
     * high-confidence old fact was effectively immortal. LongMemEval names
     * knowledge-update as one of five core long-term-memory abilities. This is
     * still a rule-based decision, not semantic contradiction detection — the
     * contract calls it PARTIAL for exactly that reason.
     */
    enum class ConflictDecision {
        STRENGTHEN, REPLACE_BY_LENGTH_HEURISTIC, EXPLICIT_SUPERSEDE, LOWER_CONFIDENCE,
    }

    companion object {
        private const val TAG = "MemoryFactRepo"
        private const val FILE_NAME = "facts.jsonl"
        private const val CAPACITY = 2_000
        private const val MAX_CONFIDENCE = 1.0f
        private const val CONFIDENCE_STEP = 0.15f
        private const val MAX_INJECT_CHARS = 2_000
        private const val HALF_LIFE_DAYS = 30.0
    }

    private val file: File get() = File(memoryDir, FILE_NAME)

    init {
        memoryDir.mkdirs()
    }

    private val lock = Any()

    private val hybrid = HybridMemoryIndex(vectorDims = 96, lexicalWeight = 0.7)

    private var hybridDirty = true

    private fun syncHybridLocked(facts: List<Fact>) {
        if (!hybridDirty && hybrid.size == facts.size) return
        hybrid.clear()
        for (f in facts) hybrid.upsert(f.key, "${f.subject} ${f.predicate} ${f.value}")
        hybridDirty = false
    }


    private fun loadAllLocked(): List<Fact> {
        val f = file
        if (!f.exists()) return emptyList()
        val out = ArrayList<Fact>()
        f.forEachLine { line ->
            if (line.isBlank()) return@forEachLine
            runCatching {
                val o = JSONObject(line)
                Fact(
                    subject = o.optString("subject", ""),
                    predicate = o.optString("predicate", ""),
                    value = o.optString("value", ""),
                    confidence = o.optDouble("confidence", 0.5).toFloat(),
                    occurrences = o.optInt("occurrences", 1),
                    createdAt = o.optLong("createdAt", 0L),
                    updatedAt = o.optLong("updatedAt", 0L),
                    sourceSessionId = o.optString("sourceSessionId", ""),
                    revision = o.optInt("revision", 1),
                    priorValues = readPriorValues(o.optJSONArray("priorValues")),
                    supersededAt = o.optLong("supersededAt", 0L),
                )
            }.getOrNull()?.takeIf { it.subject.isNotEmpty() && it.predicate.isNotEmpty() && it.value.isNotEmpty() }
                ?.let { out.add(it) }
        }
        return out
    }

    private fun readPriorValues(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optString(i, "")
            if (v.isNotEmpty()) out.add(v)
        }
        return out
    }

    /** Pure decision function — unit-testable without touching disk. */
    fun resolveConflict(old: Fact, newValue: String, supersede: Boolean): ConflictDecision = when {
        old.value.equals(newValue, ignoreCase = true) -> ConflictDecision.STRENGTHEN
        supersede -> ConflictDecision.EXPLICIT_SUPERSEDE
        newValue.length > old.value.length && old.confidence < 0.6f ->
            ConflictDecision.REPLACE_BY_LENGTH_HEURISTIC
        else -> ConflictDecision.LOWER_CONFIDENCE
    }

    private fun persistLocked(facts: List<Fact>) {
        val bounded = if (facts.size > CAPACITY) {
            facts.sortedByDescending { it.updatedAt }.take(CAPACITY)
        } else facts
        val tmp = File(memoryDir, "$FILE_NAME.tmp")
        val sb = StringBuilder()
        for (f in bounded) {
            val prior = JSONArray()
            for (old in f.priorValues) prior.put(old)
            sb.append(
                JSONObject()
                    .put("subject", f.subject).put("predicate", f.predicate).put("value", f.value)
                    .put("confidence", f.confidence.toDouble()).put("occurrences", f.occurrences)
                    .put("createdAt", f.createdAt).put("updatedAt", f.updatedAt)
                    .put("sourceSessionId", f.sourceSessionId)
                    .put("revision", f.revision)
                    .put("priorValues", prior)
                    .put("supersededAt", f.supersededAt).toString(),
            ).append('\n')
        }
        tmp.writeText(sb.toString())
        if (file.exists()) file.delete()
        tmp.renameTo(file)
    }

    fun upsert(
        subject: String,
        predicate: String,
        value: String,
        sourceSessionId: String = "",
        /** Board 10: an explicit knowledge update. The old value is kept in history, not erased. */
        supersede: Boolean = false,
    ): String = synchronized(lock) {
        val s = subject.trim()
        val p = predicate.trim()
        val v = value.trim()
        if (s.isEmpty() || p.isEmpty() || v.isEmpty()) {
            return@synchronized "Error: subject, predicate and value are required"
        }
        val facts = loadAllLocked().toMutableList()
        val now = System.currentTimeMillis()
        val idx = facts.indexOfFirst { it.key == "${
            s.lowercase(Locale.US)
        }\u0000${p.lowercase(Locale.US)}" }
        if (idx >= 0) {
            val old = facts[idx]
            when (resolveConflict(old, v, supersede)) {
                ConflictDecision.STRENGTHEN -> facts[idx] = old.copy(
                    occurrences = old.occurrences + 1,
                    confidence = minOf(MAX_CONFIDENCE, old.confidence + CONFIDENCE_STEP),
                    updatedAt = now,
                )
                ConflictDecision.REPLACE_BY_LENGTH_HEURISTIC -> facts[idx] = old.copy(
                    value = v, occurrences = old.occurrences + 1,
                    confidence = minOf(MAX_CONFIDENCE, old.confidence + CONFIDENCE_STEP),
                    updatedAt = now,
                )
                ConflictDecision.EXPLICIT_SUPERSEDE -> facts[idx] = old.copy(
                    value = v,
                    occurrences = 1,
                    // A fresh claim starts at the prior's confidence, not at 1.0:
                    // one correction must not outrank a long-confirmed fact forever.
                    confidence = old.confidence.coerceIn(0.5f, 0.8f),
                    updatedAt = now,
                    revision = old.revision + 1,
                    priorValues = (old.priorValues + old.value).takeLast(8),
                    supersededAt = now,
                    sourceSessionId = sourceSessionId.ifEmpty { old.sourceSessionId },
                )
                ConflictDecision.LOWER_CONFIDENCE -> facts[idx] = old.copy(
                    confidence = maxOf(0.1f, old.confidence - CONFIDENCE_STEP / 2),
                    occurrences = old.occurrences + 1,
                    updatedAt = now,
                )
            }
        } else {
            facts.add(Fact(s, p, v, sourceSessionId = sourceSessionId, createdAt = now, updatedAt = now))
        }
        persistLocked(facts)
        hybridDirty = true
        "Fact remembered: $s · $p = $v"
    }

    /** Board 10: a citation back to what a fact used to say. Docs had listed this as missing. */
    fun history(subject: String, predicate: String): List<String> = synchronized(lock) {
        val key = "${subject.trim().lowercase(Locale.US)}\u0000${predicate.trim().lowercase(Locale.US)}"
        loadAllLocked().firstOrNull { it.key == key }?.priorValues ?: emptyList()
    }

    fun revisionOf(subject: String, predicate: String): Int = synchronized(lock) {
        val key = "${subject.trim().lowercase(Locale.US)}\u0000${predicate.trim().lowercase(Locale.US)}"
        loadAllLocked().firstOrNull { it.key == key }?.revision ?: 0
    }

    fun search(keywords: String, limit: Int = 10): String = synchronized(lock) {
        val terms = keywords.trim().lowercase(Locale.US).split(Regex("\\s+")).filter { it.isNotEmpty() }
        val facts = loadAllLocked()
        val matched = if (terms.isEmpty()) {
            facts.sortedByDescending { it.confidence }
        } else {
            facts.filter { f ->
                val hay = "${f.subject} ${f.predicate} ${f.value}".lowercase(Locale.US)
                terms.all { hay.contains(it) }
            }.sortedByDescending { it.confidence * 1000 + it.occurrences + recencyBoost(it.updatedAt) }
        }
        if (matched.isEmpty()) return@synchronized "No remembered facts matched."
        val sb = StringBuilder()
        matched.take(limit.coerceIn(1, 50)).forEach { f ->
            sb.append("- ${f.subject}: ${f.predicate} = ${f.value} (confidence ${"%.2f".format(f.confidence)}, seen ${f.occurrences}x)\n")
        }
        sb.toString().trim()
    }

    fun topFacts(limit: Int = 12): String = synchronized(lock) {
        val ranked = loadAllLocked()
            .filter { it.confidence >= 0.6f }
            .sortedByDescending { it.confidence * 1000 + it.occurrences + recencyBoost(it.updatedAt) }
            .take(limit)
        if (ranked.isEmpty()) return@synchronized ""
        val sb = StringBuilder()
        for (f in ranked) {
            val line = "- ${f.subject}: ${f.predicate} = ${f.value}\n"
            if (sb.length + line.length > MAX_INJECT_CHARS) break
            sb.append(line)
        }
        sb.toString().trim()
    }

    fun count(): Int = synchronized(lock) { loadAllLocked().size }


    data class ScoredFact(val fact: Fact, val score: Double)

    fun recall(query: String, limit: Int = 10): String = synchronized(lock) {
        val terms = MemoryTokens.of(query.trim())
        val facts = loadAllLocked()
        if (terms.isEmpty()) return@synchronized ""

        val now = System.currentTimeMillis()
        val scored = facts.map { f ->
            val s = f.subject.lowercase(Locale.US)
            val p = f.predicate.lowercase(Locale.US)
            val v = f.value.lowercase(Locale.US)
            var hits = 0.0
            for (t in terms) {
                val inS = s.contains(t)
                val inP = p.contains(t)
                val inV = v.contains(t)
                if (inS || inP || inV) hits += 1.0
                if (inS) hits += 0.5
                if (inP) hits += 0.5
            }
            val coverage = hits / terms.size
            val decay = decayFactor(f.updatedAt, now)
            val score = coverage * f.confidence * decay
            ScoredFact(f, score)
        }.filter { it.score > 0.0 }
            .sortedWith(compareByDescending<ScoredFact> { it.score }.thenBy { it.fact.key })

        if (scored.isEmpty()) return@synchronized ""
        val sb = StringBuilder()
        scored.take(limit.coerceIn(1, 50)).forEach { sf ->
            val f = sf.fact
            sb.append("- ${f.subject}: ${f.predicate} = ${f.value} (confidence ${"%.2f".format(f.confidence)}, seen ${f.occurrences}x)\n")
        }
        sb.toString().trim()
    }

    fun recallForPrompt(query: String, limit: Int = 8, maxChars: Int = MAX_INJECT_CHARS): String =
        synchronized(lock) {
            if (query.isBlank()) return@synchronized topFacts(limit)
            val facts = loadAllLocked()
            if (facts.isEmpty()) return@synchronized ""
            syncHybridLocked(facts)
            val now = System.currentTimeMillis()
            val byKey = facts.associateBy { it.key }
            val ranked = hybrid.search(query, limit * 3, minScore = 0.0)
                .mapNotNull { hit ->
                    // The hybrid index now fuses a vector leg, so a hash-collision
                    // candidate can reach the result set with lexical == 0. Facts
                    // are injected into the prompt on every turn: a false positive
                    // there is worse than a missed one. Require a real lexical hit.
                    if (hit.lexical <= 0.0) return@mapNotNull null
                    val f = byKey[hit.id] ?: return@mapNotNull null
                    if (f.confidence < 0.45f) return@mapNotNull null
                    f to (hit.score * f.confidence * decayFactor(f.updatedAt, now))
                }
                .sortedWith(compareByDescending<Pair<Fact, Double>> { it.second }.thenBy { it.first.key })
                .take(limit)
                .map { it.first }
            val picked = if (ranked.isNotEmpty()) {
                ranked
            } else {
                val terms = MemoryTokens.of(query)
                if (terms.isEmpty()) return@synchronized topFacts(limit)
                facts.filter { it.confidence >= 0.45f }
                    .map { f ->
                        val hay = "${f.subject} ${f.predicate} ${f.value}".lowercase(Locale.US)
                        val overlap = terms.count { hay.contains(it) }.toDouble() / terms.size
                        f to (f.confidence * decayFactor(f.updatedAt, now) + overlap)
                    }
                    .sortedWith(compareByDescending<Pair<Fact, Double>> { it.second }.thenBy { it.first.key })
                    .take(limit)
                    .map { it.first }
            }
            picked.mapNotNull { f ->
                val line = "- ${f.subject}: ${f.predicate} = ${f.value}"
                line.takeIf { it.length <= maxChars }
            }.joinToString("\n")
        }

    private fun decayFactor(updatedAt: Long, now: Long): Double {
        if (updatedAt <= 0L) return 0.5
        val days = (now - updatedAt) / 86_400_000.0
        if (days <= 0.0) return 1.0
        return java.lang.Math.pow(0.5, days / HALF_LIFE_DAYS)
    }

    private fun recencyBoost(updatedAt: Long): Double {
        if (updatedAt <= 0L) return 0.0
        val days = (System.currentTimeMillis() - updatedAt) / 86_400_000.0
        return maxOf(0.0, 30.0 - days)
    }
}
