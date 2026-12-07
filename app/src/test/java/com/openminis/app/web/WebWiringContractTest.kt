package com.openminis.app.web

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WebWiringContractTest {

    private fun guest(path: String): File = listOf(
        File("../app/src/main/assets/default_mount/$path"),
        File("app/src/main/assets/default_mount/$path"),
    ).firstOrNull { it.isFile } ?: File("/nonexistent/$path")

    @Test
    fun `headless navigation is gated by the public url policy`() {
        val src = ProductionSources.read("browser/lightpanda/LightPandaTool.kt")
        assertTrue(src.contains("WebUrlPolicy.check(url)"))
        assertTrue(src.contains("if (!verdict.allowed) return fail"))
    }

    @Test
    fun `agent driven on device navigation is gated too`() {
        val src = ProductionSources.read("browser/BrowserUseManager.kt")
        assertTrue(src.contains("WebUrlPolicy.check(normalized)"))
        assertTrue(src.contains("if (!verdict.allowed) return BrowserActionResult.error"))
        // UI taps still go through loadURL; the gate must not silently move there.
        assertTrue(src.contains("fun loadURL(urlString: String)"))
    }

    @Test
    fun `the guest cli no longer uses raw urlopen`() {
        val f = guest("usr/local/lib/minis/webmd.py")
        if (!f.isFile) return
        val src = f.readText()
        assertTrue(src.contains("import webguard"))
        assertTrue(src.contains("webguard.safe_fetch"))
        assertFalse(src.contains("urllib.request.urlopen(req"))
        assertTrue(src.contains("webguard.USER_AGENT"))
        assertTrue(src.contains("sys.stderr"))
    }

    @Test
    fun `the guest guard implements all four layers`() {
        val f = guest("usr/local/lib/minis/webguard.py")
        if (!f.isFile) return
        val src = f.readText()
        for (marker in listOf(
            "def check_url(", "def resolve_public_ips(", "_PinnedHTTPSConnection",
            "def fetch_document(", "TOO_MANY_REDIRECTS", "class RobotsPolicy",
            "class HostPacer", "def audit_line(", "def wrap_external(",
        )) {
            assertTrue("webguard.py missing $marker", src.contains(marker))
        }
    }

    @Test
    fun `the docs describe both fetch surfaces and the gaps`() {
        val f = listOf(File("../docs/web-toolchain.md"), File("docs/web-toolchain.md"))
            .firstOrNull { it.isFile } ?: return
        val src = f.readText()
        for (marker in listOf(
            "minis-web", "browser_headless", "browser_use", "DNS rebinding",
            "robots", "Known gaps", "external_content", "CDP",
        )) {
            assertTrue("docs/web-toolchain.md missing $marker", src.contains(marker))
        }
    }

    @Test
    fun `the ci gate compiles and tests the guest module`() {
        val f = listOf(File("../.github/workflows/web-toolchain.yml"),
            File(".github/workflows/web-toolchain.yml")).firstOrNull { it.isFile } ?: return
        val src = f.readText()
        assertTrue(src.contains("compileall"))
        assertTrue(src.contains("web_guard_test.py"))
    }
}
