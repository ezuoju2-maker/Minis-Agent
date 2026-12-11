package com.openminis.app.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Board 06 recheck: Lightpanda 1.0.6 CAN return a PNG (layout boxes), it just
 * cannot do pixel-accurate/visual grounding. These tests fail if the two
 * capability bits are collapsed again or if a dead backend is dispatched to.
 */
class BrowserCapabilityFactsTest {

    private val H = BrowserSurfaceContract.Surface.HEADLESS
    private val O = BrowserSurfaceContract.Surface.ON_DEVICE

    @Test
    fun `the box layout fact is honest about fidelity and provenance`() {
        val f = BrowserSurfaceRouter.factFor(
            BrowserSurfaceRouter.Capability.SCREENSHOT_BOX_LAYOUT, H)
        assertTrue(f.canReturnPng)
        assertEquals(BrowserSurfaceRouter.Fidelity.BOX_LAYOUT, f.fidelity)
        assertFalse("a box-layout PNG cannot ground coordinate clicks", f.visualGrounding)
        assertEquals(BrowserSurfaceRouter.CapabilitySource.VENDOR_DECLARED, f.source)
        assertEquals("1.0.6", f.engineVersion)
        assertFalse("this device was not probed; probedAt must stay null",
            f.probedAt != null)
    }

    @Test
    fun `a pixel screenshot is explicitly a different capability`() {
        val f = BrowserSurfaceRouter.factFor(
            BrowserSurfaceRouter.Capability.SCREENSHOT, O)
        assertEquals(BrowserSurfaceRouter.Fidelity.PIXEL, f.fidelity)
        assertTrue(f.visualGrounding)
        assertFalse("mislabelling BOX_LAYOUT as PIXEL must be impossible",
            BrowserSurfaceRouter.factFor(
                BrowserSurfaceRouter.Capability.SCREENSHOT_BOX_LAYOUT, H).visualGrounding)
    }

    @Test
    fun `a structure overview stays on the cheap headless backend`() {
        val d = BrowserSurfaceRouter.routeScreenshot(needsVisualGrounding = false)
        assertEquals(H, d.surface)
        assertFalse(d.rerouted)
        assertFalse(d.unsupported)
        assertEquals(BrowserSurfaceRouter.Fidelity.BOX_LAYOUT, d.fidelity)
        assertFalse(d.visualGrounding)
        assertEquals(BrowserSurfaceRouter.Disposition.DISPATCH, d.disposition)
    }

    @Test
    fun `a vision or coordinate task is rerouted before dispatch`() {
        val d = BrowserSurfaceRouter.routeScreenshot(needsVisualGrounding = true)
        assertEquals(O, d.surface)
        assertEquals(BrowserSurfaceRouter.Fidelity.PIXEL, d.fidelity)
        assertTrue(d.visualGrounding)
        assertEquals("preferred-capable", d.reason)
    }

    @Test
    fun `a dead box layout backend degrades instead of being called dangerous`() {
        val d = BrowserSurfaceRouter.routeScreenshot(
            needsVisualGrounding = false, available = setOf(O))
        assertEquals(O, d.surface)
        assertTrue(d.dispatched)
        assertFalse(d.unsupported)
    }

    @Test
    fun `no backend means unsupported with a reason, never a silent dispatch`() {
        val d = BrowserSurfaceRouter.routeScreenshot(
            needsVisualGrounding = false, available = emptySet())
        assertTrue(d.unsupported)
        assertFalse(d.dispatched)
        assertTrue(d.reason.isNotBlank())
        assertEquals(BrowserSurfaceRouter.Disposition.UNSUPPORTED, d.disposition)
    }

    @Test
    fun `the route line carries fidelity provenance and disposition`() {
        val d = BrowserSurfaceRouter.routeScreenshot(needsVisualGrounding = false)
        val line = BrowserSurfaceRouter.line(d)
        val j = org.json.JSONObject(line)
        assertEquals("box_layout", j.getString("fidelity"))
        assertFalse(j.getBoolean("visual_grounding"))
        assertEquals("vendor_declared", j.getString("capability_source"))
        assertEquals("1.0.6", j.getString("engine_version"))
        assertFalse(j.getBoolean("probed"))
        assertEquals("dispatch", j.getString("disposition"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `every capability including the new one still has a backend`() {
        for (c in BrowserSurfaceRouter.Capability.values()) {
            assertTrue("$c has no backend",
                BrowserSurfaceRouter.capableSurfaces(c).isNotEmpty())
        }
        val cov = BrowserSurfaceRouter.coverage()
        assertEquals(BrowserSurfaceRouter.Capability.values().size, cov.getValue("covered"))
    }
}
