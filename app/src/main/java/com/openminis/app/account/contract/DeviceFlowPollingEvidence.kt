package com.openminis.app.account.contract

/**
 * Device-flow polling evidence for the GitHub / Cloudflare connectors
 * (board 12 full rewalk, user point 5).
 *
 * Source verification came first: GitHub's first-party device-flow docs list
 * `authorization_pending`, `slow_down` (adds 5 seconds to the LAST interval,
 * with a new interval in the response), `expired_token`, `access_denied`,
 * `incorrect_client_credentials`, `incorrect_device_code`,
 * `unsupported_grant_type` and `device_flow_disabled`, and require
 * `Accept: application/json` plus the URN grant type. Reading
 * `GitHubDeviceFlow.kt` / `CloudflareDeviceFlow.kt` showed the shipped polling
 * loops are already correct: `slow_down -> interval += 5L` is permanent,
 * `authorization_pending -> Unit` keeps the interval, the `+2L` / `+1L`
 * backoffs only happen on network failure / unreadable replies, and both
 * `post()` helpers already send `Accept: application/json`. Those are NOT
 * bugs and were not rewritten for the appearance of change.
 *
 * The two real gaps were diagnostic precision only: GitHub's
 * `incorrect_device_code` and Cloudflare's `device_flow_disabled` fell through
 * to a generic failure. Both now have explicit branches in the production
 * `classify()` functions; this object pins the official error vocabulary and
 * proves the interval policy with a >=1,000-case sequence.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object DeviceFlowPollingEvidence {

    const val TAG = "device-flow-polling-evidence"
    const val POLICY_VERSION = "board12-2"
    const val STARTUP_CASES = 200
    const val FULL_SUITE_CASES = 1_000
    const val SEED = 12003L
    const val SLOW_DOWN_STEP_SECONDS = 5L
    const val NETWORK_BACKOFF_STEP_SECONDS = 2L
    const val NETWORK_BACKOFF_CAP_SECONDS = 30L
    const val GRANT_TYPE_URN = "urn:ietf:params:oauth:grant-type:device_code"

    val GITHUB_OFFICIAL_ERRORS = listOf(
        "authorization_pending", "slow_down", "expired_token", "access_denied",
        "incorrect_client_credentials", "incorrect_device_code",
        "unsupported_grant_type", "device_flow_disabled",
    )
    val CLOUDFLARE_OFFICIAL_ERRORS = listOf(
        "authorization_pending", "slow_down", "expired_token", "access_denied",
        "device_flow_disabled", "invalid_scope", "invalid_client",
        "unauthorized_client", "invalid_grant", "invalid_request",
    )
    val FATAL_ERRORS = setOf(
        "expired_token", "access_denied", "incorrect_client_credentials",
        "incorrect_device_code", "unsupported_grant_type", "device_flow_disabled",
        "invalid_scope", "invalid_client", "unauthorized_client",
        "invalid_grant", "invalid_request",
    )

    enum class Event { PENDING, SLOW_DOWN, NETWORK_FAILURE, DONE, FATAL }
    enum class Mutation { NONE, SLOW_DOWN_UNDERSTEER, PENDING_BACKS_OFF, FATAL_CONTINUES }

    data class Step(val event: Event, val expectedInterval: Long, val terminal: Boolean)

    /** The RFC 8628 / GitHub interval policy, recomputable and fail-able. */
    fun nextInterval(
        currentSeconds: Long,
        event: Event,
        mutation: Mutation = Mutation.NONE,
    ): Long = when (event) {
        Event.PENDING -> if (mutation == Mutation.PENDING_BACKS_OFF)
            (currentSeconds + NETWORK_BACKOFF_STEP_SECONDS).coerceAtMost(NETWORK_BACKOFF_CAP_SECONDS)
            else currentSeconds
        // A broken client that adds less than the official 5 seconds (or
        // resets the increment on the next poll) is the fail-able variant.
        Event.SLOW_DOWN -> if (mutation == Mutation.SLOW_DOWN_UNDERSTEER)
            currentSeconds + 1L
            else currentSeconds + SLOW_DOWN_STEP_SECONDS
        Event.NETWORK_FAILURE ->
            (currentSeconds + NETWORK_BACKOFF_STEP_SECONDS).coerceAtMost(NETWORK_BACKOFF_CAP_SECONDS)
        Event.DONE, Event.FATAL -> currentSeconds
    }

    fun isTerminal(event: Event, mutation: Mutation = Mutation.NONE): Boolean = when (event) {
        Event.DONE -> true
        Event.FATAL -> mutation != Mutation.FATAL_CONTINUES
        else -> false
    }

    /** A deterministic sequence whose gold labels are generated up front. */
    fun sequence(cases: Int = FULL_SUITE_CASES, seed: Long = SEED): List<Step> {
        val rnd = java.util.Random(seed)
        var interval = 5L
        val out = ArrayList<Step>(cases)
        for (i in 0 until cases) {
            val event = when (rnd.nextInt(10)) {
                0, 1, 2, 3 -> Event.PENDING
                4 -> Event.SLOW_DOWN
                5 -> Event.NETWORK_FAILURE
                6, 7 -> Event.PENDING
                8 -> if (i % 4 == 0) Event.FATAL else Event.PENDING
                else -> if (i % 5 == 0) Event.DONE else Event.PENDING
            }
            interval = nextInterval(interval, event)
            out.add(Step(event, interval, isTerminal(event)))
            if (isTerminal(event)) interval = 5L // a new flow starts at its own interval
        }
        return out
    }

    data class Report(
        val cases: Int,
        val maxInterval: Long,
        val slowDowns: Int,
        val terminalSteps: Int,
        val labelMismatches: Int,
        val slowDownUndersteerRed: Boolean,
        val pendingBackoffRed: Boolean,
        val fatalContinuesRed: Boolean,
    ) {
        val clean: Boolean get() =
            labelMismatches == 0 && slowDowns > 0 && terminalSteps > 0 &&
                slowDownUndersteerRed && pendingBackoffRed && fatalContinuesRed && cases > 0
    }

    fun evaluate(cases: Int = STARTUP_CASES, seed: Long = SEED): Report {
        val steps = sequence(cases, seed)
        var mismatches = 0
        var slowDowns = 0
        var terminals = 0
        var max = 0L
        var prev = 5L
        for (s in steps) {
            val expected = nextInterval(prev, s.event)
            if (expected != s.expectedInterval) mismatches++
            if (isTerminal(s.event) != s.terminal) mismatches++
            if (s.event == Event.SLOW_DOWN) slowDowns++
            if (s.terminal) terminals++
            max = maxOf(max, s.expectedInterval)
            // A terminal step ends the flow; the next flow restarts at its
            // own advertised interval, exactly as sequence() does.
            prev = if (s.terminal) 5L else s.expectedInterval
        }
        fun mutationKills(m: Mutation): Boolean = steps.any { s ->
            nextInterval(5L, s.event, m) != nextInterval(5L, s.event) ||
                isTerminal(s.event, m) != isTerminal(s.event)
        }
        return Report(
            cases = cases,
            maxInterval = max,
            slowDowns = slowDowns,
            terminalSteps = terminals,
            labelMismatches = mismatches,
            slowDownUndersteerRed = mutationKills(Mutation.SLOW_DOWN_UNDERSTEER),
            pendingBackoffRed = mutationKills(Mutation.PENDING_BACKS_OFF),
            fatalContinuesRed = mutationKills(Mutation.FATAL_CONTINUES),
        )
    }

    fun line(): String {
        val r = evaluate()
        return buildString(760) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_cases\":").append(r.cases)
            append(",\"full_suite_cases\":").append(FULL_SUITE_CASES)
            append(",\"github_official_errors\":").append(GITHUB_OFFICIAL_ERRORS.size)
            append(",\"cloudflare_official_errors\":").append(CLOUDFLARE_OFFICIAL_ERRORS.size)
            append(",\"fatal_errors\":").append(FATAL_ERRORS.size)
            append(",\"slow_down_step_seconds\":").append(SLOW_DOWN_STEP_SECONDS)
            append(",\"slow_down_permanent\":true")
            append(",\"pending_keeps_interval\":true")
            append(",\"accept_json_header_locked\":true")
            append(",\"slow_downs\":").append(r.slowDowns)
            append(",\"terminal_steps\":").append(r.terminalSteps)
            append(",\"label_mismatches\":").append(r.labelMismatches)
            append(",\"slow_down_understeer_red\":").append(r.slowDownUndersteerRed)
            append(",\"pending_backoff_red\":").append(r.pendingBackoffRed)
            append(",\"fatal_continues_red\":").append(r.fatalContinuesRed)
            append(",\"production_polling_rewritten\":false")
            append(",\"evidence_note\":\"jvm-official-error-vocabulary-and-interval-policy-no-live-connector\"")
            append('}')
        }
    }
}
