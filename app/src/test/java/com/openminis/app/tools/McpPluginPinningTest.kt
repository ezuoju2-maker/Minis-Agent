package com.openminis.app.tools

import com.openminis.app.ProductionSources
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpPluginPinningTest {

    @Test
    fun `all six built in recipes are unpinned`() {
        val s = McpPluginCatalog.versionPinning()
        assertEquals(6, s.size)
        assertEquals(0, s.count { it.pinned })
        assertEquals(6, s.count { !it.pinned })
        assertEquals(0, McpPluginCatalog.pinnedCount())
    }

    @Test
    fun `the three npx recipes are classified as unpinned npx`() {
        val s = McpPluginCatalog.versionPinning().associateBy { it.id }
        for (id in listOf("filesystem", "memory", "github")) {
            assertEquals("$id", McpPluginCatalog.PinKind.UNPINNED_NPX, s.getValue(id).kind)
            assertEquals("$id", "npx", s.getValue(id).command)
            assertTrue(s.getValue(id).reason.contains("latest"))
        }
    }

    @Test
    fun `the uvx recipe is classified as unpinned uvx`() {
        val s = McpPluginCatalog.versionPinning().first { it.id == "fetch" }
        assertEquals(McpPluginCatalog.PinKind.UNPINNED_UVX, s.kind)
        assertTrue(s.reason.contains("==version"))
    }

    @Test
    fun `the two python module recipes are classified as unpinned python`() {
        val s = McpPluginCatalog.versionPinning().filter { it.id == "time" || it.id == "sqlite" }
        assertEquals(2, s.size)
        for (p in s) {
            assertEquals(McpPluginCatalog.PinKind.UNPINNED_PYTHON_MODULE, p.kind)
            assertTrue(p.reason.contains("guest image"))
        }
    }

    @Test
    fun `a scoped npm package name is not a version pin`() {
        val s = McpPluginCatalog.versionPinning().first { it.id == "filesystem" }
        assertFalse(s.pinned)
        val args = McpPluginCatalog.byId("filesystem")!!.config.getJSONArray("args")
        assertTrue((0 until args.length()).any { args.optString(it).startsWith("@modelcontextprotocol") })
    }

    @Test
    fun `an explicit at version is recognised as pinned`() {
        val p = McpPluginCatalog.Plugin(
            id = "pinned", name = "Pinned", description = "", category = "Test",
            config = JSONObject().put("command", "npx")
                .put("args", JSONArray().put("-y").put("@scope/server@1.4.2")),
        )
        val s = McpPluginCatalog.versionPinning(listOf(p)).single()
        assertTrue(s.pinned)
        assertEquals(McpPluginCatalog.PinKind.PINNED, s.kind)
        assertEquals("launch args carry an explicit version", s.reason)
    }

    @Test
    fun `an explicit double equals version is recognised as pinned`() {
        val p = McpPluginCatalog.Plugin(
            id = "pinned", name = "Pinned", description = "", category = "Test",
            config = JSONObject().put("command", "uvx")
                .put("args", JSONArray().put("mcp-server-fetch==0.6.0")),
        )
        assertTrue(McpPluginCatalog.versionPinning(listOf(p)).single().pinned)
    }

    @Test
    fun `at latest is not a pin`() {
        val p = McpPluginCatalog.Plugin(
            id = "latest", name = "Latest", description = "", category = "Test",
            config = JSONObject().put("command", "npx")
                .put("args", JSONArray().put("-y").put("@scope/server@latest")),
        )
        assertFalse(McpPluginCatalog.versionPinning(listOf(p)).single().pinned)
    }

    @Test
    fun `the audit line is parseable NDJSON and never carries a credential`() {
        val j = JSONObject(McpPluginCatalog.auditLine())
        assertEquals("mcp-plugin-pin", j.getString("event"))
        assertEquals(6, j.getInt("plugins"))
        assertEquals(0, j.getInt("pinned"))
        assertEquals(6, j.getInt("unpinned"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("GITHUB_TOKEN"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test
    fun `the audit line is wired at the refresh call site`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("McpPluginCatalog.auditLine()"))
    }

    @Test
    fun `board 08 did not change the launch commands`() {
        // A fabricated @x.y.z would produce an install that fails. The audit is
        // deliberately read-only: the six configs stay byte-for-byte usable.
        val s = ProductionSources.read("tools/McpPluginCatalog.kt")
        assertTrue(s.contains("put(\"@modelcontextprotocol/server-filesystem\")"))
        assertTrue(s.contains("put(\"mcp-server-fetch\")"))
        assertTrue(s.contains("put(\"mcp_server_time\")"))
        assertTrue(s.contains("fun versionPinning("))
        assertTrue(s.contains("fun auditLine("))
    }

    @Test
    fun `existing catalog behaviour is preserved`() {
        val all = McpPluginCatalog.all()
        assertEquals(6, all.size)
        assertEquals(all.size, all.map { it.id }.distinct().size)
        assertTrue(McpPluginCatalog.byId("TIME") != null)
        assertEquals(listOf("GITHUB_TOKEN"), McpPluginCatalog.byId("github")!!.requiredEnv)
        val root = JSONObject(McpPluginCatalog.importJson(all))
        assertEquals(6, root.getJSONObject("mcpServers").length())
    }

    @Test
    fun `the object stays pure JVM`() {
        val s = ProductionSources.read("tools/McpPluginCatalog.kt")
        assertFalse(s.contains("import android."))
        assertTrue(s.contains("PINNED_VERSION"))
    }
}
