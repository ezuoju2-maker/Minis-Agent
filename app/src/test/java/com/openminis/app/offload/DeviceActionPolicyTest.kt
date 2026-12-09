package com.openminis.app.offload

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DeviceActionPolicyTest {

    @Before fun reset() = DeviceActionPolicy.reset()

    private fun c(cmd: String, sub: String? = null) = DeviceActionPolicy.classify(cmd, sub)
    private fun d(cmd: String, sub: String? = null, tainted: Boolean = false,
                  handoff: Boolean = false, confirmed: Boolean = false,
                  intent: DeviceIntentPolicy.Verdict? = null) =
        DeviceActionPolicy.decide(cmd, sub, intent, tainted, handoff, confirmed)

    @Test
    fun `all 21 registered commands are explicitly classified`() {
        assertEquals(21, DeviceActionPolicy.REGISTERED_NAMES.size)
        assertEquals(21, DeviceActionPolicy.COMMANDS.size)
        assertEquals(emptyList<String>(), DeviceActionPolicy.unmapped())
        assertEquals(DeviceActionPolicy.REGISTERED_NAMES, DeviceActionPolicy.COMMANDS.keys)
    }

    @Test
    fun `only 7 handlers have an OffloadGate and 14 do not`() {
        assertEquals(7, DeviceActionPolicy.COMMANDS.values.count { it.gatePresent })
        assertEquals(14, DeviceActionPolicy.COMMANDS.values.count { !it.gatePresent })
    }

    @Test
    fun `an unregistered command is fail closed`() {
        assertEquals(DeviceActionPolicy.Class.UNREGISTERED, c("android-anything-new"))
        assertEquals(DeviceActionPolicy.Action.DENY, d("android-anything-new").action)
        assertEquals("unregistered-command", d("android-anything-new").rule)
    }

    @Test
    fun `the audit line accounts for every command and has no unmapped ones`() {
        val j = org.json.JSONObject(DeviceActionPolicy.audit())
        assertEquals(21, j.getInt("commands"))
        assertEquals(21, j.getInt("classified"))
        assertEquals(0, j.getInt("unmapped"))
        assertEquals(7, j.getInt("gated_handlers"))
        assertEquals(14, j.getInt("ungated_handlers"))
        assertTrue(j.getInt("irreversible_verbs") >= 10)
    }

    @Test
    fun `calendar subcommands split read from irreversible write`() {
        assertEquals(DeviceActionPolicy.Class.PRIVATE_READ, c("android-calendar", "list"))
        assertEquals(DeviceActionPolicy.Class.SIDE_EFFECT, c("android-calendar", "create"))
        assertEquals(DeviceActionPolicy.Class.IRREVERSIBLE, c("android-calendar", "delete"))
    }

    @Test
    fun `clipboard subcommands split private read from write and clear`() {
        assertEquals(DeviceActionPolicy.Class.PRIVATE_READ, c("android-clipboard", "get"))
        assertEquals(DeviceActionPolicy.Class.PRIVATE_READ, c("android-clipboard", "status"))
        assertEquals(DeviceActionPolicy.Class.SIDE_EFFECT, c("android-clipboard", "set"))
        assertEquals(DeviceActionPolicy.Class.IRREVERSIBLE, c("android-clipboard", "clear"))
    }

    @Test
    fun `contacts location photos and sessions are private reads`() {
        assertEquals(DeviceActionPolicy.Class.PRIVATE_READ, c("android-contacts", "list"))
        assertEquals(DeviceActionPolicy.Class.PRIVATE_READ, c("android-location", "current"))
        assertEquals(DeviceActionPolicy.Class.PRIVATE_READ, c("android-photos", "list"))
        assertEquals(DeviceActionPolicy.Class.PRIVATE_READ, c("minis-sessions-cli", "messages"))
        assertEquals(DeviceActionPolicy.Class.IRREVERSIBLE, c("android-contacts", "delete"))
    }

    @Test
    fun `an unknown subcommand does not inherit a read only class`() {
        assertEquals(DeviceActionPolicy.Class.SIDE_EFFECT, c("android-calendar", "brand-new-verb"))
        assertEquals(DeviceActionPolicy.Class.SIDE_EFFECT, c("android-device", "brand-new-verb"))
    }

    @Test
    fun `global irreversible verbs win regardless of the command`() {
        for (verb in listOf("delete", "clear", "rm", "disable", "force-stop", "reset")) {
            assertEquals("$verb", DeviceActionPolicy.Class.IRREVERSIBLE, c("android-alarm", verb))
        }
    }

    @Test
    fun `browser use is delegated to board 06 and stays read only`() {
        assertEquals(DeviceActionPolicy.Class.READ, c("minis-browser-use", "navigate"))
        assertEquals(DeviceActionPolicy.Class.READ, c("minis-browser-use", "execute_js"))
        assertEquals(DeviceActionPolicy.Action.ALLOW, d("minis-browser-use", "navigate", tainted = true).action)
    }

    @Test
    fun `a11y and shizuku are privileged for every subcommand`() {
        assertEquals(DeviceActionPolicy.Class.PRIVILEGED, c("android-a11y-cli", "dump"))
        assertEquals(DeviceActionPolicy.Class.PRIVILEGED, c("android-a11y-cli", "click"))
        assertEquals(DeviceActionPolicy.Class.PRIVILEGED, c("android-shizuku-cli", "exec"))
        assertEquals(DeviceActionPolicy.Class.PRIVILEGED, c("minis-debug", "read"))
    }

    @Test
    fun `android-open is external`() {
        assertEquals(DeviceActionPolicy.Class.EXTERNAL, c("android-open", "tel:123"))
    }

    @Test
    fun `a clean read and a clean side effect are allowed`() {
        assertEquals(DeviceActionPolicy.Action.ALLOW, d("android-weather", "current").action)
        assertEquals(DeviceActionPolicy.Action.ALLOW, d("android-alarm", "set").action)
        assertEquals(DeviceActionPolicy.Action.ALLOW, d("android-calendar", "create").action)
    }

    @Test
    fun `a clean privileged action stays allowed because the gate is additive`() {
        assertEquals(DeviceActionPolicy.Action.ALLOW, d("android-a11y-cli", "dump").action)
        assertEquals("allow", d("android-a11y-cli", "dump").rule)
    }

    @Test
    fun `a tainted run cannot read private data`() {
        for (pair in listOf("android-clipboard" to "get", "android-notification" to "list",
            "android-contacts" to "list", "android-location" to "current",
            "android-photos" to "list", "minis-sessions-cli" to "messages")) {
            val v = d(pair.first, pair.second, tainted = true)
            assertEquals("${pair.first}", DeviceActionPolicy.Action.DENY, v.action)
            assertEquals("tainted-private-read", v.rule)
        }
    }

    @Test
    fun `a tainted run cannot reach a privileged action`() {
        val v = d("android-a11y-cli", "dump", tainted = true)
        assertEquals(DeviceActionPolicy.Action.DENY, v.action)
        assertEquals("tainted-privileged-action", v.rule)
    }

    @Test
    fun `a tainted run cannot delete or clear`() {
        val v = d("android-calendar", "delete", tainted = true)
        assertEquals(DeviceActionPolicy.Action.DENY, v.action)
        assertEquals("tainted-irreversible-write", v.rule)
    }

    @Test
    fun `an irreversible write always needs confirmation even when clean`() {
        val v = d("android-contacts", "delete")
        assertEquals(DeviceActionPolicy.Action.CONFIRM, v.action)
        assertEquals("irreversible-write", v.rule)
    }

    @Test
    fun `a tainted side effect needs confirmation`() {
        val v = d("android-notification", "send", tainted = true)
        assertEquals(DeviceActionPolicy.Action.CONFIRM, v.action)
        assertEquals("tainted-side-effect", v.rule)
    }

    @Test
    fun `an explicit human confirmation allows the irreversible action`() {
        val v = d("android-calendar", "delete", confirmed = true)
        assertEquals(DeviceActionPolicy.Action.ALLOW, v.action)
        assertEquals("user-confirmed-action", v.rule)
        assertTrue(v.userConfirmed)
    }

    @Test
    fun `android-open with no intent verdict fails closed`() {
        val v = d("android-open", "tel:123")
        assertEquals(DeviceActionPolicy.Action.DENY, v.action)
        assertEquals("intent-scheme-blocked", v.rule)
    }

    @Test
    fun `android-open with a safe navigation scheme is allowed`() {
        val v = d("android-open", "https://example.com",
            intent = DeviceIntentPolicy.check("https://example.com"))
        assertEquals(DeviceActionPolicy.Action.ALLOW, v.action)
        assertEquals("intent-allowlisted", v.rule)
    }

    @Test
    fun `android-open dialling requires confirmation and is denied when tainted`() {
        val tel = DeviceIntentPolicy.check("tel:+8613800000000")
        assertEquals(DeviceActionPolicy.Action.CONFIRM, d("android-open", "tel:x", intent = tel).action)
        val t = d("android-open", "tel:x", tainted = true, intent = tel)
        assertEquals(DeviceActionPolicy.Action.DENY, t.action)
        assertEquals("tainted-external-navigation", t.rule)
        assertEquals(DeviceActionPolicy.Action.ALLOW,
            d("android-open", "tel:x", intent = tel, confirmed = true).action)
    }

    @Test
    fun `android-open with a blocked scheme is denied`() {
        val v = d("android-open", "intent://x", intent = DeviceIntentPolicy.check("intent://x"))
        assertEquals(DeviceActionPolicy.Action.DENY, v.action)
        assertEquals("intent-scheme-blocked", v.rule)
    }

    @Test
    fun `handoff blocks everything except reads and outranks confirmation`() {
        assertEquals(DeviceActionPolicy.Action.DENY,
            d("android-calendar", "list", handoff = true).action)
        assertEquals(DeviceActionPolicy.Action.DENY,
            d("android-calendar", "delete", handoff = true, confirmed = true).action)
        assertEquals(DeviceActionPolicy.Action.ALLOW,
            d("android-weather", "current", handoff = true).action)
        assertEquals("handoff-active",
            d("android-calendar", "delete", handoff = true, confirmed = true).rule)
    }

    @Test
    fun `three consecutive refusals hand control back and a new user turn clears it`() {
        assertFalse(DeviceActionPolicy.handoffRequired())
        DeviceActionPolicy.noteRefusal(); DeviceActionPolicy.noteRefusal()
        assertFalse(DeviceActionPolicy.handoffRequired())
        assertTrue(DeviceActionPolicy.noteRefusal())
        assertTrue(DeviceActionPolicy.handoffRequired())
        DeviceActionPolicy.beginUserTurn("new task")
        assertFalse(DeviceActionPolicy.handoffRequired())
        assertTrue(org.json.JSONObject(DeviceActionPolicy.snapshot()).getInt("refusals") == 0)
    }

    @Test
    fun `an allow resets the refusal counter`() {
        DeviceActionPolicy.noteRefusal(); DeviceActionPolicy.noteRefusal()
        DeviceActionPolicy.noteAllow()
        assertFalse(DeviceActionPolicy.noteRefusal())
        assertFalse(DeviceActionPolicy.handoffRequired())
    }

    @Test
    fun `the decision line is parseable NDJSON and never carries argv values`() {
        val v = d("android-open", "tel:+8613800000000",
            intent = DeviceIntentPolicy.check("tel:+8613800000000"))
        val line = DeviceActionPolicy.line(v)
        val j = org.json.JSONObject(line)
        assertEquals("device-action", j.getString("event"))
        assertEquals("board07-1", j.getString("policy_version"))
        assertEquals("android-open", j.getString("command"))
        assertEquals("confirm", j.getString("decision"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("+8613800000000"))
        assertFalse(line.contains("tel:"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `the decision sequence increases monotonically`() {
        val a = org.json.JSONObject(DeviceActionPolicy.line(d("android-weather", "current"))).getLong("seq")
        val b = org.json.JSONObject(DeviceActionPolicy.line(d("android-weather", "daily"))).getLong("seq")
        assertEquals(a + 1, b)
    }

    @Test
    fun `the gate is wired at the single dispatch point and inside android-open`() {
        val dispatch = ProductionSources.read("sandbox/NativeOffload.kt")
        assertTrue(dispatch.contains("DeviceActionPolicy.decide("))
        assertTrue(dispatch.contains("DeviceIntentPolicy.check(sub)"))
        assertTrue(dispatch.contains("DeviceActionPolicy.handoffRequired()"))
        assertTrue(dispatch.contains("TaintLedger.isTainted()"))
        assertTrue(dispatch.contains("device_action_denied"))
        assertTrue(dispatch.contains("val asksHelp ="))
        assertTrue("the unified gate must not remove peer checking",
            dispatch.contains("PeerCheck.allowed(peerUid"))
        val cap = ProductionSources.read("sandbox/offload/OpenOffloadHandler.kt")
        assertTrue(cap.contains("DeviceIntentPolicy.check(url)"))
        assertTrue(cap.contains("device_intent_denied"))
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("DeviceActionPolicy.beginUserTurn(userTurnText)"))
        assertTrue("board 06 wiring must survive",
            vm.contains("BrowserOriginSet.beginUserTurn(userTurnText)"))
    }

    @Test
    fun `the objects stay pure JVM`() {
        val s = ProductionSources.read("offload/DeviceActionPolicy.kt")
        assertFalse(s.contains("import android."))
        assertTrue(s.contains("fun unmapped("))
        assertTrue(s.contains("HANDOFF_AFTER_REFUSALS"))
        assertTrue(s.contains("val REGISTERED_NAMES"))
    }
}
