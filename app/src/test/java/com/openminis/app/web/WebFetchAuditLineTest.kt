package com.openminis.app.web

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebFetchAuditLineTest {

    @Test
    fun `a decision is one line of valid NDJSON`() {
        val line = WebFetchAuditLine.build(
            host = "example.com", status = 200, bytes = 123, truncated = true,
            redirects = 2, durationMs = 17, robots = "robots-allow", tool = "minis-web",
        )
        assertFalse(line.contains("\n"))
        val o = JSONObject(line)
        assertEquals("web_fetch", o.getString("event"))
        assertEquals("example.com", o.getString("host"))
        assertEquals(200, o.getInt("status"))
        assertEquals(123, o.getLong("bytes"))
        assertTrue(o.getBoolean("truncated"))
        assertEquals(2, o.getInt("redirects"))
        assertEquals("robots-allow", o.getString("robots"))
    }

    @Test
    fun `no url query or body reaches the trace`() {
        val line = WebFetchAuditLine.build(
            host = "example.com", status = 200,
            blocked = "token=secret https://x.com/a?token=secret <html>body</html>",
        )
        assertFalse(line.contains("token=secret"))
        assertFalse(line.contains("https://x.com"))
        assertFalse(line.contains("<html>"))
        assertTrue(line.contains("\"event\":\"web_fetch\""))
        // The payload was scrubbed, not echoed: a trace must never carry a
        // page body or a URL with its query string.
        assertTrue(line.contains("<tag>"))
        JSONObject(line)
    }

    @Test
    fun `a refusal line carries the stable reason`() {
        val line = WebFetchAuditLine.build(host = "127.0.0.1", blocked = "private-ip")
        assertEquals("private-ip", JSONObject(line).getString("blocked"))
        assertEquals("127.0.0.1", JSONObject(line).getString("host"))
    }

    @Test
    fun `empty optional fields are JSON null`() {
        val o = JSONObject(WebFetchAuditLine.build())
        assertTrue(o.isNull("host"))
        assertTrue(o.isNull("status"))
        assertTrue(o.isNull("blocked"))
        assertTrue(o.isNull("robots"))
    }

    @Test
    fun `free text in the host cannot break the line`() {
        val line = WebFetchAuditLine.build(host = "host\"\nwith sk-abcdefghijklmnopqrstuvwxyz")
        assertFalse(line.contains("\n"))
        JSONObject(line)
    }
}
