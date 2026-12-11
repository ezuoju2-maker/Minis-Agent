package com.openminis.app.mcp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpCapabilitySetTest {

    private fun caps(json: String) = McpCapabilitySet.fromParts(
        era = McpProtocolEra.LEGACY,
        protocolVersion = "2025-11-25",
        serverCaps = JSONObject(json),
        clientCaps = JSONObject("""{"roots":{"listChanged":true},"sampling":{},"elicitation":{"form":{},"url":{}}}"""),
    )

    @Test
    fun `an empty set refuses everything including tools`() {
        val c = McpCapabilitySet.empty()
        assertFalse(c.allows("tools/call").first)
        assertFalse(c.allows("resources/read").first)
        assertEquals("capability-not-negotiated", c.allows("tools/call").second)
    }

    @Test
    fun `negotiated tools are allowed and unknown methods refused`() {
        val c = caps("""{"tools":{"listChanged":true}}""")
        assertTrue(c.allows("tools/list").first)
        assertTrue(c.allows("tools/call").first)
        assertFalse(c.allows("tools/exec").first)
        assertFalse(c.allows("resources/read").first)
    }

    @Test
    fun `subscribe needs the sub capability`() {
        assertFalse(caps("""{"resources":{}}""").allows("resources/subscribe").first)
        assertTrue(caps("""{"resources":{"subscribe":true}}""").allows("resources/subscribe").first)
        assertTrue(caps("""{"tools":{"listChanged":true}}""")
            .allows("notifications/tools/list_changed").first)
        assertFalse(caps("""{"tools":{}}""")
            .allows("notifications/tools/list_changed").first)
    }

    @Test
    fun `tasks need the extension in the modern era`() {
        val modern = McpCapabilitySet.fromParts(
            era = McpProtocolEra.MODERN,
            protocolVersion = "2026-07-28",
            serverCaps = JSONObject("""{"extensions":{"io.modelcontextprotocol/tasks":{}}}"""),
        )
        assertTrue(modern.allows("tasks/get").first)
        assertFalse(caps("""{"tools":{}}""").allows("tasks/get").first)
    }

    @Test
    fun `modern era refuses the legacy handshake`() {
        val modern = McpCapabilitySet.fromParts(
            era = McpProtocolEra.MODERN,
            protocolVersion = "2026-07-28",
            serverCaps = JSONObject("""{"tools":{}}"""),
        )
        assertFalse(modern.allows("initialize").first)
        assertFalse(modern.allows("notifications/initialized").first)
        assertTrue(modern.allows("server/discover").first)
        // 2026-07-28 removed ping; the old assertion contradicted the spec.
        assertFalse(modern.allows("ping").first)
        assertEquals("ping-removed-in-2026-07-28", modern.allows("ping").second)
    }

    @Test
    fun `client capabilities gate server to client requests`() {
        val legacy = caps("""{"tools":{}}""")
        assertTrue(legacy.allows("sampling/createMessage").first)
        assertTrue(legacy.allows("elicitation/create").first)
        assertTrue(legacy.allows("roots/list").first)
        val modern = McpCapabilitySet.fromParts(
            era = McpProtocolEra.MODERN,
            protocolVersion = "2026-07-28",
            serverCaps = JSONObject("""{"tools":{}}"""),
            clientCaps = JSONObject("""{"elicitation":{"form":{},"url":{}}}"""),
        )
        assertFalse(modern.allows("sampling/createMessage").first)
        assertTrue(modern.allows("elicitation/create").first)
    }

    @Test
    fun `fromCli reads era version and capabilities`() {
        val json = """{"ok":true,"result":{"server":"x","era":"modern",
            "protocolVersion":"2026-07-28","capabilities":{"tools":{"listChanged":true}},
            "clientCapabilities":{"elicitation":{"form":{},"url":{}}},
            "tools":[{"name":"t"}]}}"""
        val c = McpCapabilitySet.fromCli(json)
        assertEquals(McpProtocolEra.MODERN, c.era)
        assertEquals("2026-07-28", c.protocolVersion)
        assertTrue(c.strict)
        assertTrue(c.allows("tools/call").first)
    }

    @Test
    fun `an old payload without capabilities keeps tools but refuses extras`() {
        val c = McpCapabilitySet.fromCli("""{"ok":true,"result":{"server":"x","tools":[]}}""")
        assertFalse(c.strict)
        assertTrue(c.allows("tools/call").first)
        assertEquals("capabilities-not-reported", c.allows("tools/call").second)
        assertFalse(c.allows("resources/read").first)
        assertFalse(c.allows("tasks/get").first)
    }

    @Test
    fun `malformed payload is an empty fail closed set`() {
        assertFalse(McpCapabilitySet.fromCli("not json").allows("tools/call").first)
    }

    @Test
    fun `toJson round trips the era`() {
        val j = caps("""{"tools":{}}""").toJson()
        assertEquals("legacy", j.getString("era"))
        assertEquals("2025-11-25", j.getString("protocolVersion"))
        assertTrue(j.getBoolean("strict"))
    }
}
