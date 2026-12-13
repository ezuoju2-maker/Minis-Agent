package com.openminis.app.config.contract

import com.openminis.app.agent.SubAgentBudgetPolicy
import com.openminis.app.agent.jobs.AgentJobRegistry
import com.openminis.app.agent.loop.LoopErrorPolicy

/**
 * Board 21 user main line: tiered budget model for large / XLARGE tasks.
 *
 * The repo already has strong loop-side constants (`SubAgentBudgetPolicy` 8..200
 * turns, `LoopErrorPolicy` 3 retries + 500..2000ms backoff,
 * `AgentJobRegistry` 1..32 concurrency, `CheckpointLedger` 512 stages), but
 * they are compile-time constants with zero cross-reference to
 * `ConfigRegistry`. This object makes the tiering, coercion and epoch pin
 * explicit and re-runnable as a pure JVM MODEL. It does NOT change the
 * production `decide()` paths: wiring the decision into the loop belongs to
 * the loop / config hand-off, not this board's evidence layer.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object TaskBudgetPolicy {

    const val TAG = "task-budget-policy"
    const val POLICY_VERSION = "board21-2"
    const val TIERS = 3
    const val BUDGET_FIELDS = 7
    const val TURN_MIN = SubAgentBudgetPolicy.MIN_TURNS
    const val TURN_MAX = SubAgentBudgetPolicy.MAX_TURNS
    const val CONCURRENCY_MAX = 32
    const val CHECKPOINT_STAGES_MAX = 512

    enum class Tier { SMALL, LARGE, XLARGE }

    data class Budget(
        val tier: Tier,
        val turns: Int,
        val timeoutMs: Long,
        val maxRetries: Int,
        val maxConcurrency: Int,
        val tokenCap: Int,
        val wallClockMs: Long,
        val checkpointEveryShards: Int,
    ) {
        fun clampTurns(): Int = turns.coerceIn(TURN_MIN, TURN_MAX)
        fun clampConcurrency(): Int = maxConcurrency.coerceIn(1, CONCURRENCY_MAX)
    }

    /** Hard caps per tier: a user override may lower but never exceed them. */
    val DEFAULTS: Map<Tier, Budget> = mapOf(
        Tier.SMALL to Budget(Tier.SMALL, 60, 60_000L, 3, 3,
            80_000, 300_000L, 64),
        Tier.LARGE to Budget(Tier.LARGE, 140, 300_000L, 3, 8,
            400_000, 3_600_000L, 32),
        Tier.XLARGE to Budget(Tier.XLARGE, 200, 900_000L, 3, 16,
            1_200_000, 21_600_000L, 16),
    )

    enum class Verdict { OK, OUT_OF_RANGE, TURN_CLAMPED, CONCURRENCY_CLAMPED }

    data class Decision(
        val tier: Tier,
        val budget: Budget,
        val verdict: Verdict,
        val reasons: List<String>,
    )

    fun validate(requested: Budget): Decision {
        val reasons = ArrayList<String>()
        var verdict = Verdict.OK
        if (requested.turns < TURN_MIN || requested.turns > TURN_MAX) {
            reasons.add("turns_out_of_8_200")
            verdict = Verdict.OUT_OF_RANGE
        }
        if (requested.maxConcurrency < 1 || requested.maxConcurrency > CONCURRENCY_MAX) {
            reasons.add("concurrency_out_of_1_32")
            verdict = Verdict.OUT_OF_RANGE
        }
        if (requested.maxRetries < 0 || requested.maxRetries > LoopErrorPolicy.MAX_RETRIES_PER_CALL) {
            reasons.add("retries_beyond_loop_policy")
            verdict = Verdict.OUT_OF_RANGE
        }
        if (requested.timeoutMs < LoopErrorPolicy.BASE_BACKOFF_MS ||
            requested.timeoutMs > requested.wallClockMs) {
            reasons.add("timeout_not_within_wall_clock")
            verdict = Verdict.OUT_OF_RANGE
        }
        if (requested.checkpointEveryShards < 1 ||
            requested.checkpointEveryShards > CHECKPOINT_STAGES_MAX) {
            reasons.add("checkpoint_every_out_of_range")
            verdict = Verdict.OUT_OF_RANGE
        }
        val cap = DEFAULTS.getValue(requested.tier)
        if (requested.turns > cap.turns || requested.maxConcurrency > cap.maxConcurrency ||
            requested.tokenCap > cap.tokenCap || requested.wallClockMs > cap.wallClockMs) {
            reasons.add("tier_hard_cap_exceeded")
            verdict = Verdict.OUT_OF_RANGE
        }
        return Decision(requested.tier, requested, verdict, reasons)
    }

    fun resolve(tier: Tier): Budget = DEFAULTS.getValue(tier)

    /** Degrade one tier on a hot-swap or resource watermark event. */
    fun degrade(tier: Tier): Tier = when (tier) {
        Tier.XLARGE -> Tier.LARGE
        Tier.LARGE -> Tier.SMALL
        Tier.SMALL -> Tier.SMALL
    }

    /** epoch -> pinned budget; a pinned task ignores later publishes. */
    class EpochPin {
        private val pins = LinkedHashMap<String, Pair<Long, Budget>>()

        fun pin(taskId: String, epoch: Long, budget: Budget): Boolean {
            val key = "$taskId@$epoch"
            if (pins.containsKey(key)) return false
            pins[key] = epoch to budget
            return true
        }

        fun read(taskId: String, epoch: Long): Budget? = pins["$taskId@$epoch"]?.second

        fun hotSwap(taskId: String, epoch: Long, next: Budget): Budget =
            read(taskId, epoch) ?: next

        val size: Int get() = pins.size
        fun epochs(): Set<Long> = pins.values.map { it.first }.toSet()
    }

    data class Replay(
        val pins: Int,
        val hotSwapsIgnored: Int,
        val unPinnedSwaps: Int,
        val xlargeWithinAgentJobRegistry: Boolean,
    ) {
        val clean: Boolean get() =
            hotSwapsIgnored > 0 && unPinnedSwaps > 0 && xlargeWithinAgentJobRegistry
    }

    fun replay(): Replay {
        val p = EpochPin()
        val small = resolve(Tier.SMALL)
        val large = resolve(Tier.LARGE)
        val xl = resolve(Tier.XLARGE)
        p.pin("task-a", 1L, xl)
        p.pin("task-b", 1L, large)
        var ignored = 0
        for (i in 0 until 100) {
            if (p.hotSwap("task-a", 1L, resolve(Tier.SMALL)) == xl) ignored++
            if (p.hotSwap("task-b", 1L, resolve(Tier.SMALL)) == large) ignored++
        }
        var unPinned = 0
        repeat(100) { if (p.hotSwap("task-c", 2L, small) == small) unPinned++ }
        return Replay(p.size, ignored, unPinned,
            xl.clampConcurrency() <= CONCURRENCY_MAX &&
                xl.clampConcurrency() > AgentJobRegistry.MAX_CONCURRENT_CHILD_JOBS_PER_PARENT)
    }

    fun line(r: Replay = replay()): String = buildString(760) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"tiers\":").append(TIERS)
        append(",\"budget_fields\":").append(BUDGET_FIELDS)
        append(",\"turn_range\":\"").append(TURN_MIN).append('-').append(TURN_MAX).append('"')
        append(",\"concurrency_max\":").append(CONCURRENCY_MAX)
        append(",\"checkpoint_stages_max\":").append(CHECKPOINT_STAGES_MAX)
        append(",\"pinned_tasks\":").append(r.pins)
        append(",\"hot_swaps_ignored_for_pinned\":").append(r.hotSwapsIgnored)
        append(",\"unpinned_swaps\":").append(r.unPinnedSwaps)
        append(",\"xlarge_within_agent_job_registry\":").append(r.xlargeWithinAgentJobRegistry)
        append(",\"clean\":").append(r.clean)
        append(",\"model_only\":true")
        append(",\"loop_call_sites_modified\":false")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
