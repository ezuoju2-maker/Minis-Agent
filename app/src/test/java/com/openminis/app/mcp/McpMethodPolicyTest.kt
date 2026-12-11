package com.openminis.app.mcp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpMethodPolicyTest {

    @Test
    fun `all five final revisions are known and 2025-03-26 is no longer skipped`() {
        assertEquals(
            listOf("2024-11-05", "2025-03-26", "2025-06-18", "2025-11-25", "2026-07-28"),
            McpMethodPolicy.FINAL_VERSIONS
        )
        assertEquals(McpMethodPolicy.FINAL_VERSIONS.reversed(), McpProtocolVersions.SUPPORTED)
        assertTrue(McpProtocolVersions.isSupported("2025-03-26"))
        assertEquals(McpProtocolEra.LEGACY, McpProtocolVersions.eraOf("2025-03-26"))
    }

    @Test
    fun `every modern removed method is refused only in the modern era`() {
        for (method in McpMethodPolicy.MODERN_REMOVED) {
            val reason = McpMethodPolicy.removedReason("2026-07-28", method)
            assertNotNull("modern must refuse $method", reason)
            assertTrue(reason!!.contains("removed") || reason.contains("use-"))
            assertNull("legacy must keep $method", McpMethodPolicy.removedReason("2025-11-25", method))
        }
        assertEquals(8, McpMethodPolicy.MODERN_REMOVED.size)
    }

    @Test
    fun `removed methods are actually refused by the capability gate`() {
        val modern = McpCapabilitySet.fromParts(
            era = McpProtocolEra.MODERN,
            protocolVersion = "2026-07-28",
            serverCaps = JSONObject("""{"tools":{},"resources":{"subscribe":true},"logging":{},
                "tasks":{},"extensions":{"io.modelcontextprotocol/tasks":{}}}"""),
            clientCaps = JSONObject("""{"roots":{},"sampling":{},"elicitation":{}}""")
        )
        for (method in listOf("ping", "logging/setLevel", "roots/list", "resources/subscribe",
            "resources/unsubscribe", "tasks/list", "tasks/result")) {
            assertFalse("modern gate must refuse $method", modern.allows(method).first)
        }
        assertTrue(modern.allows("tools/call").first)
        assertTrue(modern.allows("subscriptions/listen").first)
        assertTrue(modern.allows("tasks/get").first)
        assertTrue(modern.allows("tasks/update").first)
    }

    @Test
    fun `legacy era still allows the methods it negotiated`() {
        val legacy = McpCapabilitySet.fromParts(
            era = McpProtocolEra.LEGACY,
            protocolVersion = "2025-03-26",
            serverCaps = JSONObject("""{"tools":{},"resources":{"subscribe":true},"logging":{}}"""),
            clientCaps = JSONObject("""{"roots":{}}""")
        )
        assertTrue(legacy.allows("ping").first)
        assertTrue(legacy.allows("logging/setLevel").first)
        assertTrue(legacy.allows("resources/subscribe").first)
        assertTrue(legacy.allows("roots/list").first)
        assertTrue(legacy.allows("tools/call").first)
    }

    @Test
    fun `chooseVersion never invents a version`() {
        assertEquals("2026-07-28",
            McpMethodPolicy.chooseVersion(listOf("2026-07-28", "2025-11-25")))
        assertEquals("2025-11-25",
            McpMethodPolicy.chooseVersion(listOf("2025-11-25", "2025-06-18")))
        assertEquals("2025-03-26", McpMethodPolicy.chooseVersion(listOf("2025-03-26")))
        assertNull(McpMethodPolicy.chooseVersion(listOf("1900-01-01")))
        assertNull(McpMethodPolicy.chooseVersion(emptyList()))
    }

    @Test
    fun `the audit line is parseable NDJSON and claims no boundary`() {
        val j = JSONObject(McpMethodPolicy.audit())
        assertEquals("mcp-method", j.getString("event"))
        assertEquals("board08-2", j.getString("policy_version"))
        assertEquals(5, j.getInt("final_versions"))
        assertEquals(8, j.getInt("modern_removed"))
        assertEquals(3, j.getInt("modern_introduced"))
        assertFalse(j.getBoolean("security_boundary"))
    }
}
