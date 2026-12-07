package com.openminis.app.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebUrlPolicyTest {

    @Test
    fun `a public https url is allowed`() {
        val v = WebUrlPolicy.check("https://example.com/a?b=1#x")
        assertTrue(v.allowed)
        assertEquals("allowed", v.reason)
        assertEquals("example.com", v.host)
    }

    @Test
    fun `non http schemes are refused`() {
        for (url in listOf(
            "file:///etc/passwd", "gopher://x/", "ftp://x/", "javascript:alert(1)",
            "data:text/html,x", "//example.com/a",
        )) {
            assertFalse(url, WebUrlPolicy.check(url).allowed)
            assertTrue(url, WebUrlPolicy.check(url).reason.startsWith("bad-scheme"))
        }
    }

    @Test
    fun `credentials in url are refused`() {
        for (url in listOf(
            "https://user:pass@example.com/", "https://user@example.com/",
            "http://example.com@127.0.0.1/",
        )) {
            assertEquals(url, "credentials-in-url", WebUrlPolicy.check(url).reason)
        }
    }

    @Test
    fun `private ipv4 literals are refused`() {
        for (ip in listOf(
            "127.0.0.1", "10.1.2.3", "172.16.0.1", "172.31.255.255",
            "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0",
            "192.0.2.1", "198.51.100.7", "203.0.113.9", "224.0.0.1",
            "240.0.0.1", "255.255.255.255", "2130706433", "0x7f000001",
        )) {
            val v = WebUrlPolicy.check("http://$ip/")
            assertFalse(ip, v.allowed)
            assertTrue(ip, v.reason == "private-ip" || v.reason == "blocked-host")
        }
    }

    @Test
    fun `public ipv4 literals are allowed`() {
        assertTrue(WebUrlPolicy.check("https://8.8.8.8/").allowed)
        assertTrue(WebUrlPolicy.check("http://1.1.1.1/").allowed)
    }

    @Test
    fun `reserved ipv6 literals are refused`() {
        for (host in listOf(
            "::1", "::", "fc00::1", "fd00::1", "fe80::1", "ff02::1",
            "2001:db8::1", "::ffff:127.0.0.1", "2002:7f00:1::", "64:ff9b::7f00:1",
        )) {
            assertFalse(host, WebUrlPolicy.check("http://[$host]/").allowed)
        }
    }

    @Test
    fun `local names are refused`() {
        for (host in listOf("localhost", "foo.localhost", "printer.local", "x.internal",
            "router.home.arpa")) {
            assertEquals(host, "blocked-host", WebUrlPolicy.check("https://$host/").reason)
        }
    }

    @Test
    fun `only ports 80 and 443 are allowed`() {
        for (url in listOf("https://example.com:22/", "http://example.com:8080/")) {
            assertTrue(url, WebUrlPolicy.check(url).reason.startsWith("bad-port"))
        }
        assertTrue(WebUrlPolicy.check("https://example.com:443/").allowed)
        assertTrue(WebUrlPolicy.check("http://example.com:80/").allowed)
    }

    @Test
    fun `oversized backslash and control characters are refused`() {
        assertFalse(WebUrlPolicy.check("https://example.com/" + "a".repeat(2100)).allowed)
        assertEquals("backslash-or-control-char",
            WebUrlPolicy.check("https://example.com\\@127.0.0.1/").reason)
        assertEquals("backslash-or-control-char",
            WebUrlPolicy.check("https://exa\nmple.com/").reason)
    }

    @Test
    fun `ip classification matches the documented ranges`() {
        for (ip in listOf("8.8.8.8", "1.1.1.1")) assertFalse(WebUrlPolicy.isBlockedIp(ip))
        for (ip in listOf("127.0.0.1", "169.254.169.254", "10.0.0.1", "172.20.0.1")) {
            assertTrue(ip, WebUrlPolicy.isBlockedIp(ip))
        }
        assertTrue(WebUrlPolicy.isBlockedIp("::ffff:127.0.0.1"))
        assertTrue(WebUrlPolicy.isBlockedIp("not-an-ip"))
    }

    @Test
    fun `the two language halves share the same constants`() {
        assertEquals(2048, WebUrlPolicy.MAX_URL_LENGTH)
        assertTrue(WebUrlPolicy.BLOCKED_HOST_SUFFIXES.contains(".localhost"))
        assertTrue(WebUrlPolicy.BLOCKED_HOST_SUFFIXES.contains(".home.arpa"))
    }
}
