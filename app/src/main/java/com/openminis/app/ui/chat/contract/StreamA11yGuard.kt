package com.openminis.app.ui.chat.contract

/**
 * Accessibility policy for streamed text (user-sequence board 14).
 *
 * The repo has `contentDescription` on static icons and buttons all over the
 * UI, `MinisMarkdownTextToolbar` / `MinisTextKitSelection` for selection,
 * `LazyReadAloudPlayer` for read-aloud and `SelectionDocumentOrder` for
 * document order. None of that is missing.
 *
 * What is missing is the **live-region** layer: `LiveRegionMode`,
 * `liveRegion =`, `Role.Log`, `aria-relevant`, `announceForAccessibility`
 * are **0 hits** in the entire `main` source set. A streaming transcript is
 * exactly the case Android's accessibility guidance calls out: give the
 * region a `heading()` + `contentDescription` + `liveRegion =
 * LiveRegionMode.Polite`, use `Assertive` only for genuinely urgent
 * interruptions, and never combine an explicit
 * `announceForAccessibility()` with a live region or the same title is read
 * twice [citation:8][citation:18]. The web equivalent is `role="log"` with
 * `aria-relevant="additions"` so screen readers announce new messages as
 * they stream in, plus a real labelled scroll-to-latest button that leaves
 * the tab order when already at the bottom [citation:13]. Firing an
 * announcement before Compose's first frame fails because accessibility
 * services have not bound yet; `LaunchedEffect(Unit)` runs after that first
 * committed frame [citation:18].
 *
 * This object is a pure-JVM, state-free policy: it decides WHAT MODE a
 * region should use and WHETHER a given chunk may be announced. It does not
 * install a Compose `semantics {}` modifier — that wiring is the ABSENT row
 * in `UiSurfaceContract`. Every verdict emits redacted NDJSON with
 * `security_boundary: false`; no chunk text is ever logged, only a length,
 * a mode and a reason.
 */
object StreamA11yGuard {

    const val TAG = "stream-a11y"
    const val POLICY_VERSION = "board14-1"

    const val DEFAULT_MIN_INTERVAL_MS = 700L
    const val DEFAULT_MAX_ANNOUNCE_CHARS = 240
    const val MIN_FIRST_FRAME_GUARD_MS = 1L

    enum class LiveRegion { NONE, POLITE, ASSERTIVE }
    enum class Announce {
        EMIT, THROTTLED, SUPPRESSED_BEFORE_FIRST_FRAME,
        SUPPRESSED_DUPLICATE, SUPPRESSED_EMPTY, SUPPRESSED_USER_SCROLLED_AWAY,
        FLUSH,
    }
    enum class DualAnnounce { SINGLE, DOUBLE_RISK }

    data class RegionVerdict(
        val liveRegion: LiveRegion,
        val dualAnnounce: DualAnnounce,
        val reason: String,
    ) {
        val polite: Boolean get() = liveRegion == LiveRegion.POLITE
        val safe: Boolean get() = dualAnnounce == DualAnnounce.SINGLE
    }

    data class AnnounceVerdict(
        val decision: Announce,
        val liveRegion: LiveRegion,
        val chars: Int,
        val elapsedMs: Long,
        val reason: String,
    ) {
        val emits: Boolean get() = decision == Announce.EMIT || decision == Announce.FLUSH
        val droppedByThrottle: Boolean get() = decision == Announce.THROTTLED
    }

    /**
     * A live transcript should be POLITE (queue politely), never ASSERTIVE
     * (interrupt the current utterance). Assertive is reserved for an urgent,
     * user-initiated interruption. A visible heading already announced by
     * TalkBack must NOT also get a manual announceForAccessibility call.
     * [citation:8][citation:18]
     */
    fun regionFor(
        isStreaming: Boolean,
        userScrolledAway: Boolean,
        hasVisibleHeading: Boolean,
        urgentInterruption: Boolean = false,
        manualAnnounceAlsoInstalled: Boolean = false,
    ): RegionVerdict {
        val region = when {
            !isStreaming -> LiveRegion.NONE
            urgentInterruption -> LiveRegion.ASSERTIVE
            userScrolledAway -> LiveRegion.NONE
            else -> LiveRegion.POLITE
        }
        val dual = if (manualAnnounceAlsoInstalled && hasVisibleHeading) {
            DualAnnounce.DOUBLE_RISK
        } else {
            DualAnnounce.SINGLE
        }
        val reason = when {
            !isStreaming -> "not-streaming-no-live-region"
            urgentInterruption -> "urgent-user-interruption-assertive"
            userScrolledAway -> "reader-scrolled-away-suppress"
            else -> "streaming-transcript-polite"
        }
        return RegionVerdict(region, dual, reason)
    }

    /**
     * Throttle streamed chunks so TalkBack is not hammered once per token.
     * The first frame guard mirrors `LaunchedEffect(Unit)`: an announcement
     * before the first committed frame is dropped [citation:18].
     */
    fun onChunk(
        chunkText: String,
        nowMs: Long,
        lastAnnouncedMs: Long,
        lastAnnouncedText: String,
        firstFrameDone: Boolean,
        isStreaming: Boolean,
        userScrolledAway: Boolean,
        minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
        maxChars: Int = DEFAULT_MAX_ANNOUNCE_CHARS,
    ): AnnounceVerdict {
        val region = regionFor(isStreaming, userScrolledAway, hasVisibleHeading = false).liveRegion
        val chars = chunkText.length.coerceAtMost(maxChars)
        val elapsed = nowMs - lastAnnouncedMs
        val decision = when {
            !firstFrameDone -> Announce.SUPPRESSED_BEFORE_FIRST_FRAME
            chunkText.isBlank() -> Announce.SUPPRESSED_EMPTY
            userScrolledAway -> Announce.SUPPRESSED_USER_SCROLLED_AWAY
            !isStreaming -> Announce.SUPPRESSED_EMPTY
            chunkText == lastAnnouncedText -> Announce.SUPPRESSED_DUPLICATE
            elapsed < minIntervalMs -> Announce.THROTTLED
            else -> Announce.EMIT
        }
        return AnnounceVerdict(decision, region, chars, elapsed,
            decision.name.lowercase())
    }

    /** Stream end: settle the final text once, never drop it. */
    fun onStreamEnd(
        finalText: String,
        firstFrameDone: Boolean,
        maxChars: Int = DEFAULT_MAX_ANNOUNCE_CHARS,
    ): AnnounceVerdict = AnnounceVerdict(
        if (firstFrameDone) Announce.FLUSH else Announce.SUPPRESSED_BEFORE_FIRST_FRAME,
        LiveRegion.POLITE,
        finalText.length.coerceAtMost(maxChars),
        0L,
        "stream-end-force-flush",
    )

    fun line(v: AnnounceVerdict): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"decision\":\"").append(v.decision.name.lowercase()).append('"')
        append(",\"live_region\":\"").append(v.liveRegion.name.lowercase()).append('"')
        append(",\"chars\":").append(v.chars)
        append(",\"elapsed_ms\":").append(v.elapsedMs)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun regionLine(v: RegionVerdict): String = buildString(280) {
        append("{\"event\":\"").append(TAG).append("-region\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"live_region\":\"").append(v.liveRegion.name.lowercase()).append('"')
        append(",\"dual_announce\":\"").append(v.dualAnnounce.name.lowercase()).append('"')
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(200) {
        append("{\"live_regions\":").append(LiveRegion.values().size)
        append(",\"announce_states\":").append(Announce.values().size)
        append(",\"min_interval_ms\":").append(DEFAULT_MIN_INTERVAL_MS)
        append(",\"max_announce_chars\":").append(DEFAULT_MAX_ANNOUNCE_CHARS)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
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
