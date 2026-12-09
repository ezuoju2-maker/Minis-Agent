package com.openminis.app.scheduled.contract

import com.openminis.app.ProductionSources
import com.openminis.app.scheduled.contract.ExactAlarmPermissionGuard.Action
import com.openminis.app.scheduled.contract.ExactAlarmPermissionGuard.AlarmMode
import com.openminis.app.scheduled.contract.ExactAlarmPermissionGuard.State
import com.openminis.app.scheduled.contract.ExactAlarmPermissionGuard.Trigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExactAlarmPermissionGuardTest {

    private val G = ExactAlarmPermissionGuard

    // ---- platform constant --------------------------------------------------

    @Test fun `the action is the exact API 31 platform value`() {
        assertEquals("android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
            G.ACTION)
        assertEquals(31, G.MIN_API)
    }

    @Test fun `boot and package replaced actions match the platform`() {
        assertEquals("android.intent.action.BOOT_COMPLETED", G.BOOT_ACTION)
        assertEquals("android.intent.action.MY_PACKAGE_REPLACED",
            G.PACKAGE_REPLACED_ACTION)
    }

    @Test fun `permission and recovery action recognition`() {
        assertTrue(G.isPermissionAction(G.ACTION))
        assertFalse(G.isPermissionAction(G.BOOT_ACTION))
        assertTrue(G.isRecoveryAction(G.ACTION))
        assertTrue(G.isRecoveryAction(G.BOOT_ACTION))
        assertTrue(G.isRecoveryAction(G.PACKAGE_REPLACED_ACTION))
        assertFalse(G.isRecoveryAction("com.openminis.app.scheduled.FIRE"))
    }

    // ---- alarm mode ---------------------------------------------------------

    @Test fun `granted selects exact`() {
        assertEquals(AlarmMode.EXACT, G.mode(true))
        assertEquals("setExactAndAllowWhileIdle", G.apiFor(AlarmMode.EXACT))
    }

    @Test fun `denied selects inexact fallback`() {
        assertEquals(AlarmMode.INEXACT_FALLBACK, G.mode(false))
        assertEquals("setAndAllowWhileIdle", G.apiFor(AlarmMode.INEXACT_FALLBACK))
    }

    @Test fun `a SecurityException selects the retry fallback`() {
        assertEquals(AlarmMode.SECURITY_EXCEPTION_FALLBACK, G.mode(true, true))
        assertTrue(G.apiFor(AlarmMode.SECURITY_EXCEPTION_FALLBACK)
            .contains("SecurityException"))
    }

    @Test fun `security exception wins over a granted flag`() {
        assertEquals(AlarmMode.SECURITY_EXCEPTION_FALLBACK, G.mode(false, true))
    }

    // ---- onBroadcast --------------------------------------------------------

    @Test fun `a permission grant reschedules everything exactly`() {
        val v = G.onBroadcast(G.ACTION, true)
        assertEquals(Trigger.PERMISSION_GRANTED_BROADCAST, v.trigger)
        assertEquals(State.GRANTED, v.state)
        assertEquals(AlarmMode.EXACT, v.mode)
        assertEquals(Action.RESCHEDULE_ALL, v.action)
        assertTrue(v.shouldReschedule)
        assertTrue(v.exact)
        assertTrue(v.recheckRequired)
        assertEquals("setExactAndAllowWhileIdle", v.alarmApi)
        assertEquals("permission-granted-reschedule-exact", v.reason)
    }

    @Test fun `a grant whose permission was revoked again still reschedules inexactly`() {
        val v = G.onBroadcast(G.ACTION, false)
        assertEquals(State.DENIED, v.state)
        assertEquals(AlarmMode.INEXACT_FALLBACK, v.mode)
        assertTrue(v.shouldReschedule)
        assertFalse(v.exact)
        assertTrue(v.recheckRequired)
        assertEquals("permission-revoked-again-before-delivery-reschedule-inexact",
            v.reason)
    }

    @Test fun `boot completed reschedules all`() {
        val v = G.onBroadcast(G.BOOT_ACTION, true)
        assertEquals(Trigger.BOOT_COMPLETED, v.trigger)
        assertEquals(Action.RESCHEDULE_ALL, v.action)
        assertEquals("boot-completed-rearm-all", v.reason)
    }

    @Test fun `my package replaced reschedules all`() {
        val v = G.onBroadcast(G.PACKAGE_REPLACED_ACTION, false)
        assertEquals(Trigger.MY_PACKAGE_REPLACED, v.trigger)
        assertEquals(AlarmMode.INEXACT_FALLBACK, v.mode)
        assertEquals("package-replaced-rearm-all", v.reason)
    }

    @Test fun `an unrelated broadcast is a noop`() {
        val v = G.onBroadcast("com.openminis.app.scheduled.FIRE", true)
        assertEquals(Trigger.NO_MATCH, v.trigger)
        assertEquals(State.UNKNOWN, v.state)
        assertEquals(Action.NOOP, v.action)
        assertFalse(v.shouldReschedule)
        assertFalse(v.recheckRequired)
    }

    @Test fun `a null action is a noop`() {
        assertFalse(G.onBroadcast(null, true).shouldReschedule)
    }

    @Test fun `every recovery branch requires a fresh permission read`() {
        for (a in listOf(G.ACTION, G.BOOT_ACTION, G.PACKAGE_REPLACED_ACTION)) {
            assertTrue(a, G.onBroadcast(a, true).recheckRequired)
            assertTrue(a, G.onBroadcast(a, false).recheckRequired)
        }
    }

    // ---- silent revocation --------------------------------------------------

    @Test fun `revocation is unannounced and inexact`() {
        val v = G.onRevocationDetected()
        assertEquals(Trigger.REVOCATION_DETECTED, v.trigger)
        assertEquals(State.REVOKED_UNANNOUNCED, v.state)
        assertEquals(Action.RESCHEDULE_INEXACT, v.action)
        assertTrue(v.shouldReschedule)
        assertFalse(v.exact)
        assertEquals("revocation-has-no-broadcast-exact-alarms-were-deleted",
            v.reason)
    }

    // ---- audit lines --------------------------------------------------------

    @Test fun `the verdict line is parseable NDJSON`() {
        val j = org.json.JSONObject(G.line(G.onBroadcast(G.ACTION, true)))
        assertEquals("exact-alarm-permission", j.getString("event"))
        assertEquals("board16-1", j.getString("policy_version"))
        assertEquals("permission_granted_broadcast", j.getString("trigger"))
        assertEquals("granted", j.getString("state"))
        assertEquals("exact", j.getString("mode"))
        assertTrue(j.getBoolean("should_reschedule"))
        assertTrue(j.getBoolean("recheck_required"))
        assertEquals("setExactAndAllowWhileIdle", j.getString("alarm_api"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the verdict line carries no task label or prompt`() {
        val s = G.line(G.onBroadcast(G.ACTION, false))
        assertFalse(s.contains("minis-scheduled"))
        assertFalse(s.contains("label"))
        assertFalse(s.contains("prompt"))
        assertFalse(s.contains("\n"))
    }

    @Test fun `audit reports the state machine sizes`() {
        val j = org.json.JSONObject(G.audit())
        assertEquals(G.ACTION, j.getString("action"))
        assertEquals(31, j.getInt("min_api"))
        assertEquals(4, j.getInt("states"))
        assertEquals(3, j.getInt("modes"))
        assertEquals(6, j.getInt("triggers"))
        assertEquals(3, j.getInt("actions"))
        assertFalse(j.getBoolean("revocation_has_broadcast"))
        assertEquals("board16-1", j.getString("policy_version"))
    }

    // ---- pure JVM / wiring --------------------------------------------------

    @Test fun `the guard stays pure JVM`() {
        val s = ProductionSources.read("scheduled/contract/ExactAlarmPermissionGuard.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import androidx."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun onBroadcast("))
        assertTrue(s.contains("fun onRevocationDetected("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `the manifest declares the permission state action`() {
        val s = manifest()
        assertTrue(s.contains("android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"))
        assertTrue(s.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(s.contains("android.intent.action.MY_PACKAGE_REPLACED"))
        assertTrue(s.contains("android.permission.SCHEDULE_EXACT_ALARM"))
        assertFalse("USE_EXACT_ALARM must not be declared (Play policy)",
            s.contains("USE_EXACT_ALARM"))
    }

    @Test fun `the action sits on the AlarmReceiver intent filter`() {
        val s = manifest()
        val block = s.substringAfter("android:name=\".offload.AlarmReceiver\"")
            .substringBefore("</receiver>")
        assertTrue(block.contains("SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"))
        assertTrue(block.contains("BOOT_COMPLETED"))
    }

    @Test fun `AlarmReceiver really rechecks and reschedules on the broadcast`() {
        val s = ProductionSources.read("offload/AlarmReceiver.kt")
        assertTrue(s.contains("ExactAlarmPermissionGuard"))
        assertTrue(s.contains("exactGuard.ACTION"))
        assertTrue(s.contains("canScheduleExactAlarms()"))
        assertTrue(s.contains("exactGuard.onBroadcast(intent.action, canSchedule)"))
        assertTrue(s.contains("exactGuard.line(verdict)"))
        assertTrue(s.contains("verdict.shouldReschedule"))
        assertTrue(s.contains("rescheduleAll()"))
        assertTrue(s.contains("exactGuard.MIN_API"))
    }

    @Test fun `the boot branch remains intact after the new branch`() {
        val s = ProductionSources.read("offload/AlarmReceiver.kt")
        assertTrue(s.contains("Intent.ACTION_BOOT_COMPLETED"))
        assertTrue(s.contains("Intent.ACTION_MY_PACKAGE_REPLACED"))
        assertTrue(s.contains("re-registering scheduled task alarms"))
        assertTrue(s.contains("AlarmOffloadManager(context).onAlarmFired"))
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
