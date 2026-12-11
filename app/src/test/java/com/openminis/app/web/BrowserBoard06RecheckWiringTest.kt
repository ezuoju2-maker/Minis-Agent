package com.openminis.app.web

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The board 06 recheck fixes must sit on the shipped paths, not only in tests. */
class BrowserBoard06RecheckWiringTest {

    @Test
    fun `the router exposes structured capability facts and screenshot routing`() {
        val s = ProductionSources.read("web/BrowserSurfaceRouter.kt")
        assertFalse(s.contains("import android."))
        for (marker in listOf(
            "SCREENSHOT_BOX_LAYOUT", "enum class Fidelity", "enum class CapabilitySource",
            "enum class Disposition", "fun factFor(", "fun routeScreenshot(",
            "\"fidelity\"", "\"visual_grounding\"", "\"capability_source\"",
            "VENDOR_DECLARED", "LIGHT_PANDA_VERSION = \"1.0.6\"",
        )) assertTrue("router missing $marker", s.contains(marker))
    }

    @Test
    fun `the cdp client marks a timeout unknown and records late replies`() {
        val s = ProductionSources.read("browser/cdp/CdpClient.kt")
        assertTrue(s.contains("lastUnknown = ledger.unknown(id, \"timeout\")"))
        assertTrue(s.contains("lastUnknown = ledger.unknown(id, \"send-rejected\")"))
        assertTrue(s.contains("if (waiting == null) ledger.lateAck(id)"))
        assertTrue(s.contains("fun mayResend(id: Int, effectful: Boolean)"))
        assertTrue(s.contains("ledger.sent(id, method)"))
        assertTrue(s.contains("ledger.acked(id)"))
        assertTrue(s.contains("ledger.disconnect(reason)"))
    }

    @Test
    fun `the cdp ledger separates state checks from send permission`() {
        val s = ProductionSources.read("browser/cdp/CdpInflightLedger.kt")
        for (marker in listOf(
            "fun unknown(id: Int, reason: String): Unknown",
            "fun lateAck(id: Int): Boolean",
            "fun mayResend(id: Int, effectful: Boolean): Boolean",
            "id-reused-while-inflight", "shadowedInFlight", "timedOutUnknown",
        )) assertTrue("ledger missing $marker", s.contains(marker))
    }

    @Test
    fun `the action ledger settles gate records and guards replay`() {
        val s = ProductionSources.read("web/BrowserActionLedger.kt")
        assertTrue(s.contains("fun settle(seq: Long, outcome: String): Boolean"))
        assertTrue(s.contains("fun replayAllowed(r: Record): Boolean"))
        assertTrue(s.contains("fun verifyTerminals("))
        assertTrue(s.contains("append(replayAllowed(r))"))
    }

    @Test
    fun `the single action entry point writes a terminal outcome`() {
        val s = ProductionSources.read("browser/BrowserTabPool.kt")
        assertTrue(s.contains("BrowserActionLedger.record("))
        assertTrue(s.contains("BrowserActionLedger.line(ledgerRecord)"))
        assertTrue(s.contains("BrowserActionPolicy.decide("))
        assertTrue(s.contains("BrowserActionLedger.settle("))
        assertTrue(s.contains("verifyTerminals()"))
    }

    @Test
    fun `the headless tool describes box layout honestly and degrades on failure`() {
        val s = ProductionSources.read("browser/lightpanda/LightPandaTool.kt")
        assertTrue(s.contains("LIGHT_PANDA_VERSION_NOTE = \"1.0.6\""))
        assertTrue(s.contains("routeScreenshot("))
        assertTrue(s.contains("fidelity=box_layout, visual_grounding=false"))
        assertTrue(s.contains("[capability-unavailable]"))
        assertTrue(s.contains("Screenshots are not available on the headless engine"))
        assertTrue(s.contains("screenshot: unsupported on this engine"))
        assertFalse("the old factually wrong note must be gone",
            s.contains("Page.captureScreenshot is not implemented"))
    }
}
