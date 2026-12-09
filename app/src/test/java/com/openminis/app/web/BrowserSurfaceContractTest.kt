package com.openminis.app.web

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSurfaceContractTest {

    private fun compliant() = BrowserSurfaceContract.WebViewSnapshot(
        allowFileAccess = false,
        allowContentAccess = false,
        allowFileAccessFromFileURLs = false,
        allowUniversalAccessFromFileURLs = false,
        acceptThirdPartyCookies = false,
        javascriptInterfaceNames = 0,
    )

    @Test
    fun `there are exactly three web surfaces`() {
        assertEquals(3, BrowserSurfaceContract.SURFACES.size)
        assertEquals(setOf("minis-web", "browser_headless", "browser_use"),
            BrowserSurfaceContract.SURFACES.map { it.surface.wire }.toSet())
        assertEquals(3, BrowserSurfaceContract.Surface.values().size)
    }

    @Test
    fun `only the on device surface shares the users logins`() {
        assertTrue(BrowserSurfaceContract.fact(BrowserSurfaceContract.Surface.ON_DEVICE).sharesLogins)
        assertFalse(BrowserSurfaceContract.fact(BrowserSurfaceContract.Surface.STATIC_FETCH).sharesLogins)
        assertFalse(BrowserSurfaceContract.fact(BrowserSurfaceContract.Surface.HEADLESS).sharesLogins)
        assertFalse(BrowserSurfaceContract.fact(BrowserSurfaceContract.Surface.ON_DEVICE).isolatedProfile)
        assertTrue(BrowserSurfaceContract.fact(BrowserSurfaceContract.Surface.HEADLESS).isolatedProfile)
    }

    @Test
    fun `every surface is gated by the url policy and carries an untrusted boundary`() {
        for (f in BrowserSurfaceContract.SURFACES) {
            assertTrue("${f.surface}", f.urlPolicyGated)
            assertTrue("${f.surface}", f.untrustedBoundary)
            assertTrue("${f.surface}", f.outputCap)
            assertTrue("${f.surface}", f.agentEgress)
        }
    }

    @Test
    fun `every gap has exactly one fact with evidence`() {
        val all = BrowserSurfaceContract.Gap.values().toList()
        assertEquals(all.size, BrowserSurfaceContract.GAPS.size)
        assertEquals(all.size, BrowserSurfaceContract.BY_GAP.size)
        assertEquals(all.toSet(), BrowserSurfaceContract.GAPS.map { it.gap }.toSet())
        for (f in BrowserSurfaceContract.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test
    fun `every absent and partial gap names its residual risk`() {
        for (f in BrowserSurfaceContract.GAPS) {
            if (f.status != BrowserSurfaceContract.Status.PROVIDED) {
                assertTrue("${f.gap} must name a residual", f.residual.isNotBlank())
            }
        }
    }

    @Test
    fun `the counts compose to the whole gap table`() {
        val (p, part, a) = BrowserSurfaceContract.counts()
        assertEquals(BrowserSurfaceContract.GAPS.size, p + part + a)
        assertEquals(6, p)
        assertEquals(1, part)
        assertEquals(8, a)
    }

    @Test
    fun `the board 06 controls are provided`() {
        for (g in listOf(
            BrowserSurfaceContract.Gap.AGENT_ORIGIN_SET,
            BrowserSurfaceContract.Gap.DETERMINISTIC_ACTION_GATE,
            BrowserSurfaceContract.Gap.OUTBOUND_URL_POLICY,
            BrowserSurfaceContract.Gap.UNTRUSTED_CONTENT_BOUNDARY,
        )) {
            assertEquals("$g", BrowserSurfaceContract.Status.PROVIDED, BrowserSurfaceContract.status(g))
        }
    }

    @Test
    fun `the webview baseline is partial because other webviews still opt out`() {
        assertEquals(BrowserSurfaceContract.Status.PARTIAL,
            BrowserSurfaceContract.status(BrowserSurfaceContract.Gap.WEBVIEW_FILE_ACCESS_BASELINE))
    }

    @Test
    fun `the kernel level and cross surface gaps stay absent`() {
        for (g in listOf(
            BrowserSurfaceContract.Gap.CROSS_SURFACE_IFC,
            BrowserSurfaceContract.Gap.CDP_LOOPBACK_CONFINEMENT,
            BrowserSurfaceContract.Gap.SHELL_CURL_WGET_COVERAGE,
            BrowserSurfaceContract.Gap.LOGIN_STATE_ISOLATION,
            BrowserSurfaceContract.Gap.AX_TREE_REFS,
            BrowserSurfaceContract.Gap.MAIN_CONTENT_EXTRACTOR,
            BrowserSurfaceContract.Gap.SAVED_MD_URL_REDACTION,
            BrowserSurfaceContract.Gap.REAL_DEVICE_TLS_PIN_VALIDATION,
        )) {
            assertEquals("$g", BrowserSurfaceContract.Status.ABSENT, BrowserSurfaceContract.status(g))
        }
        assertEquals(8, BrowserSurfaceContract.absent().size)
    }

    @Test
    fun `the CDP fact names the websocket host header gap`() {
        val f = BrowserSurfaceContract.BY_GAP.getValue(BrowserSurfaceContract.Gap.CDP_LOOPBACK_CONFINEMENT)
        assertTrue(f.residual.contains("Host-header"))
        assertTrue(f.mitigation.contains("remote-debugging-pipe"))
    }

    @Test
    fun `the webview baseline lists the four android developer flags`() {
        val b = BrowserSurfaceContract.WEBVIEW_BASELINE
        assertEquals(4, b.size)
        assertEquals(setOf("allowFileAccess", "allowContentAccess",
            "allowFileAccessFromFileURLs", "allowUniversalAccessFromFileURLs"),
            b.map { it.first }.toSet())
        assertTrue(b.all { !it.second })
    }

    @Test
    fun `a compliant webview snapshot passes with no failures`() {
        val e = BrowserSurfaceContract.evaluate(compliant())
        assertTrue(e.compliant)
        assertTrue(e.ok)
        assertEquals(emptyList<String>(), e.failures)
        assertEquals(emptyList<String>(), e.warnings)
    }

    @Test
    fun `each of the four unsafe flags is detected`() {
        val base = compliant()
        val bad = listOf(
            base.copy(allowFileAccess = true),
            base.copy(allowContentAccess = true),
            base.copy(allowFileAccessFromFileURLs = true),
            base.copy(allowUniversalAccessFromFileURLs = true),
        )
        for (s in bad) {
            val e = BrowserSurfaceContract.evaluate(s)
            assertFalse(e.compliant)
            assertEquals(1, e.failures.size)
        }
        val allBad = BrowserSurfaceContract.evaluate(base.copy(
            allowFileAccess = true, allowContentAccess = true,
            allowFileAccessFromFileURLs = true, allowUniversalAccessFromFileURLs = true))
        assertEquals(4, allBad.failures.size)
    }

    @Test
    fun `third party cookies and the js bridge are warnings not failures`() {
        val e = BrowserSurfaceContract.evaluate(compliant().copy(
            acceptThirdPartyCookies = true, javascriptInterfaceNames = 1))
        assertTrue(e.compliant)
        assertEquals(2, e.warnings.size)
        assertTrue(e.warnings.contains("third-party-cookies-on-login-sharing-surface"))
        assertTrue(e.warnings.contains("js-bridge-exposed-to-arbitrary-page-content"))
    }

    @Test
    fun `required gates are derived from the missing capabilities`() {
        val gates = BrowserSurfaceContract.requiredGates()
        for (g in listOf("data_flow_guard", "external_content_boundary", "browser_origin_set",
            "browser_action_gate", "web_url_policy", "webview_baseline_eval",
            "cdp_loopback_documented_gap", "shell_curl_documented_gap",
            "saved_md_url_documented_gap", "ax_tree_documented_gap", "outbound_fetch_audit")) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
    }

    @Test
    fun `the line is parseable NDJSON and never claims a security boundary`() {
        val e = BrowserSurfaceContract.evaluate(compliant())
        val line = BrowserSurfaceContract.line(BrowserSurfaceContract.Surface.ON_DEVICE, e)
        val json = org.json.JSONObject(line)
        assertEquals("browser-surface", json.getString("event"))
        assertEquals("browser_use", json.getString("surface"))
        assertTrue(json.getBoolean("shares_logins"))
        assertTrue(json.getBoolean("renders_js"))
        assertFalse(json.getBoolean("security_boundary"))
        assertTrue(json.getBoolean("webview_compliant"))
        assertEquals(0, json.getInt("webview_failures"))
        assertTrue(json.getInt("absent") > 0)
        assertTrue(json.getString("absent_names").contains("cdp_loopback_confinement"))
        assertTrue(json.getInt("required_gates") > 0)
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `the line carries no url host path or page content`() {
        val line = BrowserSurfaceContract.line(BrowserSurfaceContract.Surface.STATIC_FETCH)
        assertFalse(line.contains("https://"))
        assertFalse(line.contains("/data/user"))
        assertFalse(line.contains("example.com"))
    }

    @Test
    fun `the webview baseline is wired into the on device configuration`() {
        val s = ProductionSources.read("browser/BrowserUseManager.kt")
        for (flag in listOf("allowFileAccess = false", "allowContentAccess = false",
            "allowFileAccessFromFileURLs = false", "allowUniversalAccessFromFileURLs = false")) {
            assertTrue("missing $flag", s.contains(flag))
        }
        assertTrue(s.contains("BrowserSurfaceContract.WebViewSnapshot("))
        assertTrue(s.contains("BrowserSurfaceContract.evaluate(webViewSnapshot)"))
        assertTrue(s.contains("BrowserSurfaceContract.Surface.ON_DEVICE"))
        assertTrue("the snapshot must read the real settings",
            s.contains("allowFileAccess = settings.allowFileAccess"))
    }

    @Test
    fun `the object stays pure JVM`() {
        val s = ProductionSources.read("web/BrowserSurfaceContract.kt")
        assertFalse(s.contains("import android."))
        assertTrue(s.contains("enum class Surface"))
        assertTrue(s.contains("WEBVIEW_BASELINE"))
        assertTrue(s.contains("fun requiredGates("))
    }
}
