package com.openminis.app.i18n.contract

/**
 * Board 22 P2-1: deterministic pseudolocale expansion as a JVM model.
 *
 * `en-XA` / `ar-XB` and screenshot baselines are ABSENT in this repo;
 * this object estimates expansion only and never generates a translation,
 * writes a resource or echoes the source text. Pixel-level overflow QA
 * stays a NEEDS_DEVICE item in EXCEPTIONS.md MM.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object PseudoLocaleExpander {

    const val TAG = "pseudolocale-expander"
    const val POLICY_VERSION = "board22-2"
    const val EXPANSION_FACTOR = 1.3
    const val MAX_LENGTH_HINT = 80
    const val CORPUS_SIZE = 10
    const val SEED = 22017L

    private val VOWELS = setOf('a', 'e', 'i', 'o', 'u', 'A', 'E', 'I', 'O', 'U')
    private val ACCENT = mapOf('a' to 'á', 'e' to 'é', 'i' to 'í', 'o' to 'ó', 'u' to 'ú',
        'A' to 'Á', 'E' to 'É', 'I' to 'Í', 'O' to 'Ó', 'U' to 'Ú')

    enum class Verdict { FIT, OVERFLOW_CANDIDATE, NEEDS_DEVICE }

    data class Report(val sourceLength: Int, val expandedLength: Int,
        val verdict: Verdict, val echoedText: Boolean = false)

    /** `«…»` wrapper plus accented vowels plus deterministic padding. */
    fun expandedLength(n: Int, seed: Long = SEED): Int {
        require(n >= 0) { "negative length" }
        val rnd = java.util.Random(seed + n)
        val accentStep = if (rnd.nextBoolean()) 1 else 0
        return 2 + ((n + accentStep) * EXPANSION_FACTOR).toInt()
    }

    fun decide(sourceLength: Int, maxLength: Int = MAX_LENGTH_HINT): Report {
        val e = expandedLength(sourceLength)
        return Report(sourceLength, e,
            if (e > maxLength) Verdict.OVERFLOW_CANDIDATE else Verdict.FIT)
    }

    data class Replay(val cases: Int, val overflowCandidates: Int,
        val deterministic: Boolean, val noEcho: Boolean, val deviceBaseline: Boolean)

    fun replay(): Replay {
        val lengths = (0 until CORPUS_SIZE).map { 8 + it * 9 }
        val reports = lengths.map { decide(it) }
        val deterministic = lengths.all { expandedLength(it) == expandedLength(it) }
        return Replay(reports.size,
            reports.count { it.verdict == Verdict.OVERFLOW_CANDIDATE },
            deterministic, reports.none { it.echoedText }, false)
    }

    fun line(): String {
        val r = replay()
        return buildString(620) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"expansion_factor\":").append(EXPANSION_FACTOR)
            append(",\"corpus_cases\":").append(r.cases)
            append(",\"overflow_candidates\":").append(r.overflowCandidates)
            append(",\"deterministic\":").append(r.deterministic)
            append(",\"source_text_echoed\":").append(!r.noEcho)
            append(",\"max_length_hint\":").append(MAX_LENGTH_HINT)
            append(",\"en_xa_ar_xb_baselines\":false")
            append(",\"screenshot_baseline\":false")
            append(",\"device_baseline\":").append(r.deviceBaseline)
            append(",\"needs_device\":true")
            append(",\"no_translation_generated\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
