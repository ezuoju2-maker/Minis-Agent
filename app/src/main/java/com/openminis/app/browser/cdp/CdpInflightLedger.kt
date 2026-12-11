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

    data class Reconciliation(
        val lateAcks: Int,
        val orphanIds: List<Int>,
        val unknownIds: List<Int>,
        val duplicateIds: Int,
    )

    private val lock = Any()
    private val entries = LinkedHashMap<Int, Entry>()
    private var duplicateIds = 0
    private var lastDisconnect: Disconnect? = null

    fun sent(id: Int, method: String): Unit = synchronized(lock) {
        if (entries.containsKey(id)) duplicateIds++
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

    fun mayRetry(id: Int): Boolean = synchronized(lock) {
        entries[id]?.state != State.UNKNOWN_OUTCOME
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
        Reconciliation(late, orphans, unknown, duplicateIds)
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
