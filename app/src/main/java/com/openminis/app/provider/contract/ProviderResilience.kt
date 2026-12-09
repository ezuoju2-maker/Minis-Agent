package com.openminis.app.provider.contract

/**
 * Provider-level resilience (board 11).
 *
 * `RetryPolicy` already does full-jitter exponential back-off, honours
 * `Retry-After` / gRPC `retryDelay`, and refuses to retry terminal quota
 * errors. `ChatViewModel.buildFallbackProviders()` already builds a model-group
 * fallback chain with `triedEntryIds` and a `hideUnavailableEntry()` escape
 * hatch. What is missing repo-wide is the layer BETWEEN them: **nothing
 * remembers that a provider is unhealthy across attempts**.
 *
 * `CircuitBreaker`, `KeyRotator`, `cooldownMs`, `halfOpen` and
 * `consecutiveFailures` are zero hits on the provider path (the only
 * `consecutiveFailures` is `TurnBudget`, an agent-loop budget, and the only
 * circuit-breaker words are `ToolLoopDetector`, a tool-repetition guard).
 * So a capacity event gets three same-endpoint retries on EVERY turn, even
 * after it is obvious the endpoint is saturated. The 2025-03-14 Azure OpenAI
 * outage post-mortem quantified this: 89% of requests were 429s, p99 hit
 * 12.4s, and LangChain's default single retry "反而把更多并发请求砸向已经
 * 过载的端点". When failures are correlated (one saturated queue), retries
 * are not independent — they amplify the incident instead of surviving it.
 *
 * This object is a pure-JVM, in-process, per-provider state machine:
 *
 *  - CLOSED  → normal; a transient failure counts toward a streak.
 *  - OPEN    → `FAIL_FAST`: do not retry the same endpoint at all, go
 *              straight to the existing fallback chain. Opens either on a
 *              correlated streak (rate-limit / capacity) or an explicit
 *              terminal auth failure.
 *  - HALF_OPEN → after cooldown, exactly one probe is allowed; a success
 *              closes, a failure re-opens with a longer cooldown.
 *
 * It deliberately does NOT implement key pools, weighted round-robin or
 * cross-region routing. Those stay ABSENT in `ModelAccessSurfaceContract`.
 * It also does not replace `RetryPolicy`: the caller still uses that policy
 * for the delay when this object says `RETRY_SAME`.
 *
 * Pins and counters are in memory only (documented limit). Pure JVM: no
 * Android, no org.json, no network, no key material.
 */
object ProviderResilience {

    const val TAG = "provider-resilience"
    const val POLICY_VERSION = "board11-1"

    const val CORRELATED_STREAK = 3
    const val BASE_COOLDOWN_MS = 30_000L
    const val MAX_COOLDOWN_MS = 5 * 60_000L
    const val RETRY_AFTER_CAP_MS = 3 * 60_000L

    enum class State { CLOSED, OPEN, HALF_OPEN }

    enum class Outcome { SUCCESS, TRANSIENT, RATE_LIMITED, CAPACITY, AUTH, QUOTA, PERMANENT }

    enum class Decision { RETRY_SAME, FALLBACK, WAIT, FAIL_FAST, PROBE }

    data class Health(
        val state: State = State.CLOSED,
        val consecutiveFailures: Int = 0,
        val correlatedFailures: Int = 0,
        val openUntilMs: Long = 0L,
        val lastFailureMs: Long = 0L,
        val totalFailures: Int = 0,
        val totalSuccesses: Int = 0,
        val halfOpenProbes: Int = 0,
        val cooldownMs: Long = BASE_COOLDOWN_MS,
        val lastReason: String = "none",
    )

    data class Verdict(
        val providerId: String,
        val decision: Decision,
        val state: State,
        val reason: String,
        val waitMs: Long,
        val correlated: Boolean,
        val consecutiveFailures: Int,
        val cooldownMs: Long,
    ) {
        val retrySame: Boolean get() = decision == Decision.RETRY_SAME || decision == Decision.PROBE
        val mustFallback: Boolean get() = decision == Decision.FALLBACK || decision == Decision.FAIL_FAST
    }

    private val health = HashMap<String, Health>()

    @Synchronized fun reset() { health.clear() }

    @Synchronized fun size(): Int = health.size

    @Synchronized fun snapshot(providerId: String): Health =
        health[key(providerId)] ?: Health()

    private fun key(id: String): String = id.trim().lowercase().ifEmpty { "unnamed" }

    /** Rate-limit and capacity failures share a saturated queue: correlated. */
    private fun isCorrelated(o: Outcome): Boolean =
        o == Outcome.RATE_LIMITED || o == Outcome.CAPACITY || o == Outcome.TRANSIENT

    private fun escalationMultiplier(streak: Int): Long =
        (1L shl (streak - 1).coerceIn(0, 4)).coerceAtLeast(1L)

    /**
     * Record one attempt. `retryAfterMs` comes from RetryPolicy.retryAfterOf;
     * it wins over our own back-off, clamped to [1s, 3min].
     */
    @Synchronized
    fun observe(
        providerId: String,
        outcome: Outcome,
        nowMs: Long = System.currentTimeMillis(),
        retryAfterMs: Long? = null,
    ): Verdict {
        val k = key(providerId)
        val prev = health[k] ?: Health()

        if (outcome == Outcome.SUCCESS) {
            // A probe that succeeded proves recovery; reset the streak.
            val next = Health(
                state = State.CLOSED, consecutiveFailures = 0, correlatedFailures = 0,
                lastFailureMs = prev.lastFailureMs, totalFailures = prev.totalFailures,
                totalSuccesses = prev.totalSuccesses + 1, halfOpenProbes = 0,
                cooldownMs = BASE_COOLDOWN_MS, lastReason = "success",
            )
            health[k] = next
            return Verdict(k, Decision.RETRY_SAME, State.CLOSED, "success", 0L,
                false, 0, BASE_COOLDOWN_MS)
        }

        val failures = prev.consecutiveFailures + 1
        val correlated = if (isCorrelated(outcome)) prev.correlatedFailures + 1 else 0
        val terminal = outcome == Outcome.AUTH || outcome == Outcome.QUOTA ||
            outcome == Outcome.PERMANENT
        val shouldOpen = prev.state == State.HALF_OPEN || terminal ||
            correlated >= CORRELATED_STREAK || failures >= CORRELATED_STREAK + 2

        val hinted = retryAfterMs?.coerceIn(1_000L, RETRY_AFTER_CAP_MS)
        val cooldown = (hinted ?: (BASE_COOLDOWN_MS * escalationMultiplier(failures)))
            .coerceAtMost(MAX_COOLDOWN_MS)
        val next = if (shouldOpen) {
            Health(
                state = State.OPEN, consecutiveFailures = failures,
                correlatedFailures = correlated,
                openUntilMs = nowMs + cooldown, lastFailureMs = nowMs,
                totalFailures = prev.totalFailures + 1,
                totalSuccesses = prev.totalSuccesses,
                halfOpenProbes = 0, cooldownMs = cooldown,
                lastReason = outcome.name.lowercase(),
            )
        } else {
            prev.copy(
                state = State.CLOSED, consecutiveFailures = failures,
                correlatedFailures = correlated, lastFailureMs = nowMs,
                totalFailures = prev.totalFailures + 1,
                cooldownMs = cooldown, lastReason = outcome.name.lowercase(),
            )
        }
        health[k] = next

        return if (shouldOpen) {
            Verdict(k, if (terminal) Decision.FALLBACK else Decision.FAIL_FAST,
                State.OPEN,
                if (terminal) "terminal-${outcome.name.lowercase()}" else "correlated-capacity-event",
                0L, correlated >= CORRELATED_STREAK, failures, cooldown)
        } else {
            Verdict(k, Decision.RETRY_SAME, State.CLOSED,
                "transient-streak-$failures", cooldown, false, failures, cooldown)
        }
    }

    /**
     * Called BEFORE another attempt on the same provider. An OPEN breaker
     * returns FAIL_FAST so the existing model-group fallback chain takes over
     * without piling three more retries onto a saturated queue. Once the
     * cooldown expires exactly one HALF_OPEN probe is allowed.
     */
    @Synchronized
    fun decide(providerId: String, nowMs: Long = System.currentTimeMillis()): Verdict {
        val k = key(providerId)
        val h = health[k] ?: return Verdict(k, Decision.RETRY_SAME, State.CLOSED,
            "no-history", 0L, false, 0, BASE_COOLDOWN_MS)
        return when (h.state) {
            State.CLOSED -> Verdict(k, Decision.RETRY_SAME, State.CLOSED,
                "closed", 0L, false, h.consecutiveFailures, h.cooldownMs)
            State.OPEN -> if (nowMs < h.openUntilMs) {
                Verdict(k, Decision.FAIL_FAST, State.OPEN, "open-cooldown",
                    h.openUntilMs - nowMs, h.correlatedFailures >= CORRELATED_STREAK,
                    h.consecutiveFailures, h.cooldownMs)
            } else {
                val probe = h.copy(state = State.HALF_OPEN, halfOpenProbes = 1)
                health[k] = probe
                Verdict(k, Decision.PROBE, State.HALF_OPEN, "half-open-probe",
                    0L, false, probe.consecutiveFailures, probe.cooldownMs)
            }
            State.HALF_OPEN -> Verdict(k, Decision.WAIT, State.HALF_OPEN,
                "probe-in-flight", (h.openUntilMs - nowMs).coerceAtLeast(0L),
                false, h.consecutiveFailures, h.cooldownMs)
        }
    }

    /** Explicit recovery: an operator re-enables a provider. */
    @Synchronized
    fun reapprove(providerId: String): Health {
        val k = key(providerId)
        val prev = health[k] ?: Health()
        val next = prev.copy(
            state = State.CLOSED, consecutiveFailures = 0, correlatedFailures = 0,
            openUntilMs = 0L, halfOpenProbes = 0, cooldownMs = BASE_COOLDOWN_MS,
            lastReason = "reapproved",
        )
        health[k] = next
        return next
    }

    fun line(v: Verdict): String = buildString(300) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"provider\":\"").append(esc(v.providerId.take(96))).append('"')
        append(",\"decision\":\"").append(v.decision.name.lowercase()).append('"')
        append(",\"state\":\"").append(v.state.name.lowercase()).append('"')
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"wait_ms\":").append(v.waitMs)
        append(",\"correlated\":").append(v.correlated)
        append(",\"streak\":").append(v.consecutiveFailures)
        append(",\"cooldown_ms\":").append(v.cooldownMs)
        append(",\"correlated_streak\":").append(CORRELATED_STREAK)
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(180) {
        append("{\"providers\":").append(size())
        append(",\"states\":").append(State.values().size)
        append(",\"outcomes\":").append(Outcome.values().size)
        append(",\"decisions\":").append(Decision.values().size)
        append(",\"correlated_streak\":").append(CORRELATED_STREAK)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"pins_in_memory\":true")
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
