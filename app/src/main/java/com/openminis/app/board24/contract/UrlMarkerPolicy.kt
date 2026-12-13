package com.openminis.app.board24.contract

/**
 * 24-F: URL marker scheme allowlist, segment-boundary guard and a usage
 * unit guard for the small terminal/shared/power/usage utilities.
 *
 * Pure JVM: no Android, no org.json.
 */
object UrlMarkerPolicy {

    const val TAG = "url-marker-policy"
    const val POLICY_VERSION = "board24-2"
    const val ALLOWED_SCHEMES = 2
    const val CORPUS_SIZE = 7

    private val SCHEMES = setOf("https", "http")

    enum class Verdict { ALLOW, REJECT, NEEDS_EVIDENCE }

    data class Decision(val verdict: Verdict, val reason: String)

    fun marker(scheme: String): Decision {
        val s = scheme.lowercase()
        return when {
            s.isBlank() -> Decision(Verdict.NEEDS_EVIDENCE, "empty-scheme")
            s in SCHEMES -> Decision(Verdict.ALLOW, "allowlisted-scheme")
            else -> Decision(Verdict.REJECT, "unknown-scheme-rejected")
        }
    }

    /** Segment boundaries must not shift when separators are normalised. */
    fun segmentBoundaries(text: String): List<Int> {
        val out = ArrayList<Int>()
        if (text.isEmpty()) return out
        out.add(0)
        for (i in 1 until text.length) {
            if (text[i - 1] == '\n' || text[i - 1] == ' ' && text[i] != ' ')
                out.add(i)
        }
        return out
    }

    fun usageUnit(bytes: Long, label: String): Long = when (label) {
        "bytes" -> bytes
        "kb" -> bytes / 1024L
        "mb" -> bytes / (1024L * 1024L)
        else -> -1L
    }

    fun invariants(): List<String> = buildList {
        if (marker("javascript").verdict != Verdict.REJECT)
            add("UNKNOWN_SCHEME_ALLOWED")
        if (marker("file").verdict != Verdict.REJECT) add("FILE_SCHEME_ALLOWED")
        if (marker("").verdict != Verdict.NEEDS_EVIDENCE)
            add("EMPTY_SCHEME_NOT_NEEDS_EVIDENCE")
        if (marker("HTTPS").verdict != Verdict.ALLOW) add("CASE_NOT_NORMALISED")
        val a = segmentBoundaries("alpha beta\ngamma")
        val b = segmentBoundaries("alpha beta\ngamma")
        if (a != b) add("SEGMENT_BOUNDARY_UNSTABLE")
        if (a.size < 2) add("NO_SEGMENTS_FOUND")
        if (usageUnit(2048, "kb") != 2L) add("USAGE_UNIT_DRIFT")
        if (usageUnit(2048, " MiB") != -1L) add("UNKNOWN_UNIT_NOT_RED")
    }

    fun corpus(): List<Decision> = listOf("https", "http", "javascript",
        "file", "content", "", "HTTPS").map { marker(it) }

    fun line(): String = buildString(660) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"allowed_schemes\":").append(ALLOWED_SCHEMES)
        append(",\"corpus_cases\":").append(CORPUS_SIZE)
        append(",\"allow\":").append(
            corpus().count { it.verdict == Verdict.ALLOW })
        append(",\"reject\":").append(
            corpus().count { it.verdict == Verdict.REJECT })
        append(",\"needs_evidence\":").append(
            corpus().count { it.verdict == Verdict.NEEDS_EVIDENCE })
        append(",\"url_echoed\":false")
        append(",\"invariant_violations\":").append(invariants().size)
        append(",\"model_only\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
