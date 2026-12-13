package com.openminis.app.board24.contract

/**
 * 24-I: response cache governance.
 *
 * Four gates: canonical key (field order / unicode / system prompt /
 * tools / temperature / policy version), integrity (digest mismatch =>
 * evict + poison count), invalidation (stale policy or TTL), and
 * sensitivity (credential-shaped or side-effect results never stored).
 *
 * Pure JVM: no Android, no org.json, no disk I/O.
 */
object CacheGovernanceGate {

    const val TAG = "cache-governance-gate"
    const val POLICY_VERSION = "board24-2"
    const val MAX_CACHE_BYTES = 256 * 1024
    const val DEFAULT_TTL_MS = 86_400_000L
    const val CORPUS_SIZE = 8

    data class Request(val systemPrompt: String, val tools: String,
        val temperature: String, val userText: String,
        val policyVersion: String, val sideEffect: Boolean = false)

    enum class Verdict { HIT, MISS, EVICT_POISON, EVICT_STALE, EVICT_TTL,
        SKIP_SENSITIVE, SKIP_TOO_LARGE, NEEDS_EVIDENCE }

    data class Decision(val verdict: Verdict, val reason: String)

    /** Stable digest-shaped identifier: only prefix + length ever logged. */
    fun keyOf(r: Request): String {
        val canonical = listOf(r.systemPrompt, r.tools, r.temperature,
            r.userText, r.policyVersion).joinToString("\u0001") {
            java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFC)
        }
        return Integer.toHexString(canonical.hashCode()) + ":" + canonical.length
    }

    fun digestOf(content: String): String =
        Integer.toHexString(content.hashCode())

    private val CREDENTIAL = Regex(
        "(?i)(api[_-]?key|token|secret|password|sk-ant-|gh[pousr]_)")

    fun mayStore(r: Request, bytes: Int): Boolean =
        !r.sideEffect && bytes <= MAX_CACHE_BYTES &&
            !CREDENTIAL.containsMatchIn(r.userText) &&
            !CREDENTIAL.containsMatchIn(r.systemPrompt)

    fun decide(r: Request, entryDigest: String, expectedDigest: String,
        entryPolicy: String, entryAgeMs: Long, bytes: Int,
        known: Boolean = true): Decision {
        if (!mayStore(r, bytes)) return Decision(
            if (bytes > MAX_CACHE_BYTES) Verdict.SKIP_TOO_LARGE
            else Verdict.SKIP_SENSITIVE,
            "sensitive-or-oversize-request-never-stored")
        if (!known || entryDigest.isEmpty()) return Decision(
            Verdict.MISS, "no-entry-or-corrupt-row-is-miss")
        if (entryDigest != expectedDigest) return Decision(
            Verdict.EVICT_POISON, "digest-mismatch-evict-and-count-poison")
        if (entryPolicy != r.policyVersion) return Decision(
            Verdict.EVICT_STALE, "stale-policy-version-evict")
        if (entryAgeMs >= DEFAULT_TTL_MS) return Decision(
            Verdict.EVICT_TTL, "ttl-boundary-inclusive-expired")
        return Decision(Verdict.HIT, "four-gates-passed")
    }

    fun corpus(r: Request = sample()): List<Decision> {
        val d = digestOf("response")
        return listOf(
            decide(r, d, d, POLICY_VERSION, 0, 128),
            decide(r, "", d, POLICY_VERSION, 0, 128),
            decide(r, digestOf("tampered"), d, POLICY_VERSION, 0, 128),
            decide(r, d, d, "board23-1", 0, 128),
            decide(r, d, d, POLICY_VERSION, DEFAULT_TTL_MS, 128),
            decide(r.copy(userText = "api_key=sk-ant-abcdefghijklmnop"),
                d, d, POLICY_VERSION, 0, 128),
            decide(r.copy(sideEffect = true), d, d, POLICY_VERSION, 0, 128),
            decide(r, d, d, POLICY_VERSION, 0, MAX_CACHE_BYTES + 1),
        )
    }

    fun sample(): Request = Request("system-a", "tools-a", "0.2",
        "summarise this", POLICY_VERSION)

    fun invariants(c: List<Decision> = corpus()): List<String> = buildList {
        if (c.size != CORPUS_SIZE) add("CORPUS_SIZE:" + c.size)
        val r = sample()
        if (keyOf(r) != keyOf(r.copy()) ||
            keyOf(r.copy(systemPrompt = "system-b")) == keyOf(r))
            add("KEY_NOT_CANONICAL")
        if (c[0].verdict != Verdict.HIT) add("CLEAN_HIT_MISSING")
        if (c[2].verdict != Verdict.EVICT_POISON) add("POISON_NOT_EVICTED")
        if (c[3].verdict != Verdict.EVICT_STALE) add("STALE_NOT_EVICTED")
        if (c[4].verdict != Verdict.EVICT_TTL) add("TTL_BOUNDARY_WRONG")
        if (c.count { it.verdict.name.startsWith("SKIP") } != 3)
            add("SKIP_CASES_MISSING")
    }

    fun line(): String {
        val c = corpus()
        return buildString(820) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"max_cache_bytes\":").append(MAX_CACHE_BYTES)
            append(",\"corpus_cases\":").append(c.size)
            append(",\"cache_hit\":").append(
                c.count { it.verdict == Verdict.HIT })
            append(",\"cache_miss\":").append(
                c.count { it.verdict == Verdict.MISS })
            append(",\"poison_rejected\":").append(
                c.count { it.verdict == Verdict.EVICT_POISON })
            append(",\"evicted_by_policy\":").append(
                c.count { it.verdict == Verdict.EVICT_STALE })
            append(",\"evicted_by_ttl\":").append(
                c.count { it.verdict == Verdict.EVICT_TTL })
            append(",\"sensitive_skipped\":").append(
                c.count { it.verdict.name.startsWith("SKIP") })
            append(",\"key_echoed\":false")
            append(",\"invariant_violations\":").append(invariants().size)
            append(",\"disk_writes\":0")
            append(",\"model_only\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
