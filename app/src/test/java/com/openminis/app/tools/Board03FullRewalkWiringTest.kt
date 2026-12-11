package com.openminis.app.tools

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-rewalk directory must be published to the model, not just shipped. */
class Board03FullRewalkWiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val search: String by lazy { ProductionSources.read("tools/ToolSearchTool.kt") }
    private val route: String by lazy { ProductionSources.read("tools/ToolRoutePlanner.kt") }
    private val dir: String by lazy { ProductionSources.read("tools/PreinstalledToolDirectory.kt") }

    @Test
    fun `tool_search publishes the preinstalled directory on both paths`() {
        assertTrue(search.contains("PreinstalledToolDirectory.search("))
        assertTrue(search.contains("directorySection(query, limit)"))
        // One call on the hit path, one on the miss path.
        assertTrue(search.split("append(directorySection(query, limit))").size - 1 >= 2)
        assertTrue(search.contains("[preinstalled]"))
    }

    @Test
    fun `the loop emits the availability line without dropping the inventory line`() {
        assertTrue(vm.contains("com.openminis.app.tools.PreinstalledToolDirectory.line()"))
        assertTrue(vm.contains("com.openminis.app.tools.CliAssetManifest.line()"))
    }

    @Test
    fun `the router comment no longer claims it reads the shipping inventory`() {
        assertFalse(route.contains("picks the highest-tier usable asset from"))
        assertFalse(route.contains("vote over 17 domains"))
        assertTrue(route.contains("PreinstalledToolDirectory"))
        assertTrue(route.contains("NOT the full shipping inventory"))
    }

    @Test
    fun `the router tells the model how to reach a specific engine`() {
        assertTrue(route.contains("call tool_search with that name"))
        assertTrue(route.contains("remote-only status"))
    }

    @Test
    fun `the directory is a shipped pure JVM component`() {
        assertTrue(dir.contains("object PreinstalledToolDirectory"))
        assertFalse("no Android import", dir.contains("import android."))
        assertFalse("no org.json import", dir.contains("import org.json"))
        assertTrue(dir.contains("verification_status"))
        assertTrue(dir.contains("verified_on_device"))
        assertTrue(dir.contains("SECURITY_MATRIX_ROWS = 63"))
    }

    @Test
    fun `declared and verified readiness are different fields in the source`() {
        assertTrue(dir.contains("declaredReadyRate"))
        assertTrue(dir.contains("verifiedRate"))
        assertTrue(dir.contains("val evidenceComplete: Boolean get() = verifiedOnDevice > 0"))
        assertTrue(dir.contains("raw-socket-tool-claimed-runnable"))
    }

    @Test
    fun `the directory search reaches a security query through tool_search`() {
        val r = ToolSearchTool.execute("""{"tool_title":"Find a scanner","query":"masscan"}""")
        assertTrue(r.success)
        assertTrue(r.output.contains("[preinstalled]"))
        assertTrue(r.output.contains("REMOTE-ONLY"))
        assertTrue(r.output.contains("masscan"))
    }

    @Test
    fun `a cloud supply-chain query returns an exact runnable command`() {
        val r = ToolSearchTool.execute("""{"query":"grype sbom vulnerability"}""")
        assertTrue(r.success)
        assertTrue(r.output.contains("grype"))
        assertTrue(r.output.contains("run: grype"))
        assertTrue(r.output.contains("declared, not device-verified"))
    }

    @Test
    fun `the existing bullet-count contract survives the appended section`() {
        val r = ToolSearchTool.execute("""{"query":"tool","limit":1}""")
        assertTrue(r.success)
        val bullets = r.output.lines().count { it.startsWith("- ") }
        assertTrue("expected at most one bullet, got $bullets", bullets <= 1)
        // "tool" is a stop word, so no directory rows are appended either.
        assertFalse(r.output.contains("[preinstalled]"))
    }
}
