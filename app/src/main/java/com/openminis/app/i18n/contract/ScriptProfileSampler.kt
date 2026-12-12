package com.openminis.app.i18n.contract

/**
 * Board 15 P1-2: fix the 200-char head-window bias in
 * `ScriptLanguageDetector.analyse()`.
 *
 * The shipped detector samples the first 200 chars only. A 5,000-char answer
 * whose head is Chinese and tail is Arabic is reported SINGLE/HAN at
 * confidence 1.0, which would blind `ReplyLanguageVerifier`'s DRIFT check.
 * This object samples head / middle / tail with the SAME total window and
 * drives the shipped detector on the concatenation, adding a `tail_rtl`
 * signal. `installed_in_detector=false`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ScriptProfileSampler {

    const val TAG = "script-profile-sampler"
    const val POLICY_VERSION = "board15-2"
    const val SEGMENTS = 3
    const val FIXTURES = 12

    data class Verdict(
        val segments: Int,
        val sampledChars: Int,
        val head: ScriptLanguageDetector.Profile,
        val merged: ScriptLanguageDetector.Profile,
        val tailRtlPresent: Boolean,
        val biasedHeadOnly: Boolean,
        val reason: String,
    ) {
        /** A head-only SINGLE verdict contradicted by tail RTL is unsafe. */
        val headBlindSpot: Boolean get() =
            head.detection == ScriptLanguageDetector.Detection.SINGLE &&
                tailRtlPresent && head.confidence >= ScriptLanguageDetector.MIN_CONFIDENCE
    }

    data class Report(
        val fixtures: Int,
        val blindSpots: Int,
        val caught: Int,
        val unknown: Int,
        val violations: Int,
    ) {
        val clean: Boolean get() = violations == 0
    }

    /** Head / middle / tail, same total volume as the shipped window. */
    fun sample(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val win = ScriptLanguageDetector.SAMPLE_WINDOW / SEGMENTS
        if (text.length <= ScriptLanguageDetector.SAMPLE_WINDOW) return listOf(text)
        val tail = (text.length - win).coerceAtLeast(0)
        val mid = (text.length / 2 - win / 2).coerceAtLeast(0)
        return listOf(text.substring(0, win),
            text.substring(mid, (mid + win).coerceAtMost(text.length)),
            text.substring(tail, text.length))
    }

    fun decide(text: String): Verdict {
        val parts = sample(text)
        val head = ScriptLanguageDetector.analyse(
            text.take(ScriptLanguageDetector.SAMPLE_WINDOW))
        val merged = ScriptLanguageDetector.analyse(parts.joinToString(""))
        val tailRtl = parts.drop(1).any {
            ScriptLanguageDetector.analyse(it).rtlPresent
        }
        return Verdict(parts.size, parts.sumOf { it.length }, head, merged,
            tailRtl, parts.size < SEGMENTS && text.length > ScriptLanguageDetector.SAMPLE_WINDOW,
            if (tailRtl && head.detection == ScriptLanguageDetector.Detection.SINGLE)
                "head-window-blind-spot-detected" else "segmented-sample")
    }

    /** 12 deterministic mixed-script fixtures (code fence, table, JSON, URL, emoji...). */
    fun fixtures(): List<String> = listOf(
        "中文".repeat(60) + "العربية".repeat(40),
        "```kotlin\nval x = 1\n```\n" + "中文".repeat(60),
        "| 列 | 值 |\n|---|---|\n| a | b |",
        "{\"tool\":\"web_fetch\",\"args\":{\"url\":\"https://x.test\"}}",
        "https://example.com/path?q=1&lang=fa",
        "🎉✨🚀 " + "中文".repeat(40),
        "English head ".repeat(12) + "العربية".repeat(30),
        "   ",
        "",
        "中文".repeat(200),
        "العربية".repeat(120),
        "a".repeat(200) + "עברית".repeat(40),
    )

    fun corpus(): Report {
        var blind = 0; var caught = 0; var unknown = 0; var violations = 0
        for (f in fixtures()) {
            val v = decide(f)
            if (v.headBlindSpot) blind++
            if (v.reason == "head-window-blind-spot-detected") caught++
            if (v.merged.detection == ScriptLanguageDetector.Detection.UNKNOWN) unknown++
            if (v.sampledChars > ScriptLanguageDetector.SAMPLE_WINDOW + SEGMENTS) violations++
            if (v.headBlindSpot && v.reason != "head-window-blind-spot-detected") violations++
        }
        return Report(fixtures().size, blind, caught, unknown, violations)
    }

    fun line(v: Verdict): String = buildString(340) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"segments\":").append(v.segments)
        append(",\"sampled_chars\":").append(v.sampledChars)
        append(",\"head_detection\":\"").append(v.head.detection.name.lowercase()).append('"')
        append(",\"merged_detection\":\"").append(v.merged.detection.name.lowercase()).append('"')
        append(",\"merged_confidence\":")
        append(java.lang.String.format(java.util.Locale.US, "%.2f", v.merged.confidence))
        append(",\"tail_rtl_present\":").append(v.tailRtlPresent)
        append(",\"head_blind_spot\":").append(v.headBlindSpot)
        append(",\"reason\":\"").append(v.reason).append('"')
        append(",\"installed_in_detector\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = corpus()): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"fixtures\":").append(r.fixtures)
        append(",\"head_blind_spots\":").append(r.blindSpots)
        append(",\"caught\":").append(r.caught)
        append(",\"unknown\":").append(r.unknown)
        append(",\"violations\":").append(r.violations)
        append(",\"clean\":").append(r.clean)
        append(",\"installed_in_detector\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
