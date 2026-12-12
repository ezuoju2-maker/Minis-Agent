package com.openminis.app.mcp

import com.openminis.app.devicecontrol.DeviceOutcomePolicy

/**
 * In-flight `tools/call` ledger for board 08 (full rewalk).
 *
 * `McpTaskLedger` tracks async **task** state (TTL, polling, terminal states),
 * but there is no per-RPC in-flight ledger: a `tools/call` sent over a
 * Streamable HTTP stream that drops without a response has no record, no
 * UNKNOWN_OUTCOME rule and no reconnect reconciliation. `McpRoundTrip` covers
 * MRTR inputs, not the transport outcome.
 *
 * Two MCP-specific rules are enforced here:
 *  - `isError: true` in a tool *result* means the tool itself reported an
 *    error. It is a delivered result, not a transport failure, and must never
 *    trigger an automatic replay (the MCP 2025-11-25 changelog explicitly
 *    classifies input-validation errors as Tool Execution Errors so the model
 *    can self-correct).
 *  - A retry must use a **new** JSON-RPC id; reusing the old id on a dropped
 *    stream can duplicate a side effect that already reached the server.
 *
 * Side-effect tiers are reused from board 07 `DeviceOutcomePolicy` rather than
 * redefined. Pure JVM, deterministic clock injection, no Android, no org.json.
 */
object McpInflightLedger {

    const val TAG = "mcp-inflight-ledger"
    const val POLICY_VERSION = "board08-3"

    enum class Outcome { OK, IS_ERROR, CANCELLED, PROTOCOL_ERROR, UNKNOWN_OUTCOME }

    /** `isError` is a delivered result, not a reason to replay. */
    fun replayAllowed(
        effect: DeviceOutcomePolicy.SideEffect,
        outcome: Outcome,
        newRpcId: Boolean,
        idempotencyKey: String,
    ): Boolean {
        if (effect == DeviceOutcomePolicy.SideEffect.UNKNOWN ||
            effect == DeviceOutcomePolicy.SideEffect.DESTRUCTIVE
        ) return false
        if (outcome != Outcome.OK && outcome != Outcome.IS_ERROR) return false
        if (!newRpcId) return false
        if (effect == DeviceOutcomePolicy.SideEffect.IDEMPOTENT &&
            idempotencyKey.isBlank()
        ) return false
        return true
    }

    enum class State { SENT, ACKED, CANCELLED, UNKNOWN_OUTCOME }

    data class Entry(
        val rpcId: String,
        val server: String,
        val method: String,
        val effect: DeviceOutcomePolicy.SideEffect,
        val sentAtMs: Long,
        val state: State,
        val outcome: Outcome? = null,
        val note: String = "",
    )

    data class Disconnect(val unknownIds: List<String>, val atMs: Long) {
        val unknownCount: Int get() = unknownIds.size
    }

    data class Reconciliation(
        val lateAcks: Int,
        val orphanRpcIds: List<String>,
        val unknownIds: List<String>,
        val replayRefusals: Int,
        /** Control: settled entries that ARE replayable with a new rpc id. */
        val replayAllowedWithNewId: Int,
    )

    data class Stats(
        val sent: Int,
        val acked: Int,
        val cancelled: Int,
        val unknown: Int,
        val isErrorResults: Int,
        val lateAcks: Int,
        val replayRefusals: Int,
        val replayAllowedWithNewId: Int,
    )

    class Ledger(private val clock: () -> Long = { System.currentTimeMillis() }) {

        private val lock = Any()
        private val entries = LinkedHashMap<String, Entry>()
        private var lateAcks = 0

        fun sent(
            rpcId: String,
            server: String,
            method: String,
            effect: DeviceOutcomePolicy.SideEffect,
        ): Entry = synchronized(lock) {
            val e = Entry(rpcId, server, method, effect, clock(), State.SENT)
            entries[rpcId] = e
            e
        }

        private fun settle(rpcId: String, state: State, outcome: Outcome, note: String): Boolean =
            synchronized(lock) {
                val e = entries[rpcId] ?: return false
                if (e.state != State.SENT) return false
                entries[rpcId] = e.copy(state = state, outcome = outcome, note = note)
                true
            }

        fun ok(rpcId: String): Boolean = settle(rpcId, State.ACKED, Outcome.OK, "result-ok")

        /** Delivered tool result reporting `isError: true`. Never a replay trigger. */
        fun isError(rpcId: String): Boolean =
            settle(rpcId, State.ACKED, Outcome.IS_ERROR, "tool-execution-error")

        fun protocolError(rpcId: String): Boolean =
            settle(rpcId, State.ACKED, Outcome.PROTOCOL_ERROR, "protocol-error")

        fun cancelled(rpcId: String): Boolean =
            settle(rpcId, State.CANCELLED, Outcome.CANCELLED, "notifications-cancelled")

        fun unknown(rpcId: String, reason: String): Boolean =
            settle(rpcId, State.UNKNOWN_OUTCOME, Outcome.UNKNOWN_OUTCOME, reason)

        /** A callback arriving after the entry was already settled. */
        fun lateAck(rpcId: String): Boolean = synchronized(lock) {
            val e = entries[rpcId] ?: return false
            if (e.state == State.SENT) return false
            lateAcks++
            entries[rpcId] = e.copy(note = "late-ack-after-disconnect")
            true
        }

        fun disconnect(reason: String): Disconnect = synchronized(lock) {
            val pending = entries.filter { it.value.state == State.SENT }
            for ((id, e) in pending) {
                entries[id] = e.copy(state = State.UNKNOWN_OUTCOME,
                    outcome = Outcome.UNKNOWN_OUTCOME, note = reason)
            }
            Disconnect(pending.keys.sorted(), clock())
        }

        fun mayReplay(rpcId: String, newRpcId: Boolean, idempotencyKey: String = ""): Boolean =
            synchronized(lock) {
                val e = entries[rpcId] ?: return false
                if (e.state != State.ACKED) return false
                val o = e.outcome ?: return false
                replayAllowed(e.effect, o, newRpcId, idempotencyKey)
            }

        fun reconcile(remoteIds: Set<String>): Reconciliation = synchronized(lock) {
            val late = entries.values.count { it.note == "late-ack-after-disconnect" }
            val orphans = remoteIds.filter { !entries.containsKey(it) }.sorted()
            val unknown = entries.filter { it.value.state == State.UNKNOWN_OUTCOME }
                .map { it.key }.sorted()
            // Both rates are computed over the whole ledger, not over a set
            // that is known to be all-refused: counting only UNKNOWN entries
            // would make "every refusal is correct" a constructive tautology.
            val refusals = entries.values.count {
                !mayReplay(it.rpcId, newRpcId = true, idempotencyKey = "k")
            }
            val allowed = entries.values.count {
                mayReplay(it.rpcId, newRpcId = true, idempotencyKey = "k")
            }
            Reconciliation(late, orphans, unknown, refusals, allowed)
        }

        fun snapshot(): List<Entry> = synchronized(lock) { entries.values.toList() }

        fun stats(): Stats = synchronized(lock) {
            val v = entries.values
            Stats(
                sent = v.size,
                acked = v.count { it.state == State.ACKED },
                cancelled = v.count { it.state == State.CANCELLED },
                unknown = v.count { it.state == State.UNKNOWN_OUTCOME },
                isErrorResults = v.count { it.outcome == Outcome.IS_ERROR },
                lateAcks = lateAcks,
                replayRefusals = v.count {
                    !mayReplay(it.rpcId, newRpcId = true, idempotencyKey = "k")
                },
                replayAllowedWithNewId = v.count {
                    mayReplay(it.rpcId, newRpcId = true, idempotencyKey = "k")
                },
            )
        }

        fun reset() = synchronized(lock) {
            entries.clear()
            lateAcks = 0
        }
    }

    /** Shared host-layer ledger. */
    val shared = Ledger()

    fun line(): String {
        val s = shared.stats()
        return buildString(360) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"inflight_sent\":").append(s.sent)
            append(",\"inflight_acked\":").append(s.acked)
            append(",\"inflight_cancelled\":").append(s.cancelled)
            append(",\"inflight_unknown\":").append(s.unknown)
            append(",\"is_error_results\":").append(s.isErrorResults)
            append(",\"late_acks\":").append(s.lateAcks)
            append(",\"replay_refusals\":").append(s.replayRefusals)
            append(",\"replay_allowed_with_new_id\":").append(s.replayAllowedWithNewId)
            append(",\"evidence_note\":\"jvm-ledger-no-live-streamable-http-session\"")
            append('}')
        }
    }
}
