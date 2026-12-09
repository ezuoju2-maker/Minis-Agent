package com.openminis.app.scheduled.contract

/**
 * Machine-readable capability contract for the SCHEDULED-TASK surface
 * (user-sequence board 16 / board16-1).
 *
 * Boards 08..15 declared 17 / 18 / 19 / 20 / 21 / 22 / 23 / 24 capabilities
 * (9..16 PROVIDED, 2 PARTIAL, 6 ABSENT). Board 16 declares **25
 * (17/2/6)** — one more PROVIDED row. `requiredGates()` grows from 46 to
 * **47**.
 *
 * SCOPE LINE: board 17 is "background services and notifications", which owns
 * `AgentForegroundService`, notification channels, `POST_NOTIFICATIONS` and
 * FGS start restrictions. Board 16 is "scheduled tasks" and owns WHEN a task
 * is armed, how its permission is recovered, what recurrence grammar it can
 * express, and what happens after a fire succeeds or fails. Board 16 touches
 * `AlarmReceiver` and one manifest receiver entry; it does NOT redefine the
 * notification stack (that is board 17's work) and does not remove any of it.
 *
 * Numbering note: `docs/` has no `board 16` label at all (0 hits), so this
 * board adds no new collision — same as boards 14 and 15. The historical ones
 * remain and are NOT renamed: `docs/roadmap.md` + `docs/sandbox-execution.md`
 * use `board 13` for sandbox runtime audit, `docs/mcp.md` + `docs/security.md`
 * use `board 12` for MCP isolation, `docs/security.md` has four `(board 04)`
 * sections, `docs/i18n.md` uses board 15 for language behaviour, and the
 * remote `main` commit message itself says `(board 13)`.
 *
 * The 2 PARTIAL rows are exactly the two directions board 16 improves:
 *  - **Exact-alarm permission recovery** is the ONE real behavioural change:
 *    `AndroidManifest.xml` now declares
 *    `android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` on
 *    `offload/AlarmReceiver`, and `AlarmReceiver.onReceive()` re-reads
 *    `canScheduleExactAlarms()` then calls `ScheduledTaskManager.rescheduleAll()`.
 *    Before this board a task degraded to `setAndAllowWhileIdle` stayed
 *    inexact forever after the user granted the permission. Still absent:
 *    revocation sends NO broadcast at all, so silent revocation is only
 *    recovered on the next cold start / package update / manual re-arm.
 *  - **Persistence and clock handling** has a real self-built spine
 *    (`ScheduledTaskStore`, BOOT_COMPLETED + MY_PACKAGE_REPLACED receiver,
 *    `rescheduleAll()`, `goAsync()` handoff) but no explicit IANA timezone,
 *    no `ACTION_TIME_SET` re-arm, and no unified WorkManager-style durable
 *    scheduler.
 *
 * The 6 ABSENT rows are repo-wide zero hits or documented limitations,
 * verified with `git grep` against HEAD (kt / xml / gradle, comments and
 * string literals excluded).
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object ScheduledTaskSurfaceContract {

    const val TAG = "scheduled-task-surface"
    const val POLICY_VERSION = "board16-1"
    const val TRIGGER_KINDS = 4
    const val REPEAT_MODES = 4
    const val TARGET_MODES = 4
    const val EXISTING_SCHEDULED_TESTS = 145
    const val MAX_RUN_HISTORY = 50
    const val PROVIDED_COUNT = 17
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        EXACT_ALARM_PERMISSION_DECLARATION,
        CAN_SCHEDULE_EXACT_CHECK,
        INEXACT_FALLBACK_PATH,
        SECURITY_EXCEPTION_FALLBACK,
        BOOT_AND_PACKAGE_REPLACED_RECOVERY,
        RESCHEDULE_ALL,
        PENDING_INTENT_IMMUTABLE,
        TRIGGER_AND_REPEAT_MODEL,
        RUN_NOW_CLAIM_IDEMPOTENCY,
        EARLY_SLACK_AND_SLOT_GUARD,
        ON_COMPLETION_TRIGGERS,
        RUN_HISTORY_BOUND,
        TARGET_MODE_DELIVERY,
        NOTIFICATION_CHANNEL_AND_POST_GUARD,
        BATTERY_OPTIMIZATION_GUIDANCE,
        SETTINGS_GUIDANCE_UI,
        ACCUMULATED_BOARD15_CONTRACT,
        EXACT_ALARM_PERMISSION_RECOVERY,
        SCHEDULE_PERSISTENCE_AND_CLOCK,
        STANDARD_RECURRENCE_GRAMMAR,
        EXPLICIT_TIMEZONE_AND_DST,
        CLOCK_CHANGE_REARM,
        FAILURE_RETRY_POLICY,
        MISFIRE_AND_RUN_TELEMETRY,
        UNIFIED_PERSISTENT_SCHEDULER,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.EXACT_ALARM_PERMISSION_DECLARATION, Status.PROVIDED,
            "AndroidManifest.xml:14 declares android.permission.SCHEDULE_EXACT_ALARM, alongside RECEIVE_BOOT_COMPLETED, POST_NOTIFICATIONS, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, WAKE_LOCK and FOREGROUND_SERVICE_SPECIAL_USE / DATA_SYNC. USE_EXACT_ALARM is deliberately NOT declared — Google Play restricts it to alarm/timer/calendar apps [citation:1][citation:9][citation:19]"),
        GapFact(Gap.CAN_SCHEDULE_EXACT_CHECK, Status.PROVIDED,
            "scheduled/ScheduledTaskManager.registerAlarm() calls canScheduleExactAlarms() on API 31+ before arming; sandbox/offload/NotificationOffloadHandler.kt:330 and ui/scheduled/ScheduledTasksScreen.kt:117 do the same. This is exactly the official pre-flight check, rather than a try/catch guess [citation:1][citation:11][citation:33]"),
        GapFact(Gap.INEXACT_FALLBACK_PATH, Status.PROVIDED,
            "registerAlarm() degrades to alarmManager.setAndAllowWhileIdle(RTC_WAKEUP, triggerAt, pi) when the permission is missing and logs that the user can allow exact alarms in system settings; official guidance names setAndAllowWhileIdle / setWindow as the graceful degradation [citation:19][citation:21][citation:33]"),
        GapFact(Gap.SECURITY_EXCEPTION_FALLBACK, Status.PROVIDED,
            "registerAlarm() wraps setExactAndAllowWhileIdle in try/catch(SecurityException) and retries the inexact path, then logs a second failure if that also throws — the exact-alarm APIs throw SecurityException without the permission [citation:1][citation:11]"),
        GapFact(Gap.BOOT_AND_PACKAGE_REPLACED_RECOVERY, Status.PROVIDED,
            "AndroidManifest.xml:315-322 registers offload/AlarmReceiver for BOOT_COMPLETED and MY_PACKAGE_REPLACED; MinisApp.kt:199 also calls ScheduledTaskManager.rescheduleAll() on cold start. Alarms are cleared on reboot, so a persisted store plus a BOOT_COMPLETED re-register is the canonical shape [citation:5][citation:15]"),
        GapFact(Gap.RESCHEDULE_ALL, Status.PROVIDED,
            "ScheduledTaskManager.rescheduleAll() re-registers every enabled task, re-arms ON_COMPLETION listening via ScheduledCompletionTriggers.ensureListening(), and counts the result; it is called from MinisApp, AlarmReceiver and now the permission-state branch"),
        GapFact(Gap.PENDING_INTENT_IMMUTABLE, Status.PROVIDED,
            "buildPendingIntent() uses a stable requestCode (taskId.hashCode() and 0x7FFFFFFF) plus FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE, and puts EXTRA_TRIGGER_AT on the intent; cancelAlarm() cancels both the AlarmManager alarm and the PendingIntent — the correct identity for an exact-alarm re-arm [citation:31]"),
        GapFact(Gap.TRIGGER_AND_REPEAT_MODEL, Status.PROVIDED,
            "scheduled/ScheduledTask.kt declares 4 ScheduledTriggerKind (CALENDAR / AFTER / INTERVAL / ON_COMPLETION) and 4 ScheduledRepeatMode (ONCE / DAILY / WEEKDAYS / CUSTOM), plus customDays, anchorMs, delaySec, intervalSec, maxFires, startDateMs, endDateMs and triggeredCount; nextTriggerMs() handles all of them with a bounded 8-day safety walk"),
        GapFact(Gap.RUN_NOW_CLAIM_IDEMPOTENCY, Status.PROVIDED,
            "claimOneShotFire() atomically flips triggeredCount to 1 and disables a one-shot; claimRunNow() rejects a run whose pendingRunKey (run:<count> / slot:<ms>) no longer matches and refuses while isRunning; ScheduledRunNowClaimTest pins it. Idempotency is the first principle of reliable scheduling [citation:8][citation:18]"),
        GapFact(Gap.EARLY_SLACK_AND_SLOT_GUARD, Status.PROVIDED,
            "ALARM_EARLY_SLACK_MS = 5_000 tolerates an early delivery, RUN_NOW_LATE_WINDOW_MS = 30 min bounds calendarSlotTakenByRunNow(), and relativeAlarmDue() refuses a stale relative fire. ScheduledHoldAcrossFiresTest, ScheduledCountdownLeadTest and ScheduledFireLoopExemptTest pin these boundaries"),
        GapFact(Gap.ON_COMPLETION_TRIGGERS, Status.PROVIDED,
            "ScheduledCompletionTriggers, ScheduledTask.RESULT_PLACEHOLDER = {{result}}, ScheduledWait, ScheduledSessionHold and ScheduledTargetDelivery own completion-based chaining, wait states and result interpolation; ScheduledTriggersTest covers it"),
        GapFact(Gap.RUN_HISTORY_BOUND, Status.PROVIDED,
            "markFired() prepends a ScheduledRun to runHistory and takes ScheduledTask.MAX_RUN_HISTORY = 50, so a long-running daily task cannot grow the JSON store without bound; fireCount tracks total fires across the bound"),
        GapFact(Gap.TARGET_MODE_DELIVERY, Status.PROVIDED,
            "ScheduledTargetMode has 4 encoded forms — NEW_SESSION, APPEND_TO:<sid>, RERUN:<sid>:<mid>, CHILD_OF:<sid> — with encode()/decode() round-tripping; ScheduledTargetDeliveryTest and ScheduledTargetModeTest pin the wiring"),
        GapFact(Gap.NOTIFICATION_CHANNEL_AND_POST_GUARD, Status.PROVIDED,
            "notification/ScheduledRunNotification.kt, offload/ScheduledNotificationReceiver.kt:59 and offload/ScheduledNotificationStore.kt handle the scheduled-run notification and explicitly guard POST_NOTIFICATIONS; ScheduledTaskManager removes an obsolete channel id once per process [citation:6][citation:16]"),
        GapFact(Gap.BATTERY_OPTIMIZATION_GUIDANCE, Status.PROVIDED,
            "power/PowerOptimizationManager.kt, diagnostics/EnvironmentProbe.kt:36 and ui/settings/BackgroundSettingsScreen.kt expose isIgnoringBatteryOptimizations() and the ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS route. Doze defers standard alarms, so an opt-out path matters [citation:3][citation:13][citation:23]"),
        GapFact(Gap.SETTINGS_GUIDANCE_UI, Status.PROVIDED,
            "ui/scheduled/ScheduledTasksScreen.kt:129 launches Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM with a package Uri and re-reads canScheduleExactAlarms() in LaunchedEffect; official special-permission flow asks the user in settings and re-checks in onResume [citation:32]"),
        GapFact(Gap.ACCUMULATED_BOARD15_CONTRACT, Status.PROVIDED,
            "i18n/contract/LanguageSurfaceContract.kt still declares 24 capabilities (16 PROVIDED / 2 PARTIAL / 6 ABSENT) with 46 requiredGates(); boards 08-14 contracts keep their 17..23 counts and policy_version strings; ChatViewModel still emits all eight contract lines on the send path"),

        GapFact(Gap.EXACT_ALARM_PERMISSION_RECOVERY, Status.PARTIAL,
            "board 16 adds ExactAlarmPermissionGuard and REALLY wires it: AndroidManifest.xml now declares `android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` on offload/AlarmReceiver (the platform value, API 31+, delivered to manifest receivers as a foreground broadcast [citation:34][citation:35]), and AlarmReceiver.onReceive() re-reads canScheduleExactAlarms() then calls ScheduledTaskManager.rescheduleAll() under the guard verdict. This closes the real dead path where a task degraded to setAndAllowWhileIdle stayed inexact forever after the user granted the permission",
            residual = "revocation sends NO broadcast — the platform simply deletes every alarm scheduled with setExact* / setAlarmClock, so silent revocation is only recovered on the next cold start, package update, user re-grant or manual re-arm [citation:34]. The UI only re-checks in LaunchedEffect(Unit), i.e. when the screen is opened, not on a live permission-state callback. setAlarmClock() — which the system never defers even in Doze — is 0 hits [citation:3][citation:13][citation:21]",
            mitigation = "ExactAlarmPermissionGuard.onBroadcast() forces a FRESH canScheduleExactAlarms() read because the permission may be revoked again by delivery time [citation:34], and onRevocationDetected() names the silent state explicitly. The broadcast is also one of the few background FGS-start exemptions [citation:6][citation:16]"),
        GapFact(Gap.SCHEDULE_PERSISTENCE_AND_CLOCK, Status.PARTIAL,
            "the self-built spine is real: ScheduledTaskStore persists JSONObject tasks, BOOT_COMPLETED + MY_PACKAGE_REPLACED + MinisApp cold start all call rescheduleAll(), ScheduledTaskAlarmReceiver uses goAsync() with an 8 s withTimeout and ScheduledSessionHold.beginRun/endRun to prevent re-entrant fires, and 145 existing @Test methods cover the scheduled package",
            residual = "there is NO explicit IANA timezone on ScheduledTask and nextTriggerMs() uses Calendar.getInstance() with the device default zone, so a 09:00 task created in Tokyo silently becomes 09:00 in New York after travel [citation:4][citation:14]. ACTION_TIME_SET / TIME_CHANGED / DATE_CHANGED are 0 hits, so a manual wall-clock jump drifts already-armed RTC_WAKEUP absolute triggers. The only TIMEZONE_CHANGED listener (MinisApp.kt:537) forwards to ExecutionCoordinator.broadcastTimezoneChange() for the SANDBOX, never re-arming the app's own alarms",
            mitigation = "RecurrenceGuard.inspect() names FOLLOWS_DEVICE / CLOCK_CHANGED risks and RecurrenceGuard.clockChangeActions() lists the three unhandled actions, so the drift is an assertable verdict instead of a silent surprise"),

        GapFact(Gap.STANDARD_RECURRENCE_GRAMMAR, Status.ABSENT,
            "0 hits for CRON / RRULE / BYMONTHDAY / BYSETPOS / COUNT / UNTIL / EXDATE / MONTHLY / YEARLY in the app's own scheduler; the only two RRULE hits are CalendarContract.Events.RRULE in calendar offload (reading the SYSTEM calendar) [citation:4]",
            residual = "ScheduledRepeatMode can only express once / daily / Mon-Fri / a set of weekdays. There is no 'second Tuesday of the month at 18:00', no monthly or yearly rule, no end condition inside the rule itself, and no exception dates. Standard cron has no timezone concept and shifts silently at DST; RRULE pairs with an explicit TZID and is a pure function that can be simulated, previewed and audited without a clock [citation:4][citation:14]. Ambiguous recurrence inputs should be rejected with a clarification question, not silently guessed [citation:4]",
            mitigation = "RecurrenceGuard.Kind enumerates the 7 supported shapes and MissingFeature enumerates the 12 absent ones; missingFor() returns a deterministic gap list per kind"),
        GapFact(Gap.EXPLICIT_TIMEZONE_AND_DST, Status.ABSENT,
            "0 hits for TZID / zoneId / tzid in scheduled/; ScheduledTask stores only timeOfDayHour and timeOfDayMinute",
            residual = "no task is pinned to a zone. At a DST boundary a calendar rule must keep local 09:00 while the UTC instant shifts (UTC-5 → UTC-4), whereas an elapsed cadence must keep its phase and continue through both passages of an autumn overlap; the repo cannot state which one a task is [citation:4][citation:14]. WorkManager's periodic work is likewise inexact and cannot promise a specific daily time — results drift a little each day [citation:2][citation:12]",
            mitigation = "RecurrenceGuard.basis() classifies CALENDAR rules as WALL_CLOCK and AFTER/INTERVAL as ELAPSED; dstUtcInstants() and wallClockStable() make the invariant executable; nextDailySlot() computes a wall-clock occurrence with an explicit offset"),
        GapFact(Gap.CLOCK_CHANGE_REARM, Status.ABSENT,
            "0 hits for ACTION_TIME_SET / ACTION_TIME_CHANGED / DATE_CHANGED; ACTION_TIMEZONE_CHANGED has exactly 2 hits, both forwarding to the sandbox ExecutionCoordinator",
            residual = "RTC_WAKEUP alarms are absolute wall-clock instants. If the user or carrier changes the system clock, an already-armed triggerAt does not move with it and the task fires early, late, or not at all until something else calls rescheduleAll(). Official guidance pairs the permission-state broadcast with a re-arm; there is no equivalent for clock jumps here [citation:29][citation:34]",
            mitigation = "RecurrenceGuard.clockChangeActions() lists the three missing actions and inspect(wallClockChanged = true) returns CLOCK_CHANGED with reason `system-clock-jump-absolute-rtc-trigger-drifts`"),
        GapFact(Gap.FAILURE_RETRY_POLICY, Status.ABSENT,
            "0 hits for BackoffPolicy / deadLetter / consecutiveFail / exponentialBackoff in the scheduler (kt); ScheduledRun has only (firedAt, sessionId, preview, ok)",
            residual = "markFired(ok = false) records a Boolean and nothing else: no errorKind, no retryCount, no transient-vs-permanent classification, no exponential backoff, no maximum retry count, no dead-letter queue, and no automatic pause after repeated failures. Production guidance calls for exactly this stack [citation:8][citation:18]; a comparable agent scheduler retries transient launch failures three times and pauses a recurring schedule after five consecutive failures [citation:17]",
            mitigation = "ScheduledRunReliabilityGuard.backoffMs() produces 30s → 60s → 120s capped at 1h, onFailure() returns RETRY / PAUSE / DEAD_LETTER, and onSuccess() resets the consecutive-failure ladder"),
        GapFact(Gap.MISFIRE_AND_RUN_TELEMETRY, Status.ABSENT,
            "0 hits for expectedAt / missedCount / misfire / catchUp / durationMs in ScheduledRun; SLO signals are not collected",
            residual = "nextTriggerMs() coalesces missed occurrences implicitly via floor = maxOf(now, …) — the RIGHT behaviour, since missed recurring occurrences should merge rather than launch a backlog all at once [citation:17] — but runHistory cannot tell a 3-hour-late single fire that swallowed 4 missed occurrences from an on-time one. There is no per-run start/end/duration/status logging, no error rate, no queue-depth or consecutive-failure alerting, and no explicit SLO [citation:8][citation:18]",
            mitigation = "ScheduledRunReliabilityGuard.coalesce() records expectedAtMs / actualAtMs / delayMs / missedCount / coalesced; missingFields() and sloSignals() name the 8 absent run fields and 6 absent SLO signals"),
        GapFact(Gap.UNIFIED_PERSISTENT_SCHEDULER, Status.ABSENT,
            "0 hits for androidx.work / WorkManager / PeriodicWorkRequest / JobScheduler / JobInfo / setAlarmClock in app/src/main (kt + xml + gradle)",
            residual = "all durability is hand-rolled: JSON store + BOOT_COMPLETED receiver + rescheduleAll(). WorkManager is the recommended API for work that must survive app and device restarts, with constraints, chains and configurable exponential backoff; AlarmManager is officially reserved for exact alarms / calendar-style notifications, NOT periodic background work [citation:10][citation:20][citation:22]. PeriodicWorkRequest has a 15-minute minimum, so it would NOT replace these user-timed reminders — but a unified durable layer for the non-exact background half is absent [citation:2][citation:12]",
            mitigation = "board 16 deliberately does NOT introduce WorkManager: these are user-timed exact reminders, and adding a second scheduler without a migration plan would be worse than the documented gap. The contract records the boundary for board 17 (background services and notifications)"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += listOf(
            "exact_alarm_permission_declaration", "can_schedule_exact_check",
            "inexact_fallback_path", "security_exception_fallback",
            "boot_and_package_replaced_recovery", "reschedule_all",
            "pending_intent_immutable", "trigger_and_repeat_model",
            "run_now_claim_idempotency", "early_slack_and_slot_guard",
            "on_completion_triggers", "run_history_bound",
            "target_mode_delivery", "notification_channel_and_post_guard",
            "battery_optimization_guidance", "settings_guidance_ui",
            "accumulated_board15_contract",
        )
        if (status(Gap.EXACT_ALARM_PERMISSION_RECOVERY) != Status.PROVIDED) {
            gates += listOf("permission_state_broadcast_declared",
                "permission_state_broadcast_receiver", "fresh_can_schedule_recheck",
                "revoke_no_broadcast_state", "foreground_broadcast_fgs_exemption",
                "inexact_to_exact_recovery", "ui_launched_effect_recheck",
                "min_api_31_gate")
        }
        if (status(Gap.SCHEDULE_PERSISTENCE_AND_CLOCK) != Status.PROVIDED) {
            gates += listOf("boot_receiver_rearm", "persisted_task_store",
                "goasync_handoff_timeout", "session_hold_reentry_guard",
                "no_explicit_tzid", "no_time_set_rearm",
                "timezone_change_sandbox_only", "no_workmanager_persistence")
        }
        gates += listOf(
            "recurrence_rrule_gap", "recurrence_cron_gap", "tzid_gap",
            "bymonthday_bysetpos_gap", "count_until_exdate_gap",
            "dst_wall_clock_gap", "clock_change_rearm_gap",
            "retry_backoff_gap", "dead_letter_gap",
            "consecutive_failure_pause_gap", "misfire_telemetry_gap",
            "workmanager_unified_scheduler_gap", "run_slo_monitoring_gap",
        )
        gates += "scheduled_task_surface_audit_line"
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No task label, prompt or preview. */
    fun line(modelId: String = ""): String = buildString(880) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(96))).append('"')
        }
        append(",\"trigger_kinds\":").append(TRIGGER_KINDS)
        append(",\"repeat_modes\":").append(REPEAT_MODES)
        append(",\"target_modes\":").append(TARGET_MODES)
        append(",\"existing_scheduled_tests\":").append(EXISTING_SCHEDULED_TESTS)
        append(",\"max_run_history\":").append(MAX_RUN_HISTORY)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
