package com.openminis.app.ui.chat.contract

import com.openminis.app.ProductionSources
import com.openminis.app.ui.chat.contract.StreamA11yGuard.Announce
import com.openminis.app.ui.chat.contract.StreamA11yGuard.DualAnnounce
import com.openminis.app.ui.chat.contract.StreamA11yGuard.LiveRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamA11yGuardTest {

    private val A = StreamA11yGuard
    private val T0 = 1_700_000_000_000L

    private fun chunk(
        text: String = "hello",
        nowMs: Long = T0 + 1_000L,
        lastMs: Long = T0,
        lastText: String = "",
        firstFrame: Boolean = true,
        streaming: Boolean = true,
        scrolledAway: Boolean = false,
        minIntervalMs: Long = A.DEFAULT_MIN_INTERVAL_MS,
        maxChars: Int = A.DEFAULT_MAX_ANNOUNCE_CHARS,
    ) = A.onChunk(text, nowMs, lastMs, lastText, firstFrame, streaming,
        scrolledAway, minIntervalMs, maxChars)

    // ---- live region mode ----------------------------------------------------

    @Test fun `a streaming transcript is polite`() {
        val v = A.regionFor(isStreaming = true, userScrolledAway = false,
            hasVisibleHeading = false)
        assertEquals(LiveRegion.POLITE, v.liveRegion)
        assertTrue(v.polite)
        assertTrue(v.safe)
        assertEquals("streaming-transcript-polite", v.reason)
    }

    @Test fun `a stopped stream has no live region`() {
        val v = A.regionFor(isStreaming = false, userScrolledAway = false,
            hasVisibleHeading = false)
        assertEquals(LiveRegion.NONE, v.liveRegion)
        assertFalse(v.polite)
        assertEquals("not-streaming-no-live-region", v.reason)
    }

    @Test fun `a reader who scrolled away is not interrupted`() {
        val v = A.regionFor(isStreaming = true, userScrolledAway = true,
            hasVisibleHeading = false)
        assertEquals(LiveRegion.NONE, v.liveRegion)
        assertEquals("reader-scrolled-away-suppress", v.reason)
    }

    @Test fun `only an urgent interruption is assertive`() {
        val v = A.regionFor(isStreaming = true, userScrolledAway = false,
            hasVisibleHeading = false, urgentInterruption = true)
        assertEquals(LiveRegion.ASSERTIVE, v.liveRegion)
        assertFalse(v.polite)
        assertEquals("urgent-user-interruption-assertive", v.reason)
    }

    @Test fun `a visible heading plus a manual announce is a double risk`() {
        val v = A.regionFor(isStreaming = true, userScrolledAway = false,
            hasVisibleHeading = true, manualAnnounceAlsoInstalled = true)
        assertEquals(DualAnnounce.DOUBLE_RISK, v.dualAnnounce)
        assertFalse(v.safe)
    }

    @Test fun `a manual announce without a heading is safe`() {
        val v = A.regionFor(isStreaming = true, userScrolledAway = false,
            hasVisibleHeading = false, manualAnnounceAlsoInstalled = true)
        assertEquals(DualAnnounce.SINGLE, v.dualAnnounce)
        assertTrue(v.safe)
    }

    // ---- chunk throttling ----------------------------------------------------

    @Test fun `an announcement before the first frame is suppressed`() {
        val v = chunk(firstFrame = false)
        assertEquals(Announce.SUPPRESSED_BEFORE_FIRST_FRAME, v.decision)
        assertFalse(v.emits)
        assertEquals(LiveRegion.POLITE, v.liveRegion)
    }

    @Test fun `a blank chunk is suppressed`() {
        assertEquals(Announce.SUPPRESSED_EMPTY, chunk(text = "   ").decision)
    }

    @Test fun `a reader scrolled away is not announced to`() {
        val v = chunk(scrolledAway = true)
        assertEquals(Announce.SUPPRESSED_USER_SCROLLED_AWAY, v.decision)
        assertEquals(LiveRegion.NONE, v.liveRegion)
    }

    @Test fun `a stopped stream is not announced`() {
        assertEquals(Announce.SUPPRESSED_EMPTY, chunk(streaming = false).decision)
    }

    @Test fun `an identical chunk is not announced twice`() {
        val v = chunk(text = "same", lastText = "same", nowMs = T0 + 5_000L)
        assertEquals(Announce.SUPPRESSED_DUPLICATE, v.decision)
    }

    @Test fun `a chunk inside the throttle window is dropped`() {
        val v = chunk(nowMs = T0 + 100L)
        assertEquals(Announce.THROTTLED, v.decision)
        assertTrue(v.droppedByThrottle)
        assertFalse(v.emits)
        assertEquals(100L, v.elapsedMs)
    }

    @Test fun `one ms before the throttle interval is still dropped`() {
        assertEquals(Announce.THROTTLED,
            chunk(nowMs = T0 + A.DEFAULT_MIN_INTERVAL_MS - 1L).decision)
    }

    @Test fun `exactly the throttle interval is allowed`() {
        assertEquals(Announce.EMIT,
            chunk(nowMs = T0 + A.DEFAULT_MIN_INTERVAL_MS).decision)
    }

    @Test fun `a chunk after the throttle window is emitted`() {
        val v = chunk(nowMs = T0 + A.DEFAULT_MIN_INTERVAL_MS + 1L)
        assertEquals(Announce.EMIT, v.decision)
        assertTrue(v.emits)
        assertEquals("hello".length, v.chars)
    }

    @Test fun `a long chunk is capped for the announcement`() {
        val v = chunk(text = "x".repeat(1000), nowMs = T0 + 5_000L,
            maxChars = 100)
        assertEquals(Announce.EMIT, v.decision)
        assertEquals(100, v.chars)
    }

    @Test fun `a custom throttle interval is honoured`() {
        val v = chunk(nowMs = T0 + 100L, minIntervalMs = 50L)
        assertEquals(Announce.EMIT, v.decision)
    }

    @Test fun `the first frame guard wins over every other rule`() {
        val v = chunk(text = "   ", firstFrame = false, scrolledAway = true)
        assertEquals(Announce.SUPPRESSED_BEFORE_FIRST_FRAME, v.decision)
    }

    // ---- stream end ----------------------------------------------------------

    @Test fun `stream end force flushes once`() {
        val v = A.onStreamEnd("final answer", firstFrameDone = true)
        assertEquals(Announce.FLUSH, v.decision)
        assertTrue(v.emits)
        assertEquals(LiveRegion.POLITE, v.liveRegion)
        assertEquals("stream-end-force-flush", v.reason)
    }

    @Test fun `stream end before the first frame is still suppressed`() {
        val v = A.onStreamEnd("final answer", firstFrameDone = false)
        assertEquals(Announce.SUPPRESSED_BEFORE_FIRST_FRAME, v.decision)
        assertFalse(v.emits)
    }

    @Test fun `stream end caps the final text`() {
        assertEquals(20, A.onStreamEnd("y".repeat(900), true, maxChars = 20).chars)
    }

    // ---- audit / source ------------------------------------------------------

    @Test fun `the announce line is parseable NDJSON`() {
        val j = org.json.JSONObject(A.line(chunk(nowMs = T0 + 100L)))
        assertEquals("stream-a11y", j.getString("event"))
        assertEquals("board14-1", j.getString("policy_version"))
        assertEquals("throttled", j.getString("decision"))
        assertEquals("polite", j.getString("live_region"))
        assertEquals(100L, j.getLong("elapsed_ms"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the announce line never carries chunk text`() {
        val line = A.line(chunk(text = "TOP-SECRET-MODEL-OUTPUT", nowMs = T0 + 5_000L))
        assertFalse(line.contains("TOP-SECRET"))
        assertFalse(line.contains("hello"))
        assertFalse(line.contains("\n"))
    }

    @Test fun `the region line is parseable NDJSON`() {
        val j = org.json.JSONObject(A.regionLine(
            A.regionFor(true, false, true, manualAnnounceAlsoInstalled = true)))
        assertEquals("stream-a11y-region", j.getString("event"))
        assertEquals("polite", j.getString("live_region"))
        assertEquals("double_risk", j.getString("dual_announce"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `audit reports the state machine sizes`() {
        val j = org.json.JSONObject(A.audit())
        assertEquals(3, j.getInt("live_regions"))
        assertEquals(7, j.getInt("announce_states"))
        assertEquals(700L, j.getLong("min_interval_ms"))
        assertEquals(240, j.getInt("max_announce_chars"))
        assertEquals("board14-1", j.getString("policy_version"))
    }

    @Test fun `the guard stays pure JVM`() {
        val s = ProductionSources.read("ui/chat/contract/StreamA11yGuard.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import androidx."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun regionFor("))
        assertTrue(s.contains("fun onChunk("))
        assertTrue(s.contains("fun onStreamEnd("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `ChatScreen consumes both a11y verdicts`() {
        val s = ProductionSources.read("ui/chat/ChatScreen.kt")
        assertTrue(s.contains("StreamA11yGuard"))
        assertTrue(s.contains("a11y.regionFor("))
        assertTrue(s.contains("a11y.regionLine("))
        assertTrue(s.contains("a11y.onChunk("))
        assertTrue(s.contains("a11y.onStreamEnd("))
        assertTrue(s.contains("a11y.line("))
    }

    @Test fun `no live region modifier is installed yet`() {
        val s = ProductionSources.read("ui/chat/ChatScreen.kt")
        assertFalse("advisory only: no semantics modifier this board",
            s.contains("liveRegion = LiveRegionMode"))
        assertFalse(s.contains("announceForAccessibility("))
    }
}
