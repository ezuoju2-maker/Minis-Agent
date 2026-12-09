package com.openminis.app.service.contract

import com.openminis.app.ProductionSources
import com.openminis.app.service.contract.NotificationCapabilityGuard.Capability
import com.openminis.app.service.contract.NotificationCapabilityGuard.Gap
import com.openminis.app.service.contract.NotificationCapabilityGuard.Risk
import com.openminis.app.service.contract.SystemBroadcastRecoveryGuard.Action
import com.openminis.app.service.contract.SystemBroadcastRecoveryGuard.Broadcast
import com.openminis.app.service.contract.SystemBroadcastRecoveryGuard.ClockBasis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationCapabilityAndRecoveryGuardTest {

    private val N = NotificationCapabilityGuard
    private val S = SystemBroadcastRecoveryGuard

    // ---- notification capability matrix ------------------------------------

    @Test fun `eighteen capabilities and nine gaps`() {
        assertEquals(18, Capability.values().size)
        assertEquals(9, Gap.values().size)
        assertEquals(18, N.capabilities().size)
        assertEquals(9, N.gaps().size)
    }

    @Test fun `API floors are 33 34 36`() {
        assertEquals(33, N.MIN_API_POST_NOTIFICATIONS)
        assertEquals(34, N.MIN_API_FSI_CHECK)
        assertEquals(36, N.MIN_API_PROMOTED)
    }

    @Test fun `promoted cache TTL matches DynamicIslandSupport`() {
        assertEquals(5_000L, N.PROMOTED_CACHE_TTL_MS)
    }

    @Test fun `the raw promoted extra is the platform key`() {
        assertEquals("android.requestPromotedOngoing",
            N.EXTRA_REQUEST_PROMOTED_ONGOING)
    }

    @Test fun `full screen intents are compliant by omission`() {
        assertEquals("not-used-compliant-by-omission", N.fsiPolicy())
    }

    @Test fun `two block state actions are unhandled`() {
        val a = N.blockStateActions()
        assertEquals(2, a.size)
        assertTrue(a.any { it.contains("APP_BLOCK_STATE_CHANGED") })
        assertTrue(a.any { it.contains("CHANNEL_BLOCK_STATE_CHANGED") })
    }

    @Test fun `nine promoted requirements are enumerated`() {
        val r = N.promotedRequirements()
        assertEquals(9, r.size)
        assertTrue(r.any { it.contains("FLAG_ONGOING_EVENT") })
        assertTrue(r.any { it.contains("POST_PROMOTED_NOTIFICATIONS") })
        assertTrue(r.any { it.contains("IMPORTANCE_MIN") })
    }

    // ---- notification verdicts ---------------------------------------------

    @Test fun `permissions and channel enabled is ready and postable`() {
        val v = N.inspect()
        assertEquals(Risk.READY, v.risk)
        assertTrue(v.postable)
        assertEquals("permissions-and-channel-allow-posting", v.reason)
        assertEquals(9, v.gaps.size)
    }

    @Test fun `POST_NOTIFICATIONS denied is blocked`() {
        val v = N.inspect(notificationsEnabled = false)
        assertEquals(Risk.BLOCKED, v.risk)
        assertFalse(v.postable)
        assertEquals("post_notifications-denied", v.reason)
    }

    @Test fun `a user disabled channel is blocked`() {
        val v = N.inspect(channelEnabled = false)
        assertEquals(Risk.BLOCKED, v.risk)
        assertEquals("notification-channel-blocked-by-user", v.reason)
    }

    @Test fun `promoted requested without capability is degraded but postable`() {
        val v = N.inspect(promotedRequested = true, promotedCapable = false)
        assertEquals(Risk.DEGRADED, v.risk)
        assertTrue(v.postable)
        assertEquals("promoted-requested-without-capability-fall-back-to-standard",
            v.reason)
    }

    @Test fun `promoted requested with capability is ready`() {
        assertEquals(Risk.READY,
            N.inspect(promotedRequested = true, promotedCapable = true).risk)
    }

    @Test fun `FGS task manager stop is blocked but jobs still fire`() {
        val v = N.inspect(userStoppedFromTaskManager = true)
        assertEquals(Risk.BLOCKED, v.risk)
        assertEquals("fgs-task-manager-stopped-process-but-scheduled-jobs-still-fire",
            v.reason)
    }

    @Test fun `stop wins over a granted capability`() {
        val v = N.inspect(promotedCapable = true, fsiCapable = true,
            userStoppedFromTaskManager = true)
        assertEquals(Risk.BLOCKED, v.risk)
    }

    @Test fun `every verdict names all nine gaps`() {
        for (v in listOf(N.inspect(), N.inspect(notificationsEnabled = false),
            N.inspect(promotedRequested = true))) {
            assertEquals(9, v.gaps.size)
            assertTrue(Gap.FSI_RUNTIME_CHECK in v.gaps)
            assertTrue(Gap.APP_BLOCK_BROADCAST in v.gaps)
            assertTrue(Gap.NOTIFICATION_SLO in v.gaps)
        }
    }

    @Test fun `the capability line is parseable NDJSON`() {
        val j = org.json.JSONObject(N.line(N.inspect()))
        assertEquals("notification-capability", j.getString("event"))
        assertEquals("board17-1", j.getString("policy_version"))
        assertEquals("runtime_notification_check", j.getString("capability"))
        assertTrue(j.getBoolean("notifications_enabled"))
        assertTrue(j.getBoolean("channel_enabled"))
        assertEquals("ready", j.getString("risk"))
        assertEquals(9, j.getInt("gaps"))
        assertTrue(j.getBoolean("postable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the capability line carries no notification text`() {
        val s = N.line(N.inspect())
        assertFalse(s.contains("Minis Alarm"))
        assertFalse(s.contains("label"))
        assertFalse(s.contains("\n"))
    }

    @Test fun `notification audit reports the matrices`() {
        val j = org.json.JSONObject(N.audit())
        assertEquals(18, j.getInt("capabilities"))
        assertEquals(9, j.getInt("gaps"))
        assertEquals(4, j.getInt("risks"))
        assertEquals(33, j.getInt("min_api_post_notifications"))
        assertEquals(34, j.getInt("min_api_fsi_check"))
        assertEquals(5_000L, j.getLong("promoted_cache_ttl_ms"))
        assertEquals(2, j.getInt("block_state_actions_unhandled"))
        assertEquals(9, j.getInt("promoted_requirements"))
        assertEquals("not-used-compliant-by-omission", j.getString("fsi_policy"))
        assertEquals("board17-1", j.getString("policy_version"))
    }

    // ---- system broadcast recovery -----------------------------------------

    @Test fun `four actions are wired`() {
        assertEquals(4, S.actions().size)
        assertTrue(S.actions().contains(S.ACTION_TIME_SET))
        assertTrue(S.actions().contains(S.ACTION_LOCALE_CHANGED))
    }

    @Test fun `the timezone consumer is the sandbox only`() {
        assertEquals("ExecutionCoordinator.broadcastTimezoneChange()",
            S.SANDBOX_CONSUMER)
    }

    @Test fun `broadcast recognition`() {
        for (a in S.actions()) assertTrue(a, S.isRecoveryAction(a))
        assertFalse(S.isRecoveryAction("android.intent.action.BOOT_COMPLETED"))
        assertFalse(S.isRecoveryAction(null))
    }

    @Test fun `each broadcast maps to its enum`() {
        assertEquals(Broadcast.TIME_SET, S.broadcastOf(S.ACTION_TIME_SET))
        assertEquals(Broadcast.DATE_CHANGED, S.broadcastOf(S.ACTION_DATE_CHANGED))
        assertEquals(Broadcast.TIMEZONE_CHANGED,
            S.broadcastOf(S.ACTION_TIMEZONE_CHANGED))
        assertEquals(Broadcast.LOCALE_CHANGED,
            S.broadcastOf(S.ACTION_LOCALE_CHANGED))
        assertEquals(Broadcast.UNKNOWN, S.broadcastOf("com.openminis.app.FIRE"))
    }

    @Test fun `every recovery broadcast rearms and returns early`() {
        for (a in S.actions()) {
            val v = S.onBroadcast(a)
            assertEquals(a, Action.REARM_ALL_ALARMS, v.action)
            assertTrue(a, v.shouldReschedule)
            assertTrue(a, v.isFgsStartExemption)
            assertTrue(a, v.mustReturnEarly)
        }
    }

    @Test fun `an unrelated broadcast is a noop`() {
        val v = S.onBroadcast("com.openminis.app.FIRE")
        assertEquals(Broadcast.UNKNOWN, v.broadcast)
        assertEquals(Action.NOOP, v.action)
        assertFalse(v.shouldReschedule)
        assertFalse(v.mustReturnEarly)
        assertEquals("unrelated-broadcast-ignored", v.reason)
    }

    @Test fun `a clock jump drifts RTC_WAKEUP triggers`() {
        assertTrue(S.onBroadcast(S.ACTION_TIME_SET).rtcTriggerDrifts)
        assertTrue(S.onBroadcast(S.ACTION_DATE_CHANGED).rtcTriggerDrifts)
        assertTrue(S.onBroadcast(S.ACTION_TIMEZONE_CHANGED).rtcTriggerDrifts)
    }

    @Test fun `a locale change does not drift the wall clock`() {
        assertFalse(S.onBroadcast(S.ACTION_LOCALE_CHANGED).rtcTriggerDrifts)
    }

    @Test fun `timezone change also notifies the sandbox`() {
        assertTrue(S.onBroadcast(S.ACTION_TIMEZONE_CHANGED).sandboxAlsoNotified)
        assertFalse(S.onBroadcast(S.ACTION_TIME_SET).sandboxAlsoNotified)
    }

    @Test fun `reasons name the recovery`() {
        assertEquals("system-clock-jumped-rearm-absolute-rtc-alarms",
            S.onBroadcast(S.ACTION_TIME_SET).reason)
        assertEquals("calendar-date-changed-rearm-daily-slots",
            S.onBroadcast(S.ACTION_DATE_CHANGED).reason)
        assertEquals("device-zone-changed-rearm-and-notify-sandbox",
            S.onBroadcast(S.ACTION_TIMEZONE_CHANGED).reason)
        assertEquals("locale-changed-rearm-fgs-exemption-window",
            S.onBroadcast(S.ACTION_LOCALE_CHANGED).reason)
    }

    @Test fun `clock basis matches board 16 RecurrenceGuard`() {
        assertEquals(ClockBasis.WALL_CLOCK, S.basisFor("CALENDAR"))
        assertEquals(ClockBasis.ELAPSED, S.basisFor("AFTER"))
        assertEquals(ClockBasis.ELAPSED, S.basisFor("INTERVAL"))
        assertEquals(ClockBasis.WALL_CLOCK, S.basisFor("calendar"))
    }

    @Test fun `the recovery line is parseable NDJSON`() {
        val j = org.json.JSONObject(S.line(S.onBroadcast(S.ACTION_TIME_SET)))
        assertEquals("system-broadcast-recovery", j.getString("event"))
        assertEquals("board17-1", j.getString("policy_version"))
        assertEquals("time_set", j.getString("broadcast"))
        assertEquals("rearm_all_alarms", j.getString("action"))
        assertTrue(j.getBoolean("should_reschedule"))
        assertTrue(j.getBoolean("is_fgs_start_exemption"))
        assertTrue(j.getBoolean("rtc_trigger_drifts"))
        assertTrue(j.getBoolean("must_return_early"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `recovery audit names the board 16 gap it closes`() {
        val j = org.json.JSONObject(S.audit())
        assertEquals(4, j.getInt("wired_actions"))
        assertEquals(5, j.getInt("broadcasts"))
        assertEquals(3, j.getInt("actions_enum"))
        assertEquals(2, j.getInt("clock_bases"))
        assertTrue(j.getString("timezone_sandbox_consumer")
            .contains("broadcastTimezoneChange"))
        assertEquals("clock_change_rearm_gap", j.getString("closes_board16_gap"))
        assertEquals("board17-1", j.getString("policy_version"))
    }

    // ---- pure JVM / source boundary -----------------------------------------

    @Test fun `both guards stay pure JVM`() {
        for (f in listOf("service/contract/NotificationCapabilityGuard.kt",
            "service/contract/SystemBroadcastRecoveryGuard.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f audit", s.contains("security_boundary"))
        }
    }

    @Test fun `board 16 scheduled JVM targets stay byte clean`() {
        for (f in listOf("scheduled/ScheduledTaskManager.kt",
            "scheduled/ScheduledTask.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f took a board 17 dependency",
                s.contains("ForegroundServiceStartPolicy") ||
                    s.contains("SystemBroadcastRecoveryGuard") ||
                    s.contains("NotificationCapabilityGuard"))
        }
    }

    @Test fun `the FGS services themselves stay byte clean`() {
        for (f in listOf("service/BackupForegroundService.kt",
            "service/OAuthWaitService.kt", "service/DynamicIslandSupport.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f took a contract dependency",
                s.contains("SurfaceContract") ||
                    s.contains("StartPolicy") ||
                    s.contains("RecoveryGuard"))
        }
    }
}
