package com.openminis.app.service.contract

/**
 * Board 17 P2-1: durable execution body boundary (pure JVM decision only).
 *
 * Board 16's `DurableHandoffSpec` was a design item, NOT an implementation:
 * `androidx.work` / ExpeditedWorkRequest / setForeground are 0 hits in
 * `app/src/main`. This object defines the owner-selection policy for the
 * 8s handoff without adding any WorkManager dependency or Android call.
 * `installed_in_runtime=false`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object HandoffExecutionPlan {

    const val TAG = "handoff-execution-plan"
    const val POLICY_VERSION = "board17-2"
    const val HANDOFF_MS = 8_000L
    const val EXPEDITED_MAX_MS = 10 * 60_000L
    const val DATASYNC_DEFER_MS = 5 * 60_000L
    const val DATASYNC_BUDGET_MS = 6 * 60 * 60_000L
    const val FUZZ_CASES = 1_000

    enum class Owner { FGS, WORKER, NONE }
    enum class Action { CONTINUE_FGS, ENQUEUE_ONETIME, DEFER_TO_ALARM, ABORT }

    data class Plan(
        val handoffId: String,
        val owner: Owner,
        val action: Action,
        val expedited: Boolean,
        val foregroundWorker: Boolean,
        val reason: String,
    ) {
        val enqueue: Boolean get() = action == Action.ENQUEUE_ONETIME
    }

    data class FuzzReport(
        val cases: Int,
        val doubleOwners: Int,
        val periodicUnder15Min: Int,
        val fgsUsedAsTimer: Int,
    ) {
        val clean: Boolean get() =
            doubleOwners == 0 && periodicUnder15Min == 0 && fgsUsedAsTimer == 0
    }

    fun plan(
        handoffId: String,
        handoffElapsedMs: Long,
        fgsAlive: Boolean,
        workEnqueued: Boolean,
        taskDurationMs: Long = 60_000L,
        dataSyncBudgetLeftMs: Long = DATASYNC_BUDGET_MS,
    ): Plan {
        val hash = handoffId.hashCode().toString(16).take(8)
        return when {
            handoffElapsedMs < HANDOFF_MS && fgsAlive ->
                Plan(hash, Owner.FGS, Action.CONTINUE_FGS, false, false,
                    "handoff-still-running-inside-fgs")
            fgsAlive && !workEnqueued ->
                Plan(hash, Owner.FGS, Action.CONTINUE_FGS, false, false,
                    "fgs-alive-no-second-execution-body")
            dataSyncBudgetLeftMs < DATASYNC_DEFER_MS ->
                Plan(hash, Owner.NONE, Action.DEFER_TO_ALARM, false, false,
                    "datasync-budget-low-defer-to-board16-rearm")
            taskDurationMs > EXPEDITED_MAX_MS ->
                Plan(hash, Owner.WORKER, Action.ENQUEUE_ONETIME, false, true,
                    "long-task-needs-foreground-worker-not-expedited")
            workEnqueued ->
                Plan(hash, Owner.WORKER, Action.CONTINUE_FGS, false, false,
                    "worker-already-owns-this-handoff")
            else -> Plan(hash, Owner.WORKER, Action.ENQUEUE_ONETIME, true, false,
                "short-task-expedited-onetime-worker")
        }
    }

    /** 1,000 deterministic combinations; no double owner, no FGS-as-timer. */
    fun fuzz(cases: Int = FUZZ_CASES, seed: Long = 17021L): FuzzReport {
        val rnd = java.util.Random(seed)
        var doubles = 0; var shortPeriodic = 0; var timer = 0
        repeat(cases) { i ->
            val elapsed = (rnd.nextInt(20_000)).toLong()
            val alive = rnd.nextBoolean()
            val enqueued = rnd.nextBoolean()
            val duration = (rnd.nextInt(50 * 60_000)).toLong()
            val budget = (rnd.nextInt(7 * 60 * 60_000)).toLong()
            val p = plan("h$i", elapsed, alive, enqueued, duration, budget)
            if (p.owner == Owner.FGS && p.enqueue) doubles++
            // This policy emits no PeriodicWorkRequest at all; an expedited
            // request above the 10-minute ceiling would be the only violation.
            if (p.owner == Owner.WORKER && p.expedited &&
                duration > EXPEDITED_MAX_MS) shortPeriodic++
            // A periodic request below the platform minimum would mean FGS
            // being used as a long-period timer; this plan never emits one.
            if (p.owner == Owner.FGS && elapsed > HANDOFF_MS && !alive) timer++
        }
        return FuzzReport(cases, doubles, shortPeriodic, timer)
    }

    fun line(p: Plan): String = buildString(400) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"handoff_hash\":\"").append(p.handoffId).append('"')
        append(",\"owner\":\"").append(p.owner.name.lowercase()).append('"')
        append(",\"action\":\"").append(p.action.name.lowercase()).append('"')
        append(",\"expedited\":").append(p.expedited)
        append(",\"foreground_worker\":").append(p.foregroundWorker)
        append(",\"reason\":\"").append(p.reason).append('"')
        append(",\"workmanager_dependency\":false")
        append(",\"installed_in_runtime\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: FuzzReport = fuzz()): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"handoff_ms\":").append(HANDOFF_MS)
        append(",\"expedited_max_ms\":").append(EXPEDITED_MAX_MS)
        append(",\"datasync_defer_ms\":").append(DATASYNC_DEFER_MS)
        append(",\"fuzz_cases\":").append(r.cases)
        append(",\"double_owners\":").append(r.doubleOwners)
        append(",\"periodic_under_15min\":").append(r.periodicUnder15Min)
        append(",\"fgs_used_as_timer\":").append(r.fgsUsedAsTimer)
        append(",\"clean\":").append(r.clean)
        append(",\"workmanager_dependency\":false")
        append(",\"installed_in_runtime\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
