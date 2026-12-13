package com.openminis.app.diagnostics.contract

/**
 * Board 20 P1: bounded RED four-tuple with a fixed-capacity histogram.
 *
 * OpenTelemetry semantic conventions call for rate/errors/duration, but this
 * repo has no metrics aggregation and no exporter. This object models the
 * aggregation with a hard label-cardinality bound and a 64-bucket histogram;
 * it never opens a socket, an OTLP receiver or a new dependency.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object MetricRegistryLite {

    const val TAG = "metric-registry-lite"
    const val POLICY_VERSION = "board20-2"
    const val LABEL_LIMIT = 64
    const val BUCKETS = 64
    const val BUCKET_WIDTH_MS = 250L

    data class Snapshot(
        val samples: Int,
        val errors: Int,
        val labels: Int,
        val droppedLabels: Int,
        val p50Ms: Long,
        val p95Ms: Long,
        val p99Ms: Long,
        val hasSamples: Boolean,
    )

    class Registry {
        private val labels = LinkedHashMap<String, LongArray>()
        private var dropped = 0

        fun record(label: String, durationMs: Long, ok: Boolean): Boolean {
            if (label !in labels && labels.size >= LABEL_LIMIT) {
                dropped++
                return false
            }
            val row = labels.getOrPut(label) { LongArray(BUCKETS + 2) }
            val b = (durationMs / BUCKET_WIDTH_MS).toInt().coerceIn(0, BUCKETS - 1)
            row[b]++
            if (!ok) row[BUCKETS]++
            row[BUCKETS + 1] += durationMs
            return true
        }

        fun snapshot(): Snapshot {
            var total = 0L; var errors = 0L; var sum = 0L
            val hist = LongArray(BUCKETS)
            for (row in labels.values) {
                for (b in 0 until BUCKETS) {
                    hist[b] += row[b]; total += row[b]
                }
                errors += row[BUCKETS]; sum += row[BUCKETS + 1]
            }
            fun percentile(q: Double): Long {
                if (total == 0L) return 0L
                val target = (total * q).toLong().coerceAtLeast(1)
                var acc = 0L
                for (b in 0 until BUCKETS) {
                    acc += hist[b]
                    if (acc >= target) return (b + 1) * BUCKET_WIDTH_MS
                }
                return BUCKETS * BUCKET_WIDTH_MS
            }
            return Snapshot(total.toInt(), errors.toInt(), labels.size, dropped,
                percentile(0.50), percentile(0.95), percentile(0.99), total > 0)
        }
    }

    fun registry() = Registry()

    /** 10,000 distinct labels must drop, not grow the registry. */
    fun cardinalityReplay(cases: Int = 10_000): Pair<Int, Int> {
        val r = Registry()
        repeat(cases) { r.record("label-%05d".format(it), 100L, true) }
        val s = r.snapshot()
        return s.labels to s.droppedLabels
    }

    private val REPLAY: Pair<Int, Int> by lazy { cardinalityReplay() }

    fun line(s: Snapshot = registry().run {
        record("default", 100L, true); snapshot()
    }): String = buildString(540) {
        val (labels, dropped) = REPLAY
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"label_limit\":").append(LABEL_LIMIT)
        append(",\"buckets\":").append(BUCKETS)
        append(",\"samples\":").append(s.samples)
        append(",\"errors\":").append(s.errors)
        append(",\"labels\":").append(s.labels)
        append(",\"p50_ms\":").append(s.p50Ms)
        append(",\"p95_ms\":").append(s.p95Ms)
        append(",\"p99_ms\":").append(s.p99Ms)
        append(",\"cardinality_replay_labels\":").append(labels)
        append(",\"cardinality_replay_dropped\":").append(dropped)
        append(",\"exporter_present\":false")
        append(",\"otlp_receiver_present\":false")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
