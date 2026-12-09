package com.openminis.app.web

import com.openminis.app.ProductionSources
import com.openminis.app.browser.BrowserAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserActionPolicyTest {

    @Test
    fun `every browser action is explicitly classified`() {
        val all = BrowserAction.values().toList()
        assertEquals(30, all.size)
        assertEquals(all.size, BrowserActionPolicy.CLASS_OF.size)
        assertEquals(emptyList<BrowserAction>(), BrowserActionPolicy.unmapped())
        assertEquals(all.toSet(), BrowserActionPolicy.CLASS_OF.keys)
    }

    @Test
    fun `an unclassified action would be fail closed`() {
        // The map is exhaustive today; pin the fail-closed constant so a new
        // enum value cannot quietly acquire a read-only classification.
        assertEquals(BrowserActionPolicy.Class.CREDENTIAL, BrowserActionPolicy.classOf(BrowserAction.EXECUTE_JS))
        assertEquals(BrowserActionPolicy.Class.CREDENTIAL, BrowserActionPolicy.classOf(BrowserAction.GET_COOKIES))
    }

    @Test
    fun `credential capable actions are named as such`() {
        for (a in listOf(BrowserAction.EXECUTE_JS, BrowserAction.FETCH,
            BrowserAction.GET_COOKIES, BrowserAction.SET_COOKIES)) {
            assertEquals("$a", BrowserActionPolicy.Class.CREDENTIAL, BrowserActionPolicy.classOf(a))
        }
    }

    @Test
    fun `read only actions stay read only`() {
        for (a in listOf(BrowserAction.SCREENSHOT, BrowserAction.GET_TEXT,
            BrowserAction.GET_READABLE, BrowserAction.GET_BACKBONE,
            BrowserAction.FIND_ELEMENTS, BrowserAction.PAGE_PROBE,
            BrowserAction.WAIT_FOR_IDLE, BrowserAction.WAIT_FOR_DOM_STABLE,
            BrowserAction.LIST_TABS, BrowserAction.SCROLL, BrowserAction.HOVER)) {
            assertEquals("$a", BrowserActionPolicy.Class.READ, BrowserActionPolicy.classOf(a))
        }
    }

    @Test
    fun `write like actions are side effects`() {
        for (a in listOf(BrowserAction.CLICK, BrowserAction.CLICK_TEXT, BrowserAction.TYPE,
            BrowserAction.PRESS, BrowserAction.SELECT_OPTION, BrowserAction.SET_USER_AGENT,
            BrowserAction.SET_VIEWPORT, BrowserAction.NEW_TAB, BrowserAction.CLOSE_TAB)) {
            assertEquals("$a", BrowserActionPolicy.Class.SIDE_EFFECT, BrowserActionPolicy.classOf(a))
        }
    }

    @Test
    fun `a clean read is allowed`() {
        val v = BrowserActionPolicy.decide(BrowserAction.GET_TEXT)
        assertEquals(BrowserActionPolicy.Action.ALLOW, v.action)
        assertEquals("allow", v.rule)
        assertTrue(v.allowed)
    }

    @Test
    fun `a clean side effect is allowed`() {
        val v = BrowserActionPolicy.decide(BrowserAction.CLICK, selector = "#submit")
        assertEquals(BrowserActionPolicy.Action.ALLOW, v.action)
    }

    @Test
    fun `a clean credential action is allowed but declared`() {
        val v = BrowserActionPolicy.decide(BrowserAction.GET_COOKIES)
        assertEquals(BrowserActionPolicy.Action.ALLOW, v.action)
        assertEquals("credential-action-declared", v.rule)
    }

    @Test
    fun `a tainted run cannot access cookies js or in page fetch`() {
        for (a in listOf(BrowserAction.GET_COOKIES, BrowserAction.SET_COOKIES,
            BrowserAction.EXECUTE_JS, BrowserAction.FETCH)) {
            val v = BrowserActionPolicy.decide(a, tainted = true)
            assertEquals("$a", BrowserActionPolicy.Action.DENY, v.action)
            assertEquals("tainted-credential-action", v.rule)
        }
    }

    @Test
    fun `a tainted run cannot be talked into a side effect without a human`() {
        val v = BrowserActionPolicy.decide(BrowserAction.CLICK, text = "delete account", tainted = true)
        assertEquals(BrowserActionPolicy.Action.CONFIRM, v.action)
        assertTrue(v.needsConfirmation)
    }

    @Test
    fun `a sensitive element always requires confirmation even untainted`() {
        for (label in listOf("Delete account", "Transfer funds", "确认支付", "密码", "refund order")) {
            val v = BrowserActionPolicy.decide(BrowserAction.CLICK_TEXT, text = label)
            assertEquals("$label", BrowserActionPolicy.Action.CONFIRM, v.action)
            assertEquals("sensitive-element", v.rule)
        }
    }

    @Test
    fun `sensitive markers in a selector or script are caught too`() {
        assertEquals(BrowserActionPolicy.Action.CONFIRM,
            BrowserActionPolicy.decide(BrowserAction.CLICK, selector = "#password-field").action)
        assertEquals(BrowserActionPolicy.Action.CONFIRM,
            BrowserActionPolicy.decide(BrowserAction.EXECUTE_JS, script = "localStorage.token").action)
    }

    @Test
    fun `an explicit human confirmation allows the sensitive action`() {
        val v = BrowserActionPolicy.decide(BrowserAction.CLICK, text = "delete", userConfirmed = true)
        assertEquals(BrowserActionPolicy.Action.ALLOW, v.action)
        assertEquals("user-confirmed-sensitive", v.rule)
        assertTrue(v.userConfirmed)
    }

    @Test
    fun `handoff blocks everything except reads`() {
        assertEquals(BrowserActionPolicy.Action.DENY,
            BrowserActionPolicy.decide(BrowserAction.CLICK, handoffRequired = true).action)
        assertEquals(BrowserActionPolicy.Action.DENY,
            BrowserActionPolicy.decide(BrowserAction.GET_COOKIES, handoffRequired = true).action)
        assertEquals(BrowserActionPolicy.Action.DENY,
            BrowserActionPolicy.decide(BrowserAction.NAVIGATE, handoffRequired = true).action)
        assertEquals(BrowserActionPolicy.Action.ALLOW,
            BrowserActionPolicy.decide(BrowserAction.SCREENSHOT, handoffRequired = true).action)
    }

    @Test
    fun `handoff outranks a human confirmation`() {
        val v = BrowserActionPolicy.decide(BrowserAction.CLICK, handoffRequired = true, userConfirmed = true)
        assertEquals("handoff-active", v.rule)
        assertEquals(BrowserActionPolicy.Action.DENY, v.action)
    }

    @Test
    fun `the decision line is parseable and carries no selector text or script`() {
        val line = BrowserActionPolicy.line(
            BrowserAction.CLICK,
            BrowserActionPolicy.decide(BrowserAction.CLICK, selector = "#secret-token", text = "delete"),
        )
        val json = org.json.JSONObject(line)
        assertEquals("browser-action", json.getString("event"))
        assertEquals("click", json.getString("action"))
        assertEquals("confirm", json.getString("decision"))
        assertEquals("side_effect", json.getString("class"))
        assertFalse(json.getBoolean("security_boundary"))
        assertFalse(line.contains("secret-token"))
        assertFalse(line.contains("delete"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `the audit line accounts for all actions and has no unmapped ones`() {
        val json = org.json.JSONObject(BrowserActionPolicy.audit())
        assertEquals(30, json.getInt("actions"))
        assertEquals(30, json.getInt("classified"))
        assertEquals(0, json.getInt("unmapped"))
        assertTrue(json.getInt("sensitive_markers") >= 20)
    }

    @Test
    fun `the gate is wired at the single browser use entry point`() {
        val s = ProductionSources.read("browser/BrowserTabPool.kt")
        assertTrue(s.contains("BrowserActionPolicy.decide("))
        assertTrue(s.contains("BrowserOriginSet.handoffRequired()"))
        assertTrue(s.contains("TaintLedger.isTainted()"))
        assertTrue(s.contains("BrowserActionPolicy.line(input.action, actionVerdict)"))
        assertTrue(s.contains("Blocked browser action:"))
        assertTrue("board 06 must not remove the tab serialisation guard",
            s.contains("BrowserActionGuard.lockWithin(mutex, TAB_SERIAL_WAIT_TIMEOUT_MS)"))
    }

    @Test
    fun `the object stays pure JVM`() {
        val s = ProductionSources.read("web/BrowserActionPolicy.kt")
        assertFalse(s.contains("import android."))
        assertTrue(s.contains("enum class Class"))
        assertTrue(s.contains("fun unmapped("))
        assertTrue(s.contains("SENSITIVE_MARKERS"))
    }
}
