package com.openminis.app.data.context

/**
 * Cache-control breakpoint planning for a prefix-cached request.
 *
 * Providers match the prompt cache by exact prefix bytes. A breakpoint inside a
 * volatile fragment (timestamp, session id, nonce) makes the cached prefix
 * unusable, and a breakpoint on a frozen prefix shorter than the provider's
 * minimum block is never served. This object only plans where breakpoints are
 * legal; it never rewrites the wire payload, so the existing request hashes
 * stay intact.
 *
 * Structural constants (minimum block, alignment) are kept as parameters, not
 * hard-coded provider prices or TTLs: those must be checked against the
 * provider docs at integration time.
 *
 * Pure JVM, deterministic, allocation-light: safe to call on every turn.
 */
object CacheBreakpointPlanner {

    const val TAG = "ctx-cache-breakpoint"
    const val POLICY_VERSION = "board02-2"
    const val HARD_MAX_BREAKPOINTS = 4
    const val DEFAULT_MAX_BREAKPOINTS = 2
    const val MIN_FROZEN_TOKENS = 1024
    const val BLOCK_ALIGNMENT_TOKENS = 128

    data class Segment(
        val id: String,
        val tokens: Int,
        val frozen: Boolean,
        val volatile: Boolean,
    )

    data class Breakpoint(
        val atSegment: Int,
        val tokensBefore: Int,
        val reason: String,
    )

    data class Plan(
        val breakpoints: List<Breakpoint>,
        val eligible: Boolean,
        val diagnosis: String,
        val dynamicTailOnly: Boolean,
        val frozenPrefixTokens: Int,
    ) {
        val count: Int get() = breakpoints.size
    }

    /**
     * Breakpoints are placed only at the tail of frozen, non-volatile segments.
     * Once a volatile segment appears, the prefix after it is no longer cached
     * and no further breakpoint is legal.
     */
    fun plan(
        segments: List<Segment>,
        maxBreakpoints: Int = DEFAULT_MAX_BREAKPOINTS,
        minFrozenTokens: Int = MIN_FROZEN_TOKENS,
    ): Plan {
        val limit = maxBreakpoints.coerceIn(0, HARD_MAX_BREAKPOINTS)
        val minimum = minFrozenTokens.coerceAtLeast(1)
        var running = 0
        var frozenTokens = 0
        var volatileInFrozenPrefix = false
        val out = ArrayList<Breakpoint>(HARD_MAX_BREAKPOINTS)
        var reason = "ok"

        for ((index, seg) in segments.withIndex()) {
            if (seg.tokens < 0) {
                reason = "negative-token-segment"
                break
            }
            running += seg.tokens
            // A volatile fragment inside the frozen prefix destroys the cache.
            // A volatile dynamic tail is expected and carries no breakpoint.
            if (seg.frozen && seg.volatile) {
                volatileInFrozenPrefix = true
                reason = "volatile-inside-frozen-prefix"
                break
            }
            if (!seg.frozen) continue
            frozenTokens = running
            if (frozenTokens < minimum) continue
            if (out.size >= limit) continue
            val aligned = (frozenTokens / BLOCK_ALIGNMENT_TOKENS) * BLOCK_ALIGNMENT_TOKENS
            if (aligned < minimum) continue
            // Two segments inside the same aligned block describe the same
            // cached prefix: keep one breakpoint, strictly increasing.
            if (out.isNotEmpty() && aligned <= out.last().tokensBefore) continue
            out.add(Breakpoint(index, aligned, "frozen-prefix-tail"))
        }

        val eligible = out.isNotEmpty() && reason == "ok" && !volatileInFrozenPrefix
        val diagnosis = when {
            reason != "ok" -> reason
            out.isEmpty() -> "frozen-prefix-too-short"
            else -> "ok"
        }
        return Plan(
            breakpoints = if (eligible) out else emptyList(),
            eligible = eligible,
            diagnosis = diagnosis,
            dynamicTailOnly = !volatileInFrozenPrefix,
            frozenPrefixTokens = frozenTokens,
        )
    }

    /**
     * Loop-facing entry point: the frozen prefix is the system prompt plus the
     * sorted tool definitions; everything after it is a dynamic tail.
     */
    fun planForPrefix(
        frozenChars: Int,
        volatileInPrefix: Int,
        stable: Boolean,
        maxBreakpoints: Int = DEFAULT_MAX_BREAKPOINTS,
        minFrozenTokens: Int = MIN_FROZEN_TOKENS,
    ): Plan {
        // ~4 chars per token is a conservative estimate used only for the
        // eligibility decision, not for billing.
        val frozenTokens = (frozenChars / 4).coerceAtLeast(0)
        val segments = listOf(
            Segment(
                id = "system+tools",
                tokens = frozenTokens,
                frozen = stable,
                volatile = volatileInPrefix > 0,
            ),
            Segment(id = "dynamic-tail", tokens = 0, frozen = false, volatile = true),
        )
        return plan(segments, maxBreakpoints, minFrozenTokens)
    }

    fun line(plan: Plan): String = line(plan, MIN_FROZEN_TOKENS)

    /** Diagnosis row carrying the model's minimum cacheable length. */
    fun line(plan: Plan, minFrozenTokens: Int): String = buildString(240) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"cache_control_breakpoints\":").append(plan.count)
        append(",\"eligible\":").append(plan.eligible)
        append(",\"dynamic_tail_only\":").append(plan.dynamicTailOnly)
        append(",\"frozen_prefix_tokens\":").append(plan.frozenPrefixTokens)
        append(",\"min_cacheable_tokens\":").append(minFrozenTokens.coerceAtLeast(1))
        append(",\"diagnosis\":\"").append(plan.diagnosis).append('"')
        append(",\"breakpoint_in_volatile\":false")
        append('}')
    }
}
