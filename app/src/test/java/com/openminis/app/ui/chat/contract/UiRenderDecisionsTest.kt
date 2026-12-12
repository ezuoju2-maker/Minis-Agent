package com.openminis.app.ui.chat.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiRenderDecisionsTest {

    @Test fun `the two real sample sites are named with their shipped literals`() {
        val s = UiFramePacingBridge.SITES
        assertEquals(2, s.size)
        assertEquals(UiFramePacingBridge.Site.SCROLL_FOLLOW, s[0].site)
        assertEquals(120L, s[0].shippedSampleMs)
        assertEquals(UiFramePacingBridge.Site.FROZEN_LIVE_SPLIT, s[1].site)
        assertEquals(80L, s[1].shippedSampleMs)
        for (x in s) assertTrue(x.sourceFile.endsWith("ChatScreen.kt"))
    }

    @Test fun `a slow frame backs the sample period off`() {
        // pending>1 would be BURST in the shipped guard; one pending chunk is
        // the DEGRADED path.
        val v = UiFramePacingBridge.decide(UiFramePacingBridge.SITES[0], 40.0, 1)
        assertEquals(UiFramePacingBridge.Site.SCROLL_FOLLOW, v.site)
        assertEquals(StreamFrameBudget.Mode.DEGRADED, v.mode)
        assertEquals(160L, v.recommendedSampleMs)
        assertTrue(v.recommendedSampleMs > v.shippedSampleMs)
        assertTrue(v.changed)
        assertFalse(v.rewiresProduction)
    }

    @Test fun `a slow frame with a pending burst is coalesced`() {
        val v = UiFramePacingBridge.decide(UiFramePacingBridge.SITES[0], 40.0, 3)
        assertEquals(StreamFrameBudget.Mode.BURST, v.mode)
        assertEquals(140L, v.recommendedSampleMs)
        assertTrue(v.changed)
    }

    @Test fun `a smooth idle frame keeps the shipped literal`() {
        val v = UiFramePacingBridge.decide(UiFramePacingBridge.SITES[1], 8.0, 0,
            StreamFrameBudget.Overflow.NONE)
        assertEquals(80L, v.recommendedSampleMs)
        assertFalse(v.changed)
        assertEquals(StreamFrameBudget.Mode.IDLE, v.mode)
    }

    @Test fun `a stream end forces the minimum sample period`() {
        val v = UiFramePacingBridge.decide(UiFramePacingBridge.SITES[0], 8.0, 12,
            StreamFrameBudget.Overflow.DROP_OLDEST, streamEnded = true)
        assertEquals(StreamFrameBudget.Mode.FLUSH, v.mode)
        assertEquals(StreamFrameBudget.MIN_SAMPLE_MS, v.recommendedSampleMs)
    }

    @Test fun `conflate drops are counted by the shipped guard`() {
        val v = UiFramePacingBridge.decide(UiFramePacingBridge.SITES[0], 24.0, 9)
        assertEquals(8, v.droppedChunks)
    }

    @Test fun `the 1000 frame pacing corpus stays inside the guard band`() {
        val r = UiFramePacingBridge.corpus()
        assertEquals(UiFramePacingBridge.CORPUS_FRAMES, r.frames)
        assertEquals(2, r.sites)
        assertEquals(0, r.violationCount)
        assertTrue(r.noOutOfRangePeriod)
        assertEquals(160L, r.maxRecommendedMs)
        assertEquals(16L, r.minRecommendedMs)
    }

    @Test fun `the pacing corpus exercises all four pacing shapes`() {
        val r = UiFramePacingBridge.corpus()
        assertEquals(160, r.changedPeriods)
        assertEquals(130, r.degradedFrames)
        assertEquals(20, r.flushFrames)
        assertTrue(r.droppedChunks > 0)
    }

    @Test fun `the pacing audit line is parseable NDJSON`() {
        val j = JSONObject(UiFramePacingBridge.audit())
        assertEquals("ui-frame-pacing-bridge-audit", j.getString("event"))
        assertEquals("board14-2", j.getString("policy_version"))
        assertEquals(1000, j.getInt("frames"))
        assertTrue(j.getBoolean("no_out_of_range_period"))
        assertFalse(j.getBoolean("sample_literals_rewired"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `a streaming transcript gets a polite live region`() {
        val c = UiLiveRegionWiring.Chunk("token", 1000L)
        val v = UiLiveRegionWiring.decide(c, 0L)
        assertTrue(v.polite)
        assertEquals(StreamA11yGuard.DualAnnounce.SINGLE, v.dualAnnounce)
        assertEquals(StreamA11yGuard.Announce.EMIT, v.announce)
        assertTrue(v.emits)
    }

    @Test fun `a manual announce with a visible heading is a double risk`() {
        val c = UiLiveRegionWiring.Chunk("token", 1000L,
            manualAnnounceAlsoInstalled = true)
        val v = UiLiveRegionWiring.decide(c, 0L)
        assertTrue(v.doubleRisk)
        assertEquals(StreamA11yGuard.DualAnnounce.DOUBLE_RISK, v.dualAnnounce)
    }

    @Test fun `a chunk before the first frame is suppressed`() {
        val c = UiLiveRegionWiring.Chunk("token", 1000L, firstFrameDone = false)
        val v = UiLiveRegionWiring.decide(c, 0L)
        assertEquals(StreamA11yGuard.Announce.SUPPRESSED_BEFORE_FIRST_FRAME, v.announce)
        assertFalse(v.emits)
    }

    @Test fun `a stream end flushes once`() {
        val c = UiLiveRegionWiring.Chunk("final", 1000L, streamEnd = true)
        val v = UiLiveRegionWiring.decide(c, 0L)
        assertEquals(StreamA11yGuard.Announce.FLUSH, v.announce)
        assertTrue(v.emits)
    }

    @Test fun `the 1000 chunk a11y corpus is fully classified`() {
        val r = UiLiveRegionWiring.corpus()
        assertEquals(UiLiveRegionWiring.CORPUS_CHUNKS, r.chunks)
        assertTrue(r.allClassified)
        assertTrue(r.dualRiskDetected)
        assertEquals(0, r.violations)
    }

    @Test fun `the a11y corpus throttles caps flushes and emits`() {
        val r = UiLiveRegionWiring.corpus()
        assertEquals(159, r.emitted)
        assertEquals(799, r.throttled)
        assertEquals(9, r.flushed)
        assertEquals(33, r.suppressed)
        assertEquals(967, r.politeRegions)
        assertEquals(0, r.assertiveRegions)
        assertEquals(4, r.doubleRisks)
        assertEquals(77, r.cappedChars)
    }

    @Test fun `the a11y audit line is parseable NDJSON`() {
        val j = JSONObject(UiLiveRegionWiring.audit())
        assertEquals("ui-live-region-wiring-audit", j.getString("event"))
        assertTrue(j.getBoolean("all_classified"))
        assertTrue(j.getBoolean("dual_risk_detected"))
        assertFalse(j.getBoolean("semantics_modifier_installed"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the saved state plan has 8 small keys and 12 forbidden keys`() {
        assertEquals(8, UiSavedStatePlan.SAVED_KEYS.size)
        assertEquals(12, UiSavedStatePlan.FORBIDDEN_KEYS.size)
        assertEquals(UiSavedStatePlan.SAVED_FIELDS, UiSavedStatePlan.SAVED_KEYS.size)
        assertEquals(UiSavedStatePlan.FORBIDDEN_FIELDS, UiSavedStatePlan.FORBIDDEN_KEYS.size)
    }

    @Test fun `a whitelisted field may persist only within the caps`() {
        val ok = UiSavedStatePlan.decide("activeSessionId")
        assertEquals(UiStateRecoveryGuard.Slot.SAVED, ok.slot)
        assertTrue(ok.mayPersist)
        val bad = UiSavedStatePlan.decide("activeSessionId",
            UiStateRecoveryGuard.MAX_SAVED_BUNDLE_BYTES + 1)
        assertFalse(bad.accepted)
        assertFalse(bad.mayPersist)
    }

    @Test fun `a forbidden field never persists`() {
        val v = UiSavedStatePlan.decide("partsJson")
        assertEquals(UiStateRecoveryGuard.Slot.FORBIDDEN, v.slot)
        assertFalse(v.mayPersist)
    }

    @Test fun `an unknown field is derived from the data layer`() {
        assertEquals(UiStateRecoveryGuard.Slot.DERIVE_FROM_STORE,
            UiSavedStatePlan.decide("mystery").slot)
    }

    @Test fun `the 1000 field saved state corpus never persists a forbidden object`() {
        val r = UiSavedStatePlan.corpus()
        assertEquals(UiSavedStatePlan.CORPUS_FIELDS, r.cases)
        assertTrue(r.allClassified)
        assertTrue(r.noForbiddenPersisted)
        assertEquals(0, r.violations)
        assertTrue(r.oversizedBundles > 0)
        assertTrue(r.oversizedTexts > 0)
        assertTrue(r.forbidden > 0)
    }

    @Test fun `the saved state audit line is parseable NDJSON`() {
        val j = JSONObject(UiSavedStatePlan.audit())
        assertEquals("ui-saved-state-plan-audit", j.getString("event"))
        assertEquals(8, j.getInt("saved_keys"))
        assertEquals(12, j.getInt("forbidden_keys"))
        assertTrue(j.getBoolean("no_forbidden_persisted"))
        assertFalse(j.getBoolean("saved_state_handle_installed"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the stability inventory has six declared sites`() {
        assertEquals(UiRecompositionEvidence.DECLARED_STABLE_SITES,
            UiRecompositionEvidence.SITES.size)
        assertTrue(UiRecompositionEvidence.SITES.any {
            it.stability == UiRecompositionEvidence.Stability.UNMEASURED })
    }

    @Test fun `a skip budget is declared but never measured`() {
        val v = UiRecompositionEvidence.decide(1, 8.0)
        assertTrue(v.skipBudget >= 1)
        assertFalse(v.measured)
        assertEquals(v.skipBudget, v.restartsAllowed)
    }

    @Test fun `the 1000 tick inventory is complete with no measured claim`() {
        val r = UiRecompositionEvidence.corpus()
        assertEquals(UiRecompositionEvidence.CORPUS_TICKS, r.ticks)
        assertTrue(r.inventoryComplete)
        assertTrue(r.noMeasuredClaim)
        assertEquals(0, r.violations)
        assertTrue(r.slowFrames > 0)
    }

    @Test fun `the recomposition audit line refuses a compiler report claim`() {
        val j = JSONObject(UiRecompositionEvidence.audit())
        assertEquals("ui-recomposition-evidence-audit", j.getString("event"))
        assertTrue(j.getBoolean("inventory_complete"))
        assertTrue(j.getBoolean("no_measured_claim"))
        assertFalse(j.getBoolean("compiler_report_generated"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }
}
