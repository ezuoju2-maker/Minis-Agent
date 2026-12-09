package com.openminis.app.data.session.contract

/**
 * Machine-readable capability contract for the session-persistence surface
 * (user-sequence board 13).
 *
 * Boards 08 / 09 / 10 / 11 / 12 declared 17 (9/2/6), 18 (10/2/6),
 * 19 (11/2/6), 20 (12/2/6) and 21 (13/2/6). Board 13 declares
 * **22 (14/2/6)** — one more PROVIDED row. `requiredGates()` grows from 43
 * to **44**.
 *
 * Numbering note: the repo's internal `board` labels are a different
 * coordinate system. `docs/roadmap.md` has `## Sandbox execution (boards 8
 * and 13)` and `## Sandbox runtime audit (board 13)`, `docs/mcp.md` has
 * `## Cross-server isolation (board 12)`, and `docs/security.md` has a
 * section with the same label. This contract uses the user's 24-board
 * sequence and the policy version `board13-1`; no historical label is
 * renamed.
 *
 * This surface is one of the thickest in the repo. Room `minis.db` v14 with
 * 16 migrations (three explicit downgrades), `DatabaseVersionGuard` refusing
 * a newer on-disk schema, incremental `appendMessage`, a blob/CursorWindow
 * row-by-row paging fallback, `interruptedSessionIds()` crash recovery, a
 * turn-error carrier, compaction markers, a cycle-safe session tree,
 * recursive subtree deletion with running-job cancellation, session-file GC
 * with no-follow symlink protection, a full-copy fork with compact-marker id
 * remapping, sharded JSONL backup export/import, temp+rename atomic writes in
 * six places, and a bounded file checkpoint. Declaring any of that ABSENT
 * would erase existing work.
 *
 * The 2 PARTIAL rows are exactly the two directions board 13 improves without
 * finishing:
 *  - **Message ordering / idempotency** gains `SessionOrderGuard` (one
 *    canonical total order, collision-aware allocation, in-place upsert that
 *    preserves the original position, keyset cursor paging), but the DAO is
 *    not rewired and no DB-generated `sequence_id` is added.
 *  - **Event sourcing / lineage** gains `SessionLineageLedger` (append-only
 *    log, projection replay, request-reconstruction invariant, prefix fork
 *    with boundary checks), but the ledger is in-memory and advisory; Room
 *    remains the durable store and `duplicateSession()` still copies rows.
 *
 * The 6 ABSENT rows are repo-wide zero hits or documented limitations:
 * explicit WAL / fsync configuration on the main DB, cursor pagination,
 * a runtime request-rebuild invariant, prefix-fork lineage metadata,
 * multi-device CRDT convergence, and a session retention / archive policy.
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * org.json, no network.
 */
object SessionSurfaceContract {

    const val TAG = "session-surface"
    const val POLICY_VERSION = "board13-1"
    const val DB_VERSION = 14
    const val MIGRATION_COUNT = 16
    const val DOWNGRADE_MIGRATIONS = 3
    const val SESSION_TABLES = 5
    const val PROVIDED_COUNT = 14
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        ROOM_SINGLE_LEDGER,
        SCHEMA_MIGRATION_GUARD,
        INCREMENTAL_APPEND,
        PAGED_LOAD_BLOB_FALLBACK,
        CRASH_INTERRUPTION_RECOVERY,
        TURN_ERROR_CARRIER,
        COMPACTION_MARKERS,
        SESSION_TREE_CYCLE_SAFETY,
        SUBTREE_DELETE_JOB_CANCEL,
        SESSION_FILE_GC,
        FORK_COPY_MARKER_REMAP,
        JSONL_BACKUP_EXPORT_IMPORT,
        ATOMIC_TEMP_RENAME,
        SESSION_CHECKPOINT_SNAPSHOT,
        MESSAGE_ORDER_IDEMPOTENCY,
        EVENT_SOURCING_LINEAGE,
        EXPLICIT_WAL_FSYNC,
        CURSOR_PAGINATION,
        LOG_RECONSTRUCTION_RUNTIME_INVARIANT,
        PREFIX_FORK_LINEAGE_METADATA,
        MULTI_DEVICE_CRDT_SYNC,
        SESSION_RETENTION_ARCHIVE,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.ROOM_SINGLE_LEDGER, Status.PROVIDED,
            "data/db/AppDatabase.kt declares @Database(version = 14, exportSchema = true) over ChatSessionEntity / MessageEntity / CompactMarkerEntity / WebAppShortcutEntity / FolderEntity with one singleton getInstance(); ChatDao exposes 60+ queries and two Flow observers"),
        GapFact(Gap.SCHEMA_MIGRATION_GUARD, Status.PROVIDED,
            "AppDatabase.allMigrations holds 16 Migration objects (1_2 … 13_14) including three explicit downgrades (12_11 / 13_12 / 14_13); DatabaseVersionGuard.CODE_DB_VERSION = 14, readOnDiskVersion() probes the file read-only and evaluate() returns SHOW_NEWER_DB_GUIDANCE for an unhandled newer schema; DatabaseVersionGuardTest pins it"),
        GapFact(Gap.INCREMENTAL_APPEND, Status.PROVIDED,
            "ChatRepository.appendMessage() inserts exactly one MessageEntity row (UUID id, nextSortOrder, capped partsJson, model snapshot) and only touches sessions.last_message / updated_at afterwards — no full-history rewrite; 0 hits for a read-modify-write of the whole message list"),
        GapFact(Gap.PAGED_LOAD_BLOB_FALLBACK, Status.PROVIDED,
            "ChatRepository.loadMessages() pages with LOAD_PAGE_SIZE via dao.loadMessagesPage(offset, limit), catches SQLiteBlobTooBigException and a CursorWindow IllegalStateException, and degrades to loadPageRowByRow() one row at a time; safe-mode (CrashFrequencyDetector) skips the load instead of crashing"),
        GapFact(Gap.CRASH_INTERRUPTION_RECOVERY, Status.PROVIDED,
            "ChatRepository.interruptedSessionIds() scans lastMessageTailPerSession() and classifies USER tails that are all toolResult / the 'user stopped the previous response' reminder, plus ASSISTANT tails containing toolUse; ClearChatTouchesSessionTest and ConcurrentSessionStartTest pin the surrounding recovery"),
        GapFact(Gap.TURN_ERROR_CARRIER, Status.PROVIDED,
            "ChatRepository.persistTurnError() walks at most MAX_TURN_ERROR_SCAN=500 newest-first rows via errorTargetStep(), stamps an existing assistant row or inserts a dedicated MessageEntity with ERROR_CARRIER_PARTS_JSON = \"[]\"; ErrorPersistCurrentTurnTest and ToolDurationPersistTest pin it"),
        GapFact(Gap.COMPACTION_MARKERS, Status.PROVIDED,
            "CompactMarkerEntity carries summary / firstKeptSortOrder / compactedCount / uiBoundarySortOrder / boundaryMessageId / firstKeptMessageId / lastCompactedMessageId / version; ChatDao has insertCompactMarker(ABORT) / updateCompactMarker / latestCompactMarker / listCompactMarkers; context-engineering.md describes the pressure ladder"),
        GapFact(Gap.SESSION_TREE_CYCLE_SAFETY, Status.PROVIDED,
            "data/session/SessionTree.descendantsDeepestFirst() walks childrenOf with a seen set, rootOf() detects a cycle and returns the current id, aggregateToRoots() sums sizes per root; SessionTreeTest pins descendants, cycles and root aggregation"),
        GapFact(Gap.SUBTREE_DELETE_JOB_CANCEL, Status.PROVIDED,
            "ChatRepository.deleteSession() resolves sessionSubtreeIds() deepest-first, cancels any AgentJobRegistry.jobForSession(sid) with reason 'parent-deleted', then deleteSessionOnly() removes messages and the session row; MessageEntity/CompactMarkerEntity declare ON DELETE CASCADE"),
        GapFact(Gap.SESSION_FILE_GC, Status.PROVIDED,
            "data/session/SessionStorage.deleteFilesDetailed() wipes the session dir and media dirs with deleteTreeNoFollow() (NOFOLLOW_LINKS + walkFileTree) and reports freed bytes / failedPaths; OrphanedSessionFiles.kt / OrphanChildSweeper.kt and ChatDao.orphanChildSessionIds() find orphans; DirectorySizeSymlinkTest and Review0923SessionStorageSymlinkTest pin symlink safety"),
        GapFact(Gap.FORK_COPY_MARKER_REMAP, Status.PROVIDED,
            "SessionForkManager.duplicateSession() copies every message via appendMessage, builds oldToNewId / oldToNewSort maps, remaps firstKeptMessageId / lastCompactedMessageId / boundaryMessageId and firstKeptSortOrder on each CompactMarkerEntity, and skips a marker whose referenced id is dangling; CrossPlatformSessionShapeTest and SessionExporterTest pin the shape"),
        GapFact(Gap.JSONL_BACKUP_EXPORT_IMPORT, Status.PROVIDED,
            "BackupExporter streams SessionV2 / MessageV2 / CompactMarkerV2 / FolderV2 records through BackupJsonlWriter (64 MiB shards); BackupImporter unwraps 'session' envelopes, dao.insertSession / dao.insertMessage / compact_markers, then PRAGMA wal_checkpoint(TRUNCATE); BackupFormat.CURRENT = \"minisbak/1\""),
        GapFact(Gap.ATOMIC_TEMP_RENAME, Status.PROVIDED,
            "temp-file + renameTo is used in six places: agent/SoulStore.kt, agent/jobs/SubAgentTermination.kt, backup/BackupExporter.kt (partial.renameTo(out)), backup/BackupHistory.kt (STORE_NAME.tmp / .bak.tmp), backup/BackupRestoreFiles.kt (.restore-<UUID>.tmp) and browser/lightpanda/LightPandaInstaller.kt"),
        GapFact(Gap.SESSION_CHECKPOINT_SNAPSHOT, Status.PROVIDED,
            "sandbox/checkpoint/SessionCheckpoint.kt keeps a bounded (maxFiles=200, maxBytes=4 MiB) before/after file map with per-file truncation, restorePlan() / revertPlan(path) / forget() / markRestored() and a LinkedHashMap trim; SessionCheckpointTest pins the bounds and plans"),

        GapFact(Gap.MESSAGE_ORDER_IDEMPOTENCY, Status.PARTIAL,
            "board 13 adds SessionOrderGuard: one CANONICAL comparator (sortOrder, createdAt, id), allocate() that detects a claimed sort_order occupied by a different id, upsert() that keeps the stored createdAt / sortOrder instead of REPLACE-rebuilding the row, cursorPage() keyset paging over a canonically sorted list, and orderingDiagnosis() over the two observed ORDER BY strings",
            residual = "ChatDao.insertMessage still uses OnConflictStrategy.REPLACE; nextSortOrder() is still COALESCE(MAX(sort_order),-1)+1 with no DB-generated sequence_id / AUTOINCREMENT (0 hits in the data layer); observeMessages()/loadMessages() still ORDER BY sort_order ASC while loadMessagesPage() uses sort_order ASC, created_at ASC — two ordering contracts remain in the DAO; the guard is in-memory and advisory, not wired into the SQL",
            mitigation = "the guard logs every allocate / upsert / page decision as redacted NDJSON, and ChatRepository.appendMessage() / loadMessages() consume its verdicts; a collision forces a re-read of MAX instead of inserting a silent tie"),
        GapFact(Gap.EVENT_SOURCING_LINEAGE, Status.PARTIAL,
            "board 13 adds SessionLineageLedger: an append-only per-session log with monotonic seq, replay() that rebuilds a message projection and reports gaps / duplicates / out-of-order events, deriveMessages() that excludes log-only TITLE / CHECKPOINT / TURN events, reconstructionCheck() for the request-rebuild invariant, and fork() that validates a boundary ending outside an open turn before emitting Lineage(parentSessionId, childSessionId, boundarySeq, seedLength)",
            residual = "the ledger is in memory only and is NOT the durable source of truth — Room still is; deriveMessages / SessionEvent / event_log / projection / last_event_sequence / seedLength / INVALID_BOUNDARY / OPEN_TURN are 0 hits in the pre-existing repo; duplicateSession() still performs a full row copy and does not write parentSessionId (that field is used for AgentJobRegistry.ChildOfCurrent sub-agent jobs); there is no runtime desync check against the actually-sent buildRequest messages",
            mitigation = "ChatRepository.appendMessage() appends an event and checks the reconstruction invariant; SessionForkManager.duplicateSession() records a fork verdict with lineage metadata before copying; every decision emits a redacted NDJSON line with no message content"),

        GapFact(Gap.EXPLICIT_WAL_FSYNC, Status.ABSENT,
            "0 hits for journal_mode / synchronous / setJournalMode / FileDescriptor.sync / force(true) / AtomicFile on the main session DB; only speech/correction/VoiceCorrectionDb.kt sets PRAGMA journal_mode = WAL and synchronous = NORMAL, and BackupImporter runs PRAGMA wal_checkpoint(TRUNCATE) after a restore — so WAL is implicit in Room, never declared or verified for minis.db",
            residual = "the 2026 Android durability protocol is temp file in the same directory → full write → FileDescriptor.sync() / FileChannel.force(true) → atomic rename; AtomicFile.finishWrite() fsyncs before rename. The repo has temp+rename in six places but no explicit fsync step anywhere, and BackupJsonlWriter.close() only flush()+close() while rollover() opens the shard with a plain outputStream() that overwrites in place — a crash mid-export can leave a half-written JSONL shard",
            mitigation = "Room/SQLite transactions already give the main DB atomic commit semantics; the six temp+rename call sites keep the previous file intact if a write is interrupted before the rename"),
        GapFact(Gap.CURSOR_PAGINATION, Status.ABSENT,
            "0 hits for after_seq / nextCursor / has_more / last_read_message_id / keyset on the session message path; ChatDao.loadMessagesPage() and loadMessagesPageInRange() are LIMIT :limit OFFSET :offset, and ChatRepository.loadMessagePage() exposes an Int offset",
            residual = "2026 storage guidance uses a server-generated sequence_id with a shared (created_at, sequence_id) ordering for both listing and 'before' cursor pages, an opaque cursor the client does not interpret, has_more, and one last_read_message_id per session with unread computed by EXISTS rather than per-row UPDATE. OFFSET paging shifts when a row is inserted mid-read, and a tie in the same clock tick has no stable position",
            mitigation = "SessionOrderGuard.cursorPage() supplies a keyset page with a stable cursor, hasMore and duplicate dropping over the canonical order, but it is not yet the DAO's paging contract"),
        GapFact(Gap.LOG_RECONSTRUCTION_RUNTIME_INVARIANT, Status.ABSENT,
            "0 hits for deriveMessages / log-reconstruction desync / invariant.ts / last_event_sequence in the repo before board 13; the request is assembled by provider.buildRequest from an in-memory history array, not from a persisted log",
            residual = "event-sourced designs deep-compare the actual request messages against session.deriveMessages() and the logged request/header on every llm/stream, failing with a typed 'log-reconstruction desync' on any divergence. There is no such runtime check, so a history array that drifts from what is persisted is undetectable until a replay produces a different answer",
            mitigation = "SessionLineageLedger.reconstructionCheck() implements the comparison and ChatRepository.appendMessage() logs its verdict; the check is on the persistence path, not yet at provider.buildRequest"),
        GapFact(Gap.PREFIX_FORK_LINEAGE_METADATA, Status.ABSENT,
            "0 hits for seedLength / seed_length / forkBoundary / INVALID_BOUNDARY / OPEN_TURN in the pre-existing repo; SessionForkManager.duplicateSession() calls chatRepository.createSession() without parentSessionId and copies every row",
            residual = "a log-backed fork selects a PREFIX of the source log by an inclusive seq boundary, requires the prefix to end outside an open turn, and emits lineage metadata (parentSession, seedLength) so replay and fork share one code path. A full copy produces an independent history with no ancestry, and the copy's compact markers must be remapped id-by-id instead of being inherited",
            mitigation = "SessionForkManager.duplicateSession() now records a SessionLineageLedger.fork() verdict with boundary, seedLength and typed rejection reasons before the copy; the copy itself is intentionally unchanged this board"),
        GapFact(Gap.MULTI_DEVICE_CRDT_SYNC, Status.ABSENT,
            "0 hits for CRDT / Loro / vectorClock / versionVector / mergeReplica / ignoreUnknownProperties repo-wide; the store is a single on-device Room database with UUID primary keys",
            residual = "local-first multi-device designs model session history as a CRDT document so concurrent edits converge without central arbitration, and explicitly tolerate unknown root fields so an older client is not locked out by a newer one. There is no sync plane, no durable-vs-ephemeral split, no forward-compat regression test, and no conflict resolution for two devices editing the same session",
            mitigation = "backup export/import is the only cross-device path today, and it is a whole-package replace/merge rather than a convergent replica"),
        GapFact(Gap.SESSION_RETENTION_ARCHIVE, Status.ABSENT,
            "0 hits for a retention policy / KEEP / archive / trim on session messages; orphanChildSessionIds() and OrphanedSessionFiles only reclaim files and rows whose parent no longer exists",
            residual = "there is no bounded retention for old sessions, no WAL / KEEP + TRIM style reclamation, no archive-on-compaction that creates a child session pointing at the parent via parent_session_id, and no periodic VACUUM/COMPACT for the main DB; a long-lived device grows messages and the JSONL shard history without a policy. ChatDao.deleteMessagesAfter() exists but is an explicit user edit, not retention",
            mitigation = "CompactMarkerEntity already keeps a summary plus firstKeptSortOrder, which is the raw material an archive policy would build on; SessionCheckpoint bounds its own snapshot to 200 files / 4 MiB"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += listOf(
            "room_single_ledger", "schema_migration_guard", "incremental_append",
            "paged_load_blob_fallback", "crash_interruption_recovery", "turn_error_carrier",
            "compaction_markers", "session_tree_cycle_safety", "subtree_delete_job_cancel",
            "session_file_gc", "fork_copy_marker_remap", "jsonl_backup_export_import",
            "atomic_temp_rename", "session_checkpoint_snapshot", "accumulated_board12_contract",
        )
        if (status(Gap.MESSAGE_ORDER_IDEMPOTENCY) != Status.PROVIDED) {
            gates += listOf("canonical_total_order", "sort_order_collision", "idempotent_upsert",
                "preserve_original_timestamp", "cursor_page_gap", "two_ordering_contracts_gap",
                "dao_not_rewired", "no_db_sequence_id")
        }
        if (status(Gap.EVENT_SOURCING_LINEAGE) != Status.PROVIDED) {
            gates += listOf("append_only_log", "monotonic_seq", "projection_replay",
                "reconstruction_invariant", "prefix_fork_boundary", "log_only_title_events",
                "memory_only_ledger", "fork_still_full_copy")
        }
        gates += listOf(
            "explicit_wal_gap", "fsync_rename_gap",
            "after_seq_gap", "has_more_gap",
            "runtime_desync_gap", "build_request_unwired",
            "seed_length_gap", "parent_session_fork_gap",
            "crdt_convergence_gap", "forward_compat_gap",
            "retention_policy_gap", "wal_reclaim_gap",
        )
        gates += "session_surface_audit_line"
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No message text, no parts_json. */
    fun line(modelId: String = ""): String = buildString(760) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(96))).append('"')
        }
        append(",\"db_version\":").append(DB_VERSION)
        append(",\"migrations\":").append(MIGRATION_COUNT)
        append(",\"downgrade_migrations\":").append(DOWNGRADE_MIGRATIONS)
        append(",\"session_tables\":").append(SESSION_TABLES)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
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
