package com.openminis.app.service.contract

import com.openminis.app.ProductionSources
import com.openminis.app.service.contract.ForegroundServiceStartPolicy.Exemption
import com.openminis.app.service.contract.ForegroundServiceStartPolicy.Trigger
import com.openminis.app.service.contract.ForegroundServiceStartPolicy.TypeRisk
import com.openminis.app.service.contract.ForegroundServiceStartPolicy.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundServiceStartPolicyTest {

    private val P = ForegroundServiceStartPolicy

    // ---- platform constants -------------------------------------------------

    @Test fun `the three API boundaries are 31 34 35`() {
        assertEquals(31, P.API_BACKGROUND_START)
        assertEquals(34, P.API_TYPE_REQUIRED)
        assertEquals(35, P.API_DATA_SYNC_TIMEOUT)
    }

    @Test fun `the Android 15 dataSync cap is six hours`() {
        assertEquals(21_600_000L, P.DATA_SYNC_LIMIT_MS)
    }

    @Test fun `action values are the platform strings not Kotlin names`() {
        assertEquals("android.intent.action.TIME_SET", P.ACTION_TIME_SET)
        assertEquals("android.intent.action.DATE_CHANGED", P.ACTION_DATE_CHANGED)
        assertEquals("android.intent.action.TIMEZONE_CHANGED", P.ACTION_TIMEZONE_CHANGED)
        assertEquals("android.intent.action.LOCALE_CHANGED", P.ACTION_LOCALE_CHANGED)
        assertEquals("android.intent.action.LOCKED_BOOT_COMPLETED", P.ACTION_LOCKED_BOOT)
    }

    @Test fun `fourteen exemptions and four verdicts`() {
        assertEquals(14, Exemption.values().size)
        assertEquals(4, Verdict.values().size)
        assertEquals(7, Trigger.values().size)
        assertEquals(3, TypeRisk.values().size)
    }

    @Test fun `four clock actions and nine broadcast exemptions`() {
        assertEquals(4, P.clockActions().size)
        assertEquals(9, P.broadcastExemptions().size)
        assertTrue(P.clockActions().contains(P.ACTION_TIME_SET))
        assertTrue(P.clockActions().contains(P.ACTION_LOCALE_CHANGED))
    }

    @Test fun `clock action recognition`() {
        for (a in P.clockActions()) assertTrue(a, P.isClockAction(a))
        assertFalse(P.isClockAction(P.ACTION_BOOT))
        assertFalse(P.isClockAction("com.openminis.app.scheduled.FIRE"))
        assertFalse(P.isClockAction(null))
    }

    // ---- broadcast to exemption mapping ------------------------------------

    @Test fun `boot actions map to the boot exemption`() {
        for (a in listOf(P.ACTION_BOOT, P.ACTION_LOCKED_BOOT,
            P.ACTION_PACKAGE_REPLACED)) {
            assertEquals(a, Exemption.BOOT_OR_PACKAGE_REPLACED,
                P.exemptionForBroadcast(a))
        }
    }

    @Test fun `clock and locale actions map to the time exemption`() {
        for (a in P.clockActions()) {
            assertEquals(a, Exemption.TIME_OR_LOCALE_CHANGED,
                P.exemptionForBroadcast(a))
        }
    }

    @Test fun `the exact alarm permission broadcast maps to the exact alarm exemption`() {
        assertEquals(Exemption.EXACT_ALARM,
            P.exemptionForBroadcast(P.ACTION_EXACT_ALARM_PERMISSION))
    }

    @Test fun `nfc maps to its own exemption`() {
        assertEquals(Exemption.NFC_TRANSACTION,
            P.exemptionForBroadcast(P.ACTION_TRANSACTION_DETECTED))
    }

    @Test fun `unrelated broadcast has no exemption`() {
        assertEquals(null, P.exemptionForBroadcast("com.openminis.app.scheduled.FIRE"))
        assertEquals(Trigger.UNKNOWN, P.triggerFor(null))
    }

    @Test fun `triggers map correctly`() {
        assertEquals(Trigger.BOOT_COMPLETED, P.triggerFor(P.ACTION_BOOT))
        assertEquals(Trigger.CLOCK_CHANGED, P.triggerFor(P.ACTION_TIME_SET))
        assertEquals(Trigger.PERMISSION_STATE_CHANGED,
            P.triggerFor(P.ACTION_EXACT_ALARM_PERMISSION))
    }

    // ---- evaluate -----------------------------------------------------------

    @Test fun `a user visible app is always allowed`() {
        val d = P.evaluate(trigger = Trigger.USER_SEND, appVisible = true)
        assertEquals(Verdict.ALLOW, d.verdict)
        assertTrue(d.exempt)
        assertTrue(d.shouldAttemptStart)
        assertEquals("background-start-exemption-present", d.reason)
        assertEquals(TypeRisk.DECLARED, d.typeRisk)
    }

    @Test fun `a background start with no exemption defers`() {
        val d = P.evaluate()
        assertEquals(Verdict.DEFER_TO_FOREGROUND, d.verdict)
        assertFalse(d.exempt)
        assertEquals("no-exemption-defer-until-app-visible", d.reason)
        assertTrue("advisory: still attempts so the existing catch stays the gate",
            d.shouldAttemptStart)
    }

    @Test fun `an exact alarm fire is an exemption`() {
        val d = P.evaluate(trigger = Trigger.EXACT_ALARM_FIRE)
        assertTrue(Exemption.EXACT_ALARM in d.exemptions)
        assertEquals(Verdict.ALLOW, d.verdict)
    }

    @Test fun `a boot completed trigger is an exemption`() {
        val d = P.evaluate(trigger = Trigger.BOOT_COMPLETED)
        assertTrue(Exemption.BOOT_OR_PACKAGE_REPLACED in d.exemptions)
    }

    @Test fun `a clock changed trigger is an exemption`() {
        val d = P.evaluate(trigger = Trigger.CLOCK_CHANGED)
        assertTrue(Exemption.TIME_OR_LOCALE_CHANGED in d.exemptions)
    }

    @Test fun `high priority fcm is an exemption`() {
        assertTrue(Exemption.HIGH_PRIORITY_FCM in
            P.evaluate(fcmHighPriority = true).exemptions)
    }

    @Test fun `an overlay grant is an exemption`() {
        assertTrue(Exemption.SYSTEM_ALERT_WINDOW in
            P.evaluate(overlayGranted = true).exemptions)
    }

    @Test fun `a missing manifest type blocks the start`() {
        val d = P.evaluate(appVisible = true, typeDeclaredInManifest = false)
        assertEquals(Verdict.BLOCKED_BY_TYPE, d.verdict)
        assertEquals(TypeRisk.MISSING, d.typeRisk)
        assertFalse(d.shouldAttemptStart)
        assertEquals("missing-or-denied-fgs-type", d.reason)
    }

    @Test fun `a denied while in use permission blocks the start`() {
        val d = P.evaluate(appVisible = true, runtimeWhileInUseDenied = true)
        assertEquals(Verdict.BLOCKED_BY_TYPE, d.verdict)
        assertEquals(TypeRisk.WHILE_IN_USE_DENIED, d.typeRisk)
        assertFalse(d.shouldAttemptStart)
    }

    @Test fun `exemptions are deduplicated`() {
        val d = P.evaluate(trigger = Trigger.EXACT_ALARM_FIRE,
            exactAlarmExempt = true, appVisible = true)
        assertEquals(1, d.exemptions.count { it == Exemption.EXACT_ALARM })
        assertEquals(d.exemptions.size, d.exemptions.toSet().size)
    }

    @Test fun `declared fgs type is carried through`() {
        assertEquals(P.TYPE_DATA_SYNC,
            P.evaluate(declaredType = P.TYPE_DATA_SYNC).fgsType)
    }

    // ---- onSystemBroadcast --------------------------------------------------

    @Test fun `every wired clock action allows and uses the clock trigger`() {
        for (a in P.clockActions()) {
            val d = P.onSystemBroadcast(a)
            assertEquals(a, Verdict.ALLOW, d.verdict)
            assertEquals(a, Trigger.CLOCK_CHANGED, d.trigger)
            assertTrue(a, d.shouldAttemptStart)
        }
    }

    @Test fun `boot action allows and uses the boot trigger`() {
        val d = P.onSystemBroadcast(P.ACTION_BOOT)
        assertEquals(Verdict.ALLOW, d.verdict)
        assertEquals(Trigger.BOOT_COMPLETED, d.trigger)
    }

    @Test fun `permission state action allows`() {
        assertEquals(Verdict.ALLOW,
            P.onSystemBroadcast(P.ACTION_EXACT_ALARM_PERMISSION).verdict)
    }

    @Test fun `a broadcast with no declared type is blocked`() {
        assertEquals(Verdict.BLOCKED_BY_TYPE,
            P.onSystemBroadcast(P.ACTION_TIME_SET, false).verdict)
    }

    // ---- audit lines --------------------------------------------------------

    @Test fun `the verdict line is parseable NDJSON`() {
        val j = org.json.JSONObject(P.line(P.onSystemBroadcast(P.ACTION_TIME_SET)))
        assertEquals("fgs-start-policy", j.getString("event"))
        assertEquals("board17-1", j.getString("policy_version"))
        assertEquals("allow", j.getString("verdict"))
        assertEquals("clock_changed", j.getString("trigger"))
        assertEquals(1, j.getInt("exemptions"))
        assertTrue(j.getString("exemption_names").contains("time_or_locale_changed"))
        assertEquals("declared", j.getString("type_risk"))
        assertEquals("specialUse", j.getString("fgs_type"))
        assertTrue(j.getBoolean("should_attempt_start"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the verdict line carries no label prompt or secret`() {
        val s = P.line(P.evaluate())
        assertFalse(s.contains("label"))
        assertFalse(s.contains("prompt"))
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("\n"))
    }

    @Test fun `audit reports the state machine sizes`() {
        val j = org.json.JSONObject(P.audit())
        assertEquals(31, j.getInt("api_background_start"))
        assertEquals(34, j.getInt("api_type_required"))
        assertEquals(35, j.getInt("api_data_sync_timeout"))
        assertEquals(21_600_000L, j.getLong("data_sync_limit_ms"))
        assertEquals(14, j.getInt("exemptions"))
        assertEquals(4, j.getInt("verdicts"))
        assertEquals(7, j.getInt("triggers"))
        assertEquals(3, j.getInt("type_risks"))
        assertEquals(4, j.getInt("clock_actions_wired"))
        assertEquals(9, j.getInt("broadcast_exemptions"))
        assertEquals("board17-1", j.getString("policy_version"))
    }

    // ---- pure JVM / wiring --------------------------------------------------

    @Test fun `the policy stays pure JVM`() {
        val s = ProductionSources.read("service/contract/ForegroundServiceStartPolicy.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import androidx."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun evaluate("))
        assertTrue(s.contains("fun onSystemBroadcast("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `the manifest declares all four clock actions`() {
        val s = manifest()
        for (a in P.clockActions()) assertTrue(a, s.contains(a))
        assertTrue(s.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(s.contains("android.intent.action.MY_PACKAGE_REPLACED"))
        assertTrue(s.contains("android.permission.SCHEDULE_EXACT_ALARM"))
        assertFalse("USE_EXACT_ALARM must not be declared (Play policy)",
            s.contains("USE_EXACT_ALARM"))
    }

    @Test fun `the four actions sit on the AlarmReceiver intent filter`() {
        val s = manifest()
        val block = s.substringAfter("android:name=\".offload.AlarmReceiver\"")
            .substringBefore("</receiver>")
        for (a in P.clockActions()) assertTrue(a, block.contains(a))
        assertTrue(block.contains("SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"))
    }

    @Test fun `AlarmReceiver really rearms and returns early on clock actions`() {
        val s = ProductionSources.read("offload/AlarmReceiver.kt")
        assertTrue(s.contains("SystemBroadcastRecoveryGuard"))
        assertTrue(s.contains("recovery.isRecoveryAction(intent.action)"))
        assertTrue(s.contains("recovery.line(verdict)"))
        assertTrue(s.contains("startPolicy.onSystemBroadcast(intent.action)"))
        assertTrue(s.contains("verdict.shouldReschedule"))
        assertTrue(s.contains("clock-change rescheduleAll failed"))
        assertTrue(s.contains("return"))
    }

    @Test fun `board 16 branches survive the board 17 branch`() {
        val s = ProductionSources.read("offload/AlarmReceiver.kt")
        assertTrue(s.contains("ExactAlarmPermissionGuard"))
        assertTrue(s.contains("exactGuard.ACTION"))
        assertTrue(s.contains("canScheduleExactAlarms()"))
        assertTrue(s.contains("verdict.shouldReschedule"))
        assertTrue(s.contains("Intent.ACTION_BOOT_COMPLETED"))
        assertTrue(s.contains("Intent.ACTION_MY_PACKAGE_REPLACED"))
        assertTrue(s.contains("re-registering scheduled task alarms"))
        assertTrue(s.contains("AlarmOffloadManager(context).onAlarmFired"))
    }

    @Test fun `AgentForegroundService keeps its guarded try catch shape`() {
        val s = ProductionSources.read("service/AgentForegroundService.kt")
        assertTrue("FgsStartGuardTest pins this", s.contains("return try {"))
        assertTrue("FgsStartGuardTest pins this",
            s.contains("} catch (e: IllegalStateException) {"))
        assertTrue(s.contains("ForegroundServiceStartPolicy.line("))
        assertTrue(s.contains("ForegroundServiceStartPolicy.Trigger.USER_SEND"))
        assertTrue(s.contains("isAppForeground()"))
        assertTrue("the advisory verdict must not become a gate",
            !s.contains("if (!startPolicy") &&
                s.contains("This is a LOG, not a gate"))
    }

    private fun manifest(): String {
        for (p in listOf("../app/src/main/AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml")) {
            val f = java.io.File(p)
            if (f.isFile) return f.readText()
        }
        return ""
    }
}
