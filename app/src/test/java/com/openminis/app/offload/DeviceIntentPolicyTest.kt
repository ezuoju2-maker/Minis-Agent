package com.openminis.app.offload

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceIntentPolicyTest {

    private fun c(url: String?) = DeviceIntentPolicy.check(url)

    @Test
    fun `the allowlist has 21 schemes with the expected shape`() {
        val j = org.json.JSONObject(DeviceIntentPolicy.audit())
        assertEquals(21, j.getInt("schemes"))
        assertEquals(3, j.getInt("view_safe"))
        assertEquals(2, j.getInt("view_intent"))
        assertEquals(9, j.getInt("external"))
        assertEquals(7, j.getInt("blocked"))
    }

    @Test
    fun `schemeOf parses and normalises an explicit scheme`() {
        assertEquals("https", DeviceIntentPolicy.schemeOf("https://example.com/a"))
        assertEquals("tel", DeviceIntentPolicy.schemeOf("TEL:+86123"))
        assertEquals("geo", DeviceIntentPolicy.schemeOf("geo:0,0?q=1"))
        assertEquals(null, DeviceIntentPolicy.schemeOf("example.com/a"))
        assertEquals(null, DeviceIntentPolicy.schemeOf("://x"))
        assertEquals(null, DeviceIntentPolicy.schemeOf("1abc:x"))
    }

    @Test
    fun `http https and about are safe navigation`() {
        for (u in listOf("http://example.com", "https://example.com/a?b=1", "about:blank")) {
            val v = c(u)
            assertEquals(u, DeviceIntentPolicy.Route.VIEW_SAFE, v.route)
            assertEquals("allowlisted-scheme", v.rule)
            assertFalse(v.needsConfirmation)
        }
    }

    @Test
    fun `geo and market open a viewer without sending`() {
        assertEquals(DeviceIntentPolicy.Route.VIEW_INTENT, c("geo:0,0").route)
        assertEquals(DeviceIntentPolicy.Route.VIEW_INTENT, c("market://details?id=x").route)
    }

    @Test
    fun `dialling sms email and IM are external communications`() {
        for (u in listOf("tel:+8613800000000", "sms:123", "smsto:123", "mms:1", "mmsto:1",
            "mailto:a@b.com", "whatsapp://send", "tg://msg", "weixin://")) {
            val v = c(u)
            assertEquals(u, DeviceIntentPolicy.Route.EXTERNAL_COMMUNICATION, v.route)
            assertTrue(u, v.needsConfirmation)
        }
    }

    @Test
    fun `intent and android-app schemes are blocked as redirection`() {
        for (u in listOf("intent://x#Intent;package=com.bank;end", "android-app://com.bank/x")) {
            val v = c(u)
            assertEquals(u, DeviceIntentPolicy.Route.BLOCK, v.route)
            assertEquals("intent-redirection", v.rule)
            assertTrue(v.reason.contains("private component"))
        }
    }

    @Test
    fun `file and content URIs are blocked`() {
        for (u in listOf("file:///data/data/com.bank/db", "content://com.bank/otp")) {
            val v = c(u)
            assertEquals(DeviceIntentPolicy.Route.BLOCK, v.route)
            assertEquals("local-content-uri", v.rule)
        }
    }

    @Test
    fun `javascript data and chrome schemes are blocked`() {
        for (u in listOf("javascript:alert(1)", "data:text/html,x", "chrome://settings")) {
            assertEquals(u, DeviceIntentPolicy.Route.BLOCK, c(u).route)
        }
    }

    @Test
    fun `an unknown scheme is refused by default`() {
        val v = c("gopher://example.com/1")
        assertEquals(DeviceIntentPolicy.Route.BLOCK, v.route)
        assertEquals("scheme-not-allowlisted", v.rule)
        assertEquals("gopher", v.scheme)
    }

    @Test
    fun `empty oversized and malformed URLs are blocked`() {
        assertEquals("empty-url", c(null).rule)
        assertEquals("empty-url", c("   ").rule)
        assertEquals("url-too-long", c("https://" + "a".repeat(2100)).rule)
        assertEquals("missing-or-bad-scheme", c("example.com/a").rule)
        assertEquals("missing-or-bad-scheme", c("://x").rule)
    }

    @Test
    fun `control characters and backslashes are blocked`() {
        assertEquals("control-char-or-backslash", c("https://example.com/\u0000x").rule)
        assertEquals("control-char-or-backslash", c("https://example.com\\x").rule)
    }

    @Test
    fun `path traversal is blocked`() {
        assertEquals("path-traversal", c("https://example.com/../etc/passwd").rule)
        assertEquals("path-traversal", c("https://example.com/..%2fetc").rule)
    }

    @Test
    fun `URI permission grant flags are blocked`() {
        for (u in listOf("https://x?FLAG_GRANT_READ_URI_PERMISSION=1",
            "https://x?grant_uri_permission=1", "https://x?grant_read_uri=1")) {
            assertEquals(u, "uri-permission-grant", c(u).rule)
        }
    }

    @Test
    fun `a scheme with nothing after it is blocked`() {
        assertEquals("empty-authority", c("https:").rule)
        assertEquals("empty-authority", c("tel:").rule)
    }

    @Test
    fun `the verdict line is parseable NDJSON and never carries the URL`() {
        val line = DeviceIntentPolicy.line(c("tel:+8613800000000"))
        val j = org.json.JSONObject(line)
        assertEquals("device-intent", j.getString("event"))
        assertEquals("board07-1", j.getString("policy_version"))
        assertEquals("external_communication", j.getString("route"))
        assertEquals("tel", j.getString("scheme"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("+8613800000000"))
        assertFalse(line.contains("tel:"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `a blocked line still carries only the scheme`() {
        val line = DeviceIntentPolicy.line(c("file:///data/data/com.bank/secret"))
        val j = org.json.JSONObject(line)
        assertEquals("block", j.getString("route"))
        assertEquals("file", j.getString("scheme"))
        assertFalse(line.contains("/data/data"))
    }

    @Test
    fun `the two call sites are wired`() {
        val dispatch = ProductionSources.read("sandbox/NativeOffload.kt")
        assertTrue(dispatch.contains("DeviceIntentPolicy.check(sub)"))
        assertTrue(dispatch.contains("DeviceIntentPolicy.line(it)"))
        val open = ProductionSources.read("sandbox/offload/OpenOffloadHandler.kt")
        assertTrue(open.contains("DeviceIntentPolicy.check(url)"))
        assertTrue(open.contains("device_intent_denied"))
        assertTrue("the handler must still parse the URL as before",
            open.contains("Intent.parseUri(url, Intent.URI_INTENT_SCHEME)"))
        assertTrue("the new body uses the redacted reason, not the raw URL",
            open.contains("intentVerdict.reason"))
    }

    @Test
    fun `the object stays pure JVM`() {
        val s = ProductionSources.read("offload/DeviceIntentPolicy.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import android.net.Uri"))
        assertTrue(s.contains("val SCHEMES"))
        assertTrue(s.contains("fun check(url: String?)"))
    }
}
