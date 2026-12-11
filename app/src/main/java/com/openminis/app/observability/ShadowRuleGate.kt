package com.openminis.app.observability

/**
 * SHADOW rollout and rule-promotion gate for the security boundary.
 *
 * `SecurityNoiseRollup.falsePositiveCandidates()` is a *heuristic* (deny >= 5,
 * allow == 0, one tool). It is a review signal, never a truth label, and the
 * old board-04 exception list recorded that no SHADOW mode or promotion gate
 * existed at all. A new rule that only logs `decision_shadow` and is promoted
 * on a hunch is how a noisy rule reaches production and trains users to click
 * "allow everything".
 *
 * This object separates three things that must not be conflated:
 *  - **facts**: one immutable Observation per decision, including the shadow
 *    decision that was NOT enforced. Metrics cannot be turned back into facts.
 *  - **truth**: an explicit human review answering "was this interception
 *    necessary?". A user tapping ALLOW is not a truth label; only a separate
 *    review event is.
 *  - **gate**: an executable `evaluate()` that refuses promotion unless sample
 *    size, shadow duration, review coverage, false-positive rate and miss rate
 *    all pass. `promote()` calls it; a failing rule stays in SHADOW.
 *
 * The thresholds are engineering starting values from the 2026-12 full rewalk,
 * NOT measured production rates. They must be recalibrated on real traffic
 * before this gate is trusted; with zero real reviews the gate correctly
 * refuses every promotion. Pure JVM, synchronised, deterministic, no org.json.
 */
object ShadowRuleGate {

    const val TAG = "shadow-rule-gate"
    const val POLICY_VERSION = "board04-1"

    /** Engineering starting values; recalibrate with real session data. */
    const val MIN_SAMPLES = 1_000
    const val MIN_SHADOW_DAYS = 7
    const val MIN_REVIEWS = 200
    const val MAX_FALSE_POSITIVE_RATE = 0.02
    const val MAX_MISS_RATE = 0.001
    const val MAX_OBSERVATIONS = 20_000

    enum class Decision(val wire: String) { ALLOW("allow"), ASK("ask"), DENY("deny") }
    enum class State { SHADOW, ACTIVE }

    /** Immutable fact. `shadowDecision` was recorded but never enforced. */
    data class Observation(
        val seq: Long,
        val ruleId: String,
        val day: Long,
        val activeDecision: Decision,
        val shadowDecision: Decision,
        val tool: String,
        val reviewed: Boolean = false,
        /** Human answer to "was this interception necessary?"; null = unreviewed. */
        val necessary: Boolean? = null,
    ) {
        val divergence: Boolean get() = activeDecision != shadowDecision
    }

    data class GateVerdict(
        val ruleId: String,
        val promotable: Boolean,
        val reasons: List<String>,
        val samples: Int,
        val shadowDays: Long,
        val reviews: Int,
        val falsePositiveRate: Double,
        val missRate: Double,
        val divergences: Int,
    ) {
        val state: State get() = if (promotable) State.ACTIVE else State.SHADOW
    }

    private val observations = ArrayList<Observation>(1024)
    private val states = HashMap<String, State>()
    private var seq = 0L
    private var dropped = 0
    private var refusals = 0

    @Synchronized
    fun observe(
        ruleId: String,
        day: Long,
        activeDecision: Decision,
        shadowDecision: Decision,
        tool: String = "",
    ): Observation {
        if (observations.size >= MAX_OBSERVATIONS) {
            dropped++
            // Bounded: drop the oldest fact, never grow unbounded in a long run.
            observations.removeAt(0)
        }
        val o = Observation(
            seq = ++seq,
            ruleId = normalize(ruleId),
            day = day,
            activeDecision = activeDecision,
            shadowDecision = shadowDecision,
            tool = tool.take(64),
        )
        observations.add(o)
        return o
    }

    /**
     * Attach a human truth label to a recorded fact. This is the only way to
     * move the false-positive numerator; an ASK/allow tap is not a review.
     */
    @Synchronized
    fun review(targetSeq: Long, necessary: Boolean): Boolean {
        val idx = observations.indexOfFirst { it.seq == targetSeq }
        if (idx < 0) return false
        val o = observations[idx]
        if (o.reviewed) return false
        observations[idx] = o.copy(reviewed = true, necessary = necessary)
        return true
    }

    @Synchronized
    fun facts(ruleId: String): List<Observation> =
        observations.filter { it.ruleId == normalize(ruleId) }.toList()

    /**
     * Executable promotion gate. A rule with no real reviews always fails:
     * that is the "cannot self-certify" property the board-04 evidence
     * discipline asks for.
     */
    @Synchronized
    fun evaluate(ruleId: String): GateVerdict {
        val id = normalize(ruleId)
        val rows = observations.filter { it.ruleId == id }
        val reviews = rows.filter { it.reviewed }
        val intercepted = reviews.filter {
            it.shadowDecision == Decision.DENY || it.shadowDecision == Decision.ASK ||
                it.activeDecision == Decision.DENY || it.activeDecision == Decision.ASK
        }
        val falsePositives = intercepted.count { it.necessary == false }
        val misses = reviews.count {
            it.activeDecision == Decision.ALLOW &&
                (it.shadowDecision == Decision.DENY || it.shadowDecision == Decision.ASK) &&
                it.necessary == true
        }
        val fpRate = if (intercepted.isEmpty()) 0.0 else falsePositives.toDouble() / intercepted.size
        val missRate = if (reviews.isEmpty()) 0.0 else misses.toDouble() / reviews.size
        val days = if (rows.isEmpty()) 0L else rows.maxOf { it.day } - rows.minOf { it.day } + 1
        val reasons = buildList {
            if (rows.size < MIN_SAMPLES) add("insufficient-samples:${rows.size}<$MIN_SAMPLES")
            if (days < MIN_SHADOW_DAYS) add("shadow-too-short:${days}<$MIN_SHADOW_DAYS")
            if (reviews.size < MIN_REVIEWS) add("insufficient-reviews:${reviews.size}<$MIN_REVIEWS")
            if (intercepted.isEmpty()) add("no-reviewed-intercepts")
            if (fpRate > MAX_FALSE_POSITIVE_RATE) add("false-positive-rate-too-high")
            if (missRate > MAX_MISS_RATE) add("miss-rate-too-high")
        }
        return GateVerdict(
            ruleId = id,
            promotable = reasons.isEmpty(),
            reasons = reasons,
            samples = rows.size,
            shadowDays = days,
            reviews = reviews.size,
            falsePositiveRate = fpRate,
            missRate = missRate,
            divergences = rows.count { it.divergence },
        )
    }

    /** Only a passing gate can move a rule out of SHADOW. */
    @Synchronized
    fun promote(ruleId: String): GateVerdict {
        val v = evaluate(ruleId)
        if (v.promotable) states[normalize(ruleId)] = State.ACTIVE else refusals++
        return v
    }

    @Synchronized
    fun stateOf(ruleId: String): State = states[normalize(ruleId)] ?: State.SHADOW

    @Synchronized
    fun refusalCount(): Int = refusals

    @Synchronized
    fun observationCount(): Int = observations.size

    /** Aggregated view, not a fact store. No rule prose, no command text. */
    @Synchronized
    fun line(): String = buildString(320) {
        val shadowRules = observations.map { it.ruleId }.distinct()
        val activeRules = states.count { it.value == State.ACTIVE }
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"observations\":").append(observations.size)
        append(",\"shadow_rules\":").append(shadowRules.size)
        append(",\"active_rules\":").append(activeRules)
        append(",\"reviews\":").append(observations.count { it.reviewed })
        append(",\"divergences\":").append(observations.count { it.divergence })
        append(",\"promotion_refusals\":").append(refusals)
        append(",\"dropped\":").append(dropped)
        append(",\"thresholds\":\"engineering-initial-needs-recalibration\"")
        append(",\"decision_shadow_enforced\":false")
        append('}')
    }

    @Synchronized
    fun reset() {
        observations.clear()
        states.clear()
        seq = 0
        dropped = 0
        refusals = 0
    }

    private fun normalize(raw: String): String = raw.trim().lowercase().take(64)
        .ifEmpty { "unnamed" }
}
