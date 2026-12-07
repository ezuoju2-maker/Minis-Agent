package com.openminis.app.mcp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpElicitationSamplingTest {

    @Test
    fun `form mode refuses credential fields`() {
        val schema = JSONObject("""{"type":"object","properties":{"api_key":{"type":"string"}}}""")
        val d = McpElicitation.validateForm(schema, "Enter your API key")
        assertFalse(d.allowed)
        assertEquals("form-mode-must-not-request-credentials", d.reason)
    }

    @Test
    fun `form mode allows ordinary structured input`() {
        val schema = JSONObject("""{"properties":{"project":{"type":"string"},"confirm":{"type":"boolean"}}}""")
        assertTrue(McpElicitation.validateForm(schema, "Choose a project").allowed)
    }

    @Test
    fun `url mode exposes the host and refuses non http schemes`() {
        val ok = McpElicitation.validateUrl("https://login.example.com/oauth?a=1")
        assertTrue(ok.allowed)
        assertEquals("login.example.com", ok.host)
        assertFalse(McpElicitation.validateUrl("file:///etc/passwd").allowed)
        assertFalse(McpElicitation.validateUrl("javascript:alert(1)").allowed)
    }

    @Test
    fun `only the three spec actions exist`() {
        assertEquals(McpElicitation.Action.ACCEPT, McpElicitation.actionOf("accept"))
        assertEquals(McpElicitation.Action.DECLINE, McpElicitation.actionOf("DECLINE"))
        assertEquals(McpElicitation.Action.CANCEL, McpElicitation.actionOf("cancel"))
        assertTrue(McpElicitation.actionOf("auto") == null)
    }

    private fun request(text: String): JSONObject = JSONObject()
        .put("messages", org.json.JSONArray().put(
            JSONObject().put("role", "user").put("content", JSONObject().put("type", "text").put("text", text)),
        ))
        .put("maxTokens", 100)

    @Test
    fun `headless sampling is denied by default`() {
        val d = McpSamplingGuard.decide(request("summarise"), humanApproved = false, headless = true)
        assertFalse(d.allowed)
        assertEquals("sampling-requires-human-approval", d.reason)
    }

    @Test
    fun `a human approval allows a clean request`() {
        assertTrue(McpSamplingGuard.decide(
            request("summarise"), humanApproved = true, headless = false,
        ).allowed)
        assertEquals("mcp-server-originated", McpSamplingGuard.ORIGIN)
    }

    @Test
    fun `credential shaped requests and oversized budgets are refused`() {
        assertFalse(McpSamplingGuard.decide(
            request("key=sk-abcdefghijklmnopqrstuvwxyz"), humanApproved = true, headless = false,
        ).allowed)
        val big = request("ok").put("maxTokens", 999_999L)
        assertFalse(McpSamplingGuard.decide(big, humanApproved = true, headless = false).allowed)
    }

    @Test
    fun `secret scanning walks nested json`() {
        val nested = JSONObject().put("a", org.json.JSONArray().put(
            JSONObject().put("b", "ghp_abcdefghijklmnopqrstuvwxyz"),
        ))
        assertTrue(McpSamplingGuard.hasCredentials(nested))
        assertFalse(McpSamplingGuard.hasCredentials(JSONObject().put("a", "ordinary text")))
    }
}
