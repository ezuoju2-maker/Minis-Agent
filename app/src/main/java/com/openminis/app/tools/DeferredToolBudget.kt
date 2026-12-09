package com.openminis.app.tools

import com.openminis.app.data.model.AgentToolDefinition

/**
 * Threshold-based deferred tool loading.
 *
 * `docs/tools.md` records the gap itself: every definition is sent in full on
 * every turn, and the MCP `auto:5` recommendation (defer once tool schemas
 * reach 1–5% of the window) is "the next step, not something this file claims
 * is done". Anthropic's Tool Search Tool measures the alternative: 50+ MCP
 * tools fell from ~72K to ~3K tokens, an 85% reduction, and Opus 4's tool
 * selection rose from 49% to 74%. Critically, deferred tools are excluded from
 * the initial prompt entirely, so the system prompt and the core tool block
 * stay cacheable — deferral does not break prompt caching.
 *
 * The repository already has the discovery half (`tool_search` +
 * `ToolCatalog.searchRanked`). What is missing is the *measurement and the
 * policy*: knowing what share of the window the schema block consumes, and
 * deciding which definitions must stay resident. This object supplies that
 * without changing which definitions are sent in this round: it emits one
 * `tool-defer` line per turn with the measured share, the resident set, the
 * cold tail and the tokens a behavioural switch would free. The switch itself
 * is deliberately left behind a CI green light so the 32 golden-session wire
 * hashes keep their contract.
 *
 * Pure JVM, deterministic, stable ordering: safe next to `PrefixStability`.
 */
object DeferredToolBudget {

    const val TAG = "tool-defer"

    /** MCP `auto:5`: defer the cold tail once schemas reach ~5% of the window. */
    const val DEFAULT_THRESHOLD = 0.05
    const val PER_TOOL_OVERHEAD = 24
    const val PER_PARAM_OVERHEAD = 12
    const val CHARS_PER_TOKEN = 4

    /** Discovery entry point must always be resident, or deferral is a dead end. */
    val DEFAULT_ALWAYS_VISIBLE: Set<String> = setOf("tool_search", "mcp_call")

    data class Plan(
        val tools: Int,
        val schemaTokens: Int,
        val window: Int,
        val ratio: Double,
        val threshold: Double,
        val triggered: Boolean,
        val visible: List<String>,
        val deferred: List<String>,
        val savedTokens: Int,
    ) {
        val deferredCount: Int get() = deferred.size
    }

    /** Rough wire size of one tool definition; deterministic and calibration-friendly. */
    fun estimate(def: AgentToolDefinition): Int {
        var chars = def.name.length + def.description.length + PER_TOOL_OVERHEAD
        for ((key, p) in def.parameters) {
            chars += key.length + p.type.length + p.description.length + PER_PARAM_OVERHEAD
            p.enumValues?.let { chars += it.sumOf { v -> v.length + 2 } }
        }
        chars += def.required.sumOf { it.length + 2 }
        return (chars + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN
    }

    /**
     * Resident set = discovery tools, then AUTO-tier tools, then name order.
     * The resident budget is `window * threshold`; anything past it is deferred.
     * A healthy prefix (share below threshold) keeps every definition.
     */
    fun plan(
        defs: List<AgentToolDefinition>,
        window: Int,
        threshold: Double = DEFAULT_THRESHOLD,
        alwaysVisible: Set<String> = DEFAULT_ALWAYS_VISIBLE,
    ): Plan {
        require(window > 0) { "window must be positive" }
        val t = threshold.coerceIn(0.01, 0.50)
        val sized = defs.associate { it.name to estimate(it) }
        val total = sized.values.sum()
        val ratio = total.toDouble() / window.toDouble()
        val names = defs.map { it.name }
        if (ratio <= t || defs.size <= alwaysVisible.size + 2) {
            return Plan(defs.size, total, window, ratio, t, false, names.sorted(), emptyList(), 0)
        }

        val budget = (window * t).toInt().coerceAtLeast(1)
        val priority = Comparator<AgentToolDefinition> { a, b ->
            val pa = priorityOf(a.name, alwaysVisible)
            val pb = priorityOf(b.name, alwaysVisible)
            if (pa != pb) pa - pb else a.name.compareTo(b.name)
        }
        val ordered = defs.sortedWith(priority)
        val visible = ArrayList<String>(defs.size)
        val deferred = ArrayList<String>()
        var spent = 0
        var saved = 0
        for (def in ordered) {
            val cost = sized.getValue(def.name)
            val mustKeep = def.name in alwaysVisible
            if (!mustKeep && spent + cost > budget && visible.size >= alwaysVisible.size) {
                deferred.add(def.name)
                saved += cost
            } else {
                visible.add(def.name)
                spent += cost
            }
        }
        // Stable, cache-friendly output order — independent of registration order.
        val visibleSorted = visible.sorted()
        val deferredSorted = deferred.sorted()
        return Plan(
            defs.size, total, window, ratio, t, true,
            visibleSorted, deferredSorted, saved,
        )
    }

    private fun priorityOf(name: String, alwaysVisible: Set<String>): Int = when {
        name in alwaysVisible -> 0
        ToolCallPolicy.resolve(name).tier == ToolCallPolicy.Tier.AUTO -> 1
        else -> 2
    }

    fun line(turn: Int, p: Plan): String = buildString(240) {
        append("{\"turn\":").append(turn)
        append(",\"tools\":").append(p.tools)
        append(",\"schema_tokens\":").append(p.schemaTokens)
        append(",\"window\":").append(p.window)
        append(",\"ratio\":").append(String.format(java.util.Locale.US, "%.4f", p.ratio))
        append(",\"threshold\":").append(String.format(java.util.Locale.US, "%.4f", p.threshold))
        append(",\"triggered\":").append(p.triggered)
        append(",\"visible\":").append(p.visible.size)
        append(",\"deferred\":").append(p.deferredCount)
        append(",\"saved_tokens\":").append(p.savedTokens)
        append(",\"diagnosis\":\"").append(
            when {
                !p.triggered -> "within-budget"
                p.savedTokens > 0 -> "defer-cold-tail"
                else -> "over-budget-no-cold-tail"
            },
        ).append('"')
        append('}')
    }
}
