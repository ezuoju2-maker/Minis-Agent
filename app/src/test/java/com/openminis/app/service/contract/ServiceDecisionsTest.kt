package com.openminis.app.service.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceDecisionsTest {

    private val I = ServiceTestInventory
    private val S = FgsNotificationSafetyPolicy
    private val L = FgsStartDecisionLedger
    private val C = ClockRearmLedger
    private val R = NotificationChannelRegistry
    private val H = HandoffExecutionPlan
    private val K = ServiceContractCalibration

    @Test fun `a shipped constant that cannot be reproduced is a drift`() {
        val r = I.verify(342, 308)
        assertEquals(ServiceTestInventory.Verdict.DRIFT, r.verdict)
        assertEquals(34, r.delta)
        assertTrue(r.drift)
        assertEquals("audit-constant-not-reproducible", r.reason)
    }

    @Test fun `a reproducible constant matches`() {
        val r = I.verify(308, 308)
        assertEquals(ServiceTestInventory.Verdict.MATCH, r.verdict)
        assertEquals(0, r.delta)
        assertFalse(r.drift)
    }

    @Test fun `an incomplete manifest is unverifiable`() {
        assertEquals(ServiceTestInventory.Verdict.UNVERIFIABLE,
            I.verify(342, 308, manifestComplete = false).verdict)
        assertEquals(ServiceTestInventory.Verdict.UNVERIFIABLE, I.verify(342, -1).verdict)
    }

    @Test fun `the adopted scope is service plus notification`() {
        assertEquals(308, I.expectedServiceTests())
        assertEquals(290, I.SERVICE_ONLY_TESTS)
        assertEquals(337, I.WITH_USERASK_CONFIG_TESTS)
        assertEquals(101, I.CONTRACT_TESTS)
        assertEquals(10_588, I.FULL_SUITE_TESTS)
    }

    @Test fun `the offline manifest reproduces 308`() {
        assertEquals(308, I.manifestTotal())
        assertEquals(5, I.MANIFEST.size)
    }

    @Test fun `the shipped drift is 34`() {
        val r = I.shippedDrift()
        assertTrue(r.drift)
        assertEquals(34, r.delta)
        assertEquals(34, I.DRIFT_DELTA)
    }

    @Test fun `the inventory line keeps the shipped contract untouched`() {
        val line = I.line()
        val j = JSONObject(line)
        assertEquals("service-test-inventory", j.getString("event"))
        assertEquals("board17-2", j.getString("policy_version"))
        assertEquals("drift", j.getString("verdict"))
        assertEquals(342, j.getInt("shipped_constant"))
        assertEquals(308, j.getInt("adopted_scope_tests"))
        assertEquals(34, j.getInt("delta"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertFalse(j.getBoolean("installed_in_build"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("\n"))
        assertTrue(line.length <= 420)
    }

    @Test fun `the inventory audit is parseable NDJSON`() {
        val j = JSONObject(I.audit())
        assertEquals("service-test-inventory-audit", j.getString("event"))
        assertEquals(5, j.getInt("manifest_entries"))
        assertEquals(308, j.getInt("manifest_service_notification_total"))
        assertEquals(34, j.getInt("delta"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `a blocked capability is never posted`() {
        val d = S.postDecision(NotificationCapabilityGuard.Risk.BLOCKED,
            "agent_session", true, true)
        assertEquals(FgsNotificationSafetyPolicy.Action.SKIP_BLOCKED, d.action)
        assertFalse(d.post)
        assertEquals("post-blocked-by-permission-or-channel", d.reason)
    }

    @Test fun `degraded with user content posts a private placeholder only`() {
        val d = S.postDecision(NotificationCapabilityGuard.Risk.DEGRADED,
            "user_ask", true, false)
        assertEquals(FgsNotificationSafetyPolicy.Action.POST_PRIVATE_ONLY, d.action)
        assertEquals("private", d.visibility)
        assertTrue(d.post)
        assertEquals("degraded-post-placeholder-only", d.reason)
    }

    @Test fun `a ready fgs notification is ongoing`() {
        val d = S.postDecision(NotificationCapabilityGuard.Risk.READY,
            "agent_session", false, true)
        assertEquals(FgsNotificationSafetyPolicy.Action.POST, d.action)
        assertTrue(d.ongoing)
        assertEquals("public", d.visibility)
    }

    @Test fun `an unknown channel degrades instead of silently failing`() {
        val d = S.postDecision(NotificationCapabilityGuard.Risk.READY,
            "not_registered", false, false)
        assertEquals(FgsNotificationSafetyPolicy.Action.SKIP_DEGRADED, d.action)
        assertEquals("unknown", d.channelId)
        assertEquals("unknown-channel", d.reason)
    }

    @Test fun `unknown risk degrades`() {
        assertEquals(FgsNotificationSafetyPolicy.Action.SKIP_DEGRADED,
            S.postDecision(NotificationCapabilityGuard.Risk.UNKNOWN,
                "general", false, false).action)
    }

    @Test fun `the 32 case truth table has no content leaks`() {
        val t = S.truthTable()
        assertEquals(8, t.notifiers)
        assertEquals(4, t.riskStates)
        assertEquals(32, t.cases)
        assertEquals(0, t.leaks)
        assertEquals(0, t.unknownChannels)
        assertTrue(t.clean)
    }

    @Test fun `the safety line carries no user content`() {
        val line = S.line(S.postDecision(NotificationCapabilityGuard.Risk.DEGRADED,
            "user_ask", true, false))
        val j = JSONObject(line)
        assertEquals("fgs-notification-safety-policy", j.getString("event"))
        assertEquals("post_private_only", j.getString("action"))
        assertFalse(j.getBoolean("content_in_audit"))
        assertFalse(j.getBoolean("installed_in_notifiers"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("sessionId"))
        assertFalse(line.contains("prompt"))
        assertTrue(line.length <= 360)
    }

    @Test fun `the safety audit declares no notifier install`() {
        val j = JSONObject(S.audit())
        assertEquals("fgs-notification-safety-policy-audit", j.getString("event"))
        assertEquals(32, j.getInt("cases"))
        assertEquals(8, j.getInt("channels"))
        assertTrue(j.getBoolean("clean"))
        assertFalse(j.getBoolean("installed_in_notifiers"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `300 records stay bounded to 256`() {
        val r = L.newRing()
        val p = ForegroundServiceStartPolicy
        repeat(300) { i -> r.record(p.evaluate(appVisible = true), 1_000L + i, i) }
        assertEquals(256, r.size())
        assertEquals(256, r.stats().attempts)
    }

    @Test fun `a repeated startId is dropped`() {
        val r = L.newRing()
        val d = ForegroundServiceStartPolicy.evaluate(appVisible = true)
        assertTrue(r.record(d, 1L, 7))
        assertFalse(r.record(d, 2L, 7))
        assertEquals(1, r.stats().attempts)
    }

    @Test fun `a platform refusal records deferred not allowed`() {
        val r = L.newRing()
        val d = ForegroundServiceStartPolicy.evaluate(appVisible = true)
        r.record(d, 1L, 1, refusedByPlatform = true)
        val s = r.stats()
        assertEquals(1, s.deferred)
        assertEquals(0, s.allowed)
        assertEquals(1, s.refusedByPlatform)
    }

    @Test fun `a missing type is recorded as blocked`() {
        val r = L.newRing()
        val d = ForegroundServiceStartPolicy.evaluate(
            typeDeclaredInManifest = false)
        assertFalse(d.shouldAttemptStart)
        r.record(d, 1L, 1)
        assertEquals(1, r.stats().blockedByType)
    }

    @Test fun `the 12 event reference window is exact`() {
        val s = L.referenceWindow()
        assertEquals(12, s.attempts)
        assertEquals(10, s.deferred)
        assertEquals(2, s.allowed)
        assertEquals(10, s.refusedByPlatform)
        assertEquals(0.833, s.deferRatio, 0.001)
        assertEquals(60_000L, s.windowMs)
    }

    @Test fun `concurrent records stay bounded and non negative`() {
        val r = L.newRing()
        val d = ForegroundServiceStartPolicy.evaluate(appVisible = true)
        val threads = (0 until 8).map { t ->
            Thread { repeat(1000) { i -> r.record(d, i.toLong(), t * 1000 + i) } }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        val s = r.stats()
        assertEquals(256, r.size())
        assertTrue(s.attempts >= 0 && s.attempts <= 256)
        assertTrue(s.deferred >= 0)
        assertTrue(s.allowed >= 0)
    }

    @Test fun `the start stat line is bounded NDJSON`() {
        val line = L.line(L.referenceWindow())
        val j = JSONObject(line)
        assertEquals("fgs-start-decision-ledger-stat", j.getString("event"))
        assertEquals(12, j.getInt("attempts"))
        assertEquals(0.833, j.getDouble("defer_ratio"), 0.001)
        assertFalse(j.getBoolean("session_id_in_audit"))
        assertFalse(j.getBoolean("installed_in_service"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(line.length <= 360)
    }

    @Test fun `the ledger audit declares no service install`() {
        val j = JSONObject(L.audit())
        assertEquals("fgs-start-decision-ledger-audit", j.getString("event"))
        assertEquals(256, j.getInt("ring_capacity"))
        assertEquals(12, j.getInt("reference_attempts"))
        assertEquals(10, j.getInt("reference_deferred"))
        assertFalse(j.getBoolean("installed_in_service"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `duration classification has five buckets`() {
        assertEquals(ClockRearmLedger.Outcome.ON_TIME, C.classify(320L, true, false))
        assertEquals(ClockRearmLedger.Outcome.SLOW, C.classify(1_200L, true, false))
        assertEquals(ClockRearmLedger.Outcome.OVER_BUDGET, C.classify(6_000L, true, false))
        assertEquals(ClockRearmLedger.Outcome.FAILED, C.classify(320L, false, false))
        assertEquals(ClockRearmLedger.Outcome.DROPPED, C.classify(320L, true, true))
    }

    @Test fun `a time set rearm within one second is on time`() {
        val v = SystemBroadcastRecoveryGuard.onBroadcast(
            SystemBroadcastRecoveryGuard.ACTION_TIME_SET)
        val e = C.decide(v, 320L)
        assertEquals(ClockRearmLedger.Outcome.ON_TIME, e.outcome)
        assertTrue(e.shouldReschedule)
        assertTrue(e.rtcTriggerDrifts)
        assertFalse(e.goAsyncRecommended)
        assertTrue(e.healthy)
    }

    @Test fun `a six second rearm exceeds the goAsync budget`() {
        val v = SystemBroadcastRecoveryGuard.onBroadcast(
            SystemBroadcastRecoveryGuard.ACTION_TIMEZONE_CHANGED)
        val e = C.decide(v, 6_000L)
        assertEquals(ClockRearmLedger.Outcome.OVER_BUDGET, e.outcome)
        assertTrue(e.goAsyncRecommended)
        assertFalse(e.spuriousAlarmNotification)
    }

    @Test fun `a failed reschedule still keeps the rearm verdict`() {
        val v = SystemBroadcastRecoveryGuard.onBroadcast(
            SystemBroadcastRecoveryGuard.ACTION_DATE_CHANGED)
        val e = C.decide(v, 320L, rescheduleOk = false)
        assertEquals(ClockRearmLedger.Outcome.FAILED, e.outcome)
        assertTrue(e.shouldReschedule)
        assertTrue(e.verdict.mustReturnEarly)
    }

    @Test fun `a locale change does not drift rtc triggers`() {
        val v = SystemBroadcastRecoveryGuard.onBroadcast(
            SystemBroadcastRecoveryGuard.ACTION_LOCALE_CHANGED)
        assertFalse(v.rtcTriggerDrifts)
        assertFalse(C.decide(v, 320L).rtcTriggerDrifts)
    }

    @Test fun `the 20 case rearm table is clean`() {
        val r = C.truthTable()
        assertEquals(20, r.cases)
        assertEquals(4, r.byOutcome[ClockRearmLedger.Outcome.ON_TIME])
        assertEquals(8, r.byOutcome[ClockRearmLedger.Outcome.SLOW])
        assertEquals(4, r.byOutcome[ClockRearmLedger.Outcome.OVER_BUDGET])
        assertEquals(4, r.byOutcome[ClockRearmLedger.Outcome.DROPPED])
        assertEquals(0, r.spuriousNotifications)
        assertEquals(0, r.duplicateAlarmIds)
        assertTrue(r.clean)
    }

    @Test fun `a thousand rearms produce no duplicate alarm ids`() {
        val (ids, dup) = C.replayUnique()
        assertEquals(1000, ids)
        assertEquals(0, dup)
    }

    @Test fun `the rearm line and audit are bounded NDJSON`() {
        val v = SystemBroadcastRecoveryGuard.onBroadcast(
            SystemBroadcastRecoveryGuard.ACTION_TIME_SET)
        val line = C.line(C.decide(v, 320L))
        val j = JSONObject(line)
        assertEquals("clock-rearm-ledger", j.getString("event"))
        assertEquals("on_time", j.getString("outcome"))
        assertFalse(j.getBoolean("installed_in_receiver"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(line.length <= 400)
        val a = JSONObject(C.audit())
        assertEquals(20, a.getInt("cases"))
        assertEquals(1000, a.getInt("replay_unique_ids"))
        assertEquals(0, a.getInt("replay_duplicates"))
        assertEquals(8000L, a.getLong("goasync_timeout_ms"))
        assertTrue(a.getBoolean("clean"))
        assertFalse(a.getBoolean("installed_in_receiver"))
        assertFalse(a.getBoolean("security_boundary"))
    }

    @Test fun `the channel registry has 12 unique ids`() {
        assertEquals(12, R.CHANNELS.size)
        assertTrue(R.idsUnique())
        assertEquals(12, R.CREATE_CALL_SITES)
        assertTrue(R.fgsOwnedChannels().contains(R.DATA_SYNC_CHANNEL))
    }

    @Test fun `an empty device creates every registered channel`() {
        val p = R.plan(emptyMap())
        assertEquals(12, p.creates)
        assertEquals(0, p.keeps)
        assertEquals(0, p.downgrades)
        assertTrue(p.clean)
    }

    @Test fun `importance cannot be lowered in code`() {
        val p = R.plan(mapOf("agent_session" to 5))
        assertEquals(1, p.downgrades)
        assertEquals(1, p.settingsRoutes)
        assertTrue(p.items.any {
            it.action == NotificationChannelRegistry.Action.CANNOT_DOWNGRADE_IMPORTANCE && it.settingsRoute })
    }

    @Test fun `an obsolete channel is deleted once`() {
        val p = R.plan(mapOf("legacy_channel" to 3))
        assertEquals(1, p.deletes)
        assertEquals(1, p.items.count { it.channelId == "legacy_channel" })
    }

    @Test fun `the registry line and audit are parseable`() {
        val j = JSONObject(R.line())
        assertEquals("notification-channel-registry", j.getString("event"))
        assertEquals(12, j.getInt("registered"))
        assertTrue(j.getBoolean("ids_unique"))
        assertFalse(j.getBoolean("installed_in_app"))
        assertFalse(j.getBoolean("security_boundary"))
        val a = JSONObject(R.audit())
        assertEquals(12, a.getInt("registered"))
        assertEquals(1, a.getInt("reference_downgrades"))
        assertEquals(1, a.getInt("reference_deletes"))
        assertEquals(1, a.getInt("reference_settings_routes"))
        assertFalse(a.getBoolean("installed_in_app"))
        assertFalse(a.getBoolean("security_boundary"))
    }

    @Test fun `a live handoff stays inside the fgs`() {
        val p = H.plan("h1", 3_000L, fgsAlive = true, workEnqueued = false)
        assertEquals(HandoffExecutionPlan.Owner.FGS, p.owner)
        assertEquals(HandoffExecutionPlan.Action.CONTINUE_FGS, p.action)
        assertFalse(p.enqueue)
    }

    @Test fun `a short task after fgs refusal uses an expedited worker`() {
        val p = H.plan("h2", 8_000L, fgsAlive = false, workEnqueued = false,
            taskDurationMs = 3 * 60_000L)
        assertEquals(HandoffExecutionPlan.Owner.WORKER, p.owner)
        assertEquals(HandoffExecutionPlan.Action.ENQUEUE_ONETIME, p.action)
        assertTrue(p.expedited)
        assertFalse(p.foregroundWorker)
    }

    @Test fun `a long task needs a foreground worker`() {
        val p = H.plan("h3", 8_000L, fgsAlive = false, workEnqueued = false,
            taskDurationMs = 40 * 60_000L)
        assertEquals(HandoffExecutionPlan.Action.ENQUEUE_ONETIME, p.action)
        assertFalse(p.expedited)
        assertTrue(p.foregroundWorker)
    }

    @Test fun `a low dataSync budget defers to board 16 rearm`() {
        val p = H.plan("h4", 8_000L, fgsAlive = false, workEnqueued = false,
            dataSyncBudgetLeftMs = 4 * 60_000L)
        assertEquals(HandoffExecutionPlan.Action.DEFER_TO_ALARM, p.action)
        assertEquals(HandoffExecutionPlan.Owner.NONE, p.owner)
    }

    @Test fun `the same handoff is idempotent`() {
        val a = H.plan("h5", 8_000L, false, false, 60_000L)
        val b = H.plan("h5", 8_000L, false, false, 60_000L)
        assertEquals(a, b)
    }

    @Test fun `a thousand plans never create a double owner`() {
        val r = H.fuzz()
        assertEquals(1000, r.cases)
        assertEquals(0, r.doubleOwners)
        assertEquals(0, r.periodicUnder15Min)
        assertEquals(0, r.fgsUsedAsTimer)
        assertTrue(r.clean)
    }

    @Test fun `the handoff line declares no WorkManager dependency`() {
        val p = H.plan("h6", 8_000L, false, false, 60_000L)
        val j = JSONObject(H.line(p))
        assertEquals("handoff-execution-plan", j.getString("event"))
        assertEquals("worker", j.getString("owner"))
        assertFalse(j.getBoolean("workmanager_dependency"))
        assertFalse(j.getBoolean("installed_in_runtime"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.toString().length <= 400)
        val a = JSONObject(H.audit())
        assertEquals(1000, a.getInt("fuzz_cases"))
        assertTrue(a.getBoolean("clean"))
        assertFalse(a.getBoolean("workmanager_dependency"))
        assertFalse(a.getBoolean("security_boundary"))
    }

    @Test fun `the four calibrations cover all states`() {
        assertEquals(4, K.ROWS.size)
        assertEquals(1, K.ROWS.count {
            it.state == ServiceContractCalibration.State.STALE_CONSTANT })
        assertEquals(1, K.ROWS.count {
            it.state == ServiceContractCalibration.State.REPEATED_STALE_CONSTANT })
        assertEquals(1, K.ROWS.count {
            it.state == ServiceContractCalibration.State.DOC_DRIFT })
        assertEquals(1, K.ROWS.count {
            it.state == ServiceContractCalibration.State.RESIDUAL_OMISSION })
    }

    @Test fun `the shipped 26 row contract is self consistent`() {
        assertTrue(K.contractSelfConsistent())
        assertEquals("board17-1", ForegroundServiceSurfaceContract.POLICY_VERSION)
        assertEquals(26, ForegroundServiceSurfaceContract.Gap.values().size)
        assertEquals(26, ForegroundServiceSurfaceContract.GAPS.size)
        assertEquals(48, ForegroundServiceSurfaceContract.requiredGates().size)
        assertEquals(342, ForegroundServiceSurfaceContract.EXISTING_SERVICE_TESTS)
    }

    @Test fun `the stale constant guard is false until the prose is fixed`() {
        assertFalse(K.staleConstantGuard())
    }

    @Test fun `the calibration line keeps the shipped version`() {
        val j = JSONObject(K.line())
        assertEquals("service-contract-calibration", j.getString("event"))
        assertEquals("board17-1", j.getString("shipped_policy"))
        assertEquals(4, j.getInt("calibrations"))
        assertEquals(26, j.getInt("gaps_rows"))
        assertEquals(48, j.getInt("required_gates"))
        assertTrue(j.getBoolean("contract_self_consistent"))
        assertTrue(j.getBoolean("test_constant_stale"))
        assertEquals(34, j.getInt("drift_delta"))
        assertFalse(j.getBoolean("stale_constant_guard"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertFalse(j.getBoolean("shipped_version_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }
}
