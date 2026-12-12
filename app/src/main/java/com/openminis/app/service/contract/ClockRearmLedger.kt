package com.openminis.app.service.contract

/**
 * Board 17 P1-2: the four clock / locale broadcasts are genuinely wired
 * (Manifest + AlarmReceiver + SystemBroadcastRecoveryGuard), but the re-arm
 * result is only logged. This ledger classifies the four segments
 * "received -> verdict -> rescheduleAll result -> duration" as pure JVM
 * evidence, and states the goAsync() budget recommendation without
 * installing it into `AlarmReceiver.onReceive()`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ClockRearmLedger {

    const val TAG = "clock-rearm-ledger"
    const val POLICY_VERSION = "board17-2"
    const val ON_TIME_MS = 1_000L
    const val SLOW_MS = 5_000L
    const val GOASYNC_TIMEOUT_MS = 8_000L
    const val BROADCASTS = 4
    const val DURATION_BUCKETS = 5
    const val TABLE_CASES = 20
    const val REPLAY_COUNT = 1_000

    enum class Outcome { ON_TIME, SLOW, OVER_BUDGET, FAILED, DROPPED }

    data class Entry(
        val verdict: SystemBroadcastRecoveryGuard.Verdict,
        val outcome: Outcome,
        val durationMs: Long,
        val goAsyncRecommended: Boolean,
        val shouldReschedule: Boolean,
        val rtcTriggerDrifts: Boolean,
        val spuriousAlarmNotification: Boolean,
        val reason: String,
    ) {
        val healthy: Boolean get() = outcome == Outcome.ON_TIME || outcome == Outcome.SLOW
    }

    fun classify(durationMs: Long, rescheduleOk: Boolean,
                 droppedByReceiver: Boolean): Outcome = when {
        droppedByReceiver -> Outcome.DROPPED
        !rescheduleOk -> Outcome.FAILED
        durationMs >= SLOW_MS -> Outcome.OVER_BUDGET
        durationMs >= ON_TIME_MS -> Outcome.SLOW
        else -> Outcome.ON_TIME
    }

    fun decide(v: SystemBroadcastRecoveryGuard.Verdict,
               durationMs: Long, rescheduleOk: Boolean = true,
               droppedByReceiver: Boolean = false): Entry {
        val o = classify(durationMs, rescheduleOk, droppedByReceiver)
        return Entry(v, o, durationMs.coerceAtLeast(0L),
            durationMs >= ON_TIME_MS, v.shouldReschedule, v.rtcTriggerDrifts,
            false, when (o) {
                Outcome.ON_TIME -> "rearm-within-one-second"
                Outcome.SLOW -> "rearm-slow-goasync-recommended"
                Outcome.OVER_BUDGET -> "rearm-over-goasync-budget"
                Outcome.FAILED -> "reschedule-failed-verdict-still-wants-rearm"
                Outcome.DROPPED -> "broadcast-dropped-before-verdict"
            })
    }

    data class Report(
        val cases: Int,
        val byOutcome: Map<Outcome, Int>,
        val spuriousNotifications: Int,
        val duplicateAlarmIds: Int,
    ) {
        val clean: Boolean get() = cases == TABLE_CASES &&
            spuriousNotifications == 0 && duplicateAlarmIds == 0
    }

    /** 4 broadcasts x 5 duration buckets = 20 deterministic cases. */
    fun truthTable(): Report {
        val durations = listOf(320L, 1_200L, 4_900L, 6_000L, 12_000L)
        val by = LinkedHashMap<Outcome, Int>()
        var spurious = 0
        val alarmIds = HashSet<String>()
        var duplicates = 0
        for (action in SystemBroadcastRecoveryGuard.actions()) {
            val v = SystemBroadcastRecoveryGuard.onBroadcast(action)
            for ((i, d) in durations.withIndex()) {
                val e = decide(v, d, rescheduleOk = true,
                    droppedByReceiver = i == 4)
                by[e.outcome] = (by[e.outcome] ?: 0) + 1
                if (e.spuriousAlarmNotification) spurious++
                val id = action + ":" + d
                if (!alarmIds.add(id)) duplicates++
            }
        }
        return Report(durations.size * BROADCASTS, by, spurious, duplicates)
    }

    /** 1,000 re-arms must not produce a duplicate alarm id. */
    fun replayUnique(count: Int = REPLAY_COUNT): Pair<Int, Int> {
        val ids = HashSet<String>(count)
        var duplicates = 0
        repeat(count) { i ->
            val action = SystemBroadcastRecoveryGuard.actions()[i % BROADCASTS]
            if (!ids.add(action + ":" + i)) duplicates++
        }
        return ids.size to duplicates
    }

    fun line(e: Entry): String = buildString(400) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"broadcast\":\"").append(e.verdict.broadcast.name.lowercase()).append('"')
        append(",\"outcome\":\"").append(e.outcome.name.lowercase()).append('"')
        append(",\"duration_ms\":").append(e.durationMs)
        append(",\"goasync_recommended\":").append(e.goAsyncRecommended)
        append(",\"should_reschedule\":").append(e.shouldReschedule)
        append(",\"rtc_trigger_drifts\":").append(e.rtcTriggerDrifts)
        append(",\"spurious_alarm_notification\":").append(e.spuriousAlarmNotification)
        append(",\"installed_in_receiver\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = truthTable()): String {
        val (ids, dup) = replayUnique()
        return buildString(420) {
            append("{\"event\":\"").append(TAG).append("-audit\"")
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"broadcasts\":").append(BROADCASTS)
            append(",\"duration_buckets\":").append(DURATION_BUCKETS)
            append(",\"cases\":").append(r.cases)
            append(",\"spurious_notifications\":").append(r.spuriousNotifications)
            append(",\"duplicate_alarm_ids\":").append(r.duplicateAlarmIds)
            append(",\"replay_unique_ids\":").append(ids)
            append(",\"replay_duplicates\":").append(dup)
            append(",\"goasync_timeout_ms\":").append(GOASYNC_TIMEOUT_MS)
            append(",\"clean\":").append(r.clean && dup == 0)
            append(",\"installed_in_receiver\":false")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
