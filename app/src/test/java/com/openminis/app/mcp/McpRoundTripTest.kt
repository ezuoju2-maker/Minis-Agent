package com.openminis.app.mcp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpRoundTripTest {

    private fun inputRequired(
        requests: String,
        state: String = "opaque-server-state"
    ): JSONObject = JSONObject(
        """{"resultType":"input_required","requestState":"$state","inputRequests":$requests}"""
    )

    @Test
    fun `a legacy result without resultType is complete`() {
        val v = McpRoundTrip.parse(JSONObject("""{"content":[{"type":"text","text":"ok"}]}"""))
        assertEquals(McpRoundTrip.Kind.COMPLETE, v.kind)
        assertEquals("legacy-omitted-result-type", v.reason)
        assertTrue(v.requests.isEmpty())
        assertNull(v.requestState)
    }

    @Test
    fun `complete task and unknown result types are classified deterministically`() {
        assertEquals(McpRoundTrip.Kind.COMPLETE,
            McpRoundTrip.parse(JSONObject("""{"resultType":"complete"}""")).kind)
        assertEquals(McpRoundTrip.Kind.TASK,
            McpRoundTrip.parse(JSONObject("""{"resultType":"task","taskId":"t1"}""")).kind)
        assertEquals(McpRoundTrip.Kind.UNKNOWN,
            McpRoundTrip.parse(JSONObject("""{"resultType":"something_else"}""")).kind)
        assertEquals(McpRoundTrip.Kind.UNKNOWN, McpRoundTrip.parse(null).kind)
    }

    @Test
    fun `an unknown result type is fail closed not best effort ignored`() {
        val v = McpRoundTrip.parse(JSONObject("""{"resultType":"something_else"}"""))
        val d = McpRoundTrip.decide(v, 0, humanApproved = true, headless = false)
        assertFalse(d.allowed)
        assertEquals("unknown-result-type-fail-closed", d.reason)
    }

    @Test
    fun `input_required parses the request list and keeps state opaque`() {
        val v = McpRoundTrip.parse(inputRequired(
            """[{"id":"r1","kind":"sampling/createMessage","params":{"maxTokens":100}},
                {"id":"r2","kind":"roots/list","params":{}}]"""
        ))
        assertEquals(McpRoundTrip.Kind.INPUT_REQUIRED, v.kind)
        assertEquals(2, v.requests.size)
        assertEquals("sampling/createMessage", v.requests[0].kind)
        assertEquals("opaque-server-state", v.requestState)
    }

    @Test
    fun `an empty or unsupported request list is refused`() {
        val empty = McpRoundTrip.parse(inputRequired("[]"))
        assertFalse(McpRoundTrip.decide(empty, 0, true, false).allowed)
        val strange = McpRoundTrip.parse(inputRequired(
            """[{"id":"r1","kind":"tools/call","params":{}}]"""
        ))
        assertEquals("unsupported-input-request-kind",
            McpRoundTrip.decide(strange, 0, true, false).reason)
    }

    @Test
    fun `credentials in form mode are refused and url mode exposes the host`() {
        val secret = McpRoundTrip.parse(inputRequired(
            """[{"id":"r1","kind":"elicitation/create","params":{"mode":"form",
                "message":"Enter your API key","requestedSchema":{"properties":{"api_key":{}}}}}]"""
        ))
        assertEquals("form-mode-must-not-request-credentials",
            McpRoundTrip.decide(secret, 0, true, false).reason)
        val url = McpRoundTrip.parse(inputRequired(
            """[{"id":"r1","kind":"elicitation/create","params":{"mode":"url",
                "message":"Sign in","url":"https://login.example.com/authorize"}}]"""
        ))
        val d = McpRoundTrip.decide(url, 0, true, false)
        assertTrue(d.allowed)
        assertEquals("login.example.com", d.host)
        assertEquals("url-mode-host-must-be-shown", d.reason)
        assertFalse(McpRoundTrip.decide(url, 0, false, false).allowed)
        assertEquals("mrtr-requires-human-approval",
            McpRoundTrip.decide(url, 0, false, false).reason)
    }

    @Test
    fun `a headless agent cannot silently answer an input request`() {
        val v = McpRoundTrip.parse(inputRequired(
            """[{"id":"r1","kind":"roots/list","params":{}}]"""
        ))
        assertEquals("mrtr-requires-human-approval",
            McpRoundTrip.decide(v, 0, false, false).reason)
        assertEquals("mrtr-requires-human-approval",
            McpRoundTrip.decide(v, 0, true, true).reason)
        assertEquals("round-limit-exceeded",
            McpRoundTrip.decide(v, McpRoundTrip.MAX_ROUNDS, true, false).reason)
        assertTrue(McpRoundTrip.decide(v, 1, true, false).allowed)
    }

    @Test
    fun `retry params carry answers and opaque state without touching the original`() {
        val original = JSONObject("""{"name":"send","arguments":{"to":"a"},"_meta":{"trace":"t"}}""")
        val v = McpRoundTrip.parse(inputRequired(
            """[{"id":"r1","kind":"roots/list","params":{}}]"""
        ))
        val retry = McpRoundTrip.retryParams(original, mapOf("r1" to "accepted"), v.requestState)
        assertEquals("accepted", retry.getJSONObject("inputResponses").getString("r1"))
        assertEquals("opaque-server-state",
            retry.getJSONObject("_meta").getString(McpRoundTrip.STATE_META))
        assertEquals("t", retry.getJSONObject("_meta").getString("trace"))
        assertFalse(original.has("inputResponses"))
        assertFalse(original.getJSONObject("_meta").has(McpRoundTrip.STATE_META))
    }

    @Test
    fun `the audit line never leaks state or answers`() {
        val v = McpRoundTrip.parse(inputRequired(
            """[{"id":"r1","kind":"roots/list","params":{}}]""", state = "SECRET-STATE-1234"
        ))
        val d = McpRoundTrip.decide(v, 0, false, false)
        val line = McpRoundTrip.line("tools/call", 0, v, d)
        val j = JSONObject(line)
        assertEquals("mcp-roundtrip", j.getString("event"))
        assertEquals("input_required", j.getString("result_type"))
        assertEquals(1, j.getInt("input_requests"))
        assertTrue(j.getBoolean("has_opaque_state"))
        assertTrue(j.getBoolean("new_request_id_required"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("SECRET-STATE-1234"))
        assertFalse(line.contains("accepted"))
        assertFalse(line.contains("\n"))
    }
}
