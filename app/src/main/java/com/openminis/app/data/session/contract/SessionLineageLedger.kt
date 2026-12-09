package com.openminis.app.data.session.contract

/**
 * Append-only session log, projection replay, request-reconstruction invariant
 * and prefix-fork lineage (user-sequence board 13).
 *
 * The repo has good tree and backup machinery: `SessionTree` walks a parent
 * map with cycle detection and `subtreeDeepestFirst`; `SessionForkManager.
 * duplicateSession()` copies a session and carefully remaps every
 * `CompactMarkerEntity` id and sort order, skipping dangling markers;
 * `BackupExporter` / `BackupImporter` stream `SessionV2` / `MessageV2` /
 * `CompactMarkerV2` records as sharded JSONL; `SessionCheckpoint` keeps a
 * bounded before/after file snapshot. All of that stays.
 *
 * What is missing is the **log-as-single-source-of-truth** layer described by
 * event-sourced session designs [citation:7][citation:16][citation:12]:
 *
 *  - `deriveMessages` / `SessionEvent` / `event_log` / `projection` /
 *    `last_event_sequence` / `log-reconstruction desync` are 0 hits repo-wide.
 *    The Room `messages` table is a CRUD projection with no log to rebuild it
 *    from, no `last_event_sequence` to validate drift, and no invariant that
 *    checks the actually-sent request against what the log derives.
 *  - `seedLength` / `INVALID_BOUNDARY` / `OPEN_TURN` / `forkBoundary` are 0
 *    hits. `duplicateSession()` is a *full copy* of every row, not a prefix of
 *    the source log plus lineage metadata (`parentSession`, `seedLength`).
 *    `ChatSessionEntity.parentSessionId` exists but is used for sub-agent
 *    `ChildOfCurrent` jobs, not for forks; the copy does not set it.
 *  - `CRDT` / `vectorClock` / `versionVector` / `mergeReplica` are 0 hits —
 *    no multi-device convergence story, no unknown-field forward-compat rule.
 *
 * This object models the missing semantics as a pure-JVM, in-memory,
 * per-session append-only log. It is **advisory**: Room remains the durable
 * store. `append()` enforces a monotonic sequence, `replay()` rebuilds a
 * projection and reports gaps / duplicates / out-of-order rows,
 * `reconstructionCheck()` is the request-rebuild invariant, and `fork()`
 * validates a boundary that must end outside an open turn before emitting
 * lineage metadata. `Title` / `Checkpoint` / `Turn` events are log-only: they
 * never enter `deriveMessages()`, so a late title cannot change the model
 * history or the cache prefix [citation:9].
 *
 * Every audit line is redacted NDJSON with `security_boundary: false` — only
 * event counts, sequence numbers and content-free fingerprints are written.
 */
object SessionLineageLedger {

    const val TAG = "session-lineage"
    const val POLICY_VERSION = "board13-1"
    const val MAX_EVENTS_PER_SESSION = 20_000

    enum class EventKind {
        USER_MESSAGE, ASSISTANT_MESSAGE, TOOL_CALL, TOOL_RESULT,
        COMPACTION, TITLE, CHECKPOINT, TURN_START, TURN_END,
    }

    enum class AppendResult { OK, SEQ_GAP, DUPLICATE_SEQ, OUT_OF_ORDER, CAP_EXCEEDED }
    enum class Reconstruction { MATCH, DESYNC }
    enum class ForkResult { OK, INVALID_BOUNDARY, OPEN_TURN, EMPTY_SOURCE, CAP_EXCEEDED }

    private val LOG_ONLY = setOf(EventKind.TITLE, EventKind.CHECKPOINT,
        EventKind.TURN_START, EventKind.TURN_END)

    data class SessionEvent(
        val seq: Long,
        val kind: EventKind,
        val refId: String,
        val fingerprint: String,
        val turnId: String? = null,
    ) {
        val modelVisible: Boolean get() = kind !in LOG_ONLY
    }

    data class AppendVerdict(
        val sessionId: String,
        val result: AppendResult,
        val seq: Long,
        val expectedSeq: Long,
        val reason: String,
        val totalEvents: Int,
    ) {
        val accepted: Boolean get() = result == AppendResult.OK
    }

    data class Projection(
        val sessionId: String,
        val messages: List<String>,
        val gaps: Int,
        val duplicates: Int,
        val outOfOrder: Int,
        val lastSeq: Long,
        val logOnlyEvents: Int,
    ) {
        val clean: Boolean get() = gaps == 0 && duplicates == 0 && outOfOrder == 0
        val size: Int get() = messages.size
    }

    data class ReconstructionVerdict(
        val sessionId: String,
        val result: Reconstruction,
        val derivedSize: Int,
        val actualSize: Int,
        val firstDiffIndex: Int,
        val reason: String,
    ) {
        val desynced: Boolean get() = result == Reconstruction.DESYNC
    }

    data class Lineage(
        val parentSessionId: String,
        val childSessionId: String,
        val boundarySeq: Long,
        val seedLength: Int,
        val forkedEvents: Int,
    )

    data class ForkVerdict(
        val sessionId: String,
        val result: ForkResult,
        val lineage: Lineage? = null,
        val reason: String,
    ) {
        val accepted: Boolean get() = result == ForkResult.OK
    }

    private val logs = HashMap<String, MutableList<SessionEvent>>()

    private fun key(raw: String): String = raw.trim().lowercase().ifEmpty { "unnamed" }

    @Synchronized fun reset() { logs.clear() }

    @Synchronized fun size(): Int = logs.size

    @Synchronized fun events(sessionId: String): List<SessionEvent> =
        logs[key(sessionId)]?.toList() ?: emptyList()

    @Synchronized
    fun append(sessionId: String, event: SessionEvent): AppendVerdict {
        val k = key(sessionId)
        val list = logs.getOrPut(k) { ArrayList() }
        val expected = (list.lastOrNull()?.seq ?: 0L) + 1L
        // OUT_OF_ORDER is reported by replay(), which can inspect a whole
        // externally supplied list; append() only ever sees one event at a
        // time, so a non-monotonic seq is either a duplicate or a gap.
        val result = when {
            event.seq < expected -> AppendResult.DUPLICATE_SEQ
            event.seq > expected -> AppendResult.SEQ_GAP
            list.size >= MAX_EVENTS_PER_SESSION -> AppendResult.CAP_EXCEEDED
            else -> AppendResult.OK
        }
        if (result == AppendResult.OK) list.add(event)
        return AppendVerdict(k, result, event.seq, expected,
            result.name.lowercase(), list.size)
    }

    /**
     * Rebuild the message projection from the log alone. A bad projection can
     * be regenerated this way; a CRUD table can only be restored from a backup.
     * [citation:16]
     */
    @Synchronized
    fun replay(sessionId: String, events: List<SessionEvent>? = null): Projection {
        val k = key(sessionId)
        val src = events ?: logs[k]?.toList() ?: emptyList()
        val seen = HashSet<Long>()
        var duplicates = 0
        var outOfOrder = 0
        var prev = 0L
        val accepted = ArrayList<SessionEvent>(src.size)
        for (e in src) {
            if (!seen.add(e.seq)) { duplicates++; continue }
            if (e.seq < prev) outOfOrder++
            prev = maxOf(prev, e.seq)
            accepted.add(e)
        }
        val sorted = accepted.sortedBy { it.seq }
        val lastSeq = sorted.lastOrNull()?.seq ?: 0L
        var gaps = 0
        for (i in 1 until sorted.size) {
            val delta = sorted[i].seq - sorted[i - 1].seq
            if (delta > 1) gaps += (delta - 1).toInt()
        }
        val messages = sorted.filter { it.modelVisible }.map { it.fingerprint }
        val logOnly = sorted.size - messages.size
        return Projection(k, messages, gaps, duplicates, outOfOrder, lastSeq, logOnly)
    }

    /** The message list a request MUST be built from. Log-only events excluded. */
    fun deriveMessages(sessionId: String): List<String> = replay(sessionId).messages

    /**
     * Request-rebuild invariant: compare the derived message list with the one
     * the runtime actually sent. Any divergence is a desync — the request was
     * assembled from an array that had drifted away from the log. [citation:7]
     */
    fun reconstructionCheck(
        sessionId: String,
        derived: List<String>,
        actual: List<String>,
    ): ReconstructionVerdict {
        val k = key(sessionId)
        val n = minOf(derived.size, actual.size)
        var firstDiff = -1
        for (i in 0 until n) {
            if (derived[i] != actual[i]) { firstDiff = i; break }
        }
        if (firstDiff < 0 && derived.size != actual.size) firstDiff = n
        val match = firstDiff < 0
        return ReconstructionVerdict(k,
            if (match) Reconstruction.MATCH else Reconstruction.DESYNC,
            derived.size, actual.size, firstDiff,
            if (match) "log-reconstruction-match" else "log-reconstruction-desync")
    }

    /**
     * A fork is a PREFIX of the source log plus lineage metadata, and the
     * boundary must end outside an open turn. A full-row copy with remapped
     * ids is a different operation and loses the ancestry. [citation:7][citation:12]
     */
    fun fork(
        sourceSessionId: String,
        childSessionId: String,
        boundarySeq: Long,
        events: List<SessionEvent>? = null,
        turnOpenAtBoundary: Boolean = false,
    ): ForkVerdict {
        val k = key(sourceSessionId)
        val src = events ?: logs[k]?.toList() ?: emptyList()
        if (src.isEmpty()) return ForkVerdict(k, ForkResult.EMPTY_SOURCE,
            reason = "empty-source-log")
        if (src.size >= MAX_EVENTS_PER_SESSION) return ForkVerdict(k,
            ForkResult.CAP_EXCEEDED, reason = "source-log-at-cap")
        val last = src.maxOf { it.seq }
        if (boundarySeq <= 0L || boundarySeq > last) {
            return ForkVerdict(k, ForkResult.INVALID_BOUNDARY,
                reason = "boundary-outside-log-range")
        }
        val prefix = src.filter { it.seq <= boundarySeq }.sortedBy { it.seq }
        if (prefix.isEmpty()) return ForkVerdict(k, ForkResult.INVALID_BOUNDARY,
            reason = "empty-prefix")
        if (turnOpenAtBoundary) return ForkVerdict(k, ForkResult.OPEN_TURN,
            reason = "prefix-ends-inside-open-turn")
        // Also refuse a boundary that lands between TURN_START and TURN_END.
        var depth = 0
        for (e in prefix) {
            if (e.kind == EventKind.TURN_START) depth++
            if (e.kind == EventKind.TURN_END) depth = (depth - 1).coerceAtLeast(0)
        }
        if (depth > 0) return ForkVerdict(k, ForkResult.OPEN_TURN,
            reason = "unbalanced-turn-in-prefix")
        val lineage = Lineage(k, key(childSessionId), boundarySeq,
            prefix.size, prefix.size)
        return ForkVerdict(k, ForkResult.OK, lineage, "prefix-fork-with-lineage")
    }

    // ---- audit ---------------------------------------------------------------

    fun line(v: AppendVerdict): String = buildString(300) {
        append("{\"event\":\"").append(TAG).append("-append\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"session\":\"").append(esc(v.sessionId.take(16))).append('"')
        append(",\"result\":\"").append(v.result.name.lowercase()).append('"')
        append(",\"seq\":").append(v.seq)
        append(",\"expected_seq\":").append(v.expectedSeq)
        append(",\"total_events\":").append(v.totalEvents)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun projectionLine(p: Projection): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append("-replay\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"session\":\"").append(esc(p.sessionId.take(16))).append('"')
        append(",\"messages\":").append(p.size)
        append(",\"gaps\":").append(p.gaps)
        append(",\"duplicates\":").append(p.duplicates)
        append(",\"out_of_order\":").append(p.outOfOrder)
        append(",\"last_seq\":").append(p.lastSeq)
        append(",\"log_only\":").append(p.logOnlyEvents)
        append(",\"clean\":").append(p.clean)
        append(",\"security_boundary\":false")
        append('}')
    }

    fun reconstructionLine(v: ReconstructionVerdict): String = buildString(300) {
        append("{\"event\":\"").append(TAG).append("-reconstruction\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"session\":\"").append(esc(v.sessionId.take(16))).append('"')
        append(",\"result\":\"").append(v.result.name.lowercase()).append('"')
        append(",\"derived_size\":").append(v.derivedSize)
        append(",\"actual_size\":").append(v.actualSize)
        append(",\"first_diff_index\":").append(v.firstDiffIndex)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun forkLine(v: ForkVerdict): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append("-fork\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"session\":\"").append(esc(v.sessionId.take(16))).append('"')
        append(",\"result\":\"").append(v.result.name.lowercase()).append('"')
        append(",\"child\":\"").append(esc((v.lineage?.childSessionId ?: "").take(16))).append('"')
        append(",\"boundary_seq\":").append(v.lineage?.boundarySeq ?: -1L)
        append(",\"seed_length\":").append(v.lineage?.seedLength ?: -1)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(200) {
        append("{\"event_kinds\":").append(EventKind.values().size)
        append(",\"append_results\":").append(AppendResult.values().size)
        append(",\"fork_results\":").append(ForkResult.values().size)
        append(",\"reconstruction_states\":").append(Reconstruction.values().size)
        append(",\"max_events_per_session\":").append(MAX_EVENTS_PER_SESSION)
        append(",\"sessions_in_memory\":").append(size())
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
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
