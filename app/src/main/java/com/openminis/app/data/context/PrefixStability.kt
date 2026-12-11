package com.openminis.app.data.context

import com.openminis.app.data.model.AgentToolDefinition

/**
 * Prompt caching rewards an unchanged prefix. Two things in a phone agent tend
 * to break it: tool definitions whose order follows registration order, and a
 * system prompt that grows a timestamp, id or per-query retrieval block. Both
 * are invisible from the usage line a provider returns, so they are measured
 * here before the request is built.
 *
 * Pure, dependency-free, allocation-light: safe to call on every turn.
 */
object PrefixStability {

    const val TAG = "ctx-prefix"

    data class ToolOrder(val tools: List<AgentToolDefinition>, val reordered: Boolean)

    /** Deterministic order. Tool dispatch is by name, so order carries no meaning. */
    fun stableOrder(tools: List<AgentToolDefinition>): ToolOrder {
        if (tools.size < 2) return ToolOrder(tools, false)
        val sorted = tools.sortedBy { it.name }
        val changed = sorted.indices.any { sorted[it] !== tools[it] }
        return ToolOrder(if (changed) sorted else tools, changed)
    }

    /** One canonical string: sorted tools, sorted parameter names, sorted required. */
    fun canonical(tools: List<AgentToolDefinition>): String = buildString(256) {
        for (tool in stableOrder(tools).tools) {
            append(tool.name).append('|').append(tool.description.length).append(':')
            append(fnv(tool.description)).append('|')
            for (key in tool.parameters.keys.sorted()) {
                val p = tool.parameters.getValue(key)
                append(key).append(':').append(p.type).append(':').append(p.description.length)
                append(':').append(fnv(p.description)).append(',')
                p.enumValues?.sorted()?.forEach { append('e').append(it).append(',') }
            }
            append('|').append(tool.required.sorted().joinToString(","))
            append('\n')
        }
    }

    /** FNV-1a 64, rendered as fixed-width hex. Stable across processes and JVMs. */
    fun fnv(text: String): String {
        var h = 0xcbf29ce484222325UL
        for (ch in text) {
            h = h xor ch.code.toULong()
            h *= 0x100000001b3UL
        }
        return java.lang.Long.toUnsignedString(h.toLong(), 16).padStart(16, '0')
    }

    fun fingerprint(systemPrompt: String?, tools: List<AgentToolDefinition>): String =
        fnv((systemPrompt ?: "") + "\u0000" + canonical(tools))

    data class VolatileSpan(val at: Int, val kind: String, val sample: String)

    private val VOLATILE: List<Pair<String, Regex>> = listOf(
        "iso-datetime" to Regex("""\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(:\d{2})?"""),
        "clock" to Regex("""\b\d{2}:\d{2}:\d{2}\b"""),
        "uuid" to Regex("""\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b"""),
        "long-id" to Regex("""\b\d{10,}\b"""),
    )

    /** Fragments that change between turns and would split a cached prefix. */
    fun volatileSpans(systemPrompt: String?): List<VolatileSpan> {
        val s = systemPrompt ?: return emptyList()
        val out = ArrayList<VolatileSpan>(4)
        for ((kind, re) in VOLATILE) {
            re.findAll(s).take(3).forEach { m ->
                out.add(VolatileSpan(m.range.first, kind, m.value.take(32)))
            }
        }
        return out.sortedBy { it.at }
    }

    data class Delta(val stable: Boolean, val firstDiffAt: Int, val reason: String)

    fun compare(previous: String?, current: String?): Delta {
        if (previous == null) return Delta(true, -1, "first-turn")
        if (previous == current) return Delta(true, -1, "unchanged")
        val a = previous
        val b = current ?: ""
        val n = minOf(a.length, b.length)
        var i = 0
        while (i < n && a[i] == b[i]) i++
        return Delta(false, i, "prefix-changed")
    }

    /**
     * Attribute a prefix change to signals the caller can actually observe.
     * A fingerprint is a hash: it cannot name the block that changed on its
     * own. Model tier switches are expected misses and must not raise the
     * same alarm as a stray timestamp or a changed tool set.
     */
    enum class DriftReason(val wire: String) {
        FIRST_TURN("first-turn"),
        UNCHANGED("unchanged"),
        TOOL_SET_CHANGED("tool_set_changed"),
        SYSTEM_TEMPLATE("system_template"),
        MODEL_TIER_SWITCH("model_tier_switch"),
        COMPACTION("compaction"),
        TTL_EXPIRED("ttl_expired"),
        BREAKPOINT_MOVED("breakpoint_moved"),
        UNKNOWN("prefix-changed"),
    }

    fun classify(
        previous: String?,
        current: String?,
        volatileInPrefix: Int,
        toolCount: Int,
        previousToolCount: Int,
        modelTierChanged: Boolean = false,
        compactionHappened: Boolean = false,
    ): DriftReason = when {
        previous == null -> DriftReason.FIRST_TURN
        modelTierChanged -> DriftReason.MODEL_TIER_SWITCH
        compactionHappened -> DriftReason.COMPACTION
        previous == current -> DriftReason.UNCHANGED
        toolCount != previousToolCount -> DriftReason.TOOL_SET_CHANGED
        volatileInPrefix > 0 -> DriftReason.SYSTEM_TEMPLATE
        else -> DriftReason.UNKNOWN
    }

    fun driftLine(
        sequence: Int,
        turn: Int,
        reason: DriftReason,
        stable: Boolean,
        fingerprint: String,
    ): String = buildString(180) {
        append("{\"seq\":").append(sequence)
        append(",\"turn\":").append(turn)
        append(",\"event\":\"ctx-prefix-drift\"")
        append(",\"reason\":\"").append(esc(reason.wire)).append('"')
        append(",\"stable\":").append(stable)
        append(",\"prefix\":\"").append(esc(fingerprint)).append('"')
        append('}')
    }

    fun line(
        sequence: Int,
        turn: Int,
        fingerprint: String,
        toolCount: Int,
        volatileCount: Int,
        stable: Boolean,
        firstDiffAt: Int,
    ): String = buildString(200) {
        append("{\"seq\":").append(sequence)
        append(",\"turn\":").append(turn)
        append(",\"prefix\":\"").append(esc(fingerprint)).append('"')
        append(",\"tools\":").append(toolCount)
        append(",\"volatile\":").append(volatileCount)
        append(",\"stable\":").append(stable)
        append(",\"first_diff_at\":").append(firstDiffAt)
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            else -> sb.append(ch)
        }
        return sb.toString()
    }
}
