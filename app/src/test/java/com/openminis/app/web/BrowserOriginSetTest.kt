package com.openminis.app.web

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BrowserOriginSetTest {

    @Before fun reset() = BrowserOriginSet.reset()

    private fun v(url: String, source: BrowserOriginSet.Source = BrowserOriginSet.Source.AGENT,
                  tainted: Boolean = false) = BrowserOriginSet.checkNavigation(url, source, tainted)

    @Test
    fun `hostOf handles schemes ports brackets and trailing dots`() {
        assertEquals("example.com", BrowserOriginSet.hostOf("https://example.com/path?q=1#x"))
        assertEquals("example.com", BrowserOriginSet.hostOf("http://example.com:8080/a"))
        assertEquals("example.com", BrowserOriginSet.hostOf("Example.COM."))
        assertEquals("2001:db8::1", BrowserOriginSet.hostOf("https://[2001:db8::1]:443/a"))
        assertEquals("example.com", BrowserOriginSet.hostOf("user:pw@example.com/a"))
    }

    @Test
    fun `hostOf refuses empty control characters and oversized input`() {
        assertEquals(null, BrowserOriginSet.hostOf(""))
        assertEquals(null, BrowserOriginSet.hostOf("   "))
        assertEquals(null, BrowserOriginSet.hostOf("https://"))
        assertEquals(null, BrowserOriginSet.hostOf("https://a\\b"))
        assertEquals(null, BrowserOriginSet.hostOf("https://example.com\u0000x"))
        assertEquals(null, BrowserOriginSet.hostOf("https://" + "a".repeat(2100)))
    }

    @Test
    fun `an undeclared task allows any host but records the reason`() {
        val r = v("https://example.com")
        assertEquals(BrowserOriginSet.Action.ALLOW, r.action)
        assertEquals("no-origin-set-declared", r.rule)
        assertEquals("example.com", r.host)
    }

    @Test
    fun `a user turn seeds the origin set from urls and bare hostnames`() {
        BrowserOriginSet.beginUserTurn("Please read https://docs.example.com/guide and compare with example.org")
        val s = BrowserOriginSet.snapshot()
        assertEquals(2, s.taskOrigins)
        assertTrue(s.origins.contains("docs.example.com"))
        assertTrue(s.origins.contains("example.org"))
        assertEquals(2, s.userAuthorized)
    }

    @Test
    fun `file extensions in a user turn are not treated as origins`() {
        BrowserOriginSet.beginUserTurn("open report.pdf and main.kt please")
        assertEquals(0, BrowserOriginSet.snapshot().taskOrigins)
    }

    @Test
    fun `a host inside the task set is allowed`() {
        BrowserOriginSet.beginUserTurn("check https://example.com")
        assertEquals(BrowserOriginSet.Action.ALLOW, v("https://example.com/a").action)
        assertEquals("origin-in-task-set", v("https://example.com/b").rule)
    }

    @Test
    fun `a subdomain of an allowed origin is allowed`() {
        BrowserOriginSet.beginUserTurn("check https://example.com")
        assertEquals(BrowserOriginSet.Action.ALLOW, v("https://api.example.com/v1").action)
    }

    @Test
    fun `a host outside the task set is denied`() {
        BrowserOriginSet.beginUserTurn("check https://example.com")
        val r = v("https://attacker.example.net")
        assertEquals(BrowserOriginSet.Action.DENY, r.action)
        assertEquals("origin-out-of-task-set", r.rule)
        assertEquals("attacker.example.net", r.host)
    }

    @Test
    fun `the parent of an allowed subdomain is not implicitly allowed`() {
        BrowserOriginSet.beginUserTurn("check https://docs.example.com")
        assertEquals(BrowserOriginSet.Action.DENY, v("https://example.com").action)
    }

    @Test
    fun `page content can never widen the origin set`() {
        BrowserOriginSet.beginUserTurn("check https://example.com")
        assertFalse(BrowserOriginSet.expandFromPage("https://bank.example.org"))
        assertFalse(BrowserOriginSet.expandFromPage("bank.example.org"))
        assertEquals(BrowserOriginSet.Action.DENY, v("https://bank.example.org").action)
    }

    @Test
    fun `only an explicit user authorization widens the set`() {
        BrowserOriginSet.beginUserTurn("check https://example.com")
        assertTrue(BrowserOriginSet.authorizeFromUser("https://bank.example.org/login"))
        assertEquals(BrowserOriginSet.Action.ALLOW, v("https://bank.example.org/login").action)
        assertEquals(2, BrowserOriginSet.snapshot().taskOrigins)
    }

    @Test
    fun `a cross origin hop proposed by a page requires confirmation`() {
        v("https://first.example.com")
        val r = v("https://second.example.com", BrowserOriginSet.Source.PAGE)
        assertEquals(BrowserOriginSet.Action.CONFIRM, r.action)
        assertEquals("cross-origin-hop-from-page", r.rule)
        assertEquals("first.example.com", r.currentHost)
    }

    @Test
    fun `a tainted run needs confirmation for a new origin`() {
        v("https://first.example.com")
        val r = v("https://second.example.com", BrowserOriginSet.Source.AGENT, tainted = true)
        assertEquals(BrowserOriginSet.Action.CONFIRM, r.action)
        assertEquals("tainted-new-origin", r.rule)
    }

    @Test
    fun `a page staying on its own origin is allowed`() {
        v("https://first.example.com")
        assertEquals(BrowserOriginSet.Action.ALLOW,
            v("https://first.example.com/next", BrowserOriginSet.Source.PAGE).action)
    }

    @Test
    fun `three consecutive refusals hand control back to the user`() {
        assertFalse(BrowserOriginSet.handoffRequired())
        BrowserOriginSet.noteRefusal()
        BrowserOriginSet.noteRefusal()
        assertFalse(BrowserOriginSet.handoffRequired())
        assertTrue(BrowserOriginSet.noteRefusal())
        assertTrue(BrowserOriginSet.handoffRequired())
        val r = v("https://example.com")
        assertEquals(BrowserOriginSet.Action.DENY, r.action)
        assertEquals("handoff-active", r.rule)
    }

    @Test
    fun `an allow resets the refusal counter`() {
        BrowserOriginSet.noteRefusal()
        BrowserOriginSet.noteRefusal()
        BrowserOriginSet.noteAllow()
        assertFalse(BrowserOriginSet.noteRefusal())
        assertFalse(BrowserOriginSet.handoffRequired())
    }

    @Test
    fun `a new user turn clears the handoff and the previous origins`() {
        BrowserOriginSet.beginUserTurn("check https://old.example.com")
        BrowserOriginSet.noteRefusal(); BrowserOriginSet.noteRefusal(); BrowserOriginSet.noteRefusal()
        assertTrue(BrowserOriginSet.handoffRequired())
        BrowserOriginSet.beginUserTurn("now check https://new.example.com")
        assertFalse(BrowserOriginSet.handoffRequired())
        assertEquals(0, BrowserOriginSet.snapshot().consecutiveRefusals)
        assertEquals(BrowserOriginSet.Action.DENY, v("https://old.example.com").action)
        assertEquals(BrowserOriginSet.Action.ALLOW, v("https://new.example.com").action)
    }

    @Test
    fun `the decision line is parseable NDJSON and never carries a url`() {
        BrowserOriginSet.beginUserTurn("check https://example.com")
        val line = BrowserOriginSet.line(v("https://attacker.example.net/?token=secret"))
        val json = org.json.JSONObject(line)
        assertEquals("browser-origin", json.getString("event"))
        assertEquals("deny", json.getString("action"))
        assertEquals("origin-out-of-task-set", json.getString("rule"))
        assertEquals("attacker.example.net", json.getString("host"))
        assertEquals(BrowserOriginSet.POLICY_VERSION, json.getString("policy_version"))
        assertFalse(line.contains("token=secret"))
        assertFalse(line.contains("https://"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `the decision sequence increases monotonically`() {
        val a = org.json.JSONObject(BrowserOriginSet.line(v("https://a.example.com"))).getLong("seq")
        val b = org.json.JSONObject(BrowserOriginSet.line(v("https://b.example.com"))).getLong("seq")
        assertEquals(a + 1, b)
    }

    @Test
    fun `the snapshot line is bounded parseable NDJSON`() {
        BrowserOriginSet.beginUserTurn("check https://example.com")
        val json = org.json.JSONObject(BrowserOriginSet.snapshot().line())
        assertEquals("browser-origin_snapshot", json.getString("event"))
        assertEquals(1, json.getInt("task_origins"))
        assertFalse(json.getBoolean("handoff"))
    }

    @Test
    fun `the origin set is wired at the user turn and both navigation surfaces`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("BrowserOriginSet.beginUserTurn(userTurnText)"))
        val manager = ProductionSources.read("browser/BrowserUseManager.kt")
        assertTrue(manager.contains("BrowserOriginSet.checkNavigation("))
        assertTrue(manager.contains("Blocked origin:"))
        assertTrue("board 06 must not remove the URL gate",
            manager.contains("WebUrlPolicy.check(normalized)"))
        val light = ProductionSources.read("browser/lightpanda/LightPandaTool.kt")
        assertTrue(light.contains("BrowserOriginSet.checkNavigation("))
        assertTrue(light.contains("WebUrlPolicy.check(url)"))
    }

    @Test
    fun `the object stays pure JVM`() {
        val s = ProductionSources.read("web/BrowserOriginSet.kt")
        assertFalse(s.contains("import android."))
        assertTrue(s.contains("fun expandFromPage("))
        assertTrue(s.contains("HANDOFF_AFTER_REFUSALS"))
        assertTrue(s.contains("fun authorizeFromUser("))
    }
}
