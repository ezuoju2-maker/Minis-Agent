package com.openminis.app.data.context

import java.util.Locale

/**
 * Model-aware cache breakpoint policy.
 *
 * A breakpoint on a frozen prefix shorter than the provider's minimum
 * cacheable length is silently ignored: the usage line reports zero cache
 * creation and zero cache read, and the run pays full prefill on every turn.
 * The minimum is model-dependent (documented range 512–4,096 tokens), so a
 * single 1,024-token constant cannot be correct for every model [1].
 *
 * [verify] checks the breakpoints a provider is about to put on the wire:
 * count, volatile placement, frozen-prefix length and cross-turn stability.
 * It is deliberately a checker, not a wire rewriter: the request bytes are
 * pinned by golden-session snapshots, so a policy change must be measured
 * against those recordings before it is allowed to alter them.
 *
 * Pure JVM: no Android, no org.json, deterministic. Model tiers are a lookup
 * table, not billing data; re-check against the provider docs when adding a
 * new family.
 */
object CacheBreakpointPolicy {

    const val TAG = "ctx-cache-policy"
    const val POLICY_VERSION = "board02-3"
    const val MAX_BREAKPOINTS = 4
    const val DEFAULT_MIN_CACHEABLE_TOKENS = 1024

    enum class Tier(val minTokens: Int, val wire: String) {
        SMALL(512, "512"),
        STANDARD(1_024, "1024"),
        LARGE(4_096, "4096"),
    }

    /**
     * Model ids are matched case-insensitively. An unknown id uses STANDARD:
     * under-estimating keeps a breakpoint that may not be served (wasted write),
     * over-estimating drops one that would have been served. Neither is fatal,
     * and both are visible in the [Verdict] diagnosis.
     */
    fun tierFor(modelId: String?): Tier {
        val id = modelId.orEmpty().lowercase(Locale.US)
        if (id.isEmpty()) return Tier.STANDARD
        return when {
            // Documented 4,096-token minimums for these families.
            id.contains("opus-4-5") || id.contains("opus-4-6") ||
                id.contains("opus-4.5") || id.contains("opus-4.6") ||
                id.contains("opus-4-7") || id.contains("opus-4.7") ||
                id.contains("haiku-4-5") || id.contains("haiku-4.5") -> Tier.LARGE
            id.contains("fable") -> Tier.SMALL
            else -> Tier.STANDARD
        }
    }

    fun minCacheableTokens(modelId: String?): Int = tierFor(modelId).minTokens

    data class Breakpoint(
        val id: String,
        val tokensBefore: Int,
        val frozen: Boolean,
        val volatile: Boolean,
    )

    data class Verdict(
        val valid: Boolean,
        val breakpointCount: Int,
        val minTokens: Int,
        val frozenPrefixTokens: Int,
        val stablePrefix: Boolean,
        val reasons: List<String>,
    )

    /**
     * @param previousFrozenIds frozen breakpoint ids of the previous turn. A
     * frozen breakpoint that disappears means the cached prefix moved.
     */
    fun verify(
        breakpoints: List<Breakpoint>,
        minTokens: Int = DEFAULT_MIN_CACHEABLE_TOKENS,
        previousFrozenIds: Set<String> = emptySet(),
    ): Verdict {
        val reasons = mutableListOf<String>()
        val effectiveMin = minTokens.coerceAtLeast(1)
        if (breakpoints.size > MAX_BREAKPOINTS) {
            reasons.add("too-many-breakpoints:${breakpoints.size}")
        }
        if (breakpoints.any { it.volatile }) reasons.add("breakpoint-in-volatile")
        if (breakpoints.any { it.tokensBefore < 0 }) reasons.add("negative-tokens-before")

        var previous = -1
        for (bp in breakpoints) {
            if (bp.tokensBefore <= previous) {
                reasons.add("non-monotonic-tokens-before:${bp.id}")
                break
            }
            previous = bp.tokensBefore
        }

        val frozen = breakpoints.filter { it.frozen && !it.volatile }
        val frozenTokens = frozen.maxOfOrNull { it.tokensBefore } ?: 0
        if (frozen.isEmpty()) {
            reasons.add("no-frozen-breakpoint")
        } else if (frozenTokens < effectiveMin) {
            reasons.add("frozen-prefix-below-min:$frozenTokens/$effectiveMin")
        }

        val currentFrozenIds = frozen.map { it.id }.toSet()
        val stable = previousFrozenIds.isEmpty() || currentFrozenIds.containsAll(previousFrozenIds)
        if (!stable) reasons.add("frozen-breakpoints-moved")

        return Verdict(
            valid = reasons.isEmpty(),
            breakpointCount = breakpoints.size,
            minTokens = effectiveMin,
            frozenPrefixTokens = frozenTokens,
            stablePrefix = stable,
            reasons = reasons.toList(),
        )
    }

    /** Convert a planner result into the wire-shaped breakpoints to be checked. */
    fun fromPlan(plan: CacheBreakpointPlanner.Plan): List<Breakpoint> =
        plan.breakpoints.map { bp ->
            Breakpoint(
                id = "seg-${bp.atSegment}",
                tokensBefore = bp.tokensBefore,
                frozen = true,
                volatile = false,
            )
        }

    fun line(v: Verdict): String = buildString(220) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"breakpoints\":").append(v.breakpointCount)
        append(",\"min_cacheable_tokens\":").append(v.minTokens)
        append(",\"frozen_prefix_tokens\":").append(v.frozenPrefixTokens)
        append(",\"stable_prefix\":").append(v.stablePrefix)
        append(",\"valid\":").append(v.valid)
        append(",\"reasons\":\"").append(esc(v.reasons.joinToString(","))).append('"')
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
