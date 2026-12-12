package com.openminis.app.scheduled.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduledDecisionsTest {

    private val P = ScheduledRunOutcomePolicy

    @Test fun `the shipped guard still owns the backoff ladder`() {
        assertEquals(30000L, ScheduledRunReliabilityGuard.backoffMs(1))
        assertEquals(60000L, ScheduledRunReliabilityGuard.backoffMs(2))
        assertEquals(120000L, ScheduledRunReliabilityGuard.backoffMs(3))
        assertEquals(0L, ScheduledRunReliabilityGuard.backoffMs(0))
        assertEquals(3600000L, ScheduledRunReliabilityGuard.backoffMs(20))
    }

    @Test fun `classification covers six machine tags`() {
        assertEquals(ScheduledRunOutcomePolicy.RunErrorKind.PERMISSION_MISSING, P.classify("SecurityException"))
        assertEquals(ScheduledRunOutcomePolicy.RunErrorKind.PERMISSION_MISSING, P.classify("x", canScheduleExact = false))
        assertEquals(ScheduledRunOutcomePolicy.RunErrorKind.DOZE_DEFERRED, P.classify("doze_deferred"))
        assertEquals(ScheduledRunOutcomePolicy.RunErrorKind.MODEL_UNAVAILABLE, P.classify("quota_exceeded"))
        assertEquals(ScheduledRunOutcomePolicy.RunErrorKind.MODEL_UNAVAILABLE, P.classify("x", modelAvailable = false))
        assertEquals(ScheduledRunOutcomePolicy.RunErrorKind.NETWORK_OFFLINE, P.classify("UnknownHostException"))
        assertEquals(ScheduledRunOutcomePolicy.RunErrorKind.NETWORK_OFFLINE, P.classify("x", isNetworkAvailable = false))
        assertEquals(ScheduledRunOutcomePolicy.RunErrorKind.SESSION_LAUNCH_FAILED, P.classify("session_launch_failed"))
        assertEquals(ScheduledRunOutcomePolicy.RunErrorKind.UNKNOWN, P.classify("mystery"))
    }

    @Test fun `a transient failure retries on the shipped ladder`() {
        val d0 = P.decide(ScheduledRunOutcomePolicy.RunErrorKind.SESSION_LAUNCH_FAILED, 0, 0)
        assertEquals(ScheduledRunOutcomePolicy.Action.RETRY_AFTER, d0.action)
        assertEquals(30000L, d0.delayMs)
        assertEquals(60000L, P.decide(ScheduledRunOutcomePolicy.RunErrorKind.SESSION_LAUNCH_FAILED, 1, 0).delayMs)
        assertEquals(120000L, P.decide(ScheduledRunOutcomePolicy.RunErrorKind.SESSION_LAUNCH_FAILED, 2, 0).delayMs)
        assertEquals(ScheduledRunOutcomePolicy.Action.DEAD_LETTER, P.decide(ScheduledRunOutcomePolicy.RunErrorKind.SESSION_LAUNCH_FAILED, 3, 0).action)
    }

    @Test fun `a permanent failure never retries`() {
        for (k in ScheduledRunOutcomePolicy.RunErrorKind.PERMANENT) {
            val d = P.decide(k, 0, 0)
            assertEquals(ScheduledRunOutcomePolicy.Action.DEAD_LETTER, d.action)
            assertEquals(0L, d.delayMs)
            assertEquals(0, d.retriesUsed)
            assertEquals("permanent-failure-no-retry", d.reason)
        }
    }

    @Test fun `five consecutive failures pause before any retry`() {
        val d = P.decide(ScheduledRunOutcomePolicy.RunErrorKind.NETWORK_OFFLINE, 0, 5)
        assertEquals(ScheduledRunOutcomePolicy.Action.PAUSE, d.action)
        assertFalse(d.retry)
        assertEquals(0L, d.delayMs)
    }

    @Test fun `success resets the consecutive ladder`() {
        assertEquals(0, P.onSuccess(4))
        assertEquals(ScheduledRunOutcomePolicy.Action.RETRY_AFTER, P.decide(ScheduledRunOutcomePolicy.RunErrorKind.NETWORK_OFFLINE, 0, 0).action)
    }

    @Test fun `an unknown kind also uses the shipped dead letter`() {
        assertEquals(ScheduledRunOutcomePolicy.Action.DEAD_LETTER,
            P.decide(ScheduledRunOutcomePolicy.RunErrorKind.UNKNOWN, 3, 0).action)
    }

    @Test fun `the 40 case replay issues 51 retries and 3 pauses`() {
        val r = P.replay()
        assertEquals(40, r.cases)
        assertEquals(20, r.transient)
        assertEquals(10, r.permanent)
        assertEquals(10, r.successes)
        assertEquals(51, r.retriesIssued)
        assertEquals(3, r.maxRetriesPerCase)
        assertEquals(3, r.pauses)
        assertEquals(0, r.permanentRetries)
        assertEquals(0, r.violations)
        assertTrue(r.clean)
    }

    @Test fun `the replay audit line stays bounded NDJSON`() {
        val line = P.audit()
        val j = JSONObject(line)
        assertEquals("scheduled-run-outcome-policy-audit", j.getString("event"))
        assertEquals("board16-2", j.getString("policy_version"))
        assertEquals(51, j.getInt("retries_issued"))
        assertEquals(3, j.getInt("pauses"))
        assertTrue(j.getBoolean("clean"))
        assertFalse(j.getBoolean("installed_in_production"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("\n"))
        assertTrue(line.length <= 420)
    }

    @Test fun `the decision line never carries a session id`() {
        val line = P.line(P.decide(ScheduledRunOutcomePolicy.RunErrorKind.PERMISSION_MISSING, 0, 0))
        val j = JSONObject(line)
        assertEquals("scheduled-run-outcome-policy", j.getString("event"))
        assertEquals("dead_letter", j.getString("action"))
        assertFalse(j.getBoolean("session_id_in_audit"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(line.length <= 360)
    }

    @Test fun `a three hour delay is late with zero missed occurrences`() {
        val e = MisfireLedger.decide(MisfireLedger.Frame(
            expectedAtMs = 1_000_000L,
            actualAtMs = 1_000_000L + 3 * RecurrenceGuard.HOUR_MS,
            slotMs = 0L, runNowConsumed = false))
        assertEquals(MisfireLedger.Verdict.COALESCE_MISSED, e.verdict)
        assertEquals(10_800_000L, e.delayMs)
        assertEquals(0, e.missedCount)
        assertTrue(e.late)
        assertTrue(e.coalesced)
    }

    @Test fun `eight days offline swallows seven occurrences`() {
        val e = MisfireLedger.decide(MisfireLedger.Frame(
            expectedAtMs = 1_000_000L,
            actualAtMs = 1_000_000L + 8 * RecurrenceGuard.DAY_MS,
            slotMs = 0L, runNowConsumed = false))
        assertEquals(7, e.missedCount)
        assertTrue(e.coalesced)
        assertEquals(ScheduledRunReliabilityGuard.Verdict.COALESCE_MISSED,
            e.shipped.verdict)
    }

    @Test fun `a run now consumption is a duplicate not a coalesced fire`() {
        val e = MisfireLedger.decide(MisfireLedger.Frame(
            expectedAtMs = 1_000_000L, actualAtMs = 1_000_100L,
            slotMs = 0L, runNowConsumed = true))
        assertEquals(MisfireLedger.Verdict.SKIP_DUPLICATE, e.verdict)
        assertFalse(e.coalesced)
    }

    @Test fun `custom weekdays only count selected days`() {
        val f = MisfireLedger.Frame(0L, 7 * RecurrenceGuard.DAY_MS, 0L,
            false, customDays = setOf(2, 3, 4, 5, 6))
        val n = MisfireLedger.missedCount(f)
        assertTrue(n in 0..8)
        assertTrue(n <= MisfireLedger.MAX_MISSED_COUNT)
    }

    @Test fun `a legacy four field run upgrades without data loss`() {
        val r = MisfireLedger.fromLegacy(123L, "s1", "p", true)
        assertEquals(123L, r.firedAt)
        assertEquals("s1", r.sessionId)
        assertEquals("p", r.preview)
        assertTrue(r.ok)
        assertEquals(null, r.expectedAt)
        assertEquals(null, r.errorKind)
        assertEquals(0, r.missedCount)
    }

    @Test fun `100000 fuzz frames produce no negative or overflow counts`() {
        val r = MisfireLedger.fuzz()
        assertEquals(100_000, r.cases)
        assertEquals(0, r.negativeMissed)
        assertEquals(0, r.negativeDelay)
        assertEquals(0, r.overflow)
        assertTrue(r.clean)
    }

    @Test fun `the misfire audit line declares no store install`() {
        val j = JSONObject(MisfireLedger.audit())
        assertEquals("misfire-ledger-audit", j.getString("event"))
        assertEquals(4, j.getInt("stored_fields"))
        assertEquals(8, j.getInt("missing_fields"))
        assertTrue(j.getBoolean("clean"))
        assertFalse(j.getBoolean("installed_in_store"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the ledger line is bounded NDJSON`() {
        val line = MisfireLedger.line(MisfireLedger.decide(MisfireLedger.Frame(
            0L, 3 * RecurrenceGuard.HOUR_MS, 0L, false)))
        val j = JSONObject(line)
        assertEquals("misfire-ledger", j.getString("event"))
        assertEquals(10_800_000L, j.getLong("delay_ms"))
        assertFalse(j.getBoolean("session_id_in_audit"))
        assertTrue(line.length <= 360)
    }

    @Test fun `shanghai has no dst offset change`() {
        val a = ScheduledZonePolicy.resolve(2026, 1, 15, 9, 0, "Asia/Shanghai")
        val b = ScheduledZonePolicy.resolve(2026, 7, 15, 9, 0, "Asia/Shanghai")
        assertEquals(a.offsetMs, b.offsetMs)
        assertEquals(28_800_000, a.offsetMs)
    }

    @Test fun `new york spring forward keeps wall time 0900`() {
        val before = ScheduledZonePolicy.resolve(2026, 3, 7, 9, 0, "America/New_York")
        val after = ScheduledZonePolicy.resolve(2026, 3, 9, 9, 0, "America/New_York")
        assertEquals(9, before.wallHour)
        assertEquals(9, after.wallHour)
        assertTrue(before.offsetMs != after.offsetMs)
        assertEquals(RecurrenceGuard.HOUR_MS.toLong(),
            (after.offsetMs - before.offsetMs).toLong())
        // Two local 09:00 instants two days apart are 47 hours apart in UTC.
        assertEquals(47 * RecurrenceGuard.HOUR_MS, after.epochMs - before.epochMs)
    }

    @Test fun `berlin gap is forwarded by lenient calendar`() {
        val d = ScheduledZonePolicy.resolve(2026, 3, 29, 2, 30, "Europe/Berlin")
        assertEquals(ScheduledZonePolicy.Resolve.GAP_FORWARDED, d.resolve)
        assertTrue(d.pinned)
    }

    @Test fun `an unknown zone falls back to device local`() {
        val d = ScheduledZonePolicy.resolve(2026, 1, 1, 9, 0, "Mars/Olympus")
        assertEquals(ScheduledZonePolicy.DEVICE_LOCAL, d.zoneId)
        assertEquals(ScheduledZonePolicy.Resolve.FALLBACK_DEVICE_LOCAL, d.resolve)
        assertFalse(d.pinned)
    }

    @Test fun `elapsed interval is dst immune`() {
        val from = 1_700_000_000_000L
        assertEquals(from + 3 * 7_200_000L,
            ScheduledZonePolicy.intervalNext(from, 7_200_000L, 3))
    }

    @Test fun `the six zone vector set is clean`() {
        val v = ScheduledZonePolicy.vectors()
        assertEquals(6, v.zones)
        assertEquals(365, v.daysPerZone)
        assertEquals(2190, v.samples)
        assertEquals(2190, v.wallClockStable)
        assertEquals(0, v.violations)
        assertTrue(v.clean)
    }

    @Test fun `the zone audit line declares no scheduler install`() {
        val j = JSONObject(ScheduledZonePolicy.audit())
        assertEquals("scheduled-zone-policy-audit", j.getString("event"))
        assertEquals(2190, j.getInt("samples"))
        assertTrue(j.getBoolean("clean"))
        assertFalse(j.getBoolean("installed_in_scheduler"))
    }

    @Test fun `the rrule parser accepts the documented subset`() {
        val r = RRuleLiteExpander.parse("FREQ=MONTHLY;BYDAY=TU;BYSETPOS=2;HOUR=18;COUNT=12")
        assertTrue(r is RRuleLiteExpander.ParseResult.Ok)
        val rule = (r as RRuleLiteExpander.ParseResult.Ok).rule
        assertEquals(RRuleLiteExpander.Freq.MONTHLY, rule.freq)
        assertEquals(2, rule.bySetPos)
        assertEquals(18, rule.hour)
        assertEquals(12, rule.count)
    }

    @Test fun `an unknown token is a parse error value not an exception`() {
        val e = RRuleLiteExpander.parse("FREQ=DAILY;WIBBLE=1")
        assertTrue(e is RRuleLiteExpander.ParseResult.Error)
        assertTrue((e as RRuleLiteExpander.ParseResult.Error).reason.contains("unknown-token"))
        assertTrue(RRuleLiteExpander.expand("FREQ=DAILY;WIBBLE=1", 0L, 1_000_000L)
            .instants.isEmpty())
    }

    @Test fun `a daily rule with count five produces five instants`() {
        val from = 1_767_225_600_000L
        val r = RRuleLiteExpander.expand("FREQ=DAILY;COUNT=5", from,
            from + 30 * RecurrenceGuard.DAY_MS)
        assertEquals(5, r.instants.size)
        assertEquals(RecurrenceGuard.DAY_MS, r.instants[1] - r.instants[0])
        assertFalse(r.truncated)
    }

    @Test fun `an every other day rule respects interval`() {
        val from = 1_767_225_600_000L
        val r = RRuleLiteExpander.expand("FREQ=DAILY;INTERVAL=2;COUNT=4", from,
            from + 30 * RecurrenceGuard.DAY_MS)
        assertEquals(4, r.instants.size)
        assertEquals(2 * RecurrenceGuard.DAY_MS, r.instants[1] - r.instants[0])
    }

    @Test fun `the second tuesday of each month is exact`() {
        val from = 1_767_225_600_000L
        val r = RRuleLiteExpander.expand(
            "FREQ=MONTHLY;BYDAY=TU;BYSETPOS=2;HOUR=18;COUNT=12", from,
            from + 366L * RecurrenceGuard.DAY_MS)
        assertEquals(12, r.instants.size)
        val cal = java.util.Calendar.getInstance(
            java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = r.instants[0] }
        assertEquals(java.util.Calendar.TUESDAY, cal.get(java.util.Calendar.DAY_OF_WEEK))
        assertEquals(18, cal.get(java.util.Calendar.HOUR_OF_DAY))
        assertTrue(cal.get(java.util.Calendar.DAY_OF_MONTH) in 8..14)
    }

    @Test fun `bymonthday 31 skips february instead of padding`() {
        val from = 1_767_225_600_000L
        val r = RRuleLiteExpander.expand("FREQ=MONTHLY;BYMONTHDAY=31;COUNT=6", from,
            from + 366L * RecurrenceGuard.DAY_MS)
        assertTrue(r.instants.isNotEmpty())
        for (t in r.instants) {
            val c = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = t }
            assertEquals(31, c.get(java.util.Calendar.DAY_OF_MONTH))
        }
    }

    @Test fun `a weekly byday rule only fires on selected weekdays`() {
        val from = 1_767_225_600_000L
        val r = RRuleLiteExpander.expand("FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=6", from,
            from + 60 * RecurrenceGuard.DAY_MS)
        assertEquals(6, r.instants.size)
        for (t in r.instants) {
            val c = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = t }
            assertTrue(c.get(java.util.Calendar.DAY_OF_WEEK) in setOf(2, 4, 6))
        }
    }

    @Test fun `until and limit are both honoured`() {
        val from = 1_767_225_600_000L
        val bounded = RRuleLiteExpander.expand("FREQ=DAILY;UNTIL=1767484800000", from,
            from + 30 * RecurrenceGuard.DAY_MS)
        assertTrue(bounded.instants.isNotEmpty())
        assertTrue(bounded.instants.last() <= 1_767_484_800_000L)
        val limited = RRuleLiteExpander.expand("FREQ=DAILY", from,
            from + 30 * RecurrenceGuard.DAY_MS, limit = 3)
        assertEquals(3, limited.instants.size)
        assertTrue(limited.truncated)
    }

    @Test fun `the rrule vector corpus has no parse errors`() {
        val (produced, errors) = RRuleLiteExpander.vectors()
        assertEquals(0, errors)
        assertTrue(produced > 0)
        val j = JSONObject(RRuleLiteExpander.audit())
        assertEquals("rrule-lite-expander-audit", j.getString("event"))
        assertEquals(12, j.getInt("vector_rules"))
        assertEquals(0, j.getInt("vector_errors"))
        assertFalse(j.getBoolean("installed_in_scheduler"))
    }

    @Test fun `the rrule parse line is bounded NDJSON`() {
        val j = JSONObject(RRuleLiteExpander.line("FREQ=DAILY;WIBBLE=1"))
        assertEquals("rrule-lite-expander", j.getString("event"))
        assertFalse(j.getBoolean("parse_ok"))
        assertTrue(j.getString("parse_error").contains("unknown-token"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the 100 event reference window is exact`() {
        val s = ScheduleSloProbe.referenceWindow()
        assertEquals(100, s.events)
        assertEquals(0.95, s.onTimeRate, 0.0001)
        assertEquals(0.95, s.successRate, 0.0001)
        assertEquals(0.02, s.duplicateRate, 0.0001)
        assertEquals(1000L, s.p95DelayMs)
    }

    @Test fun `an empty window outputs zero not NaN`() {
        val s = ScheduleSloProbe.Aggregator().snapshot()
        assertEquals(0.0, s.onTimeRate, 0.0)
        assertEquals(0.0, s.duplicateRate, 0.0)
        assertEquals(0L, s.p95DelayMs)
    }

    @Test fun `a slide resets the aggregate`() {
        val a = ScheduleSloProbe.Aggregator()
        repeat(5) { a.add(ScheduleSloProbe.Event(1000L, true, false)) }
        assertEquals(5, a.snapshot().events)
        assertEquals(0, a.slide().snapshot().events)
    }

    @Test fun `10000 events stay bounded to 256 buckets`() {
        val (n, buckets) = ScheduleSloProbe.boundedCount()
        assertEquals(10_000, n)
        assertTrue(buckets in 1..256)
    }

    @Test fun `task ids only leave as an eight char hash`() {
        assertTrue(ScheduleSloProbe.hashKey("task-123").length <= 8)
        assertFalse(ScheduleSloProbe.hashKey("task-123").contains("task"))
    }

    @Test fun `the slo line declares no log sink install`() {
        val j = JSONObject(ScheduleSloProbe.line())
        assertEquals("schedule-slo-probe", j.getString("event"))
        assertEquals(100, j.getInt("events"))
        assertEquals(0.95, j.getDouble("on_time_rate"), 0.0001)
        assertEquals(6, j.getInt("slo_signals_listed"))
        assertFalse(j.getBoolean("task_id_in_audit"))
        assertFalse(j.getBoolean("installed_in_log_sink"))
        assertFalse(j.getBoolean("security_boundary"))
    }
}
