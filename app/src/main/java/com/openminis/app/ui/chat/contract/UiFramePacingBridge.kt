package com.openminis.app.ui.chat.contract

/**
 * Board 14 P1: connect the shipped frame-budget policy to the two real
 * `.sample()` literals in `ChatScreen.kt` as a checkable decision layer.
 *
 * `StreamFrameBudget.observe()` already computes a slow-frame backoff,
 * coalesce budget and DROP_OLDEST loss count, but `ChatScreen.kt:1210` and
 * `:2142` still carry bare `.sample(120L)` / `.sample(80L)` literals with no
 * data path to the 16.6 ms budget. This object names both sites, drives the
 * real guard over a deterministic frame sequence and records the period each
 * site SHOULD use. It does not edit ChatScreen: `sample_literals_rewired=false`
 * is a first-class output.
 *
 * Pure JVM: no Android, no org.json.
 */
object UiFramePacingBridge {

    const val TAG = "ui-frame-pacing-bridge"
    const val POLICY_VERSION = "board14-2"
    const val CORPUS_FRAMES = 1_000
    const val SEED = 14001L

    enum class Site { SCROLL_FOLLOW, FROZEN_LIVE_SPLIT }

    data class SiteSpec(
        val site: Site,
        val sourceFile: String,
        val sourceLine: Int,
        val shippedSampleMs: Long,
        val baselineSampleMs: Long,
    )

    val SITES: List<SiteSpec> = listOf(
        SiteSpec(Site.SCROLL_FOLLOW, "ui/chat/ChatScreen.kt", 1210,
            120L, StreamFrameBudget.SCROLL_SAMPLE_MS),
        SiteSpec(Site.FROZEN_LIVE_SPLIT, "ui/chat/ChatScreen.kt", 2142,
            80L, StreamFrameBudget.FLATTEN_SAMPLE_MS),
    )

    data class Verdict(
        val site: Site,
        val shippedSampleMs: Long,
        val recommendedSampleMs: Long,
        val frameVerdict: StreamFrameBudget.FrameVerdict,
        val mode: StreamFrameBudget.Mode,
        val droppedChunks: Int,
        val changed: Boolean,
        val reason: String,
    ) {
        /** Advisory only: no production sample literal is edited here. */
        val rewiresProduction: Boolean get() = false
    }

    data class Report(
        val frames: Int,
        val sites: Int,
        val changedPeriods: Int,
        val degradedFrames: Int,
        val flushFrames: Int,
        val droppedChunks: Int,
        val maxRecommendedMs: Long,
        val minRecommendedMs: Long,
        val violationCount: Int,
    ) {
        val noOutOfRangePeriod: Boolean get() = violationCount == 0 &&
            maxRecommendedMs <= StreamFrameBudget.MAX_SAMPLE_MS &&
            minRecommendedMs >= StreamFrameBudget.MIN_SAMPLE_MS
    }

    fun decide(
        site: SiteSpec,
        frameMs: Double,
        pendingChunks: Int = 0,
        overflow: StreamFrameBudget.Overflow = StreamFrameBudget.Overflow.DROP_OLDEST,
        streamEnded: Boolean = false,
    ): Verdict {
        val p = if (streamEnded) {
            StreamFrameBudget.flush(site.site.name.lowercase(), pendingChunks)
        } else {
            StreamFrameBudget.observe(
                surface = site.site.name.lowercase(),
                frameMs = frameMs,
                baselineSampleMs = site.baselineSampleMs,
                pendingChunks = pendingChunks,
                overflow = overflow,
            )
        }
        return Verdict(site.site, site.shippedSampleMs, p.samplePeriodMs,
            p.frameVerdict, p.mode, p.droppedChunks,
            p.samplePeriodMs != site.shippedSampleMs, p.reason)
    }

    /**
     * 1,000 frames alternating between the two sites. Every 7th frame is a
     * slow frame (jank), every 50th is a stream end (forced flush), and every
     * 11th carries DROP_OLDEST pending chunks. A period outside the guard's
     * [MIN_SAMPLE_MS, MAX_SAMPLE_MS] band is counted as a violation.
     */
    fun corpus(frames: Int = CORPUS_FRAMES, seed: Long = SEED): Report {
        var state = seed
        fun next(): Int {
            state = (state * 6364136223846793005L + 1442695040888963407L)
            return ((state ushr 33) and 0x7fffffffL).toInt()
        }
        var changed = 0; var degraded = 0; var flush = 0; var dropped = 0
        var maxMs = Long.MIN_VALUE; var minMs = Long.MAX_VALUE; var violations = 0
        for (i in 0 until frames) {
            val spec = SITES[i % SITES.size]
            val slow = i % 7 == 0
            val frameMs = if (slow) 24.0 + (next() % 90) else 8.0 + (next() % 8)
            val pending = if (i % 11 == 0) 5 + next() % 40 else 0
            val end = i % 50 == 0
            val v = decide(spec, frameMs, pending,
                if (pending > 0) StreamFrameBudget.Overflow.DROP_OLDEST
                else StreamFrameBudget.Overflow.NONE, end)
            if (v.changed) changed++
            if (v.mode == StreamFrameBudget.Mode.DEGRADED) degraded++
            if (v.mode == StreamFrameBudget.Mode.FLUSH) flush++
            dropped += v.droppedChunks
            maxMs = maxOf(maxMs, v.recommendedSampleMs)
            minMs = minOf(minMs, v.recommendedSampleMs)
            if (v.recommendedSampleMs < StreamFrameBudget.MIN_SAMPLE_MS ||
                v.recommendedSampleMs > StreamFrameBudget.MAX_SAMPLE_MS) violations++
        }
        return Report(frames, SITES.size, changed, degraded, flush, dropped,
            maxMs, minMs, violations)
    }

    fun line(v: Verdict): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"site\":\"").append(v.site.name.lowercase()).append('"')
        append(",\"shipped_sample_ms\":").append(v.shippedSampleMs)
        append(",\"recommended_sample_ms\":").append(v.recommendedSampleMs)
        append(",\"frame_verdict\":\"").append(v.frameVerdict.name.lowercase()).append('"')
        append(",\"mode\":\"").append(v.mode.name.lowercase()).append('"')
        append(",\"dropped_chunks\":").append(v.droppedChunks)
        append(",\"changed\":").append(v.changed)
        append(",\"rewires_production\":").append(v.rewiresProduction)
        append(",\"reason\":\"").append(esc(v.reason.take(120))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = corpus()): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"frames\":").append(r.frames)
        append(",\"sites\":").append(r.sites)
        append(",\"changed_periods\":").append(r.changedPeriods)
        append(",\"degraded_frames\":").append(r.degradedFrames)
        append(",\"flush_frames\":").append(r.flushFrames)
        append(",\"dropped_chunks\":").append(r.droppedChunks)
        append(",\"max_recommended_ms\":").append(r.maxRecommendedMs)
        append(",\"min_recommended_ms\":").append(r.minRecommendedMs)
        append(",\"violations\":").append(r.violationCount)
        append(",\"no_out_of_range_period\":").append(r.noOutOfRangePeriod)
        append(",\"sample_literals_rewired\":false")
        append(",\"security_boundary\":false")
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
