package com.openminis.app.web

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSurfaceRouterTest {

    private val all = BrowserSurfaceRouter.Capability.values().toList()
    private val surfaces = BrowserSurfaceContract.Surface.values().toList()

    @Test
    fun `every capability has at least one backend and coverage agrees`() {
        for (c in all) assertTrue("$c has no backend", BrowserSurfaceRouter.capableSurfaces(c).isNotEmpty())
        val cov = BrowserSurfaceRouter.coverage()
        assertEquals(all.size, cov.getValue("capabilities"))
        assertEquals(all.size, cov.getValue("covered"))
        assertTrue(cov.getValue("static_fetch") > 0)
        assertTrue(cov.getValue("headless") > 0)
        assertTrue(cov.getValue("on_device") > 0)
        assertTrue(cov.getValue("single_backend") > 0)
    }

    @Test
    fun `screenshot is rerouted before it can fail on the headless engine`() {
        val d = BrowserSurfaceRouter.route(
            BrowserSurfaceRouter.Capability.SCREENSHOT,
            BrowserSurfaceContract.Surface.HEADLESS,
        )
        assertTrue(d.rerouted)
        assertFalse(d.unsupported)
        assertEquals(BrowserSurfaceContract.Surface.ON_DEVICE, d.surface)
        assertEquals("capability-unsupported-on-requested-surface", d.reason)
    }

    @Test
    fun `semantic tree belongs to the headless engine`() {
        val d = BrowserSurfaceRouter.route(
            BrowserSurfaceRouter.Capability.SEMANTIC_TREE,
            BrowserSurfaceContract.Surface.ON_DEVICE,
        )
        assertEquals(BrowserSurfaceContract.Surface.HEADLESS, d.surface)
        assertTrue(d.rerouted)
    }

    @Test
    fun `a capable preferred backend stays put`() {
        val d = BrowserSurfaceRouter.route(
            BrowserSurfaceRouter.Capability.READABLE_TEXT,
            BrowserSurfaceContract.Surface.ON_DEVICE,
        )
        assertEquals(BrowserSurfaceContract.Surface.ON_DEVICE, d.surface)
        assertFalse(d.rerouted)
        assertEquals("preferred-capable", d.reason)
    }

    @Test
    fun `a reroute uses the cheapest capable backend`() {
        val d = BrowserSurfaceRouter.route(
            BrowserSurfaceRouter.Capability.HISTORY,
            BrowserSurfaceContract.Surface.STATIC_FETCH,
        )
        assertEquals(BrowserSurfaceContract.Surface.HEADLESS, d.surface)
        assertTrue(d.rerouted)
        assertEquals("capability-unsupported-on-requested-surface", d.reason)
    }

    @Test
    fun `login and visibility force the on device surface or fail honestly`() {
        val click = BrowserSurfaceRouter.route(
            BrowserSurfaceRouter.Capability.CLICK_SELECTOR,
            BrowserSurfaceContract.Surface.HEADLESS,
            needsLogin = true,
        )
        assertEquals(BrowserSurfaceContract.Surface.ON_DEVICE, click.surface)
        assertTrue(click.rerouted)
        val tree = BrowserSurfaceRouter.route(
            BrowserSurfaceRouter.Capability.SEMANTIC_TREE,
            BrowserSurfaceContract.Surface.HEADLESS,
            needsVisible = true,
        )
        assertTrue(tree.unsupported)
        assertEquals("requires-on-device-surface", tree.reason)
    }

    @Test
    fun `a dead backend cannot receive a rerouted capability`() {
        val d = BrowserSurfaceRouter.route(
            BrowserSurfaceRouter.Capability.SCREENSHOT,
            BrowserSurfaceContract.Surface.ON_DEVICE,
            available = setOf(BrowserSurfaceContract.Surface.HEADLESS),
        )
        assertTrue(d.unsupported)
        assertFalse(d.dispatched)
        assertEquals("no-capable-surface", d.reason)
    }

    @Test
    fun `all capability and preferred surface pairs produce honest decisions`() {
        var reroutes = 0
        for (c in all) {
            for (p in surfaces) {
                val d = BrowserSurfaceRouter.route(c, p)
                assertFalse("$c/$p is both rerouted and unsupported", d.rerouted && d.unsupported)
                if (d.dispatched) {
                    val target = d.surface
                    assertTrue("$c/$p dispatched to an incapable surface",
                        target != null && target in BrowserSurfaceRouter.capableSurfaces(c))
                    assertTrue("$c/$p rerouted without changing surface", !d.rerouted || target != p)
                } else {
                    assertTrue("$c/$p unsupported without a reason", d.reason.isNotBlank())
                }
                if (d.rerouted) reroutes++
            }
        }
        assertTrue("the matrix must exercise reroutes", reroutes > 0)
    }

    @Test
    fun `the decision line is single line NDJSON with no page data`() {
        val d = BrowserSurfaceRouter.route(
            BrowserSurfaceRouter.Capability.SCREENSHOT,
            BrowserSurfaceContract.Surface.HEADLESS,
        )
        val line = BrowserSurfaceRouter.line(d)
        val json = org.json.JSONObject(line)
        assertEquals("browser-route", json.getString("event"))
        assertEquals("screenshot", json.getString("capability"))
        assertEquals("browser_headless", json.getString("requested"))
        assertEquals("browser_use", json.getString("surface"))
        assertTrue(json.getBoolean("rerouted"))
        assertFalse(json.getBoolean("security_boundary"))
        assertFalse(line.contains("\n"))
        assertFalse(line.contains("https://"))
        assertFalse(line.contains("selector"))
    }

    @Test
    fun `the router stays pure JVM and is wired into the headless tool`() {
        val router = ProductionSources.read("web/BrowserSurfaceRouter.kt")
        assertFalse(router.contains("import android."))
        assertTrue(router.contains("val MATRIX"))
        val tool = ProductionSources.read("browser/lightpanda/LightPandaTool.kt")
        assertTrue(tool.contains("BrowserSurfaceRouter"))
        assertTrue(tool.contains("Screenshots are not available on the headless engine"))
        assertTrue(tool.contains("screenshot: unsupported on this engine"))
    }
}
