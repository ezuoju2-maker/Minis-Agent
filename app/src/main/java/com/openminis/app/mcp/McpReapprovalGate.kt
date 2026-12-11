package com.openminis.app.mcp

/**
 * Fail-closed bridge between `notifications/tools/list_changed` and the
 * tool-definition pin (board 08 follow-up).
 *
 * `ToolDefinitionGuard` already detects DEFINITION_CHANGED, but previously the
 * pin was compared only the next time `definitions()` happened to be called.
 * A server that changes its tools after approval could therefore keep serving
 * the old approved definition until the user manually refreshed. This gate
 * makes the notification matter:
 *
 *  - a list_changed notification marks the server STALE;
 *  - while STALE, a call is refused until a fresh `tools/list` is ingested;
 *  - a re-list whose hash differs demands explicit re-approval;
 *  - an identical hash clears the stale flag (the notification was a no-op).
 *
 * It does not render a full-description approval UI and does not subscribe to
 * the notification itself; the caller still has to deliver the event. Those
 * remain ABSENT in `McpSurfaceContract` and are recorded as residual gaps.
 *
 * Pure JVM, bounded and synchronised. No Android, no network, no tokens.
 */
class McpReapprovalGate(private val maxServers: Int = 32) {

    init {
        require(maxServers > 0) { "maxServers must be positive" }
    }

    enum class State { FRESH, STALE, REAPPROVAL_REQUIRED }

    data class Decision(val allowed: Boolean, val reason: String, val state: State)

    private data class Record(var hash: String, var state: State, var changes: Int)

    private val lock = Any()
    private val records = LinkedHashMap<String, Record>()

    /** Publish (or republish) a definition hash for one server. */
    fun pin(server: String, hash: String): Boolean = synchronized(lock) {
        if (hash.isBlank()) return@synchronized false
        val id = server.trim().lowercase()
        if (id.isEmpty()) return@synchronized false
        val existing = records[id]
        if (existing == null) {
            if (records.size >= maxServers) return@synchronized false
            records[id] = Record(hash, State.FRESH, 0)
        } else {
            val changed = existing.hash != hash
            if (changed) {
                existing.changes += 1
                existing.hash = hash
                existing.state = State.REAPPROVAL_REQUIRED
            }
            // Re-publishing the same hash never clears STALE or an outstanding
            // re-approval: only a real re-list or an explicit human approval can.
        }
        true
    }

    /** A list_changed notification: force a re-list before the next call. */
    fun onListChanged(server: String): Boolean = synchronized(lock) {
        val record = records[server.trim().lowercase()] ?: return@synchronized false
        if (record.state == State.REAPPROVAL_REQUIRED) return@synchronized true
        record.state = State.STALE
        true
    }

    /** Whether a tool call on this server may proceed right now. */
    fun check(server: String): Decision = synchronized(lock) {
        val record = records[server.trim().lowercase()]
            ?: return@synchronized Decision(false, "unpinned-server", State.STALE)
        when (record.state) {
            State.FRESH -> Decision(true, "pin-current", State.FRESH)
            State.STALE -> Decision(false, "tools-list-changed-relist-required", State.STALE)
            State.REAPPROVAL_REQUIRED ->
                Decision(false, "definition-changed-reapproval-required", State.REAPPROVAL_REQUIRED)
        }
    }

    /** Feed a fresh `tools/list`. An unchanged hash clears the stale flag. */
    fun relist(server: String, hash: String): Decision = synchronized(lock) {
        if (hash.isBlank()) {
            return@synchronized Decision(false, "empty-definition-hash", State.STALE)
        }
        val id = server.trim().lowercase()
        val record = records[id]
        if (record == null) {
            if (records.size >= maxServers) {
                return@synchronized Decision(false, "server-limit-reached", State.STALE)
            }
            records[id] = Record(hash, State.FRESH, 0)
            return@synchronized Decision(true, "first-pin", State.FRESH)
        }
        if (record.hash == hash) {
            record.state = State.FRESH
            return@synchronized Decision(true, "pin-unchanged", State.FRESH)
        }
        record.hash = hash
        record.state = State.REAPPROVAL_REQUIRED
        record.changes += 1
        Decision(false, "definition-changed", State.REAPPROVAL_REQUIRED)
    }

    /** Explicit human approval after a definition change. */
    fun approve(server: String): Boolean = synchronized(lock) {
        val record = records[server.trim().lowercase()] ?: return@synchronized false
        if (record.state != State.REAPPROVAL_REQUIRED) return@synchronized false
        record.state = State.FRESH
        true
    }

    fun stateOf(server: String): State? = synchronized(lock) {
        records[server.trim().lowercase()]?.state
    }

    fun size(): Int = synchronized(lock) { records.size }

    fun clear(): Unit = synchronized(lock) { records.clear() }

    /** One bounded NDJSON line. Never writes the definition hash itself. */
    fun line(server: String): String = synchronized(lock) {
        val id = server.trim().lowercase().take(48)
        val record = records[id]
        val state = record?.state ?: State.STALE
        buildString(220) {
            append("{\"event\":\"mcp-reapproval\"")
            append(",\"server\":\"").append(esc(id)).append('"')
            append(",\"state\":\"").append(state.name.lowercase()).append('"')
            append(",\"definition_changes\":").append(record?.changes ?: 0)
            append(",\"pinned\":").append(record != null)
            append(",\"security_boundary\":false")
            append('}')
        }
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
