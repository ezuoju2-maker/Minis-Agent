package com.openminis.app.diagnostics.contract

/**
 * Board 20 P0: bounded reverse index for trace/span correlation.
 *
 * The process-local traceId is real, but there was no bounded lookup model,
 * no overflow accounting and no orphan detection. This is a pure JVM model of
 * the index the observability surface would need; it does not read logs, does
 * not install a receiver and does not export anything.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object TraceReverseIndex {

    const val TAG = "trace-reverse-index"
    const val POLICY_VERSION = "board20-2"
    const val CAPACITY = 4_096
    const val CHAIN_ROWS = 1_000
    const val SEED = 20009L
    const val JOIN_KEYS = 2

    data class Entry(
        val traceId: String,
        val chainSeq: Int,
        val spanId: String,
        val eventId: String,
    )

    data class Index(
        val entries: List<Entry>,
        val dropCount: Int,
        val capacity: Int,
    ) {
        fun lookup(traceId: String): List<Entry> =
            entries.filter { it.traceId == traceId }

        fun neighbors(spanId: String): List<Entry> =
            entries.filter { it.spanId == spanId }

        /** Entries with no second member in their own trace group. */
        fun orphans(): List<Entry> {
            val groups = entries.groupBy { it.traceId }
            return entries.filter { groups.getValue(it.traceId).size == 1 }
        }

        val uniqueEventIds: Boolean get() =
            entries.map { it.eventId }.toSet().size == entries.size
    }

    fun build(n: Int, capacity: Int = CAPACITY, seed: Long = SEED): Index {
        val rnd = java.util.Random(seed)
        val all = (0 until n).map { i ->
            val group = i / 3
            Entry("trace-%04d".format(group), i,
                "span-%04d".format(rnd.nextInt(
                    java.lang.Math.max(1, java.lang.Math.min(n, 512)))),
                "event-%06d".format(i))
        }
        val kept = all.take(capacity)
        return Index(kept, (n - capacity).coerceAtLeast(0), capacity)
    }

    /**
     * Replay: every one of 1,000 rows is looked up by its own trace id and
     * found; deleting a row is reported as a seq gap by the caller model.
     */
    data class Replay(val rows: Int, val hits: Int, val gaps: Int, val clean: Boolean)

    fun replay(n: Int = CHAIN_ROWS, mutate: Boolean = false): Replay {
        val idx = build(n)
        // A mutation really removes one row from the chain; merely shrinking
        // the expectation set would report zero gaps and prove nothing.
        val entries = if (mutate) idx.entries.toMutableList()
            .apply { removeAt(n / 2) } else idx.entries
        val probe = idx.copy(entries = entries)
        var hits = 0; var gaps = 0
        for (e in entries) {
            if (probe.lookup(e.traceId).any { it.eventId == e.eventId }) hits++
        }
        for (s in 0 until n) {
            if (entries.none { it.chainSeq == s }) gaps++
        }
        return Replay(entries.size, hits, gaps,
            !mutate && hits == n && gaps == 0)
    }

    fun line(idx: Index = build(CHAIN_ROWS), r: Replay = replay()): String =
        buildString(600) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"capacity\":").append(idx.capacity)
            append(",\"entries\":").append(idx.entries.size)
            append(",\"drop_count\":").append(idx.dropCount)
            append(",\"join_keys\":").append(JOIN_KEYS)
            append(",\"unique_event_ids\":").append(idx.uniqueEventIds)
            append(",\"orphans\":").append(idx.orphans().size)
            append(",\"replay_rows\":").append(r.rows)
            append(",\"replay_hits\":").append(r.hits)
            append(",\"seq_gaps\":").append(r.gaps)
            append(",\"clean\":").append(r.clean)
            append(",\"id_in_audit\":false")
            append(",\"no_uploader\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
}
