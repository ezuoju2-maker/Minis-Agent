package com.openminis.app.devicecontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceControlCoreTest {

    private fun ref(label: String, cls: String = "android.widget.Button", path: String = "0/1") = NodeRef(
        windowType = "application", windowId = 7, pkg = "com.example", className = cls,
        resourceId = "com.example:id/ok", label = label, structurePath = path, siblingOrdinal = 0,
    )

    @Test
    fun `label normalisation collapses clocks and counters`() {
        val a = NodeRef.normalizeLabel("Status: 12:34 OK")
        val b = NodeRef.normalizeLabel("Status: 99:99 ok")
        assertEquals(a, b)
        assertTrue(a.contains("#"))
        assertFalse(a.contains("12"))
    }

    @Test
    fun `tree fingerprint ignores clock noise and catches structural change`() {
        val t1 = TreeFingerprint.of(listOf(ref("12:30"), ref("Battery 87%")))
        val t2 = TreeFingerprint.of(listOf(ref("13:45"), ref("Battery 12%")))
        val t3 = TreeFingerprint.of(listOf(ref("12:30"), ref("Battery 87%", cls = "android.widget.TextView")))
        assertEquals(t1, t2)
        assertNotEquals(t1, t3)
        assertTrue(TreeFingerprint.changed(t1, t3))
        assertFalse(TreeFingerprint.changed(t1, t2))
        assertEquals("empty", TreeFingerprint.of(emptyList()))
    }

    @Test
    fun `interactive index resolves by frame and index and expires`() {
        val index = InteractiveIndex(maxFrames = 8)
        val now = 1_000L
        val frame = index.publish(listOf(ref("OK"), ref("Cancel")), now)
        assertEquals(ref("OK"), index.resolve(frame, 0, now))
        assertNull(index.resolve(frame, 9, now))
        assertTrue(index.frameCount() >= 1)
        assertNull(index.resolve(frame, 0, now + 60_001L))
        assertEquals(0, index.frameCount())
    }

    @Test
    fun `interactive index detects a stale composite key`() {
        val index = InteractiveIndex()
        val now = 2_000L
        val frame = index.publish(listOf(ref("OK")), now)
        assertTrue(index.sameNode(frame, 0, ref("OK")))
        assertFalse(index.sameNode(frame, 0, ref("OK", cls = "android.widget.ImageView")))
        assertFalse(index.sameNode("missing", 0, ref("OK")))
    }

    @Test
    fun `interactive index keeps only the newest frames`() {
        val index = InteractiveIndex(maxFrames = 3)
        repeat(10) { index.publish(listOf(ref("x$it")), 1_000L + it) }
        assertEquals(3, index.frameCount())
    }

    @Test
    fun `health monitor freezes the queue when the service is gone`() {
        A11yHealthMonitor.reset()
        A11yHealthMonitor.onServiceConnected(1_000L)
        val ok = A11yHealthMonitor.evaluate(true, true, false, nowMs = 1_500L)
        assertEquals(A11yHealthMonitor.State.ENABLED, ok.state)
        assertTrue(ok.mayExecute)
        assertEquals("OK", ok.code)
        val lost = A11yHealthMonitor.evaluate(false, true, false, nowMs = 1_600L)
        assertEquals(A11yHealthMonitor.State.DISCONNECTED, lost.state)
        assertFalse(lost.mayExecute)
        assertEquals("A11Y_DISCONNECTED", lost.code)
        assertTrue(A11yHealthMonitor.freezeCount() >= 1)
    }

    @Test
    fun `health monitor names a restricted install`() {
        A11yHealthMonitor.reset()
        val v = A11yHealthMonitor.evaluate(true, true, restricted = true, nowMs = 1_000L)
        assertEquals(A11yHealthMonitor.State.RESTRICTED, v.state)
        assertFalse(v.mayExecute)
        assertEquals("RESTRICTED_SETTINGS", v.code)
    }

    @Test
    fun `locked screen refuses gestures without pretending the service died`() {
        A11yHealthMonitor.reset()
        val v = A11yHealthMonitor.evaluate(true, true, false, interactive = false, nowMs = 1_000L)
        assertEquals(A11yHealthMonitor.State.ENABLED, v.state)
        assertFalse(v.mayExecute)
        assertEquals("DEVICE_NOT_INTERACTIVE", v.code)
    }

    @Test
    fun `a stale heartbeat freezes execution and a transient unbind does not`() {
        A11yHealthMonitor.reset()
        A11yHealthMonitor.onServiceConnected(0L)
        A11yHealthMonitor.onTransientUnbind(1_000L)
        assertEquals(1, A11yHealthMonitor.transientUnbindCount())
        val fresh = A11yHealthMonitor.verdict(nowMs = 1_100L, heartbeatTimeoutMs = 20_000L)
        assertEquals(A11yHealthMonitor.State.ENABLED, fresh.state)
        val stale = A11yHealthMonitor.verdict(nowMs = 21_100L, heartbeatTimeoutMs = 20_000L)
        assertEquals(A11yHealthMonitor.State.DISCONNECTED, stale.state)
        assertTrue(stale.staleMs >= 20_000L)
        assertTrue(A11yHealthMonitor.snapshot(21_100L).contains("\"event\":\"a11y-health\""))
    }

    @Test
    fun `settings loss downgrades state without a service callback`() {
        A11yHealthMonitor.reset()
        A11yHealthMonitor.onServiceConnected(1_000L)
        A11yHealthMonitor.onSettingsChanged(false, 1_100L)
        assertEquals(A11yHealthMonitor.State.DISCONNECTED, A11yHealthMonitor.verdict(1_200L).state)
    }

    @Test
    fun `wait settles only after an event and two stable frames`() {
        val settled = WaitPolicy.settle("tap", true, 2, true, 300L)
        assertEquals(WaitPolicy.Phase.SETTLED, settled.phase)
        assertEquals(ActionCode.OK, settled.code)
        val waiting = WaitPolicy.settle("tap", true, 1, true, 300L)
        assertEquals(WaitPolicy.Phase.WAITING, waiting.phase)
        assertFalse(waiting.settled)
    }

    @Test
    fun `wait timeout is graded by action type`() {
        val b = WaitPolicy.Budget()
        assertEquals(10_000L, b.timeoutFor("launch"))
        assertEquals(5_000L, b.timeoutFor("page"))
        assertEquals(1_500L, b.timeoutFor("tap"))
        val d = WaitPolicy.settle("tap", false, 0, false, 2_000L)
        assertEquals(WaitPolicy.Phase.FAILED, d.phase)
        assertEquals(ActionCode.TIMEOUT_UNSTABLE, d.code)
        assertEquals(WaitPolicy.Signal.SILENT_FAILURE, d.signal)
        assertEquals(WaitPolicy.Recovery.REOBSERVE, d.recovery)
    }

    @Test
    fun `wait names the four failure signals and their recoveries`() {
        val interrupt = WaitPolicy.settle("tap", true, 0, false, 100L, dialogInterrupt = true)
        assertEquals(WaitPolicy.Signal.INTERFERENCE, interrupt.signal)
        assertEquals(WaitPolicy.Recovery.CLOSE_INTERRUPT, interrupt.recovery)
        assertEquals(ActionCode.OCCLUDED, interrupt.code)
        val stuck = WaitPolicy.settle("tap", true, 0, false, 100L, consecutiveIdenticalResults = 3)
        assertEquals(WaitPolicy.Signal.STUCK_LOOP, stuck.signal)
        assertEquals(WaitPolicy.Recovery.HAND_OFF, stuck.recovery)
        val drift = WaitPolicy.settle("tap", true, 0, true, 100L, leftTargetPackage = true)
        assertEquals(WaitPolicy.Signal.GOAL_DRIFT, drift.signal)
        assertEquals(WaitPolicy.Recovery.RESTATE_GOAL, drift.recovery)
        assertTrue(WaitPolicy.line(drift).contains("\"event\":\"device-wait\""))
    }

    @Test
    fun `observation sanitizer drops hidden and offscreen nodes`() {
        val visible = UiObservation(text = "OK", className = "android.widget.Button",
            left = 10, top = 10, right = 90, bottom = 50, screenWidth = 1080, screenHeight = 1920)
        val invisible = visible.copy(visible = false)
        val zero = visible.copy(right = 10, bottom = 10)
        val offscreen = visible.copy(left = 2000, right = 2100, top = 10, bottom = 50)
        val lines = ObservationSanitizer.sanitize(listOf(visible, invisible, zero, offscreen))
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("OK"))
    }

    @Test
    fun `observation sanitizer masks passwords otp and card numbers`() {
        assertEquals("[redacted]", ObservationSanitizer.redact("hunter2", true))
        val otp = ObservationSanitizer.redact("验证码 123456", false)
        assertTrue(otp.contains("[digits]"))
        assertFalse(otp.contains("123456"))
        assertTrue(ObservationSanitizer.looksLikeCard("4111 1111 1111 1111"))
        val card = ObservationSanitizer.redact("card 4111111111111111", false)
        assertTrue(card.contains("[card]") || card.contains("[digits]"))
        assertFalse(ObservationSanitizer.looksLikeCard("1234"))
    }

    @Test
    fun `untrusted observation block is bounded`() {
        val wrapped = ObservationSanitizer.wrap((1..300).map { "line$it" })
        assertTrue(wrapped.startsWith("<ui-observation>"))
        assertTrue(wrapped.endsWith("</ui-observation>"))
        assertEquals(202, wrapped.lines().size)
    }

    @Test
    fun `goal dsl parses and verifies terminal conditions`() {
        val ex = GoalVerifier.parse("text=已保存|pkg=com.example|node=ok|maxSteps=20")
        assertEquals(4, ex.size)
        assertEquals(GoalVerifier.Kind.MAX_STEPS, ex[3].kind)
        val done = GoalVerifier.verify(ex, "已保存", setOf("ok"), emptySet(), "com.example", ".Main", 3)
        assertEquals(GoalVerifier.Terminal.DONE, done.terminal)
        assertEquals(4, done.matched)
        val cont = GoalVerifier.verify(ex, "未保存", setOf("ok"), emptySet(), "com.example", ".Main", 3)
        assertEquals(GoalVerifier.Terminal.CONTINUE, cont.terminal)
        val failed = GoalVerifier.verify(ex, "已保存", setOf("ok"), emptySet(), "com.example", ".Main", 21)
        assertEquals(GoalVerifier.Terminal.FAILED, failed.terminal)
        assertTrue(GoalVerifier.parse("").isEmpty())
    }

    @Test
    fun `goal absent and checked conditions work`() {
        val ex = GoalVerifier.parse("absent=loading|checked=agree")
        assertTrue(GoalVerifier.verify(ex, "", emptySet(), setOf("agree"), "", "", 1).done)
        assertFalse(GoalVerifier.verify(ex, "", setOf("loading"), setOf("agree"), "", "", 1).done)
    }

    @Test
    fun `journal is bounded exports ndjson and refuses unknown outcomes`() {
        val j = ActionJournal(capacity = 3)
        repeat(5) { i ->
            j.record("t1", "tap", "n$i", "safe", "fp$i", ActionCode.OK, 10L, nowMs = 1_000L + i)
        }
        assertEquals(3, j.size())
        assertEquals(5L, j.last()!!.seq)
        val lines = j.export()
        assertEquals(3, lines.size)
        assertTrue(lines[0].contains("\"event\":\"device-action\""))
        assertTrue(lines[0].contains("\"code\":\"ok\""))
        assertTrue(j.verifyTerminals())
        j.record("t1", "tap", "x", "safe", "fp", ActionCode.UNKNOWN, 1L)
        assertFalse(j.verifyTerminals())
    }

    @Test
    fun `journal replay catches a drifted before fingerprint`() {
        val j = ActionJournal()
        listOf("a", "b", "c").forEachIndexed { i, fp ->
            j.record("t1", "tap", "n$i", "safe", fp, ActionCode.OK, 1L)
        }
        val ok = j.replay(listOf("a", "b", "c"))
        assertTrue(ok.ok)
        assertEquals(3, ok.checked)
        val drift = j.replay(listOf("a", "x", "c"))
        assertFalse(drift.ok)
        assertEquals(1, drift.mismatchAt)
    }

    @Test
    fun `ui action risk denies tainted dangerous actions`() {
        val denied = UiActionRisk.decide("tap", "立即支付", "com.bank", tainted = true, userConfirmed = false)
        assertEquals(UiActionRisk.Decision.DENY, denied.decision)
        assertEquals(UiActionRisk.Tier.DANGEROUS, denied.tier)
        val confirm = UiActionRisk.decide("tap", "立即支付", "com.bank", tainted = false, userConfirmed = false)
        assertEquals(UiActionRisk.Decision.CONFIRM, confirm.decision)
        val allowed = UiActionRisk.decide("tap", "立即支付", "com.bank", tainted = false, userConfirmed = true)
        assertEquals(UiActionRisk.Decision.ALLOW, allowed.decision)
        assertEquals(UiActionRisk.Tier.SAFE, UiActionRisk.classify("ui", ""))
        assertEquals(UiActionRisk.Tier.WRITE, UiActionRisk.classify("unlisted", ""))
        assertTrue(UiActionRisk.line(denied).contains("tainted-dangerous-action"))
    }

    @Test
    fun `action outcome line is structured and comparable`() {
        val settled = ActionOutcome.settled("tap", "a", "b", 12L, "write")
        assertTrue(settled.ok)
        assertTrue(settled.uiChanged)
        assertFalse(ActionOutcome.settled("tap", "a", "a", 12L).uiChanged)
        val line = settled.line()
        for (field in listOf("event", "action", "code", "ui_changed", "visual_fallback", "before",
            "after", "risk", "elapsed_ms", "idempotency_key", "security_boundary")) {
            assertTrue("missing $field", line.contains("\"$field\""))
        }
        val stale = ActionOutcome.failed(ActionCode.NODE_STALE, "tap", "a", 3L)
        assertFalse(stale.ok)
        assertTrue(stale.code.terminalFailure)
        assertFalse(ActionCode.OK.terminalFailure)
        assertFalse(ActionCode.TIMEOUT_UNSTABLE.terminalFailure)
    }

    @Test
    fun `rubric has twelve dimensions and a normalised weighted score`() {
        assertEquals(12, DeviceControlRubric.DIMENSIONS.size)
        assertEquals(1.0, DeviceControlRubric.totalWeight(), 1e-9)
        val all = DeviceControlRubric.DIMENSIONS.associate { it.id to 10.0 }
        assertEquals(10.0, DeviceControlRubric.score(all), 1e-9)
        assertEquals(0.0, DeviceControlRubric.score(emptyMap()), 1e-9)
        val one = DeviceControlRubric.score(mapOf("D1" to 10.0))
        assertTrue(one > 0.0 && one < 10.0)
        assertTrue(DeviceControlRubric.DIMENSIONS.count { it.deviceOnly } >= 4)
        assertTrue(DeviceControlRubric.line(all).contains("\"total\":10.0"))
    }
}
