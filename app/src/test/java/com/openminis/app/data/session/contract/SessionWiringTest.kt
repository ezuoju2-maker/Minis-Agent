package com.openminis.app.data.session.contract

import com.openminis.app.ProductionSources
import com.openminis.app.data.session.contract.SessionSurfaceContract.Gap
import com.openminis.app.data.session.contract.SessionSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SessionWiringTest {

    private val M = SessionSurfaceContract

    // ---- capability contract ------------------------------------------------

    @Test fun `there are 22 capabilities with 14 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(22, M.GAPS.size)
        assertEquals(14, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(22, p + part + a)
        assertEquals(14, M.PROVIDED_COUNT)
        assertEquals(2, M.PARTIAL_COUNT)
        assertEquals(6, M.ABSENT_COUNT)
    }

    @Test fun `every gap has exactly one fact with evidence`() {
        val all = Gap.values().toList()
        assertEquals(all.size, M.GAPS.size)
        assertEquals(all.size, M.BY_GAP.size)
        assertEquals(all.toSet(), M.GAPS.map { it.gap }.toSet())
        for (f in M.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test fun `every non provided capability names a residual and a mitigation`() {
        for (f in M.GAPS) {
            if (f.status != Status.PROVIDED) {
                assertTrue("${f.gap} residual", f.residual.isNotBlank())
                assertTrue("${f.gap} mitigation", f.mitigation.isNotBlank())
            }
        }
    }

    @Test fun `the fourteen pre existing capabilities are provided`() {
        for (g in listOf(
            Gap.ROOM_SINGLE_LEDGER, Gap.SCHEMA_MIGRATION_GUARD, Gap.INCREMENTAL_APPEND,
            Gap.PAGED_LOAD_BLOB_FALLBACK, Gap.CRASH_INTERRUPTION_RECOVERY,
            Gap.TURN_ERROR_CARRIER, Gap.COMPACTION_MARKERS, Gap.SESSION_TREE_CYCLE_SAFETY,
            Gap.SUBTREE_DELETE_JOB_CANCEL, Gap.SESSION_FILE_GC,
            Gap.FORK_COPY_MARKER_REMAP, Gap.JSONL_BACKUP_EXPORT_IMPORT,
            Gap.ATOMIC_TEMP_RENAME, Gap.SESSION_CHECKPOINT_SNAPSHOT,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.MESSAGE_ORDER_IDEMPOTENCY))
        assertEquals(Status.PARTIAL, M.status(Gap.EVENT_SOURCING_LINEAGE))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.EXPLICIT_WAL_FSYNC, Gap.CURSOR_PAGINATION,
            Gap.LOG_RECONSTRUCTION_RUNTIME_INVARIANT,
            Gap.PREFIX_FORK_LINEAGE_METADATA,
            Gap.MULTI_DEVICE_CRDT_SYNC, Gap.SESSION_RETENTION_ARCHIVE,
        )) {
            assertEquals("$g", Status.ABSENT, M.status(g))
        }
        assertEquals(6, M.absent().size)
    }

    @Test fun `order evidence names the three real source defects`() {
        val f = M.BY_GAP.getValue(Gap.MESSAGE_ORDER_IDEMPOTENCY)
        assertTrue(f.evidence.contains("SessionOrderGuard"))
        assertTrue(f.evidence.contains("CANONICAL"))
        assertTrue(f.evidence.contains("cursorPage"))
        assertTrue(f.residual.contains("OnConflictStrategy.REPLACE"))
        assertTrue(f.residual.contains("no DB-generated sequence_id"))
        assertTrue(f.residual.contains("two ordering contracts"))
        assertTrue(f.mitigation.contains("collision"))
    }

    @Test fun `lineage evidence names the zero hit vocabulary`() {
        val f = M.BY_GAP.getValue(Gap.EVENT_SOURCING_LINEAGE)
        assertTrue(f.evidence.contains("SessionLineageLedger"))
        assertTrue(f.evidence.contains("Lineage("))
        assertTrue(f.residual.contains("in memory only"))
        assertTrue(f.residual.contains("0 hits"))
        assertTrue(f.residual.contains("full row copy"))
    }

    @Test fun `four ABSENT rows are repo wide zero hits`() {
        for (g in listOf(Gap.EXPLICIT_WAL_FSYNC, Gap.CURSOR_PAGINATION,
            Gap.LOG_RECONSTRUCTION_RUNTIME_INVARIANT,
            Gap.PREFIX_FORK_LINEAGE_METADATA, Gap.MULTI_DEVICE_CRDT_SYNC,
            Gap.SESSION_RETENTION_ARCHIVE)) {
            assertTrue("$g", M.BY_GAP.getValue(g).evidence.contains("0 hits"))
        }
    }

    @Test fun `the WAL gap names the fsync and AtomicFile protocol`() {
        val f = M.BY_GAP.getValue(Gap.EXPLICIT_WAL_FSYNC)
        assertTrue(f.residual.contains("FileDescriptor.sync"))
        assertTrue(f.residual.contains("AtomicFile"))
        assertTrue(f.residual.contains("BackupJsonlWriter"))
    }

    @Test fun `the CRDT gap names forward compatibility`() {
        val f = M.BY_GAP.getValue(Gap.MULTI_DEVICE_CRDT_SYNC)
        assertTrue(f.residual.contains("unknown root fields"))
        assertTrue(f.residual.contains("forward-compat"))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
            "room_single_ledger", "schema_migration_guard", "incremental_append",
            "paged_load_blob_fallback", "crash_interruption_recovery", "turn_error_carrier",
            "compaction_markers", "session_tree_cycle_safety", "subtree_delete_job_cancel",
            "session_file_gc", "fork_copy_marker_remap", "jsonl_backup_export_import",
            "atomic_temp_rename", "session_checkpoint_snapshot", "accumulated_board12_contract",
            "canonical_total_order", "sort_order_collision", "idempotent_upsert",
            "preserve_original_timestamp", "cursor_page_gap", "two_ordering_contracts_gap",
            "dao_not_rewired", "no_db_sequence_id",
            "append_only_log", "monotonic_seq", "projection_replay",
            "reconstruction_invariant", "prefix_fork_boundary", "log_only_title_events",
            "memory_only_ledger", "fork_still_full_copy",
            "explicit_wal_gap", "fsync_rename_gap", "after_seq_gap", "has_more_gap",
            "runtime_desync_gap", "build_request_unwired",
            "seed_length_gap", "parent_session_fork_gap",
            "crdt_convergence_gap", "forward_compat_gap",
            "retention_policy_gap", "wal_reclaim_gap", "session_surface_audit_line",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(44, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON and never claims a boundary`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("session-surface", j.getString("event"))
        assertEquals("board13-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(14, j.getInt("db_version"))
        assertEquals(16, j.getInt("migrations"))
        assertEquals(3, j.getInt("downgrade_migrations"))
        assertEquals(5, j.getInt("session_tables"))
        assertEquals(22, j.getInt("capabilities"))
        assertEquals(14, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(44, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("multi_device_crdt_sync"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no message text or parts json`() {
        val s = M.line()
        assertFalse(s.contains("parts_json"))
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("user message"))
    }

    @Test fun `status and absent agree with the table`() {
        for (f in M.GAPS) assertEquals(f.gap.name, f.status, M.status(f.gap))
        assertEquals(M.GAPS.filter { it.status == Status.ABSENT }.size, M.absent().size)
    }

    @Test fun `the contract object stays pure JVM and documents the numbering clash`() {
        val s = ProductionSources.read("data/session/contract/SessionSurfaceContract.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun requiredGates("))
        assertTrue(s.contains("security_boundary"))
        assertTrue(s.contains("Sandbox runtime audit (board 13)"))
        assertTrue(s.contains("Cross-server isolation (board 12)"))
    }

    // ---- accumulated contracts ---------------------------------------------

    @Test fun `boards 08 09 10 11 12 contracts keep their own version strings`() {
        assertTrue(ProductionSources.read("mcp/McpSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board08-1\""))
        assertTrue(ProductionSources.read("skills/guard/SkillSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board09-1\""))
        assertTrue(ProductionSources.read("memory/guard/MemorySurfaceContract.kt")
            .contains("POLICY_VERSION = \"board10-1\""))
        assertTrue(ProductionSources.read("provider/contract/ModelAccessSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board11-1\""))
        assertTrue(ProductionSources.read("account/contract/AccountSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board12-1\""))
        assertEquals("board13-1", M.POLICY_VERSION)
    }

    @Test fun `the pre existing Room and repository contracts are still on source`() {
        val db = ProductionSources.read("data/db/AppDatabase.kt")
        assertTrue(db.contains("version = 14"))
        assertTrue(db.contains("MIGRATION_14_13"))
        assertTrue(db.contains("allMigrations"))
        val dao = ProductionSources.read("data/db/ChatDao.kt")
        assertTrue(dao.contains("fun nextSortOrder("))
        assertTrue(dao.contains("OnConflictStrategy.REPLACE"))
        assertTrue(dao.contains("fun loadMessagesPage("))
        assertTrue(dao.contains("fun insertCompactMarker("))
        val repo = ProductionSources.read("data/repository/ChatRepository.kt")
        assertTrue(repo.contains("fun appendMessage("))
        assertTrue(repo.contains("SQLiteBlobTooBigException"))
        assertTrue(repo.contains("fun interruptedSessionIds("))
        assertTrue(repo.contains("fun persistTurnError("))
        assertTrue(repo.contains("ERROR_CARRIER_PARTS_JSON"))
        assertTrue(repo.contains("dao.deleteMessages(id)"))
        val tree = ProductionSources.read("data/session/SessionTree.kt")
        assertTrue(tree.contains("descendantsDeepestFirst"))
        assertTrue(tree.contains("fun rootOf("))
    }

    @Test fun `the backup and checkpoint contracts are still on source`() {
        assertTrue(ProductionSources.read("backup/BackupJsonlWriter.kt")
            .contains("fun rollover("))
        assertTrue(ProductionSources.read("backup/BackupExporter.kt")
            .contains("SessionV2"))
        assertTrue(ProductionSources.read("backup/BackupImporter.kt")
            .contains("wal_checkpoint(TRUNCATE)"))
        assertTrue(ProductionSources.read("sandbox/checkpoint/SessionCheckpoint.kt")
            .contains("fun restorePlan("))
        assertTrue(ProductionSources.read("data/session/SessionStorage.kt")
            .contains("NOFOLLOW_LINKS"))
        assertTrue(ProductionSources.read("data/db/DatabaseVersionGuard.kt")
            .contains("CODE_DB_VERSION = 14"))
    }

    @Test fun `the board 11 and 12 send path wiring is untouched`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("ProviderWireContract.RequestShape(needsTools = true)"))
        assertTrue(vm.contains("if (!admission.admitted) continue"))
        assertTrue(vm.contains("ModelAccessSurfaceContract.line("))
        assertTrue(vm.contains("ProviderResilience.observe("))
        assertTrue(vm.contains("breaker.mustFallback"))
        assertTrue(vm.contains("AccountSurfaceContract.line("))
        assertTrue(vm.contains("accountGuard.classify429("))
        assertTrue(vm.contains("Family.SPEND_CAP"))
        assertTrue(vm.contains("Outcome.QUOTA"))
        assertTrue(vm.contains("if (!quotaAdmission.admitted) continue"))
    }

    @Test fun `the board 13 send path contract line is present`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("SessionSurfaceContract.line("))
        assertTrue(vm.contains("data.session.contract"))
    }

    @Test fun `the board 12 provider docs contract is intact`() {
        val doc = listOf(File("../docs/providers.md"),
            File("docs/providers.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        assertTrue(s.contains("## Model access contract (board 11)"))
        assertTrue(s.contains("20 capabilities: 12 PROVIDED / 2 PARTIAL"))
    }

    @Test fun `the security docs keep the board 12 section`() {
        val doc = listOf(File("../docs/security.md"),
            File("docs/security.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        assertTrue(s.contains("## 十二、账号授权与配额（用户序列板块 12 / board12-1）"))
        assertTrue(s.contains("21 项能力：13 PROVIDED / 2 PARTIAL / 6 ABSENT"))
        assertTrue(s.contains("`requiredGates()` 从 42 增至 **43**"))
    }

    @Test fun `architecture docs gained the board 13 section`() {
        val doc = listOf(File("../docs/architecture.md"),
            File("docs/architecture.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        for (marker in listOf(
            "# Architecture notes", "## Layers", "## Known debt: `ChatViewModel`",
            "## Request path, once",
            "## Session persistence (user-sequence board 13 / board13-1)",
            "22 capabilities: 14 PROVIDED / 2 PARTIAL",
            "grows from 43 to **44**", "board13-1",
            "Sandbox runtime audit (board 13)", "AgentScope issue #4389",
            "No real Kotlin build locally", "security_boundary: false",
            "sortOrderOccupants", "SessionLineageLedger",
        )) {
            assertTrue("docs/architecture.md missing $marker", s.contains(marker))
        }
    }
}
