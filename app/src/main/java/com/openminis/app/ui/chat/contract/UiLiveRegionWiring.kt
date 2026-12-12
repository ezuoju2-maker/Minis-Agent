package com.openminis.app.ui.chat.contract

/**
 * Board 14 P1: turn `StreamA11yGuard` region/announce verdicts into an
 * explicit wiring plan for the Compose semantics live region.
 *
 * The shipped guard already decides NONE / POLITE / ASSERTIVE, a 700 ms
 * throttle, a 240-char cap, a first-frame guard, duplicate suppression and
 * DOUBLE_RISK detection. But `semantics { liveRegion = ... }` is not
 * installed anywhere in main: the guard is advisory and log-only. This
 * object names the exact install site, drives the real guard over a
 * deterministic chunk sequence and counts what WOULD be announced. It does
 * not add the modifier: `semantics_modifier_installed=false`.
 *
 * Pure JVM: no Android, no org.json.
 */
object UiLiveRegionWiring {

    const val TAG = "ui-live-region-wiring"
    const val POLICY_VERSION = "board14-2"
    const val CORPUS_CHUNKS = 1_000
    const val INSTALL_SITE = "ui/chat/ChatScreen.kt:transcript-region"
    const val INSTALL_EFFECT = "LaunchedEffect(Unit)-after-first-committed-frame"

    data class Chunk(
        val text: String,
        val nowMs: Long,
        val isStreaming: Boolean = true,
        val userScrolledAway: Boolean = false,
        val manualAnnounceAlsoInstalled: Boolean = false,
        val hasVisibleHeading: Boolean = true,
        val firstFrameDone: Boolean = true,
        val streamEnd: Boolean = false,
    )

    data class Verdict(
        val liveRegion: StreamA11yGuard.LiveRegion,
        val announce: StreamA11yGuard.Announce,
        val dualAnnounce: StreamA11yGuard.DualAnnounce,
        val chars: Int,
        val emits: Boolean,
        val reason: String,
    ) {
        val polite: Boolean get() = liveRegion == StreamA11yGuard.LiveRegion.POLITE
        val doubleRisk: Boolean get() =
            dualAnnounce == StreamA11yGuard.DualAnnounce.DOUBLE_RISK
    }

    data class Report(
        val chunks: Int,
        val emitted: Int,
        val throttled: Int,
        val flushed: Int,
        val suppressed: Int,
        val politeRegions: Int,
        val assertiveRegions: Int,
        val doubleRisks: Int,
        val cappedChars: Int,
        val violations: Int,
    ) {
        val allClassified: Boolean get() = chunks ==
            emitted + throttled + flushed + suppressed
        /** Injected DOUBLE_RISK cases must be caught by the shipped guard. */
        val dualRiskDetected: Boolean get() = doubleRisks > 0
    }

    fun decide(
        c: Chunk,
        lastAnnouncedMs: Long,
        lastAnnouncedText: String = "",
    ): Verdict {
        val region = StreamA11yGuard.regionFor(
            isStreaming = c.isStreaming,
            userScrolledAway = c.userScrolledAway,
            hasVisibleHeading = c.hasVisibleHeading,
            manualAnnounceAlsoInstalled = c.manualAnnounceAlsoInstalled)
        val a = if (c.streamEnd) {
            StreamA11yGuard.onStreamEnd(c.text, c.firstFrameDone)
        } else {
            StreamA11yGuard.onChunk(
                chunkText = c.text,
                nowMs = c.nowMs,
                lastAnnouncedMs = lastAnnouncedMs,
                lastAnnouncedText = lastAnnouncedText,
                firstFrameDone = c.firstFrameDone,
                isStreaming = c.isStreaming,
                userScrolledAway = c.userScrolledAway)
        }
        return Verdict(region.liveRegion, a.decision, region.dualAnnounce,
            a.chars, a.emits, a.reason)
    }

    /**
     * 1,000 chunks at a 120 ms cadence (the guard's 700 ms throttle therefore
     * binds), one injected DOUBLE_RISK case every 200 chunks, capped text
     * every 13 chunks and a stream-end flush every 100 chunks. No verdict may
     * carry more characters than the guard's cap.
     */
    fun corpus(count: Int = CORPUS_CHUNKS): Report {
        var emitted = 0; var throttled = 0; var flushed = 0; var suppressed = 0
        var polite = 0; var assertive = 0; var double = 0; var capped = 0
        var violations = 0
        var last = 0L
        var lastText = ""
        for (i in 0 until count) {
            val text = if (i % 13 == 0) "x".repeat(300) else "token-$i"
            val c = Chunk(text, nowMs = i * 120L,
                manualAnnounceAlsoInstalled = i % 200 == 0 && i > 0,
                userScrolledAway = i % 31 == 0,
                streamEnd = i % 100 == 0 && i > 0)
            val v = decide(c, last, lastText)
            when (v.announce) {
                StreamA11yGuard.Announce.FLUSH -> {
                    flushed++; last = c.nowMs; lastText = text
                }
                StreamA11yGuard.Announce.EMIT -> {
                    emitted++; last = c.nowMs; lastText = text
                }
                StreamA11yGuard.Announce.THROTTLED,
                StreamA11yGuard.Announce.SUPPRESSED_DUPLICATE -> throttled++
                else -> suppressed++
            }
            if (v.polite) polite++
            if (v.liveRegion == StreamA11yGuard.LiveRegion.ASSERTIVE) assertive++
            if (v.doubleRisk) double++
            if (v.chars > StreamA11yGuard.DEFAULT_MAX_ANNOUNCE_CHARS) violations++
            if (text.length > StreamA11yGuard.DEFAULT_MAX_ANNOUNCE_CHARS) capped++
        }
        return Report(count, emitted, throttled, flushed, suppressed,
            polite, assertive, double, capped, violations)
    }

    fun line(v: Verdict): String = buildString(340) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"live_region\":\"").append(v.liveRegion.name.lowercase()).append('"')
        append(",\"announce\":\"").append(v.announce.name.lowercase()).append('"')
        append(",\"dual_announce\":\"").append(v.dualAnnounce.name.lowercase()).append('"')
        append(",\"chars\":").append(v.chars)
        append(",\"emits\":").append(v.emits)
        append(",\"install_site\":\"").append(INSTALL_SITE).append('"')
        append(",\"semantics_modifier_installed\":false")
        append(",\"reason\":\"").append(esc(v.reason.take(120))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = corpus()): String = buildString(340) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"chunks\":").append(r.chunks)
        append(",\"emitted\":").append(r.emitted)
        append(",\"throttled\":").append(r.throttled)
        append(",\"flushed\":").append(r.flushed)
        append(",\"suppressed\":").append(r.suppressed)
        append(",\"polite_regions\":").append(r.politeRegions)
        append(",\"assertive_regions\":").append(r.assertiveRegions)
        append(",\"double_risks\":").append(r.doubleRisks)
        append(",\"capped_text_cases\":").append(r.cappedChars)
        append(",\"violations\":").append(r.violations)
        append(",\"all_classified\":").append(r.allClassified)
        append(",\"dual_risk_detected\":").append(r.dualRiskDetected)
        append(",\"semantics_modifier_installed\":false")
        append(",\"install_effect\":\"").append(INSTALL_EFFECT).append('"')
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
