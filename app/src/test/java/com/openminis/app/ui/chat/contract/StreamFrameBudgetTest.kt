package com.openminis.app.ui.chat.contract

import com.openminis.app.ProductionSources
import com.openminis.app.ui.chat.contract.StreamFrameBudget.FrameVerdict
import com.openminis.app.ui.chat.contract.StreamFrameBudget.Mode
import com.openminis.app.ui.chat.contract.StreamFrameBudget.Overflow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamFrameBudgetTest {

    private val B = StreamFrameBudget

    @Test fun `the frame budget is 16 point 6 ms`() {
        assertEquals(16.6, B.FRAME_BUDGET_MS, 0.0001)
        assertEquals(16.6, B.JANK_MS, 0.0001)
        assertEquals(100.0, B.SEVERE_JANK_MS, 0.0001)
    }

    @Test fun `the two existing sample literals are recorded`() {
        assertEquals(120L, B.SCROLL_SAMPLE_MS)
        assertEquals(80L, B.FLATTEN_SAMPLE_MS)
    }

    @Test fun `a smooth frame is not janky`() {
        assertEquals(FrameVerdict.SMOOTH, B.frameVerdict(0.0))
        assertEquals(FrameVerdict.SMOOTH, B.frameVerdict(10.0))
    }

    @Test fun `exactly the budget is still smooth`() {
        assertEquals(FrameVerdict.SMOOTH, B.frameVerdict(B.JANK_MS))
    }

    @Test fun `over the budget is janky`() {
        assertEquals(FrameVerdict.JANKY, B.frameVerdict(20.0))
        assertEquals(FrameVerdict.JANKY, B.frameVerdict(99.9))
    }

    @Test fun `100 ms or more is severe`() {
        assertEquals(FrameVerdict.SEVERE, B.frameVerdict(100.0))
        assertEquals(FrameVerdict.SEVERE, B.frameVerdict(240.0))
    }

    @Test fun `conflate drops all but the newest pending value`() {
        assertEquals(0, B.droppedByConflation(0))
        assertEquals(0, B.droppedByConflation(1))
        assertEquals(1, B.droppedByConflation(2))
        assertEquals(4, B.droppedByConflation(5))
    }

    @Test fun `a negative pending count drops nothing`() {
        assertEquals(0, B.droppedByConflation(-3))
    }

    @Test fun `one frame allows one chunk at the budget`() {
        assertEquals(1, B.coalesceBudget(16.6))
    }

    @Test fun `a fast frame allows more chunks`() {
        assertEquals(16, B.coalesceBudget(1.0))
    }

    @Test fun `coalesce budget is clamped`() {
        assertEquals(1, B.coalesceBudget(1000.0))
        assertEquals(B.MAX_PENDING_CHUNKS, B.coalesceBudget(0.0))
        assertEquals(B.MAX_PENDING_CHUNKS, B.coalesceBudget(-1.0))
    }

    @Test fun `a smooth tick with pending chunks is paced`() {
        val p = B.observe("flatten", 10.0, pendingChunks = 3)
        assertEquals(Mode.PACED, p.mode)
        assertEquals(FrameVerdict.SMOOTH, p.frameVerdict)
        assertEquals(B.FLATTEN_SAMPLE_MS, p.samplePeriodMs)
        assertEquals(2, p.droppedChunks)
        assertFalse(p.janky)
        assertFalse(p.mustSlowDown)
        assertTrue(p.hasDrops)
        assertEquals("within-frame-budget", p.reason)
    }

    @Test fun `a janky frame backs the sample period off`() {
        val p = B.observe("flatten", 20.0, pendingChunks = 1)
        assertEquals(Mode.DEGRADED, p.mode)
        assertEquals(FrameVerdict.JANKY, p.frameVerdict)
        assertEquals(120L, p.samplePeriodMs)
        assertTrue(p.mustSlowDown)
        assertEquals("frame-over-budget-backoff", p.reason)
    }

    @Test fun `a severe frame is degraded even with no pending chunks`() {
        val p = B.observe("scroll-follow", 140.0, pendingChunks = 0,
            baselineSampleMs = B.SCROLL_SAMPLE_MS)
        assertEquals(Mode.DEGRADED, p.mode)
        assertEquals(FrameVerdict.SEVERE, p.frameVerdict)
        assertEquals(160L, p.samplePeriodMs)
    }

    @Test fun `a chunk burst coalesces with a smaller backoff`() {
        val p = B.observe("flatten", 20.0, pendingChunks = 5)
        assertEquals(Mode.BURST, p.mode)
        assertEquals(100L, p.samplePeriodMs)
        assertEquals(4, p.droppedChunks)
        assertEquals("chunk-burst-coalesced", p.reason)
    }

    @Test fun `no pending chunks is idle`() {
        val p = B.observe("flatten", 5.0, pendingChunks = 0)
        assertEquals(Mode.IDLE, p.mode)
        assertEquals(0, p.droppedChunks)
        assertEquals("no-pending-chunks", p.reason)
    }

    @Test fun `SUSPEND overflow does not count drops`() {
        val p = B.observe("flatten", 5.0, pendingChunks = 9,
            overflow = Overflow.SUSPEND)
        assertEquals(0, p.droppedChunks)
        assertEquals(Overflow.SUSPEND, p.overflow)
    }

    @Test fun `a baseline below the minimum is clamped`() {
        val p = B.observe("flatten", 5.0, pendingChunks = 1, baselineSampleMs = 2L)
        assertEquals(B.MIN_SAMPLE_MS, p.samplePeriodMs)
    }

    @Test fun `a degraded sample never exceeds the max`() {
        val p = B.observe("flatten", 200.0, baselineSampleMs = B.MAX_SAMPLE_MS)
        assertEquals(B.MAX_SAMPLE_MS, p.samplePeriodMs)
    }

    @Test fun `the stream end flush never drops a chunk`() {
        val p = B.flush("flatten", pendingChunks = 7)
        assertEquals(Mode.FLUSH, p.mode)
        assertEquals(FrameVerdict.SMOOTH, p.frameVerdict)
        assertEquals(B.MIN_SAMPLE_MS, p.samplePeriodMs)
        assertEquals(0, p.droppedChunks)
        assertEquals(Overflow.NONE, p.overflow)
        assertEquals("stream-end-force-flush", p.reason)
    }

    @Test fun `surface names are lowercased in the line`() {
        val j = org.json.JSONObject(B.line(B.observe("  Flatten-Pipeline ", 8.0, 2)))
        assertEquals("flatten-pipeline", j.getString("surface"))
    }

    @Test fun `the pacing line is parseable NDJSON`() {
        val line = B.line(B.observe("flatten", 20.0, 4))
        val j = org.json.JSONObject(line)
        assertEquals("stream-frame-budget", j.getString("event"))
        assertEquals("board14-1", j.getString("policy_version"))
        assertEquals("burst", j.getString("mode"))
        assertEquals("janky", j.getString("frame_verdict"))
        assertEquals(100L, j.getLong("sample_period_ms"))
        assertEquals(3, j.getInt("dropped_chunks"))
        assertEquals("drop_oldest", j.getString("overflow"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("\n"))
        assertFalse(line.contains("parts_json"))
    }

    @Test fun `frame ms survives JSON numeric parsing`() {
        val j = org.json.JSONObject(B.line(B.observe("flatten", 16.6, 1)))
        assertEquals(16.6, j.getDouble("frame_ms"), 0.0001)
    }

    @Test fun `audit reports the policy constants`() {
        val j = org.json.JSONObject(B.audit())
        assertEquals(16.6, j.getDouble("frame_budget_ms"), 0.0001)
        assertEquals(120L, j.getLong("scroll_sample_ms"))
        assertEquals(80L, j.getLong("flatten_sample_ms"))
        assertEquals(16L, j.getLong("min_sample_ms"))
        assertEquals(500L, j.getLong("max_sample_ms"))
        assertEquals(64, j.getInt("max_pending_chunks"))
        assertEquals(5, j.getInt("modes"))
        assertEquals("board14-1", j.getString("policy_version"))
    }

    @Test fun `the guard stays pure JVM`() {
        val s = ProductionSources.read("ui/chat/contract/StreamFrameBudget.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import androidx."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun observe("))
        assertTrue(s.contains("fun coalesceBudget("))
        assertTrue(s.contains("fun droppedByConflation("))
        assertTrue(s.contains("fun flush("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `ChatScreen consumes the real flatten duration`() {
        val s = ProductionSources.read("ui/chat/ChatScreen.kt")
        assertTrue(s.contains("StreamFrameBudget"))
        assertTrue(s.contains("frameBudget.observe("))
        assertTrue(s.contains("frameMs = flattenNs / 1_000_000.0"))
        assertTrue(s.contains("baselineSampleMs = frameBudget.FLATTEN_SAMPLE_MS"))
        assertTrue(s.contains("StreamPerfMonitor.tick("))
        assertTrue(s.contains(".conflate()"))
        assertTrue(s.contains(".sample(80L)"))
        assertTrue(s.contains(".sample(120L)"))
    }
}
