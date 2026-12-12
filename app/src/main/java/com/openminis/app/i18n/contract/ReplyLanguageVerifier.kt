package com.openminis.app.i18n.contract

/**
 * Board 15 P0-1: turn `ReplyLanguageGuard.verify()` / `settle()` from a
 * written policy into a callable pipeline.
 *
 * The shipped guard already specifies MATCH / DRIFT / AMBIGUOUS / UNVERIFIED,
 * a 0.60 confidence floor and at most one retry. Nothing calls it: the
 * observed tag and confidence are supplied by a caller that does not exist.
 * This object supplies the `LanguageIdProvider` seam and the retry-once
 * state machine, driven by a deterministic fake in tests. It does NOT install
 * itself into the answer-production path: `installed_in_production=false`.
 *
 * Language detection is a sampling concern, not a security boundary: every
 * NDJSON line carries `security_boundary:false` and no answer text escapes.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ReplyLanguageVerifier {

    const val TAG = "reply-language-verify"
    const val POLICY_VERSION = "board15-2"
    const val MAX_RETRIES = ReplyLanguageGuard.MAX_RETRIES
    const val REPLAY_CASES = 20
    const val DRIFT_INJECTIONS = 5
    const val SEGMENTS = 3

    fun interface LanguageIdProvider {
        fun identify(text: String): IdResult
    }

    data class IdResult(val tag: String, val confidence: Double)

    data class Decision(
        val expectedTag: String,
        val observedTag: String,
        val confidence: Double,
        val verdict: ReplyLanguageGuard.Verdict,
        val shouldRetry: Boolean,
        val retriesUsed: Int,
        val reason: String,
        val segments: Int,
    ) {
        val drift: Boolean get() = verdict == ReplyLanguageGuard.Verdict.DRIFT
        val acceptedAfterRetry: Boolean get() =
            drift && !shouldRetry && retriesUsed >= MAX_RETRIES
    }

    data class Report(
        val cases: Int,
        val driftInjections: Int,
        val retriesIssued: Int,
        val maxRetriesPerCase: Int,
        val loops: Int,
        val matches: Int,
        val unverified: Int,
        val ambiguous: Int,
        val violations: Int,
    ) {
        val retryOnceHonoured: Boolean get() =
            retriesIssued == driftInjections && maxRetriesPerCase <= MAX_RETRIES &&
                loops == 0 && violations == 0
    }

    /**
     * Sample head / middle / tail so a text whose first 200 chars are Chinese
     * and the remaining 4800 are Arabic cannot be reported as SINGLE/HAN at
     * confidence 1.0. The three segments share `ScriptLanguageDetector`'s
     * window so the total sampled volume stays compatible.
     */
    fun segments(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val win = ScriptLanguageDetector.SAMPLE_WINDOW / SEGMENTS
        if (text.length <= ScriptLanguageDetector.SAMPLE_WINDOW) return listOf(text)
        val tail = text.length - win
        val mid = text.length / 2 - win / 2
        return listOf(text.substring(0, win),
            text.substring(mid.coerceAtLeast(0), (mid + win).coerceAtMost(text.length)),
            text.substring(tail.coerceAtLeast(0), text.length))
    }

    /**
     * A profile is trusted at reduced confidence when segments disagree.
     * Returning "und" here would turn every real DRIFT into AMBIGUOUS and
     * swallow the single retry; majority voting keeps the tail visible and
     * the 0.8 penalty keeps the disagreement measurable.
     */
    fun confidentId(provider: LanguageIdProvider, answer: String): IdResult {
        val parts = segments(answer)
        if (parts.isEmpty()) return IdResult("und", 0.0)
        val ids = parts.map { provider.identify(it) }
        val first = ids.first()
        val minConf = ids.minOf { it.confidence }
        val disagree = ids.any { it.tag != first.tag }
        if (!disagree) return IdResult(first.tag, minConf)
        val majority = ids.groupingBy { it.tag }.eachCount()
            .maxByOrNull { it.value }!!.key
        return IdResult(majority, minConf * 0.8)
    }

    fun decide(
        expectedTag: String,
        answer: String,
        provider: LanguageIdProvider,
        retriesUsed: Int = 0,
        segmented: Boolean = true,
    ): Decision {
        val id = if (segmented) confidentId(provider, answer)
            else provider.identify(answer.take(ScriptLanguageDetector.SAMPLE_WINDOW))
        val v = ReplyLanguageGuard.verify(expectedTag, id.tag, id.confidence, retriesUsed)
        return Decision(v.expectedTag, v.observedTag, v.confidence, v.verdict,
            v.shouldRetry, v.retriesUsed, v.reason,
            if (segmented) segments(answer).size else 1)
    }

    /** After one retry the answer is accepted, never looped. */
    fun settle(d: Decision): Decision =
        if (d.drift && d.retriesUsed >= MAX_RETRIES && d.shouldRetry)
            d.copy(shouldRetry = false, reason = "answer-language-drift-accepted-after-retry")
        else d

    /** The exact append-only instruction used for the single retry. */
    fun retryDirective(d: Decision): String {
        if (!d.shouldRetry) return ""
        return "The previous answer was not in ${d.expectedTag}. " +
            "Answer again in ${d.expectedTag}; keep code and proper nouns verbatim."
    }

    /** 20-case offline replay: 5 injected drifts, no real model involved. */
    fun replay(cases: Int = REPLAY_CASES, driftInjections: Int = DRIFT_INJECTIONS): Report {
        var retries = 0; var maxPerCase = 0; var loops = 0; var violations = 0
        var matches = 0; var unverified = 0; var ambiguous = 0
        for (i in 0 until cases) {
            val drift = i < driftInjections
            val provider = LanguageIdProvider { t ->
                if (drift && t.contains("AR")) IdResult("ar", 0.93)
                else if (i % 7 == 6) IdResult("und", 0.99)
                else if (i % 11 == 10) IdResult("zh", 0.59)
                else IdResult("zh", 0.95)
            }
            val answer = if (drift) "中文开头".repeat(30) + " AR ".repeat(200)
                else "中文回答".repeat(30)
            var used = 0
            var d = decide("zh", answer, provider, used)
            while (d.shouldRetry && used <= MAX_RETRIES + 1) {
                retries++; used++
                if (used > MAX_RETRIES) { loops++; break }
                d = decide("zh", answer,
                    LanguageIdProvider { IdResult("zh", 0.95) }, used)
            }
            d = settle(d)
            maxPerCase = maxOf(maxPerCase, used)
            when (d.verdict) {
                ReplyLanguageGuard.Verdict.MATCH -> matches++
                ReplyLanguageGuard.Verdict.UNVERIFIED -> unverified++
                ReplyLanguageGuard.Verdict.AMBIGUOUS -> ambiguous++
                else -> {}
            }
            if (d.shouldRetry) violations++
            if (used > MAX_RETRIES) violations++
        }
        return Report(cases, driftInjections, retries, maxPerCase, loops,
            matches, unverified, ambiguous, violations)
    }

    fun line(d: Decision): String = buildString(340) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"expected_tag\":\"").append(d.expectedTag.take(16)).append('"')
        append(",\"observed_tag\":\"").append(d.observedTag.take(16)).append('"')
        append(",\"confidence\":")
        append(java.lang.String.format(java.util.Locale.US, "%.2f", d.confidence))
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"should_retry\":").append(d.shouldRetry)
        append(",\"retries_used\":").append(d.retriesUsed)
        append(",\"segments\":").append(d.segments)
        append(",\"answer_text_in_audit\":false")
        append(",\"installed_in_production\":false")
        append(",\"security_boundary\":false")
        append(",\"reason\":\"").append(d.reason).append('"')
        append('}')
    }

    fun audit(r: Report = replay()): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"replay_cases\":").append(r.cases)
        append(",\"drift_injections\":").append(r.driftInjections)
        append(",\"retries_issued\":").append(r.retriesIssued)
        append(",\"max_retries_per_case\":").append(r.maxRetriesPerCase)
        append(",\"loops\":").append(r.loops)
        append(",\"matches\":").append(r.matches)
        append(",\"unverified\":").append(r.unverified)
        append(",\"ambiguous\":").append(r.ambiguous)
        append(",\"violations\":").append(r.violations)
        append(",\"retry_once_honoured\":").append(r.retryOnceHonoured)
        append(",\"security_boundary\":false")
        append(",\"installed_in_production\":false")
        append('}')
    }
}
