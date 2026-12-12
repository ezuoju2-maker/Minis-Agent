package com.openminis.app.web

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk components must be wired into the run, not just shipped. */
class Board06FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val url: String by lazy { ProductionSources.read("web/WebUrlPolicy.kt") }
    private val line: String by lazy { ProductionSources.read("web/WebFetchAuditLine.kt") }
    private val urlEvidence: String by lazy { ProductionSources.read("web/BrowserUrlEvidence.kt") }
    private val distill: String by lazy { ProductionSources.read("web/BrowserDistillEvidence.kt") }
    private val bridge: String by lazy { ProductionSources.read("web/BrowserAuditBridge.kt") }
    private val score: String by lazy { ProductionSources.read("web/BrowserScorecard.kt") }

    @Test
    fun `the loop emits all four new board06 evidence lines`() {
        assertTrue(vm.contains("com.openminis.app.web.BrowserUrlEvidence.line()"))
        assertTrue(vm.contains("com.openminis.app.web.BrowserDistillEvidence.line()"))
        assertTrue(vm.contains("com.openminis.app.web.BrowserAuditBridge.line()"))
        assertTrue(vm.contains("com.openminis.app.web.BrowserScorecard.line()"))
        val after = vm.indexOf("com.openminis.app.sandbox.RuntimeScorecard.line()")
        assertTrue(vm.indexOf("BrowserUrlEvidence.line()") > after)
        assertTrue(vm.indexOf("BrowserDistillEvidence.line()") > after)
        assertTrue(vm.indexOf("BrowserAuditBridge.line()") > after)
        assertTrue(vm.indexOf("BrowserScorecard.line()") > after)
        // Existing board 05 lines are untouched.
        assertTrue(vm.contains("com.openminis.app.sandbox.RuntimeEvidenceLedger.line()"))
        assertTrue(vm.contains("com.openminis.app.sandbox.OutputTruncationEvidence.line()"))
    }

    @Test
    fun `the leading zero fix is pinned in production source`() {
        assertTrue(url.contains("it.length > 1 && it.startsWith('0')"))
        assertTrue(url.contains("ipaddress"))
        assertTrue(url.contains("0177.0.0.1"))
    }

    @Test
    fun `WebFetchAuditLine carries correlation and evidence fields`() {
        for (key in listOf(
            "trace_id", "span_id", "session_id", "chain_seq", "event_hash",
            "evidence_class", "runtime_class", "side_effect", "replay_allowed",
        )) {
            assertTrue("missing $key", line.contains(key))
        }
        assertTrue(line.contains("chainSeq: Long? = null"))
        assertTrue(line.contains("evidenceClass: String? = null"))
    }

    @Test
    fun `the four new objects are pure JVM`() {
        for ((name, src) in listOf(
            "BrowserUrlEvidence" to urlEvidence,
            "BrowserDistillEvidence" to distill,
            "BrowserAuditBridge" to bridge,
            "BrowserScorecard" to score,
        )) {
            assertFalse("$name has Android import", src.contains("import android."))
            assertFalse("$name has org.json import", src.contains("import org.json"))
        }
    }

    @Test
    fun `the URL evidence has a full suite and a tautology detector`() {
        assertTrue(urlEvidence.contains("FULL_SUITE_SAMPLES = 10_000"))
        assertTrue(urlEvidence.contains("allRejectTautology"))
        assertTrue(urlEvidence.contains("falsePositivePublic"))
        assertTrue(urlEvidence.contains("mutationGoesRed"))
    }

    @Test
    fun `the distill evidence classifies degenerate pages`() {
        assertTrue(distill.contains("DEGRADED_SPA"))
        assertTrue(distill.contains("EMPTY_BLOCKED"))
        assertTrue(distill.contains("BoundedOutputAccumulator"))
        assertTrue(distill.contains("mutationDetectsMislabel"))
    }

    @Test
    fun `the audit bridge reuses board05 evidence enums`() {
        assertTrue(bridge.contains("RuntimeEvidenceLedger"))
        assertTrue(bridge.contains("WEB_FETCH_OVERLAP_BEFORE = 0"))
        assertTrue(bridge.contains("WEB_FETCH_OVERLAP_AFTER = 6"))
        assertTrue(bridge.contains("hasValue("))
        assertTrue(bridge.contains("FULL_SUITE_ROWS = 1_000"))
    }

    @Test
    fun `the scorecard encodes both views and the short board rule`() {
        assertTrue(score.contains("RuntimeScorecard.CLAIM_THRESHOLD"))
        assertTrue(score.contains("RuntimeScorecard.CAP_NO_EVIDENCE"))
        assertTrue(score.contains("RuntimeScorecard.D8_NO_DEVICE_CEILING"))
        assertTrue(score.contains("strictClaim9Pass"))
        assertTrue(score.contains("BOARD06_EVIDENCE"))
        assertTrue(score.contains("normalised-engineering-evidence-not-device-measurement"))
    }

    @Test
    fun `end to end both views are reported honestly`() {
        val urlReport = BrowserUrlEvidence.run(samples = 500)
        val distillReport = BrowserDistillEvidence.run()
        val bridgeReport = BrowserAuditBridge.backref(rows = 200)
        val scoreLine = BrowserScorecard.line()
        assertTrue(urlReport.clean)
        assertTrue(distillReport.clean)
        assertTrue(bridgeReport.clean)
        assertTrue(scoreLine.contains("\"claim_9_pass\":true"))
        assertTrue(scoreLine.contains("\"strict_claim_9_pass\":false"))
        assertTrue(scoreLine.contains("\"device_fingerprint_present\":false"))
        assertFalse(scoreLine.contains("\"strict_claim_9_pass\":true"))
    }

    @Test
    fun `the four startup lines are bounded single line NDJSON`() {
        val lines = listOf(
            BrowserUrlEvidence.line(samples = 100),
            BrowserDistillEvidence.line(),
            BrowserAuditBridge.line(rows = 50),
            BrowserScorecard.line(),
        )
        for (l in lines) {
            assertFalse(l.contains("\n"))
            assertTrue(l.startsWith("{") && l.endsWith("}"))
            assertTrue(l.length < 1000)
        }
        assertEquals(4, lines.size)
    }
}
