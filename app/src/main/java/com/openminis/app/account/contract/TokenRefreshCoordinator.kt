package com.openminis.app.account.contract

/**
 * Unified OAuth refresh coordination (user-sequence board 12).
 *
 * The repo already has a lot of auth: `OAuthManager` does PKCE S256, a strict
 * one-time `state`, fatal-refresh-code detection, a stale-refresh check that
 * refuses to mark re-login when the token was already rotated, encrypted prefs
 * and a redaction layer. Four managers (Claude / Gemini / Copilot / Kimi) even
 * carry their own per-instance `Mutex`.
 *
 * But the protection is **not uniform**. On this surface:
 *
 *  - `OpenAIOAuthManager` and `OpenRouterOAuthManager` inherit the base
 *    `refreshToken()` unchanged, with no lock;
 *  - `XAIOAuthManager` overrides `refreshToken()` with no lock;
 *  - `WorkBuddyOAuthManager` overrides `validAccessToken()` with no lock.
 *
 * That is exactly the race the OAuth literature describes: two clients see the
 * same expired access token, both POST the same refresh token, the server
 * rotates it on the first request and invalidates the old one, and the second
 * gets `invalid_grant` and forces a re-login. The fix is not "retry harder" —
 * it is a single-flight state machine with a generation number, so late results
 * from an older attempt can never overwrite a newer token.
 *
 * This object is a pure-JVM, in-process, per-provider coordinator:
 *
 *  - IDLE → REFRESHING: exactly one LEAD per (provider, instance); every
 *    concurrent caller gets WAIT and reuses the LEAD's result.
 *  - generation: a success/failure carrying a stale generation is rejected
 *    (`STALE_GENERATION`) and never writes back.
 *  - ROTATION_CONFLICT: a rejection whose token version differs from the one
 *    the attempt started with means another client already rotated. It must
 *    NOT be marked re-auth — the same rule `OAuthManager.markNeedsReauth()`
 *    applies locally, now unified across managers.
 *  - clock skew: an expiry that is only slightly in the past is still usable
 *    when the device clock runs fast; a 4h refresh window is configurable
 *    instead of being hard-coded in `validAccessToken()`.
 *  - recursion cap: three consecutive failures open a cooldown, so a refresh
 *    loop that itself keeps failing cannot spin forever.
 *
 * binding, or an external blacklist. Those stay ABSENT in
 * `AccountSurfaceContract`. State is in memory only.
 *
 * Every audit line is redacted NDJSON with `security_boundary: false` — no
 * token, no refresh token, no key, no URL. Pure JVM: no Android, no org.json.
 */
object TokenRefreshCoordinator {

    const val TAG = "auth-refresh-coordinator"
    const val POLICY_VERSION = "board12-1"

    /** Matches the 4-hour early-refresh window hard-coded in OAuthManager. */
    const val DEFAULT_REFRESH_SKEW_MS = 4L * 3_600_000L
    const val CLOCK_SKEW_TOLERANCE_MS = 5L * 60_000L
    const val MAX_CONSECUTIVE_FAILURES = 3
    const val BASE_COOLDOWN_MS = 30_000L
    const val MAX_COOLDOWN_MS = 5L * 60_000L
    const val RETRY_AFTER_CAP_MS = 3L * 60_000L

    enum class State { IDLE, REFRESHING, COOLDOWN, REAUTH_REQUIRED }

    enum class Decision { LEAD, WAIT, COOLDOWN, REAUTH_REQUIRED }

    enum class FailureKind { RATE_LIMITED, SERVER, NETWORK, INVALID_GRANT, ROTATION_CONFLICT, UNKNOWN }

    enum class Expiry { FRESH, REFRESH_NOW, EXPIRED_WITHIN_SKEW, EXPIRED }

    enum class Outcome {
        ACCEPTED, STALE_GENERATION, ROTATION_CONFLICT,
        REAUTH_REQUIRED, COOLDOWN,
    }

    data class Health(
        val state: State = State.IDLE,
        val generation: Long = 0L,
        val tokenVersion: String = "",
        val inFlightSinceMs: Long = 0L,
        val cooldownUntilMs: Long = 0L,
        val consecutiveFailures: Int = 0,
        val lastSuccessMs: Long = 0L,
        val totalLeadRefreshes: Int = 0,
        val totalMergedWaits: Int = 0,
        val totalStaleRejections: Int = 0,
        val lastReason: String = "none",
    )

    data class Verdict(
        val providerKey: String,
        val decision: Decision,
        val state: State,
        val generation: Long,
        val waitMs: Long,
        val reason: String,
        val consecutiveFailures: Int,
        val tokenVersion: String,
    ) {
        val isLead: Boolean get() = decision == Decision.LEAD
        val mayProceed: Boolean get() = decision == Decision.LEAD
        val mustWait: Boolean get() = decision == Decision.WAIT || decision == Decision.COOLDOWN
    }

    data class Result(
        val providerKey: String,
        val outcome: Outcome,
        val state: State,
        val generation: Long,
        val cooldownMs: Long,
        val reason: String,
        val consecutiveFailures: Int,
    ) {
        val accepted: Boolean get() = outcome == Outcome.ACCEPTED
        val needsReauth: Boolean get() = outcome == Outcome.REAUTH_REQUIRED
    }

    private val health = HashMap<String, Health>()

    private fun key(raw: String): String = raw.trim().lowercase().ifEmpty { "unnamed" }

    @Synchronized fun reset() { health.clear() }

    @Synchronized fun size(): Int = health.size

    @Synchronized fun snapshot(providerKey: String): Health =
        health[key(providerKey)] ?: Health()

    /**
     * Expiry classification. A device clock that runs fast must not make a
     * still-valid token look expired; `EXPIRED_WITHIN_SKEW` means "refresh,
     * but keep using the token until the refresh succeeds".
     */
    fun expiry(
        expiresAtMs: Long,
        nowMs: Long,
        skewMs: Long = DEFAULT_REFRESH_SKEW_MS,
        clockSkewMs: Long = CLOCK_SKEW_TOLERANCE_MS,
    ): Expiry {
        if (expiresAtMs <= 0L) return Expiry.FRESH
        val remaining = expiresAtMs - nowMs
        return when {
            remaining > skewMs -> Expiry.FRESH
            remaining > 0L -> Expiry.REFRESH_NOW
            remaining > -clockSkewMs -> Expiry.EXPIRED_WITHIN_SKEW
            else -> Expiry.EXPIRED
        }
    }

    /**
     * Called before a refresh attempt. `tokenVersion` is a fingerprint, never
     * the token itself. A changed version compared to the previous health
     * record means another client rotated first: we allow a new LEAD but record
     * the reason so a later `invalid_grant` is read as ROTATION_CONFLICT rather
     * than as a dead account.
     */
    @Synchronized
    fun begin(
        providerKey: String,
        nowMs: Long = System.currentTimeMillis(),
        tokenVersion: String = "",
        expiresAtMs: Long = 0L,
        skewMs: Long = DEFAULT_REFRESH_SKEW_MS,
    ): Verdict {
        val k = key(providerKey)
        val h = health[k] ?: Health()
        if (h.state == State.REAUTH_REQUIRED) {
            return Verdict(k, Decision.REAUTH_REQUIRED, h.state, h.generation, 0L,
                "reauth-required", h.consecutiveFailures, h.tokenVersion)
        }
        if (h.state == State.COOLDOWN && nowMs < h.cooldownUntilMs) {
            return Verdict(k, Decision.COOLDOWN, h.state, h.generation,
                h.cooldownUntilMs - nowMs, "refresh-cooldown", h.consecutiveFailures, h.tokenVersion)
        }
        if (h.state == State.REFRESHING) {
            val merged = h.copy(
                totalMergedWaits = h.totalMergedWaits + 1,
                lastReason = "single-flight-merge",
            )
            health[k] = merged
            return Verdict(k, Decision.WAIT, State.REFRESHING, h.generation,
                (nowMs - h.inFlightSinceMs).coerceAtLeast(0L), "single-flight-merge",
                h.consecutiveFailures, h.tokenVersion)
        }
        val rotatedExternally = h.tokenVersion.isNotEmpty() &&
            tokenVersion.isNotEmpty() && h.tokenVersion != tokenVersion
        val nextGen = h.generation + 1
        val next = h.copy(
            state = State.REFRESHING,
            generation = nextGen,
            tokenVersion = tokenVersion.ifEmpty { h.tokenVersion },
            inFlightSinceMs = nowMs,
            cooldownUntilMs = 0L,
            totalLeadRefreshes = h.totalLeadRefreshes + 1,
            lastReason = if (rotatedExternally) "external-rotation" else "lead",
        )
        health[k] = next
        return Verdict(k, Decision.LEAD, State.REFRESHING, nextGen, 0L,
            next.lastReason, h.consecutiveFailures, next.tokenVersion)
    }

    /** Only the current generation may write back a new token. */
    @Synchronized
    fun recordSuccess(
        providerKey: String,
        nowMs: Long = System.currentTimeMillis(),
        generation: Long,
        newTokenVersion: String = "",
        expiresAtMs: Long = 0L,
    ): Result {
        val k = key(providerKey)
        val h = health[k] ?: return Result(k, Outcome.STALE_GENERATION, State.IDLE,
            generation, 0L, "no-inflight-refresh", 0)
        if (h.state != State.REFRESHING || h.generation != generation) {
            val next = h.copy(totalStaleRejections = h.totalStaleRejections + 1,
                lastReason = "stale-success")
            health[k] = next
            return Result(k, Outcome.STALE_GENERATION, h.state, h.generation, 0L,
                "stale-generation", h.consecutiveFailures)
        }
        // A SUCCESSFUL refresh legitimately rotates the refresh token. The new
        // version is authoritative as long as the generation is current; it is
        // only a stale generation that must never write back. ROTATION_CONFLICT
        // belongs on the failure path, where a changed version means another
        // client already rotated and this rejection must NOT be read as a dead
        // account.
        val next = h.copy(
            state = State.IDLE, cooldownUntilMs = 0L, consecutiveFailures = 0,
            lastSuccessMs = nowMs,
            tokenVersion = newTokenVersion.ifEmpty { h.tokenVersion },
            lastReason = "success",
        )
        health[k] = next
        return Result(k, Outcome.ACCEPTED, State.IDLE, h.generation, 0L,
            "success", 0)
    }

    /**
     * A rejection whose refresh-token version differs from the one this
     * attempt used is a rotation conflict, NOT a dead account. Marking it
     * re-auth is the bug `OAuthManager.markNeedsReauth()` already guards
     * against locally; this makes the rule uniform.
     */
    @Synchronized
    fun recordFailure(
        providerKey: String,
        nowMs: Long = System.currentTimeMillis(),
        generation: Long,
        kind: FailureKind,
        observedTokenVersion: String = "",
        retryAfterMs: Long? = null,
    ): Result {
        val k = key(providerKey)
        val h = health[k] ?: return Result(k, Outcome.STALE_GENERATION, State.IDLE,
            generation, 0L, "no-inflight-refresh", 0)
        if (h.state != State.REFRESHING || h.generation != generation) {
            val next = h.copy(totalStaleRejections = h.totalStaleRejections + 1,
                lastReason = "stale-failure")
            health[k] = next
            return Result(k, Outcome.STALE_GENERATION, h.state, h.generation, 0L,
                "stale-generation", h.consecutiveFailures)
        }
        val conflict = kind == FailureKind.ROTATION_CONFLICT ||
            (observedTokenVersion.isNotEmpty() && h.tokenVersion.isNotEmpty() &&
                observedTokenVersion != h.tokenVersion)
        if (conflict) {
            val next = h.copy(state = State.IDLE, cooldownUntilMs = 0L,
                consecutiveFailures = 0, lastReason = "rotation-conflict-reuse")
            health[k] = next
            return Result(k, Outcome.ROTATION_CONFLICT, State.IDLE, h.generation, 0L,
                "rotation-conflict-reuse", 0)
        }
        if (kind == FailureKind.INVALID_GRANT) {
            val next = h.copy(state = State.REAUTH_REQUIRED, cooldownUntilMs = 0L,
                consecutiveFailures = h.consecutiveFailures + 1,
                lastReason = "invalid-grant")
            health[k] = next
            return Result(k, Outcome.REAUTH_REQUIRED, State.REAUTH_REQUIRED,
                h.generation, 0L, "invalid-grant", next.consecutiveFailures)
        }
        val failures = h.consecutiveFailures + 1
        val hinted = retryAfterMs?.coerceIn(1_000L, RETRY_AFTER_CAP_MS)
        val cooldown = (hinted ?: (BASE_COOLDOWN_MS * (1L shl (failures - 1).coerceIn(0, 4))))
            .coerceAtMost(MAX_COOLDOWN_MS)
        val state = if (failures >= MAX_CONSECUTIVE_FAILURES) State.COOLDOWN else State.IDLE
        val next = h.copy(
            state = state,
            cooldownUntilMs = nowMs + cooldown,
            consecutiveFailures = failures,
            lastReason = kind.name.lowercase(),
        )
        health[k] = next
        return Result(k, Outcome.COOLDOWN,
            state, h.generation, cooldown,
            if (state == State.COOLDOWN) "recursion-cap-cooldown" else kind.name.lowercase(),
            failures)
    }

    /** Explicit operator recovery after a re-login. */
    @Synchronized
    fun reapprove(providerKey: String): Health {
        val k = key(providerKey)
        val prev = health[k] ?: Health()
        val next = prev.copy(
            state = State.IDLE, cooldownUntilMs = 0L, consecutiveFailures = 0,
            lastReason = "reapproved",
        )
        health[k] = next
        return next
    }

    fun line(v: Verdict): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"provider\":\"").append(esc(v.providerKey.take(96))).append('"')
        append(",\"decision\":\"").append(v.decision.name.lowercase()).append('"')
        append(",\"state\":\"").append(v.state.name.lowercase()).append('"')
        append(",\"generation\":").append(v.generation)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"wait_ms\":").append(v.waitMs)
        append(",\"streak\":").append(v.consecutiveFailures)
        append(",\"version_ref\":\"").append(esc(v.tokenVersion.take(16))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun resultLine(r: Result): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append("-result\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"provider\":\"").append(esc(r.providerKey.take(96))).append('"')
        append(",\"outcome\":\"").append(r.outcome.name.lowercase()).append('"')
        append(",\"state\":\"").append(r.state.name.lowercase()).append('"')
        append(",\"generation\":").append(r.generation)
        append(",\"reason\":\"").append(esc(r.reason)).append('"')
        append(",\"cooldown_ms\":").append(r.cooldownMs)
        append(",\"streak\":").append(r.consecutiveFailures)
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(200) {
        append("{\"providers\":").append(size())
        append(",\"states\":").append(State.values().size)
        append(",\"decisions\":").append(Decision.values().size)
        append(",\"failure_kinds\":").append(FailureKind.values().size)
        append(",\"expiry_states\":").append(Expiry.values().size)
        append(",\"recursion_cap\":").append(MAX_CONSECUTIVE_FAILURES)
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
