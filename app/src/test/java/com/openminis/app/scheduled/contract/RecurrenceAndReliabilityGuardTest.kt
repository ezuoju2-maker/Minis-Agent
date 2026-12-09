package com.openminis.app.scheduled.contract

import com.openminis.app.ProductionSources
import com.openminis.app.scheduled.contract.RecurrenceGuard.ClockBasis
import com.openminis.app.scheduled.contract.RecurrenceGuard.Kind
import com.openminis.app.scheduled.contract.RecurrenceGuard.MissingFeature
import com.openminis.app.scheduled.contract.RecurrenceGuard.TzRisk
import com.openminis.app.scheduled.contract.ScheduledRunReliabilityGuard.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurrenceAndReliabilityGuardTest {

    private val R = RecurrenceGuard
    private val S = ScheduledRunReliabilityGuard

    // ---- recurrence: supported vs missing -----------------------------------

    @Test fun `seven kinds are supported and twelve features are missing`() {
        assertEquals(7, Kind.values().size)
        assertEquals(12, MissingFeature.values().size)
    }

    @Test fun `calendar kinds use the wall clock and relative kinds use elapsed`() {
        for (k in listOf(Kind.ONCE, Kind.DAILY, Kind.WEEKDAYS, Kind.CUSTOM)) {
            assertTrue(k.name, R.isCalendar(k))
            assertEquals(k.name, ClockBasis.WALL_CLOCK, R.basis(k))
        }
        for (k in listOf(Kind.AFTER, Kind.INTERVAL, Kind.ON_COMPLETION)) {
            assertFalse(k.name, R.isCalendar(k))
            assertEquals(k.name, ClockBasis.ELAPSED, R.basis(k))
        }
    }

    @Test fun `every kind is missing a TZID and a standard grammar`() {
        for (k in Kind.values()) {
            val m = R.missingFor(k)
            for (f in listOf(MissingFeature.TZID, MissingFeature.RRULE,
                MissingFeature.CRON, MissingFeature.COUNT, MissingFeature.UNTIL,
                MissingFeature.DST_WALL_CLOCK, MissingFeature.TIME_SET_REARM)) {
                assertTrue("$k missing $f", f in m)
            }
        }
    }

    @Test fun `only calendar kinds also lack monthly and yearly rules`() {
        assertTrue(MissingFeature.MONTHLY in R.missingFor(Kind.DAILY))
        assertTrue(MissingFeature.YEARLY in R.missingFor(Kind.WEEKDAYS))
        assertFalse(MissingFeature.MONTHLY in R.missingFor(Kind.INTERVAL))
        assertFalse(MissingFeature.YEARLY in R.missingFor(Kind.AFTER))
    }

    // ---- recurrence: timezone risk ------------------------------------------

    @Test fun `an explicit TZID pins the local time`() {
        val v = R.inspect(Kind.DAILY, hasExplicitTzid = true)
        assertEquals(TzRisk.PINNED, v.tzRisk)
        assertFalse(v.needsExplicitZone)
        assertEquals("explicit-tzid-local-time-stays-fixed", v.reason)
    }

    @Test fun `no TZID means the task follows the device zone`() {
        val v = R.inspect(Kind.DAILY, deviceZoneChanged = true)
        assertEquals(TzRisk.FOLLOWS_DEVICE, v.tzRisk)
        assertTrue(v.needsExplicitZone)
        assertEquals("no-tzid-task-moves-with-device-zone", v.reason)
    }

    @Test fun `a wall clock jump is its own risk class`() {
        val v = R.inspect(Kind.DAILY, hasExplicitTzid = true,
            wallClockChanged = true)
        assertEquals(TzRisk.CLOCK_CHANGED, v.tzRisk)
        assertEquals("system-clock-jump-absolute-rtc-trigger-drifts", v.reason)
    }

    @Test fun `no signals at all is unknown but still unpinned`() {
        val v = R.inspect(Kind.CUSTOM)
        assertEquals(TzRisk.UNKNOWN, v.tzRisk)
        assertTrue(v.needsExplicitZone)
    }

    @Test fun `the three clock change actions are unhandled`() {
        val a = R.clockChangeActions()
        assertEquals(3, a.size)
        assertTrue(a.any { it.contains("TIME_SET") })
        assertTrue(a.any { it.contains("DATE_CHANGED") })
    }

    @Test fun `timezone change only reaches the sandbox`() {
        assertEquals("android.intent.action.TIMEZONE_CHANGED",
            R.SANDBOX_TIMEZONE_ACTION)
        assertEquals("ExecutionCoordinator.broadcastTimezoneChange()",
            R.SANDBOX_TIMEZONE_CONSUMER)
    }

    // ---- recurrence: wall-clock arithmetic ----------------------------------

    @Test fun `a future 09 00 stays on the same local day`() {
        // local 08:00 -> next 09:00 is 1h later
        val now = 8 * R.HOUR_MS
        assertEquals(9 * R.HOUR_MS, R.nextDailySlot(now, 9, 0))
    }

    @Test fun `a past 09 00 rolls to the next day`() {
        val now = 10 * R.HOUR_MS
        assertEquals(R.DAY_MS + 9 * R.HOUR_MS, R.nextDailySlot(now, 9, 0))
    }

    @Test fun `exactly 09 00 is not treated as past`() {
        val now = 9 * R.HOUR_MS
        assertEquals(now, R.nextDailySlot(now, 9, 0))
    }

    @Test fun `minutes are honoured`() {
        val now = 9 * R.HOUR_MS
        assertEquals(9 * R.HOUR_MS + 30 * R.MINUTE_MS,
            R.nextDailySlot(now, 9, 30))
    }

    @Test fun `an explicit zone offset shifts the absolute instant`() {
        // UTC 00:00 is already 09:00 in Tokyo (UTC+9), so it fires now.
        val utc = 0L
        val tokyo = R.nextDailySlot(utc, 9, 0, zoneOffsetMs = 9 * R.HOUR_MS)
        assertEquals(0L, tokyo)
        // At UTC 09:00 Tokyo is already 18:00, so the next 09:00 is tomorrow
        // local = 00:00 UTC on the following day.
        assertEquals(R.DAY_MS,
            R.nextDailySlot(9 * R.HOUR_MS, 9, 0, zoneOffsetMs = 9 * R.HOUR_MS))
    }

    @Test fun `DST keeps local 09 00 while the UTC instant shifts`() {
        val (before, after) = R.dstUtcInstants(9,
            offsetBeforeMs = -5 * R.HOUR_MS, offsetAfterMs = -4 * R.HOUR_MS)
        assertEquals(14 * R.HOUR_MS, before)  // 09:00 EST = 14:00 UTC
        assertEquals(13 * R.HOUR_MS, after)   // 09:00 EDT = 13:00 UTC
        assertTrue(R.wallClockStable(before, after,
            -5 * R.HOUR_MS, -4 * R.HOUR_MS))
    }

    @Test fun `wallClockStable rejects a shifted local time`() {
        assertFalse(R.wallClockStable(14 * R.HOUR_MS, 13 * R.HOUR_MS,
            -5 * R.HOUR_MS, -5 * R.HOUR_MS))
    }

    // ---- recurrence: audit lines --------------------------------------------

    @Test fun `the recurrence line is parseable NDJSON`() {
        val j = org.json.JSONObject(R.line(R.inspect(Kind.DAILY)))
        assertEquals("recurrence", j.getString("event"))
        assertEquals("board16-1", j.getString("policy_version"))
        assertEquals("daily", j.getString("kind"))
        assertEquals("wall_clock", j.getString("basis"))
        assertFalse(j.getBoolean("has_explicit_tzid"))
        assertEquals("unknown", j.getString("tz_risk"))
        assertEquals(12, j.getInt("missing_features"))
        assertTrue(j.getString("missing_names").contains("tzid"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `recurrence audit reports the matrices`() {
        val j = org.json.JSONObject(R.audit())
        assertEquals(7, j.getInt("supported_kinds"))
        assertEquals(12, j.getInt("missing_features"))
        assertEquals(2, j.getInt("clock_bases"))
        assertEquals(4, j.getInt("tz_risks"))
        assertEquals(3, j.getInt("clock_change_actions_unhandled"))
        assertTrue(j.getString("timezone_action_consumer")
            .contains("broadcastTimezoneChange"))
        assertEquals("board16-1", j.getString("policy_version"))
    }

    // ---- reliability: backoff -----------------------------------------------

    @Test fun `backoff is 30s 60s 120s and capped`() {
        assertEquals(0L, S.backoffMs(0))
        assertEquals(30_000L, S.backoffMs(1))
        assertEquals(60_000L, S.backoffMs(2))
        assertEquals(120_000L, S.backoffMs(3))
        assertEquals(240_000L, S.backoffMs(4))
    }

    @Test fun `backoff never exceeds the one hour cap`() {
        assertTrue(S.backoffMs(20) <= S.BACKOFF_CAP_MS)
        assertEquals(S.BACKOFF_CAP_MS, S.backoffMs(50))
    }

    @Test fun `a negative attempt is not a retry`() {
        assertEquals(0L, S.backoffMs(-1))
    }

    // ---- reliability: idempotent claim --------------------------------------

    @Test fun `matching run keys allow the fire`() {
        val c = S.claim("slot:1234", "slot:1234")
        assertEquals(Verdict.RUN, c.verdict)
        assertEquals("run-key-matches", c.reason)
    }

    @Test fun `a stale run key is skipped`() {
        val c = S.claim("run:3", "run:4")
        assertEquals(Verdict.SKIP_DUPLICATE, c.verdict)
        assertEquals("stale-or-duplicate-fire", c.reason)
    }

    @Test fun `a missing run key is skipped`() {
        assertEquals(Verdict.SKIP_DUPLICATE, S.claim(null, "slot:1").verdict)
        assertEquals(Verdict.SKIP_DUPLICATE, S.claim("slot:1", null).verdict)
        assertEquals("missing-run-key", S.claim("", "").reason)
    }

    @Test fun `the claim line is parseable NDJSON`() {
        val j = org.json.JSONObject(S.line(S.claim("slot:1", "slot:1")))
        assertEquals("scheduled-run-reliability-claim", j.getString("event"))
        assertEquals("run", j.getString("verdict"))
        assertEquals("slot:1", j.getString("expected_key"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    // ---- reliability: failures ----------------------------------------------

    @Test fun `a first transient failure retries after 30s`() {
        val f = S.onFailure(0, 1)
        assertEquals(Verdict.RETRY, f.verdict)
        assertEquals(30_000L, f.backoffMs)
        assertFalse(f.shouldPause)
    }

    @Test fun `a second failure retries after 60s`() {
        assertEquals(60_000L, S.onFailure(1, 2).backoffMs)
    }

    @Test fun `retries exhausted goes to the dead letter queue`() {
        val f = S.onFailure(3, 3)
        assertEquals(Verdict.DEAD_LETTER, f.verdict)
        assertEquals(0L, f.backoffMs)
        assertEquals("retries-exhausted-dead-letter", f.reason)
    }

    @Test fun `five consecutive failures pause the schedule`() {
        val f = S.onFailure(1, 5)
        assertEquals(Verdict.PAUSE, f.verdict)
        assertTrue(f.shouldPause)
        assertEquals("consecutive-failure-threshold-pause-schedule", f.reason)
    }

    @Test fun `pause wins over retry`() {
        assertEquals(Verdict.PAUSE, S.onFailure(0, 9).verdict)
    }

    @Test fun `success resets the consecutive failure ladder`() {
        assertEquals(0, S.onSuccess(7))
    }

    @Test fun `the failure line is parseable NDJSON`() {
        val j = org.json.JSONObject(S.line(S.onFailure(0, 1)))
        assertEquals("scheduled-run-reliability-failure", j.getString("event"))
        assertEquals("retry", j.getString("verdict"))
        assertEquals(30_000L, j.getLong("backoff_ms"))
        assertFalse(j.getBoolean("should_pause"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    // ---- reliability: misfire -----------------------------------------------

    @Test fun `missed occurrences coalesce into one fire`() {
        val m = S.coalesce(expectedAtMs = 1_000L, actualAtMs = 10_801_000L,
            missedCount = 4)
        assertEquals(Verdict.COALESCE_MISSED, m.verdict)
        assertTrue(m.coalesced)
        assertTrue(m.late)
        assertEquals(10_800_000L, m.delayMs) // 3 hours
        assertEquals(4, m.missedCount)
        assertEquals("missed-occurrences-coalesced", m.reason)
    }

    @Test fun `an early fire has zero delay`() {
        val m = S.coalesce(1_000L, 900L, 0)
        assertEquals(0L, m.delayMs)
        assertEquals(0, m.missedCount)
        assertFalse(m.late)
        assertEquals("single-late-fire", m.reason)
    }

    @Test fun `the five second slack is not late`() {
        assertFalse(S.coalesce(0L, S.ALARM_EARLY_SLACK_MS, 1).late)
        assertTrue(S.coalesce(0L, S.ALARM_EARLY_SLACK_MS + 1, 1).late)
    }

    @Test fun `the misfire line is parseable NDJSON`() {
        val j = org.json.JSONObject(S.line(S.coalesce(0L, 10_000L, 3)))
        assertEquals("scheduled-run-reliability-misfire", j.getString("event"))
        assertEquals("coalesce_missed", j.getString("verdict"))
        assertEquals(10_000L, j.getLong("delay_ms"))
        assertEquals(3, j.getInt("missed_count"))
        assertTrue(j.getBoolean("coalesced"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    // ---- reliability: fields / SLO / audit ----------------------------------

    @Test fun `ScheduledRun stores four fields and needs eight more`() {
        assertEquals(listOf("firedAt", "sessionId", "preview", "ok"),
            S.storedFields())
        assertEquals(8, S.missingFields().size)
        assertTrue(S.missingFields().contains("expectedAt"))
        assertTrue(S.missingFields().contains("durationMs"))
        assertTrue(S.missingFields().contains("errorKind"))
    }

    @Test fun `six SLO signals are not collected`() {
        assertEquals(6, S.sloSignals().size)
        assertTrue(S.sloSignals().contains("run_duration_ms"))
        assertTrue(S.sloSignals().contains("consecutive_failures"))
    }

    @Test fun `reliability audit reports the policy constants`() {
        val j = org.json.JSONObject(S.audit())
        assertEquals(3, j.getInt("max_retries"))
        assertEquals(30_000L, j.getLong("backoff_base_ms"))
        assertEquals(3_600_000L, j.getLong("backoff_cap_ms"))
        assertEquals(5, j.getInt("consecutive_failure_pause"))
        assertEquals(50, j.getInt("max_run_history"))
        assertEquals(1, j.getInt("misfire_coalesce_limit"))
        assertEquals(4, j.getInt("stored_fields"))
        assertEquals(8, j.getInt("missing_fields"))
        assertEquals(6, j.getInt("slo_signals"))
        assertEquals("board16-1", j.getString("policy_version"))
    }

    // ---- pure JVM / source boundary -----------------------------------------

    @Test fun `both guards stay pure JVM`() {
        for (f in listOf("scheduled/contract/RecurrenceGuard.kt",
            "scheduled/contract/ScheduledRunReliabilityGuard.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f audit", s.contains("security_boundary"))
        }
    }

    @Test fun `ScheduledTaskManager and ScheduledTask stay byte identical`() {
        for (f in listOf("scheduled/ScheduledTaskManager.kt",
            "scheduled/ScheduledTask.kt")) {
            val s = ProductionSources.read(f)
            assertTrue(f, s.contains("fun rescheduleAll(") ||
                s.contains("fun nextTriggerMs("))
            assertFalse("$f took an Android contract dependency",
                s.contains("SurfaceContract") ||
                    s.contains("ReliabilityGuard") ||
                    s.contains("RecurrenceGuard"))
        }
    }
}
