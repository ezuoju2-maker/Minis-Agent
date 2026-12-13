package com.openminis.app.board24.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 24-A..24-G added units: every verdict has a re-runnable failing case. */
class Board24DecisionsTest {

    @Test fun `24-A offline degrade truth table covers the 108-state product`() {
        val c = SpeechCapabilityNegotiator.allCombinations()
        assertEquals(108, SpeechCapabilityNegotiator.COMBINATIONS)
        assertEquals(SpeechCapabilityNegotiator.COMBINATIONS, c.size)
        assertTrue(SpeechCapabilityNegotiator.invariants().isEmpty())
        assertTrue(c.any { it.state == SpeechCapabilityNegotiator.State.NEEDS_EVIDENCE })
        assertTrue(c.any { it.state == SpeechCapabilityNegotiator.State.BLOCKED })
        val blocked = SpeechCapabilityNegotiator.decide(
            SpeechCapabilityNegotiator.Input(
                SpeechCapabilityNegotiator.OfflinePack.ABSENT,
                SpeechCapabilityNegotiator.Recognizer.READY,
                SpeechCapabilityNegotiator.Network.RESTRICTED,
                SpeechCapabilityNegotiator.AudioFocus.GRANTED))
        assertEquals(SpeechCapabilityNegotiator.State.BLOCKED, blocked.state)
        assertTrue(blocked.localOnly)
    }

    @Test fun `24-A unknown capability never becomes allowed`() {
        val d = SpeechCapabilityNegotiator.decide(
            SpeechCapabilityNegotiator.Input(
                SpeechCapabilityNegotiator.OfflinePack.UNKNOWN,
                SpeechCapabilityNegotiator.Recognizer.READY,
                SpeechCapabilityNegotiator.Network.AVAILABLE,
                SpeechCapabilityNegotiator.AudioFocus.GRANTED))
        assertEquals(SpeechCapabilityNegotiator.State.NEEDS_EVIDENCE, d.state)
        assertEquals("unknown-capability-needs-evidence-not-allowed", d.reason)
    }

    @Test fun `24-A release ledger returns to zero after onError`() {
        val l = SpeechCapabilityNegotiator.ReleaseLedger()
        assertTrue(l.acquire("audio-focus"))
        assertTrue(l.acquire("recognizer"))
        assertFalse(l.acquire("recognizer"))
        assertEquals(2, l.balance)
        assertEquals(0, l.onError())
        assertFalse(l.release("recognizer"))
        assertEquals(1, l.duplicateReleases)
    }

    @Test fun `24-A negotiator line is bounded NDJSON`() {
        val j = JSONObject(SpeechCapabilityNegotiator.line())
        assertEquals(108, j.getInt("combinations"))
        assertEquals(0, j.getInt("release_balance_after_error"))
        assertTrue(j.getBoolean("duplicate_release_rejected"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertFalse(j.getBoolean("hot_path_installed"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `24-B plaintext env never persists`() {
        val d = DataAssetRetentionPolicy.retention(
            DataAssetRetentionPolicy.Kind.PLAINTEXT_ENV, false)
        assertEquals(DataAssetRetentionPolicy.Verdict.DENY, d.verdict)
        assertEquals(DataAssetRetentionPolicy.Verdict.DENY,
            DataAssetRetentionPolicy.retention(
                DataAssetRetentionPolicy.Kind.NORMAL_ASSET, true).verdict)
        assertTrue(DataAssetRetentionPolicy.sensitiveHit("MY_TOKEN_FILE"))
    }

    @Test fun `24-B traversal and prefix lookalike are denied`() {
        assertEquals(DataAssetRetentionPolicy.PathVerdict.DENY,
            DataAssetRetentionPolicy.mountScope("/data/x/../etc/passwd", "/data/x"))
        assertEquals(DataAssetRetentionPolicy.PathVerdict.DENY,
            DataAssetRetentionPolicy.mountScope("relative/path", "/data/x"))
        assertEquals(DataAssetRetentionPolicy.PathVerdict.COPY_TO_CACHE,
            DataAssetRetentionPolicy.mountScope("/data/x2/env", "/data/x"))
        assertEquals(DataAssetRetentionPolicy.PathVerdict.ALLOW,
            DataAssetRetentionPolicy.mountScope("/data/x/a", "/data/x"))
    }

    @Test fun `24-B payload budget and invariants`() {
        assertTrue(DataAssetRetentionPolicy.payloadBudget(1024))
        assertFalse(DataAssetRetentionPolicy.payloadBudget(
            DataAssetRetentionPolicy.MAX_PAYLOAD_BYTES + 1))
        assertTrue(DataAssetRetentionPolicy.invariants().isEmpty())
        val j = JSONObject(DataAssetRetentionPolicy.line())
        assertEquals(0, j.getInt("disk_writes"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `24-C no shizuku must degrade not silently succeed`() {
        val d = OffloadDegradePolicy.decide(
            OffloadDegradePolicy.Backend.NONE, true)
        assertEquals(OffloadDegradePolicy.State.DEGRADED, d.state)
        assertEquals(1, d.retries)
        assertEquals(OffloadDegradePolicy.State.NEEDS_EVIDENCE,
            OffloadDegradePolicy.decide(
                OffloadDegradePolicy.Backend.UNKNOWN, true).state)
    }

    @Test fun `24-C alarm rearm is idempotent`() {
        val l = OffloadDegradePolicy.AlarmRearmLedger()
        assertTrue(l.rearm("alarm-1"))
        assertFalse(l.rearm("alarm-1"))
        assertTrue(l.rearm("alarm-2"))
        assertEquals(2, l.rearms)
        assertEquals(1, l.duplicates)
        assertEquals(2, l.lost())
        assertTrue(OffloadDegradePolicy.invariants().isEmpty())
    }

    @Test fun `24-C offload line records no alarm scheduled`() {
        val j = JSONObject(OffloadDegradePolicy.line())
        assertEquals(4, j.getInt("backends"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertFalse(j.getBoolean("alarm_scheduled"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `24-D release build denies every debug rpc`() {
        for (rpc in DebugSurfaceGate.Rpc.values()) {
            val d = DebugSurfaceGate.rpc(DebugSurfaceGate.Build.RELEASE, rpc)
            assertFalse("$rpc allowed in release",
                d.verdict == DebugSurfaceGate.Verdict.ALLOW)
        }
        assertEquals(0, DebugSurfaceGate.rpc(
            DebugSurfaceGate.Build.RELEASE,
            DebugSurfaceGate.Rpc.DUMP_TRACE).loggedFields)
    }

    @Test fun `24-D failed tool result never echoes payload`() {
        val line = DebugSurfaceGate.redactFailedResult(4096, "failed")
        assertFalse(line.contains("\"payload\":"))
        assertTrue(line.contains("\"payload_echoed\":false"))
        assertTrue(line.contains("\"payload_bytes\":4096"))
        assertTrue(DebugSurfaceGate.invariants().isEmpty())
    }

    @Test fun `24-D debug gate corpus and line`() {
        val c = DebugSurfaceGate.corpus()
        assertEquals(6, c.size)
        assertEquals(2, c.count {
            it.verdict == DebugSurfaceGate.Verdict.DENY })
        val j = JSONObject(DebugSurfaceGate.line())
        assertFalse(j.getBoolean("payload_echoed"))
        assertFalse(j.getBoolean("debug_rpc_installed"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `24-E non-https and non-asset origins are blocked`() {
        val d = TrustOriginPolicy.origin(
            TrustOriginPolicy.OriginKind.CUSTOM_SCHEME, true)
        assertEquals(TrustOriginPolicy.Verdict.BLOCK, d.verdict)
        assertEquals(TrustOriginPolicy.Verdict.LOCAL_ONLY,
            TrustOriginPolicy.origin(
                TrustOriginPolicy.OriginKind.HTTPS, false).verdict)
        assertEquals(TrustOriginPolicy.Verdict.NEEDS_EVIDENCE,
            TrustOriginPolicy.origin(
                TrustOriginPolicy.OriginKind.UNKNOWN, true).verdict)
    }

    @Test fun `24-E shortcut target must be an app component`() {
        assertTrue(TrustOriginPolicy.shortcutTarget("com.openminis.app/.MainActivity"))
        assertFalse(TrustOriginPolicy.shortcutTarget("https://evil.example"))
        assertTrue(TrustOriginPolicy.invariants().isEmpty())
        val j = JSONObject(TrustOriginPolicy.line())
        assertFalse(j.getBoolean("uri_echoed"))
        assertFalse(j.getBoolean("webview_created"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `24-F unknown scheme rejected and usage unit drift red`() {
        assertEquals(UrlMarkerPolicy.Verdict.REJECT,
            UrlMarkerPolicy.marker("javascript").verdict)
        assertEquals(UrlMarkerPolicy.Verdict.ALLOW,
            UrlMarkerPolicy.marker("HTTPS").verdict)
        assertEquals(2L, UrlMarkerPolicy.usageUnit(2048, "kb"))
        assertEquals(-1L, UrlMarkerPolicy.usageUnit(2048, "weird"))
        assertTrue(UrlMarkerPolicy.invariants().isEmpty())
    }

    @Test fun `24-F segment boundaries stable and line bounded`() {
        val a = UrlMarkerPolicy.segmentBoundaries("alpha beta\ngamma")
        assertEquals(a, UrlMarkerPolicy.segmentBoundaries("alpha beta\ngamma"))
        val j = JSONObject(UrlMarkerPolicy.line())
        assertEquals(7, j.getInt("corpus_cases"))
        assertFalse(j.getBoolean("url_echoed"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `24-G cleanup candidates never execute deletion`() {
        val r = CleanupCandidateLedger.ROWS
        assertEquals(5, r.size)
        assertTrue(CleanupCandidateLedger.invariants().isEmpty())
        assertEquals(0, CleanupCandidateLedger.TRUE_ORPHANS)
        assertFalse(CleanupCandidateLedger.mayEnterWrapupB(r.first()))
        val j = JSONObject(CleanupCandidateLedger.line())
        assertFalse(j.getBoolean("cleanup_executed"))
        assertEquals(0, j.getInt("files_deleted"))
        assertTrue(j.getBoolean("read_only"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `24-G a zero-ref wrapup-B candidate is rejected by the ledger invariant`() {
        val bad = CleanupCandidateLedger.Candidate(
            "docs/roadmap.md", 0, CleanupCandidateLedger.Owner.WRAPUP_B,
            "tampered candidate")
        assertTrue(CleanupCandidateLedger.invariants(listOf(bad))
            .any { it.startsWith("ZERO_REF_DELETABLE_CANDIDATE") ||
                it.startsWith("CANDIDATE_COUNT") })
    }

    @Test fun `board24 gap contract is aligned by three splits`() {
        val c = Board24SurfaceContract
        assertEquals(36, Board24SurfaceContract.Gap.values().size)
        assertEquals(33, c.GAPS.size)
        assertEquals(Board24SurfaceContract.Gap.values().take(c.GAPS.size).toList(),
            c.GAPS.map { it.gap })
        val (p, part, a) = c.counts()
        assertEquals(31, p); assertEquals(2, part); assertEquals(3, a)
        assertEquals(8, c.requiredGates().size)
        assertEquals(8, c.requiredGates().toSet().size)
        assertEquals(11, Board24SurfaceContract.Group.values().size)
        for (g in c.GAPS) assertTrue(g.evidence.isNotBlank())
    }

    @Test fun `board24 shipped security freeze constants are declared not rewritten`() {
        val c = Board24SurfaceContract
        assertEquals("board24-1", c.SHIPPED_SECURITY_VERSION)
        assertEquals(33, c.SHIPPED_SECURITY_GAPS)
        assertEquals(55, c.SHIPPED_SECURITY_GATES)
        assertEquals(48, c.SHIPPED_SECURITY_TOOLS)
        assertEquals(16, c.SHIPPED_SECURITY_DOMAINS)
        assertEquals(47, c.PACKAGE_UNITS)
        assertEquals(34, c.COVERED_UNITS)
        assertEquals(7, c.ADDED_UNITS)
        assertEquals(4, c.NEW_PROPOSALS)
        assertEquals(0, c.TRUE_ORPHANS)
    }

    @Test fun `board24 truth snapshot binds 14 metrics and records one drift`() {
        val m = Board24TruthSnapshot.SHIPPED
        assertEquals(14, m.size)
        assertTrue(m.all { it.collector.isNotBlank() })
        assertTrue(Board24TruthSnapshot.invariants().isEmpty())
        assertEquals(1, Board24TruthSnapshot.driftRows().size)
        val j = JSONObject(Board24TruthSnapshot.line())
        assertEquals("291843/291845", j.getString("main_kt_lines"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `board24 surface line is bounded NDJSON`() {
        val j = JSONObject(Board24SurfaceContract.line())
        assertEquals("board24-2", j.getString("policy_version"))
        assertEquals(24, j.getInt("board_count"))
        assertEquals(36, j.getInt("gap_enum_count"))
        assertEquals(33, j.getInt("gap_rows"))
        assertEquals(3, j.getInt("absent"))
        assertEquals(0, j.getInt("true_orphans"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }
}
