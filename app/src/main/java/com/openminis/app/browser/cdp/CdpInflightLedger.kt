package com.openminis.app.browser.cdp

/**
 * Bookkeeping for CDP commands that were sent but never answered.
 *
 * A WebSocket disconnect cannot tell "never sent" from "sent, reply lost".
 * Every such command is marked UNKNOWN_OUTCOME and must not be replayed: a
 * navigate or a click may already have happened. Reconnecting rebuilds the
 * target list and reconciles it against the ledger.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
class CdpInflightLedger(private val clock: () -> Long = { System.currentTimeMillis() }) {

    enum class State { SENT, ACKED, UNKNOWN_OUTCOME }

    data class Entry(
        val id: Int,
        val method: String,
        val sentAt: Long,
        val state: State,
        val note: String = "",
    )

    data class Disconnect(val reason: String, val unknownIds: List<Int>, val at: Long) {
        val unknownCount: Int get() = unknownIds.size
    }

    /** A single command whose result became unknown WITHOUT a disconnect:
     *  a timeout or a rejected send. Board 06 recheck: the old client only
     *  removed the pending future, leaving the ledger at SENT and therefore
     *  "retryable" even though a navigate/click may already have happened. */
    data class Unknown(val reason: String, val ids: List<Int>, val at: Long) {
        val unknownCount: Int get() = ids.size
    }

    data class Reconciliation(
        val lateAcks: Int,
        val orphanIds: List<Int>,
        val unknownIds: List<Int>,
        val duplicateIds: Int,
        val timedOutUnknown: Int = 0,
        val shadowedInFlight: Int = 0,
        val untrackedUnknown: Int = 0,
    )

    private val lock = Any()
    private val entries = LinkedHashMap<Int, Entry>()
    private val shadowed = ArrayList<Entry>()
    private var duplicateIds = 0
    private var timedOutUnknown = 0
    private var untrackedUnknown = 0
    private var lastDisconnect: Disconnect? = null

    fun sent(id: Int, method: String): Unit = synchronized(lock) {
        val old = entries[id]
        if (old != null) {
            duplicateIds++
            // Reusing an id while the first command is still in flight used to
            // silently overwrite it: the first command could have taken effect
            // and would never appear in the unknown set. Keep it as a shadow
            // entry so `reconcile` can detect the fault.
            if (old.state == State.SENT) {
                shadowed.add(old.copy(state = State.UNKNOWN_OUTCOME,
                    note = "id-reused-while-inflight"))
            }
        }
        entries[id] = Entry(id, method.take(64), clock(), State.SENT)
    }

    /** Returns true only for a command that was still waiting for its first reply. */
    fun acked(id: Int): Boolean = synchronized(lock) {
        val e = entries[id] ?: return false
        when (e.state) {
            State.SENT -> {
                entries[id] = e.copy(state = State.ACKED)
                true
            }
            State.ACKED -> false
            State.UNKNOWN_OUTCOME -> {
                entries[id] = e.copy(note = "late-ack-after-disconnect")
                false
            }
        }
    }

    /** All unanswered commands become UNKNOWN_OUTCOME; none may be retried. */
    fun disconnect(reason: String): Disconnect = synchronized(lock) {
        val unknown = entries.filter { it.value.state == State.SENT }.map { it.key }
        for (id in unknown) {
            entries[id] = entries.getValue(id).copy(state = State.UNKNOWN_OUTCOME)
        }
        Disconnect(reason.take(120), unknown, clock()).also { lastDisconnect = it }
    }

    /**
     * Legacy state check: "is this id free of an unknown outcome?". It is NOT
     * a send permission — use [mayResend] for that. Kept so the existing
     * interleaving contract stays authoritative.
     */
    fun mayRetry(id: Int): Boolean = synchronized(lock) {
        entries[id]?.state != State.UNKNOWN_OUTCOME
    }

    /** Send permission. An effectful command is never resendable, whether it
     *  was acked, timed out, or never entered the ledger at all. */
    fun mayResend(id: Int, effectful: Boolean): Boolean = synchronized(lock) {
        if (effectful) return false
        val e = entries[id]
        e == null || e.state == State.ACKED
    }

    /** Mark one command's result UNKNOWN without a transport disconnect. */
    fun unknown(id: Int, reason: String): Unknown = synchronized(lock) {
        val e = entries[id]
        if (e == null) {
            untrackedUnknown++
            entries[id] = Entry(id, "<untracked>", clock(),
                State.UNKNOWN_OUTCOME, "untracked-" + reason.take(64))
        } else if (e.state == State.SENT) {
            entries[id] = e.copy(state = State.UNKNOWN_OUTCOME, note = reason.take(64))
            if (reason == "timeout") timedOutUnknown++
        }
        Unknown(reason.take(120), listOf(id), clock())
    }

    /** A reply that arrived after its future was already removed (timeout or
     *  drain). It proves the command reached the peer, not that it is safe to
     *  replay. Record the divergence for the post-reconnect report. */
    fun lateAck(id: Int): Boolean = synchronized(lock) {
        val e = entries[id] ?: return false
        if (e.state != State.UNKNOWN_OUTCOME) return false
        entries[id] = e.copy(note = "late-ack-after-disconnect")
        true
    }

    fun lastDisconnect(): Disconnect? = synchronized(lock) { lastDisconnect }

    /**
     * [remoteIds] is the command/target list the server reports after a
     * reconnect. Anything it claims that we never sent is an orphan.
     */
    fun reconcile(remoteIds: Set<Int>): Reconciliation = synchronized(lock) {
        val late = entries.values.count { it.note == "late-ack-after-disconnect" }
        val orphans = remoteIds.filter { !entries.containsKey(it) }.sorted()
        val unknown = entries.filter { it.value.state == State.UNKNOWN_OUTCOME }.map { it.key }
        Reconciliation(late, orphans, unknown, duplicateIds,
            timedOutUnknown, shadowed.size, untrackedUnknown)
    }

    fun snapshot(): List<Entry> = synchronized(lock) { entries.values.toList() }

    /** One redacted NDJSON line; no method arguments or page data. */
    fun line(d: Disconnect): String = buildString(180) {
        append("{\"event\":\"cdp-inflight\"")
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"unknown_outcome\":").append(d.unknownCount)
        append(",\"at\":").append(d.at)
        append(",\"replay_allowed\":false")
        append('}')
    }

    /** One redacted NDJSON line for a post-reconnect reconciliation. */
    fun line(r: Reconciliation): String = buildString(200) {
        append("{\"event\":\"cdp-reconcile\"")
        append(",\"late_acks\":").append(r.lateAcks)
        append(",\"orphans\":").append(r.orphanIds.size)
        append(",\"unknown_outcome\":").append(r.unknownIds.size)
        append(",\"duplicate_ids\":").append(r.duplicateIds)
        append(",\"timed_out_unknown\":").append(r.timedOutUnknown)
        append(",\"shadowed_in_flight\":").append(r.shadowedInFlight)
        append(",\"untracked_unknown\":").append(r.untrackedUnknown)
        append(",\"replay_allowed\":false")
        append('}')
    }

    /** One redacted NDJSON line for a timeout/send-rejection unknown. */
    fun line(u: Unknown): String = buildString(180) {
        append("{\"event\":\"cdp-unknown\"")
        append(",\"reason\":\"").append(esc(u.reason)).append('"')
        append(",\"unknown_outcome\":").append(u.unknownCount)
        append(",\"at\":").append(u.at)
        append(",\"replay_allowed\":false")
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
