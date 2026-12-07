package com.openminis.app.tools

/**
 * Per-tool health, aggregated from the execution path. TraceLog keeps the event
 * stream; this keeps the rollup a maintainer actually reads: which tool is
 * called most, which fails often, and how long each takes.
 *
 * Bounded: at most `maxTools` tools and `samplesPerTool` recent durations each.
 */
class ToolHealth(
    private val maxTools: Int = 256,
    private val samplesPerTool: Int = 200,
) {

    data class Stat(
        val name: String,
        val calls: Int,
        val failures: Int,
        val cacheHits: Int,
        val totalMs: Long,
        val maxMs: Long,
        val p95Ms: Long,
    ) {
        val successRate: Double get() = if (calls == 0) 0.0 else (calls - failures).toDouble() / calls
        val avgMs: Long get() = if (calls == 0) 0L else totalMs / calls
    }

    private class Acc {
        var calls = 0
        var failures = 0
        var cacheHits = 0
        var totalMs = 0L
        var maxMs = 0L
        val durations = ArrayList<Long>()
    }

    private val lock = Any()
    private val acc = LinkedHashMap<String, Acc>()

    fun record(name: String, ok: Boolean, durationMs: Long, cached: Boolean = false) {
        val key = name.take(64).ifEmpty { "?" }
        synchronized(lock) {
            val a = acc.getOrPut(key) {
                if (acc.size >= maxTools) {
                    val first = acc.keys.firstOrNull()
                    if (first != null) acc.remove(first)
                }
                Acc()
            }
            a.calls++
            if (!ok) a.failures++
            if (cached) a.cacheHits++
            val ms = durationMs.coerceAtLeast(0L)
            if (!cached) {
                a.totalMs += ms
                if (ms > a.maxMs) a.maxMs = ms
                a.durations.add(ms)
                if (a.durations.size > samplesPerTool) a.durations.removeAt(0)
            }
        }
    }

    fun snapshot(): List<Stat> = synchronized(lock) {
        acc.map { (name, a) ->
            val sorted = a.durations.sorted()
            val p95 = if (sorted.isEmpty()) 0L else sorted[((sorted.size - 1) * 0.95).toInt()]
            Stat(name, a.calls, a.failures, a.cacheHits, a.totalMs, a.maxMs, p95)
        }
    }

    /** High-use, low-success tools first: the ones whose description or behaviour needs fixing. */
    fun worst(minCalls: Int = 3): List<Stat> = snapshot()
        .filter { it.calls >= minCalls }
        .sortedWith(compareBy<Stat> { it.successRate }.thenByDescending { it.calls })

    fun totalCalls(): Int = synchronized(lock) { acc.values.sumOf { it.calls } }

    fun ndjson(): String = buildString {
        for (s in snapshot()) {
            append("{\"tool\":\"").append(esc(s.name)).append('"')
            append(",\"calls\":").append(s.calls)
            append(",\"failures\":").append(s.failures)
            append(",\"cache_hits\":").append(s.cacheHits)
            append(",\"success_rate\":").append(String.format(java.util.Locale.US, "%.3f", s.successRate))
            append(",\"avg_ms\":").append(s.avgMs)
            append(",\"p95_ms\":").append(s.p95Ms)
            append("}\n")
        }
    }

    fun clear() = synchronized(lock) { acc.clear() }

    private fun esc(raw: String): String = raw
        .replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n")

    companion object {
        val shared = ToolHealth()
    }
}
