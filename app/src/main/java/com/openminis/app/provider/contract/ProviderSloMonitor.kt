package com.openminis.app.provider.contract

/**
 * Per-provider service-level signal (board 11, second layer).
 *
 * `StreamPerfMonitor` measures our own flattening and frame cost; it never
 * knows which provider produced a turn. `CostAttribution` converts one usage
 * block into span attributes. Neither answers the operational question a
 * multi-provider client actually has: **is this endpoint getting slower,
 * flakier or colder than it was an hour ago, and on which model?**
 *
 * This object keeps a bounded, in-memory window per provider/model pair and
 * derives four signals from it:
 *
 *  - p50 / p95 time-to-first-content (a 12 s p95 is the "user thinks it hung"
 *    zone; a p50 move matters less than the tail),
 *  - success rate over the window,
 *  - cache-hit rate, with a collapse alert when the second half of the window
 *    is 25 points below the first half (the documented "prompt cache silently
 *    stopped matching" failure),
 *  - error diversity: three or more distinct failure classes in one window
 *    means the endpoint is not failing one way, so a single retry policy is
 *    the wrong response.
 *
 * Cost per successful request is deliberately **token-based** here:
 * `CostAttribution` still refuses to ship a price table, because a stale
 * dollar figure is worse than none. A caller that has a price can multiply
 * `tokensPerSuccess` itself.
 *
 * Pure JVM: no Android, no org.json, no network, no key material. Every line
 * is a redacted NDJSON record with `security_boundary: false`.
 */
object ProviderSloMonitor {

    const val TAG = "provider-slo"
    const val POLICY_VERSION = "board11-2"

    /** Samples kept per provider. 96 covers two long turns plus retries. */
    const val WINDOW = 96

    /** Fewer samples than this is noise, not a signal. */
    const val MIN_SAMPLES_FOR_ALERT = 6

    const val TTFT_P95_ALERT_MS = 12_000L
    const val SUCCESS_RATE_ALERT = 0.80
    const val ERROR_DIVERSITY_ALERT = 3
    const val CACHE_COLLAPSE_POINTS = 0.25
    const val CACHE_MIN_INPUT_TOKENS = 1_000L

    data class Sample(
        val atMs: Long,
        val ttftMs: Long,
        val totalMs: Long,
        val success: Boolean,
        val inputTokens: Int,
        val outputTokens: Int,
        val cachedInputTokens: Int,
        val errorClass: String?,
    )

    data class Snapshot(
        val providerId: String,
        val samples: Int,
        val successes: Int,
        val successRate: Double,
        val p50TtftMs: Long,
        val p95TtftMs: Long,
        val p95TotalMs: Long,
        val cacheHitRate: Double,
        val cachedInputTokens: Long,
        val inputTokens: Long,
        val tokensPerSuccess: Long,
        val errorClasses: Map<String, Int>,
    ) {
        val errorDiversity: Int get() = errorClasses.size
    }

    enum class AlertKind { TTFT_P95, SUCCESS_RATE, ERROR_DIVERSITY, CACHE_COLLAPSE }

    data class Alert(
        val providerId: String,
        val kind: AlertKind,
        val value: Double,
        val threshold: Double,
        val detail: String,
    )

    private val windows = HashMap<String, ArrayDeque<Sample>>()

    @Synchronized
    fun reset() {
        windows.clear()
    }

    @Synchronized
    fun size(): Int = windows.size

    private fun key(providerId: String): String =
        providerId.trim().lowercase().ifEmpty { "unnamed" }

    /**
     * One finished attempt. `ttftMs` is the time to the first content-bearing
     * chunk, not to the first byte: an SSE keep-alive is not a token.
     */
    @Synchronized
    fun record(
        providerId: String,
        ttftMs: Long,
        totalMs: Long,
        success: Boolean,
        inputTokens: Int = 0,
        outputTokens: Int = 0,
        cachedInputTokens: Int = 0,
        errorClass: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val k = key(providerId)
        val deque = windows.getOrPut(k) { ArrayDeque() }
        deque.addLast(
            Sample(
                atMs = nowMs,
                ttftMs = ttftMs.coerceAtLeast(0L),
                totalMs = totalMs.coerceAtLeast(0L),
                success = success,
                inputTokens = inputTokens.coerceAtLeast(0),
                outputTokens = outputTokens.coerceAtLeast(0),
                cachedInputTokens = cachedInputTokens.coerceAtLeast(0),
                errorClass = errorClass?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
            ),
        )
        while (deque.size > WINDOW) deque.removeFirst()
    }

    @Synchronized
    fun snapshot(providerId: String): Snapshot {
        val samples = windows[key(providerId)]?.toList().orEmpty()
        return snapshotOf(key(providerId), samples)
    }

    fun snapshotOf(providerId: String, samples: List<Sample>): Snapshot {
        if (samples.isEmpty()) {
            return Snapshot(
                providerId = providerId, samples = 0, successes = 0, successRate = 0.0,
                p50TtftMs = 0L, p95TtftMs = 0L, p95TotalMs = 0L, cacheHitRate = 0.0,
                cachedInputTokens = 0L, inputTokens = 0L, tokensPerSuccess = 0L,
                errorClasses = emptyMap(),
            )
        }
        val successes = samples.count { it.success }
        val ttfts = samples.map { it.ttftMs }.sorted()
        val totals = samples.map { it.totalMs }.sorted()
        val input = samples.sumOf { it.inputTokens.toLong() }
        val cached = samples.sumOf { it.cachedInputTokens.toLong() }
        val tokens = samples.sumOf { (it.inputTokens + it.outputTokens).toLong() }
        val errors = HashMap<String, Int>()
        for (s in samples) s.errorClass?.let { errors[it] = (errors[it] ?: 0) + 1 }
        return Snapshot(
            providerId = providerId,
            samples = samples.size,
            successes = successes,
            successRate = successes.toDouble() / samples.size,
            p50TtftMs = percentile(ttfts, 0.50),
            p95TtftMs = percentile(ttfts, 0.95),
            p95TotalMs = percentile(totals, 0.95),
            cacheHitRate = if (input > 0) cached.toDouble() / input else 0.0,
            cachedInputTokens = cached,
            inputTokens = input,
            tokensPerSuccess = if (successes > 0) tokens / successes else 0L,
            errorClasses = errors.toSortedMap(),
        )
    }

    /**
     * Nearest-rank percentile on an already sorted list. No interpolation:
     * with a 96-sample window the difference is noise, and nearest-rank never
     * invents a latency that was not observed.
     */
    private fun percentile(sorted: List<Long>, p: Double): Long {
        if (sorted.isEmpty()) return 0L
        val rank = kotlin.math.ceil(p * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    @Synchronized
    fun alerts(providerId: String): List<Alert> {
        val samples = windows[key(providerId)]?.toList().orEmpty()
        return alertsOf(key(providerId), samples)
    }

    fun alertsOf(providerId: String, samples: List<Sample>): List<Alert> {
        if (samples.size < MIN_SAMPLES_FOR_ALERT) return emptyList()
        val snap = snapshotOf(providerId, samples)
        val out = mutableListOf<Alert>()
        if (snap.p95TtftMs > TTFT_P95_ALERT_MS) {
            out += Alert(
                providerId, AlertKind.TTFT_P95, snap.p95TtftMs.toDouble(),
                TTFT_P95_ALERT_MS.toDouble(),
                "p95 ttft ${snap.p95TtftMs}ms over ${snap.samples} attempts",
            )
        }
        if (snap.successRate < SUCCESS_RATE_ALERT) {
            out += Alert(
                providerId, AlertKind.SUCCESS_RATE, snap.successRate, SUCCESS_RATE_ALERT,
                "${snap.successes}/${snap.samples} succeeded",
            )
        }
        if (snap.errorDiversity >= ERROR_DIVERSITY_ALERT) {
            out += Alert(
                providerId, AlertKind.ERROR_DIVERSITY, snap.errorDiversity.toDouble(),
                ERROR_DIVERSITY_ALERT.toDouble(),
                snap.errorClasses.entries.joinToString(",") { "${it.key}:${it.value}" },
            )
        }
        cacheCollapse(providerId, samples)?.let { out += it }
        return out
    }

    private fun cacheCollapse(providerId: String, samples: List<Sample>): Alert? {
        if (samples.size < MIN_SAMPLES_FOR_ALERT) return null
        val half = samples.size / 2
        if (half < 2) return null
        val first = samples.subList(0, half)
        val second = samples.subList(half, samples.size)
        val firstInput = first.sumOf { it.inputTokens.toLong() }
        val secondInput = second.sumOf { it.inputTokens.toLong() }
        if (firstInput < CACHE_MIN_INPUT_TOKENS || secondInput < CACHE_MIN_INPUT_TOKENS) return null
        val firstRate = first.sumOf { it.cachedInputTokens.toLong() }.toDouble() / firstInput
        val secondRate = second.sumOf { it.cachedInputTokens.toLong() }.toDouble() / secondInput
        val drop = firstRate - secondRate
        if (drop < CACHE_COLLAPSE_POINTS) return null
        return Alert(
            providerId, AlertKind.CACHE_COLLAPSE, drop, CACHE_COLLAPSE_POINTS,
            "cache hit ${(firstRate * 100).toInt()}% -> ${(secondRate * 100).toInt()}%",
        )
    }

    /** Redacted NDJSON: counts and ratios, never prompts, keys or model output. */
    fun line(snapshot: Snapshot): String = buildString(320) {
        append("{\"event\":\"provider-slo\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"provider\":\"").append(esc(snapshot.providerId.take(96))).append('"')
        append(",\"samples\":").append(snapshot.samples)
        append(",\"success_rate\":").append(ratio(snapshot.successRate))
        append(",\"p50_ttft_ms\":").append(snapshot.p50TtftMs)
        append(",\"p95_ttft_ms\":").append(snapshot.p95TtftMs)
        append(",\"p95_total_ms\":").append(snapshot.p95TotalMs)
        append(",\"cache_hit_rate\":").append(ratio(snapshot.cacheHitRate))
        append(",\"tokens_per_success\":").append(snapshot.tokensPerSuccess)
        append(",\"error_classes\":\"").append(esc(
            snapshot.errorClasses.entries.joinToString(",") { "${it.key}:${it.value}" }.take(160),
        )).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun alertLine(alert: Alert): String = buildString(240) {
        append("{\"event\":\"provider-slo-alert\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"provider\":\"").append(esc(alert.providerId.take(96))).append('"')
        append(",\"kind\":\"").append(alert.kind.name.lowercase()).append('"')
        append(",\"value\":").append(ratio(alert.value))
        append(",\"threshold\":").append(ratio(alert.threshold))
        append(",\"detail\":\"").append(esc(alert.detail.take(160))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun ratio(v: Double): String =
        ((v * 1000).toLong()).let { "${it / 1000}.${(it % 1000).toString().padStart(3, '0')}" }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", " ").replace("\r", " ")
}
