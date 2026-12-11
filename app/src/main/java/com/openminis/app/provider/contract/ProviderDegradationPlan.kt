package com.openminis.app.provider.contract

/**
 * Multi-dimension degradation for the model-access surface (board 11).
 *
 * `ProviderResilience` remembers failures per provider key. In the wild a
 * capacity event is rarely one endpoint: a vendor's whole region, one wire
 * protocol (say, the Responses path) or one business route (a relay's free
 * tier) degrades together. Retrying "the next model id" against the same
 * saturated dimension is the documented load-amplification mistake.
 *
 * This object adds the missing dimension axis without inventing a second
 * breaker: it namespaces the same `ProviderResilience` state machine with
 * `dim:<dimension>:<key>` and answers one question per fallback pass —
 * **which candidates are still admissible, and in what order?**
 *
 * Five dimensions, each derived from data the repo already has:
 *  - MODEL    — `provider/model-id` (the finest grain, already used by the loop)
 *  - VENDOR   — `LLMModel.provider` (`openai`, `anthropic`, `openrouter`, …)
 *  - REGION   — host of `ProviderInstance.effectiveBaseURL`, `default` otherwise
 *  - PROTOCOL — `responses` / `chat` / `anthropic` / `gemini` from the wire
 *  - BUSINESS — `ProviderType` (a relay and a first-party account are not the
 *               same commercial route even when they speak the same wire)
 *
 * Ordering rule: while the primary vendor's breaker is open, candidates from a
 * **different** vendor go first. Otherwise the user's group order is kept
 * untouched — this layer never reorders a healthy plan.
 *
 * Pure JVM: no Android, no org.json, no network, no key material.
 */
object ProviderDegradationPlan {

    const val TAG = "provider-degradation"
    const val POLICY_VERSION = "board11-2"

    enum class Dimension { MODEL, VENDOR, REGION, PROTOCOL, BUSINESS }

    data class Candidate(
        val id: String,
        val modelKey: String,
        val vendorKey: String,
        val regionKey: String = "default",
        val protocolKey: String = "default",
        val businessKey: String = "default",
    )

    data class Skip(
        val id: String,
        val dimension: Dimension,
        val key: String,
        val reason: String,
    )

    data class Plan(
        val ordered: List<Candidate>,
        val skipped: List<Skip>,
        val vendorDivergence: Boolean,
    ) {
        val admissible: Int get() = ordered.size
        val blocked: Int get() = skipped.size
    }

    /**
     * MODEL deliberately uses the same un-namespaced key the agent loop
     * already feeds `ProviderResilience` (`provider/model-id`), so the plan
     * reads the exact breaker the loop updates instead of a parallel copy.
     */
    fun dimensionKey(dimension: Dimension, key: String): String {
        val clean = key.trim().lowercase().ifEmpty { "unnamed" }
        return if (dimension == Dimension.MODEL) clean
        else "dim:" + dimension.name.lowercase() + ":" + clean
    }

    /**
     * Record a failure against one dimension. Same outcomes and cooldowns as
     * `ProviderResilience`; only the key namespace differs.
     */
    fun observe(
        dimension: Dimension,
        key: String,
        outcome: ProviderResilience.Outcome,
        retryAfterMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): ProviderResilience.Verdict =
        ProviderResilience.observe(dimensionKey(dimension, key), outcome, nowMs, retryAfterMs)

    fun blocks(dimension: Dimension, key: String, nowMs: Long): Boolean {
        val verdict = ProviderResilience.decide(dimensionKey(dimension, key), nowMs)
        return verdict.decision == ProviderResilience.Decision.FAIL_FAST ||
            verdict.decision == ProviderResilience.Decision.FALLBACK
    }

    /**
     * @param primaryVendorKey vendor of the model that just failed, when known.
     *   Only used to put a different vendor first while that vendor is open.
     */
    fun plan(
        candidates: List<Candidate>,
        primaryVendorKey: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Plan {
        val skipped = mutableListOf<Skip>()
        val admissible = mutableListOf<Candidate>()
        for (c in candidates) {
            val blocked = firstBlocked(c, nowMs)
            if (blocked != null) {
                skipped += blocked
            } else {
                admissible += c
            }
        }
        val divergence = primaryVendorKey
            ?.takeIf { it.isNotBlank() }
            ?.let { blocks(Dimension.VENDOR, it, nowMs) } == true
        val ordered = if (divergence) {
            val pv = primaryVendorKey.orEmpty().trim().lowercase()
            admissible.filter { it.vendorKey.trim().lowercase() != pv } +
                admissible.filter { it.vendorKey.trim().lowercase() == pv }
        } else {
            admissible
        }
        return Plan(ordered = ordered, skipped = skipped, vendorDivergence = divergence)
    }

    private fun firstBlocked(c: Candidate, nowMs: Long): Skip? {
        val checks = listOf(
            Triple(Dimension.MODEL, c.modelKey, "model breaker open"),
            Triple(Dimension.VENDOR, c.vendorKey, "vendor breaker open"),
            Triple(Dimension.REGION, c.regionKey, "region breaker open"),
            Triple(Dimension.PROTOCOL, c.protocolKey, "protocol breaker open"),
            Triple(Dimension.BUSINESS, c.businessKey, "business route breaker open"),
        )
        for ((dim, key, reason) in checks) {
            if (key.isBlank()) continue
            if (blocks(dim, key, nowMs)) {
                return Skip(c.id, dim, key.trim().lowercase(), reason)
            }
        }
        return null
    }

    /** When every candidate is blocked, allow the least-bad one instead of an empty plan. */
    fun allowOneProbe(plan: Plan, candidates: List<Candidate>): Plan {
        if (plan.ordered.isNotEmpty() || candidates.isEmpty()) return plan
        return plan.copy(ordered = candidates.take(1), vendorDivergence = false)
    }

    fun line(plan: Plan): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"admissible\":").append(plan.admissible)
        append(",\"blocked\":").append(plan.blocked)
        append(",\"vendor_divergence\":").append(plan.vendorDivergence)
        append(",\"skipped\":\"").append(esc(
            plan.skipped.take(4).joinToString(",") { "${it.dimension.name.lowercase()}:${it.key}" },
        )).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n', '\r', '\t' -> sb.append(' ')
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
