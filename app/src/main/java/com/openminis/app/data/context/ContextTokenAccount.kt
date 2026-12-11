package com.openminis.app.data.context

/**
 * Per-turn token account with an offline replay diff.
 *
 * A usage line mixes three different costs: billed tokens (what the provider
 * charges), prefill pressure (what the phone must hold in its context window)
 * and cache reads (billed, but they do not grow the local window). Collapsing
 * them into one number is why a "cheap" run can still overflow a 48K window.
 * This account keeps the columns separate and can be exported as NDJSON so a
 * recorded run can be replayed and diffed.
 *
 * Pure JVM: no Android, no org.json, deterministic.
 */
class ContextTokenAccount {

    /** Why this turn's numbers exist at all. Absent usage is not a zero-cost turn. */
    enum class UsageBasis(val wire: String) {
        REPORTED("reported"),
        NORMALIZED_FALLBACK("normalized-fallback"),
        ESTIMATED("estimated"),
        MISSING("missing");

        companion object {
            fun fromWire(raw: String?): UsageBasis =
                values().firstOrNull { it.wire == raw } ?: REPORTED
        }
    }

    companion object {
        const val TAG = "ctx-token-account"
        const val POLICY_VERSION = "board02-1"
        const val CONSERVATIVE_AFTER_MISSING = 2
        /** Only these three field groups may differ between two replays. */
        val DIFFABLE_GROUPS = listOf("context_messages", "compaction", "token_accounting")
    }

    data class Entry(
        val turn: Int,
        val input: Long,
        val output: Long,
        val cacheRead: Long,
        val cacheWrite: Long,
        val compactionCost: Long,
        val toolResultTokens: Long,
        val offloadSavedTokens: Long,
        val contextTokens: Long,
        val usageBasis: UsageBasis = UsageBasis.REPORTED,
        val estimatedInputTokens: Long = 0L,
        val estimateError: Long = 0L,
        val usageMissingStreak: Int = 0,
        val conservative: Boolean = false,
    ) {
        /** Billed: everything the provider counts, cache reads included. */
        val billed: Long get() = input + output + cacheRead + cacheWrite + compactionCost
        /** Local window pressure: cached reads do not have to be held locally. */
        val prefill: Long get() = input + output + compactionCost + toolResultTokens
        val saved: Long get() = offloadSavedTokens
    }

    data class Totals(
        val turns: Int,
        val billed: Long,
        val prefill: Long,
        val cacheRead: Long,
        val compactionCost: Long,
        val offloadSaved: Long,
    )

    private val entries = ArrayList<Entry>()
    private var consecutiveMissing = 0
    private var conservativeMode = false

    /** A tripped circuit stays tripped until the caller explicitly clears it. */
    fun resetConservative() {
        conservativeMode = false
        consecutiveMissing = 0
    }

    fun record(
        turn: Int,
        input: Long,
        output: Long,
        cacheRead: Long,
        cacheWrite: Long,
        compactionCost: Long = 0L,
        toolResultTokens: Long = 0L,
        offloadSavedTokens: Long = 0L,
        contextTokens: Long = 0L,
        usageBasis: UsageBasis = UsageBasis.REPORTED,
        estimatedInputTokens: Long = 0L,
    ): Entry {
        if (usageBasis == UsageBasis.MISSING) {
            consecutiveMissing++
            if (consecutiveMissing >= CONSERVATIVE_AFTER_MISSING) conservativeMode = true
        } else {
            consecutiveMissing = 0
        }
        val reportedInput = input.coerceAtLeast(0)
        val estimate = estimatedInputTokens.coerceAtLeast(0)
        val error = if (usageBasis == UsageBasis.REPORTED && estimate > 0) estimate - reportedInput else 0L
        val e = Entry(
            turn, reportedInput, output.coerceAtLeast(0),
            cacheRead.coerceAtLeast(0), cacheWrite.coerceAtLeast(0),
            compactionCost.coerceAtLeast(0), toolResultTokens.coerceAtLeast(0),
            offloadSavedTokens.coerceAtLeast(0), contextTokens.coerceAtLeast(0),
            usageBasis, if (usageBasis == UsageBasis.MISSING) estimate else 0L,
            error, consecutiveMissing, conservativeMode,
        )
        entries.add(e)
        return e
    }

    fun snapshot(): List<Entry> = entries.toList()

    fun totals(): Totals = Totals(
        turns = entries.size,
        billed = entries.sumOf { it.billed },
        prefill = entries.sumOf { it.prefill },
        cacheRead = entries.sumOf { it.cacheRead },
        compactionCost = entries.sumOf { it.compactionCost },
        offloadSaved = entries.sumOf { it.saved },
    )

    /** (baseline - treatment) / baseline, clamped to [0,1]. */
    fun savingRate(baselineBilled: Long): Double {
        if (baselineBilled <= 0L) return 0.0
        val delta = baselineBilled - totals().billed
        return (delta.toDouble() / baselineBilled.toDouble()).coerceIn(0.0, 1.0)
    }

    fun line(e: Entry): String = buildString(220) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"turn\":").append(e.turn)
        append(",\"input\":").append(e.input)
        append(",\"output\":").append(e.output)
        append(",\"cache_read\":").append(e.cacheRead)
        append(",\"cache_write\":").append(e.cacheWrite)
        append(",\"compaction_cost\":").append(e.compactionCost)
        append(",\"tool_result_tokens\":").append(e.toolResultTokens)
        append(",\"offload_saved_tokens\":").append(e.offloadSavedTokens)
        append(",\"context_tokens\":").append(e.contextTokens)
        append(",\"billed\":").append(e.billed)
        append(",\"prefill\":").append(e.prefill)
        append(",\"usage_basis\":\"").append(e.usageBasis.wire).append('"')
        append(",\"estimated_input\":").append(e.estimatedInputTokens)
        append(",\"estimate_error\":").append(e.estimateError)
        append(",\"usage_missing_streak\":").append(e.usageMissingStreak)
        append(",\"conservative\":").append(e.conservative)
        append('}')
    }

    fun toJsonl(): String = buildString {
        for (e in entries) append(line(e)).append('\n')
    }

    /** Replay: bad lines are skipped, never silently repaired. */
    fun loadJsonl(text: String): Int {
        entries.clear()
        var loaded = 0
        for (raw in text.lineSequence()) {
            if (raw.isBlank()) continue
            val e = parseLine(raw) ?: continue
            entries.add(e)
            loaded++
        }
        val last = entries.lastOrNull()
        consecutiveMissing = last?.usageMissingStreak ?: 0
        conservativeMode = last?.conservative ?: false
        return loaded
    }

    /**
     * Offline replay diff. Returns the names of columns that differ; an empty
     * list means the replay is byte-consistent. Only the three DIFFABLE_GROUPS
     * are accepted as legitimate sources of variation.
     */
    fun diff(other: ContextTokenAccount): List<String> {
        val a = snapshot()
        val b = other.snapshot()
        val out = ArrayList<String>()
        if (a.size != b.size) out.add("turn_count")
        for (i in 0 until minOf(a.size, b.size)) {
            val x = a[i]
            val y = b[i]
            if (x.turn != y.turn) out.add("turn[$i].turn")
            if (x.input != y.input) out.add("turn[$i].input")
            if (x.output != y.output) out.add("turn[$i].output")
            if (x.cacheRead != y.cacheRead) out.add("turn[$i].cache_read")
            if (x.cacheWrite != y.cacheWrite) out.add("turn[$i].cache_write")
            if (x.compactionCost != y.compactionCost) out.add("turn[$i].compaction")
            if (x.toolResultTokens != y.toolResultTokens) out.add("turn[$i].context_messages")
            if (x.offloadSavedTokens != y.offloadSavedTokens) out.add("turn[$i].context_messages")
            if (x.contextTokens != y.contextTokens) out.add("turn[$i].context_messages")
            if (x.usageBasis != y.usageBasis) out.add("turn[$i].usage_basis")
        }
        return out.distinct()
    }

    private fun parseLine(raw: String): Entry? {
        // Hand-rolled: production sources must not depend on org.json.
        fun textField(key: String): String? {
            val needle = "\"$key\":\""
            val at = raw.indexOf(needle)
            if (at < 0) return null
            val start = at + needle.length
            val end = raw.indexOf('"', start)
            return if (end < 0) null else raw.substring(start, end)
        }
        fun field(key: String): Long? {
            val needle = "\"$key\":"
            val at = raw.indexOf(needle) + needle.length
            if (at < needle.length) return null
            var end = at
            while (end < raw.length && (raw[end].isDigit() || raw[end] == '-')) end++
            return raw.substring(at, end).toLongOrNull()
        }
        return Entry(
            turn = field("turn")?.toInt() ?: return null,
            input = field("input") ?: return null,
            output = field("output") ?: return null,
            cacheRead = field("cache_read") ?: return null,
            cacheWrite = field("cache_write") ?: return null,
            compactionCost = field("compaction_cost") ?: return null,
            toolResultTokens = field("tool_result_tokens") ?: return null,
            offloadSavedTokens = field("offload_saved_tokens") ?: return null,
            contextTokens = field("context_tokens") ?: return null,
            usageBasis = UsageBasis.fromWire(textField("usage_basis")),
            estimatedInputTokens = field("estimated_input") ?: 0L,
            estimateError = field("estimate_error") ?: 0L,
            usageMissingStreak = field("usage_missing_streak")?.toInt() ?: 0,
            conservative = raw.contains("\"conservative\":true"),
        )
    }
}
