package com.openminis.app.ui.chat.contract

/**
 * Frame-budget pacing for the streaming UI (user-sequence board 14).
 *
 * The repo already has a real streaming pipeline, and it is NOT missing
 * backpressure: `ChatScreen.kt:1209` builds a `ScrollFollowKey` flow with
 * `.filterNotNull().distinctUntilChanged().conflate().sample(120L)`, and
 * `ChatScreen.kt:2141` drives the frozen/live row split with
 * `combine(flowOf(messages), streamingById, toolFold.changes).conflate()
 * .sample(80L)`. `ChatAssistantMessageUI` uses `derivedStateOf`,
 * `snapshotFlow` and `withFrameNanos`; `StreamPerfMonitor` records flatten
 * nanos, frozen-row hit rate, GC count and turn duration; `JankDiagStats`
 * computes fps / janky / over-100ms. `StreamingMarkdownText` caches a sealed
 * incremental parse prefix and `ThinkingChunking` paces reveals by frame
 * time. None of that is absent.
 *
 * What IS missing is a **decision layer** over those numbers:
 *
 *  - `120L` and `80L` are bare literals with no relation to the 16.6 ms
 *    frame budget, no adaptive response to a slow frame, no upper bound and
 *    no record of how many chunks `conflate()` dropped. Kotlin's `conflate()`
 *    is `buffer(capacity = 0, DROP_OLDEST)` — the emitter never suspends but
 *    intermediate values are silently lost [citation:4][citation:14]. A
 *    streaming UI should *count* that loss, not just benefit from it.
 *  - `recompositionCount` / `skippedCount` / `compositionCount` /
 *    `Macrobenchmark` / `composables.txt` are **0 hits** repo-wide. Android's
 *    Layout Inspector shows per-composable composition and skip counters,
 *    and the Compose compiler report emits `-composables.txt` /
 *    `-classes.txt` for skippability and stability inference
 *    [citation:9][citation:19]. `StreamPerfMonitor` measures OUR flattening
 *    code, not Compose's own recomposition.
 *  - `derivedStateOf` is the official way to filter a high-frequency state
 *    into a low-frequency verdict so a value change that does not change the
 *    result does not trigger recomposition; `snapshotFlow` +
 *    `distinctUntilChanged()` is the Flow equivalent
 *    [citation:1][citation:11][citation:21].
 *
 * This object is a pure-JVM, state-free pacing policy. It does NOT replace
 * the existing `conflate().sample(...)` calls — it turns their hardcoded
 * constants into assertable verdicts and emits a redacted NDJSON line. Every
 * line carries `security_boundary: false`; no message text, no chunk content,
 * no session id beyond a short prefix.
 */
object StreamFrameBudget {

    const val TAG = "stream-frame-budget"
    const val POLICY_VERSION = "board14-1"

    /** 60 Hz frame budget. Compose measures jank against this. */
    const val FRAME_BUDGET_MS = 16.6
    const val JANK_MS = 16.6
    const val SEVERE_JANK_MS = 100.0

    /** The two literals already present in ChatScreen.kt. */
    const val SCROLL_SAMPLE_MS = 120L
    const val FLATTEN_SAMPLE_MS = 80L

    const val MIN_SAMPLE_MS = 16L
    const val MAX_SAMPLE_MS = 500L
    const val SLOW_FRAME_BACKOFF_MS = 40L
    const val MAX_PENDING_CHUNKS = 64

    enum class Mode { PACED, DEGRADED, BURST, FLUSH, IDLE }
    enum class Overflow { DROP_OLDEST, SUSPEND, NONE }
    enum class FrameVerdict { SMOOTH, JANKY, SEVERE }

    data class Pacing(
        val surface: String,
        val mode: Mode,
        val frameMs: Double,
        val frameVerdict: FrameVerdict,
        val samplePeriodMs: Long,
        val pendingChunks: Int,
        val droppedChunks: Int,
        val overflow: Overflow,
        val reason: String,
    ) {
        val janky: Boolean get() = frameVerdict != FrameVerdict.SMOOTH
        val mustSlowDown: Boolean get() = mode == Mode.DEGRADED
        val hasDrops: Boolean get() = droppedChunks > 0
    }

    fun frameVerdict(frameMs: Double): FrameVerdict = when {
        frameMs >= SEVERE_JANK_MS -> FrameVerdict.SEVERE
        frameMs > JANK_MS -> FrameVerdict.JANKY
        else -> FrameVerdict.SMOOTH
    }

    /**
     * `conflate()` never suspends the emitter; when the collector is busy the
     * oldest buffered value is overwritten. Count that loss explicitly.
     * [citation:4][citation:14]
     */
    fun droppedByConflation(pendingChunks: Int): Int =
        (pendingChunks - 1).coerceAtLeast(0)

    /** How many chunks may be committed inside one 16.6 ms frame. */
    fun coalesceBudget(frameMs: Double): Int {
        if (frameMs <= 0.0) return MAX_PENDING_CHUNKS
        return (FRAME_BUDGET_MS / frameMs).toInt().coerceIn(1, MAX_PENDING_CHUNKS)
    }

    /**
     * Turn one observed frame time into an assertable pacing verdict. A slow
     * frame backs the sample period off; a smooth frame returns to the
     * surface's existing literal (120 ms scroll / 80 ms flatten).
     */
    fun observe(
        surface: String,
        frameMs: Double,
        pendingChunks: Int = 0,
        baselineSampleMs: Long = FLATTEN_SAMPLE_MS,
        overflow: Overflow = Overflow.DROP_OLDEST,
    ): Pacing {
        val fv = frameVerdict(frameMs)
        val base = baselineSampleMs.coerceIn(MIN_SAMPLE_MS, MAX_SAMPLE_MS)
        val dropped = if (overflow == Overflow.DROP_OLDEST) droppedByConflation(pendingChunks) else 0
        val mode = when {
            frameMs >= SEVERE_JANK_MS -> Mode.DEGRADED
            frameMs > JANK_MS && pendingChunks > 1 -> Mode.BURST
            frameMs > JANK_MS -> Mode.DEGRADED
            pendingChunks == 0 -> Mode.IDLE
            else -> Mode.PACED
        }
        val period = when (mode) {
            Mode.DEGRADED -> (base + SLOW_FRAME_BACKOFF_MS).coerceAtMost(MAX_SAMPLE_MS)
            Mode.BURST -> (base + SLOW_FRAME_BACKOFF_MS / 2).coerceAtMost(MAX_SAMPLE_MS)
            Mode.FLUSH -> MIN_SAMPLE_MS
            else -> base
        }
        val reason = when (mode) {
            Mode.DEGRADED -> "frame-over-budget-backoff"
            Mode.BURST -> "chunk-burst-coalesced"
            Mode.IDLE -> "no-pending-chunks"
            Mode.FLUSH -> "forced-flush"
            Mode.PACED -> "within-frame-budget"
        }
        return Pacing(surface.trim().lowercase(), mode, frameMs, fv, period,
            pendingChunks, dropped, overflow, reason)
    }

    /** The stream-end flush: commit everything, never drop a final chunk. */
    fun flush(surface: String, pendingChunks: Int): Pacing = Pacing(
        surface.trim().lowercase(), Mode.FLUSH, 0.0, FrameVerdict.SMOOTH,
        MIN_SAMPLE_MS, pendingChunks, 0, Overflow.NONE,
        "stream-end-force-flush",
    )

    fun line(p: Pacing): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"surface\":\"").append(esc(p.surface.take(32))).append('"')
        append(",\"mode\":\"").append(p.mode.name.lowercase()).append('"')
        append(",\"frame_ms\":").append(round2(p.frameMs))
        append(",\"frame_verdict\":\"").append(p.frameVerdict.name.lowercase()).append('"')
        append(",\"sample_period_ms\":").append(p.samplePeriodMs)
        append(",\"pending_chunks\":").append(p.pendingChunks)
        append(",\"dropped_chunks\":").append(p.droppedChunks)
        append(",\"overflow\":\"").append(p.overflow.name.lowercase()).append('"')
        append(",\"reason\":\"").append(esc(p.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(220) {
        append("{\"frame_budget_ms\":").append(FRAME_BUDGET_MS)
        append(",\"scroll_sample_ms\":").append(SCROLL_SAMPLE_MS)
        append(",\"flatten_sample_ms\":").append(FLATTEN_SAMPLE_MS)
        append(",\"min_sample_ms\":").append(MIN_SAMPLE_MS)
        append(",\"max_sample_ms\":").append(MAX_SAMPLE_MS)
        append(",\"max_pending_chunks\":").append(MAX_PENDING_CHUNKS)
        append(",\"modes\":").append(Mode.values().size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }

    private fun round2(v: Double): String {
        val r = (v * 100.0).toLong() / 100.0
        return r.toString()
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
