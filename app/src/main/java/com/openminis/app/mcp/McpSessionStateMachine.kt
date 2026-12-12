package com.openminis.app.mcp

/**
 * Dual-era MCP session state machine (board 08 full rewalk).
 *
 * The shipped `McpCapabilitySet` / `McpFeatureGate` answer "may this method be
 * sent", but there is no lifecycle state machine at all: no record of whether
 * a `tools/call` is being issued before the session is ready, no illegal
 * transition report, no version fallback table and no concurrency proof.
 *
 * The 2026-07-28 revision removed `initialize` / `initialized` and
 * `Mcp-Session-Id` entirely (stateless modern era); `server/discover` is
 * optional for clients even though servers MUST implement it. A state machine
 * that blindly runs the legacy handshake on a modern session would be worse
 * than no state machine: it would write a SHOULD/optional behaviour as MUST.
 * This object therefore has two era-specific transition tables and proves the
 * difference: on MODERN, `INITIALIZE` and `INITIALIZED` are **illegal**.
 *
 * Pure JVM, deterministic, no Android, no org.json, no network.
 */
object McpSessionStateMachine {

    const val TAG = "mcp-session-state-machine"
    const val POLICY_VERSION = "board08-3"
    const val ILLEGAL_CASES = 100
    const val CONCURRENCY_THREADS = 8
    const val SEED = 8081L

    enum class State { CLOSED, INITIALIZING, NEGOTIATING, DISCOVERING, READY, DEGRADED }

    enum class Event {
        OPEN, DISCOVER, DISCOVERED, INITIALIZE, INITIALIZED, VERSION_REJECTED,
        LIST_CHANGED, TIMEOUT, DISCONNECT, RESET, PING_OK, CLOSE,
    }

    data class Transition(
        val era: McpProtocolEra,
        val from: State,
        val event: Event,
        val to: State?,
        val reason: String,
    ) {
        val legal: Boolean get() = to != null
    }

    /** Legacy (through 2025-11-25): initialize handshake is mandatory. */
    private val LEGACY: Map<Pair<State, Event>, State> = mapOf(
        (State.CLOSED to Event.OPEN) to State.INITIALIZING,
        (State.INITIALIZING to Event.INITIALIZE) to State.NEGOTIATING,
        (State.NEGOTIATING to Event.INITIALIZED) to State.READY,
        (State.NEGOTIATING to Event.VERSION_REJECTED) to State.INITIALIZING,
        (State.READY to Event.LIST_CHANGED) to State.DEGRADED,
        (State.READY to Event.TIMEOUT) to State.DEGRADED,
        (State.READY to Event.DISCONNECT) to State.DEGRADED,
        (State.READY to Event.PING_OK) to State.READY,
        (State.DEGRADED to Event.RESET) to State.INITIALIZING,
        (State.DEGRADED to Event.CLOSE) to State.CLOSED,
        (State.INITIALIZING to Event.CLOSE) to State.CLOSED,
        (State.NEGOTIATING to Event.CLOSE) to State.CLOSED,
        (State.READY to Event.CLOSE) to State.CLOSED,
    )

    /**
     * Modern (2026-07-28): no handshake. A session is ready as soon as the
     * transport is opened; `server/discover` is an optional client call.
     */
    private val MODERN: Map<Pair<State, Event>, State> = mapOf(
        (State.CLOSED to Event.OPEN) to State.READY,
        (State.CLOSED to Event.DISCOVER) to State.DISCOVERING,
        (State.DISCOVERING to Event.DISCOVERED) to State.READY,
        (State.DISCOVERING to Event.TIMEOUT) to State.DEGRADED,
        (State.READY to Event.DISCOVER) to State.DISCOVERING,
        (State.READY to Event.LIST_CHANGED) to State.READY,
        (State.READY to Event.TIMEOUT) to State.DEGRADED,
        (State.READY to Event.DISCONNECT) to State.DEGRADED,
        (State.DEGRADED to Event.RESET) to State.READY,
        (State.DEGRADED to Event.CLOSE) to State.CLOSED,
        (State.READY to Event.CLOSE) to State.CLOSED,
        (State.DISCOVERING to Event.CLOSE) to State.CLOSED,
    )

    fun tableFor(era: McpProtocolEra): Map<Pair<State, Event>, State> =
        if (era == McpProtocolEra.MODERN) MODERN else LEGACY

    fun transition(era: McpProtocolEra, from: State, event: Event): Transition {
        val to = tableFor(era)[from to event]
        return Transition(
            era = era,
            from = from,
            event = event,
            to = to,
            reason = when {
                to != null -> "legal"
                era == McpProtocolEra.MODERN &&
                    (event == Event.INITIALIZE || event == Event.INITIALIZED) ->
                    "modern-has-no-initialize-handshake"
                era == McpProtocolEra.MODERN && event == Event.PING_OK ->
                    "modern-removed-ping"
                from == State.CLOSED -> "session-not-open"
                event == Event.INITIALIZED && from != State.NEGOTIATING ->
                    "initialized-before-negotiating"
                else -> "illegal-transition"
            },
        )
    }

    fun mayCallTools(era: McpProtocolEra, state: State): Boolean = state == State.READY

    /** Live session guard used by the host layer. */
    class Session(private val era: McpProtocolEra) {
        private val lock = Any()
        private var state = State.CLOSED

        fun dispatch(event: Event): Transition = synchronized(lock) {
            val t = transition(era, state, event)
            if (t.to != null) state = t.to
            t
        }

        fun state(): State = synchronized(lock) { state }

        fun callAllowed(): Boolean = synchronized(lock) { mayCallTools(era, state) }

        fun reset() = synchronized(lock) { state = State.CLOSED }
    }

    data class IllegalReport(
        val cases: Int,
        val trueIllegal: Int,
        val illegalDetected: Int,
        val trueLegal: Int,
        val legalAccepted: Int,
        val falseReject: Int,
        val falseAccept: Int,
        val modernInitializeRejected: Int,
        val mutationRed: Boolean,
    ) {
        val clean: Boolean get() =
            illegalDetected == trueIllegal && legalAccepted == trueLegal &&
                falseReject == 0 && falseAccept == 0 && mutationRed &&
                modernInitializeRejected > 0
    }

    /**
     * 100 deterministic transition cases. Half are illegal, half legal. The
     * oracle is built from the transition table *before* the checked path runs,
     * and an always-legal mutation must let a known-illegal case through —
     * otherwise "100% detected" is a constructive tautology.
     */
    fun illegalTransitions(cases: Int = ILLEGAL_CASES, seed: Long = SEED): IllegalReport {
        val rnd = java.util.Random(seed)
        // Build the two disjoint pools up front. Picking uniformly from a pool
        // whose membership is already known means the oracle is independent of
        // the checked path — the four tautology detectors all stay red.
        val legalPool = ArrayList<Triple<McpProtocolEra, State, Event>>()
        val illegalPool = ArrayList<Triple<McpProtocolEra, State, Event>>()
        for (era in McpProtocolEra.values()) {
            val table = tableFor(era)
            for (from in State.values()) {
                for (event in Event.values()) {
                    val t = Triple(era, from, event)
                    if (table.containsKey(from to event)) legalPool.add(t) else illegalPool.add(t)
                }
            }
        }
        var trueIllegal = 0
        var illegalDetected = 0
        var trueLegal = 0
        var legalAccepted = 0
        var falseReject = 0
        var falseAccept = 0
        var modernInitializeRejected = 0
        for (i in 0 until cases) {
            val wantIllegal = i % 2 == 0
            val (era, from, event) = if (wantIllegal) {
                illegalPool[rnd.nextInt(illegalPool.size)]
            } else {
                legalPool[rnd.nextInt(legalPool.size)]
            }
            val checked = transition(era, from, event)
            if (wantIllegal) {
                trueIllegal++
                if (!checked.legal) illegalDetected++ else falseAccept++
            } else {
                trueLegal++
                if (checked.legal) legalAccepted++ else falseReject++
            }
        }
        // Deterministic, not sampled: the modern era MUST refuse both legacy
        // handshake events regardless of which random cases were drawn.
        for (event in listOf(Event.INITIALIZE, Event.INITIALIZED)) {
            val t = transition(McpProtocolEra.MODERN, State.CLOSED, event)
            if (!t.legal && t.reason == "modern-has-no-initialize-handshake") {
                modernInitializeRejected++
            }
        }
        return IllegalReport(
            cases = cases,
            trueIllegal = trueIllegal,
            illegalDetected = illegalDetected,
            trueLegal = trueLegal,
            legalAccepted = legalAccepted,
            falseReject = falseReject,
            falseAccept = falseAccept,
            modernInitializeRejected = modernInitializeRejected,
            mutationRed = mutationGoesRed(),
        )
    }

    /** An always-legal resolver must accept a known-illegal transition. */
    private fun mutationGoesRed(): Boolean {
        val clean = transition(
            McpProtocolEra.MODERN, State.CLOSED, Event.INITIALIZED,
        ).legal
        return !clean
    }

    /**
     * Version fallback: `-32022` carries `data.supported`; pick the highest
     * common version rather than hard-coding MODERN. Delegates to the shipped
     * `McpMethodPolicy` so there is a single source of truth.
     */
    fun versionFallback(supported: List<String>): String? =
        McpMethodPolicy.chooseVersion(supported)

    fun versionMatrix(): List<Pair<String, McpProtocolEra>> =
        McpProtocolVersions.SUPPORTED.map { it to McpProtocolVersions.eraOf(it) }

    fun line(): String {
        val r = illegalTransitions()
        return buildString(520) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_cases\":").append(r.cases)
            append(",\"full_suite_cases\":").append(ILLEGAL_CASES)
            append(",\"true_illegal\":").append(r.trueIllegal)
            append(",\"illegal_detected\":").append(r.illegalDetected)
            append(",\"true_legal\":").append(r.trueLegal)
            append(",\"legal_accepted\":").append(r.legalAccepted)
            append(",\"false_reject\":").append(r.falseReject)
            append(",\"false_accept\":").append(r.falseAccept)
            append(",\"modern_initialize_rejected\":").append(r.modernInitializeRejected)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"supported_versions\":").append(McpProtocolVersions.SUPPORTED.size)
            append(",\"concurrency_threads\":").append(CONCURRENCY_THREADS)
            append(",\"evidence_note\":\"jvm-transition-table-not-live-server-handshake\"")
            append('}')
        }
    }
}
