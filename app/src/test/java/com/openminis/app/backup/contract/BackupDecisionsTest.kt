package com.openminis.app.backup.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupDecisionsTest {

    private val V = BackupProducerReopenVerifier
    private val A = RestoreAtomicityPlan
    private val T = BackupTelemetrySchema
    private val K = BackupContractCalibration
    private val C = BackupContentPolicy
    private val R = ImportReplayGuard
    private val S = SingleFileImportPolicy

    @Test fun `the reference archive reopens cleanly`() {
        val m = V.referenceManifest()
        val v = V.verify(m, V.referenceProvider(m))
        assertEquals(BackupProducerReopenVerifier.Verdict.REOPENED, v.verdict)
        assertTrue(v.accepted)
        assertEquals(8, v.shardsChecked)
        assertEquals(null, v.failedShardIndex)
        assertEquals("archive-reopened-and-all-shards-verified", v.reason)
    }

    @Test fun `a bit flip refuses with the exact failing index`() {
        val m = V.referenceManifest()
        val v = V.verify(m, V.referenceProvider(m, mutateIndex = 5))
        assertEquals(BackupProducerReopenVerifier.Verdict.REFUSE_EXPORT, v.verdict)
        assertEquals(5, v.failedShardIndex)
        assertEquals("digest-or-tag-mismatch-on-reopen", v.reason)
        assertFalse(v.accepted)
    }

    @Test fun `swapping two shards violates the aad bound order`() {
        val m = V.referenceManifest()
        val v = V.verify(m, V.referenceProvider(m, swap = true))
        assertEquals(BackupProducerReopenVerifier.Verdict.REFUSE_EXPORT, v.verdict)
        assertEquals(0, v.failedShardIndex)
        assertEquals("aad-bound-shard-order-violation", v.reason)
    }

    @Test fun `a missing trailing shard is refused`() {
        val m = V.referenceManifest()
        val v = V.verify(m, V.referenceProvider(m, dropTail = true))
        assertEquals(BackupProducerReopenVerifier.Verdict.REFUSE_EXPORT, v.verdict)
        assertEquals(7, v.failedShardIndex)
        assertEquals("missing-shard-on-reopen", v.reason)
    }

    @Test fun `a line count mismatch is refused without a shard index`() {
        val m = V.referenceManifest().copy(expectedLines = 1001L)
        val v = V.verify(m, V.referenceProvider(m))
        assertEquals(BackupProducerReopenVerifier.Verdict.REFUSE_EXPORT, v.verdict)
        assertEquals(null, v.failedShardIndex)
        assertEquals("line-or-byte-count-mismatch", v.reason)
    }

    @Test fun `a manifest list size mismatch is refused`() {
        val m = V.referenceManifest()
        val bad = m.copy(expectedDigests = m.expectedDigests.drop(1))
        assertEquals(BackupProducerReopenVerifier.Verdict.REFUSE_EXPORT,
            V.verify(bad, V.referenceProvider(m)).verdict)
    }

    @Test fun `a future format is tolerated only when asked`() {
        val m = V.referenceManifest().copy(format = V.FUTURE_FORMAT)
        assertEquals(BackupProducerReopenVerifier.Verdict.REFUSE_EXPORT,
            V.verify(m, V.referenceProvider(m)).verdict)
        assertEquals(BackupProducerReopenVerifier.Verdict.REOPENED_WITH_TOLERANCE,
            V.verify(m, V.referenceProvider(m), tolerant = true).verdict)
    }

    @Test fun `an empty archive is a noop`() {
        val m = BackupProducerReopenVerifier.Manifest(V.SUPPORTED_FORMAT, 0, emptyList(), emptyList(), 0, 0)
        assertEquals(BackupProducerReopenVerifier.Verdict.NOOP,
            V.verify(m, { _ -> null }).verdict)
    }

    @Test fun `an unsupported format is refused`() {
        val m = V.referenceManifest().copy(format = "minisbak/99")
        assertEquals(BackupProducerReopenVerifier.Verdict.REFUSE_EXPORT,
            V.verify(m, V.referenceProvider(m), tolerant = true).verdict)
    }

    @Test fun `the thousand case injection replay is clean`() {
        val r = V.injectionReplay()
        assertEquals(1000, r.cases)
        assertEquals(250, r.accepted)
        assertEquals(750, r.refused)
        assertEquals(0, r.wrongIndex)
        assertTrue(r.clean)
    }

    @Test fun `the verifier line and audit are bounded NDJSON`() {
        val j = JSONObject(V.line())
        assertEquals("backup-producer-reopen-verifier", j.getString("event"))
        assertEquals("board18-2", j.getString("policy_version"))
        assertEquals("reopened", j.getString("verdict"))
        assertEquals(-1, j.getInt("failed_shard_index"))
        assertFalse(j.getBoolean("content_in_audit"))
        assertFalse(j.getBoolean("installed_in_exporter"))
        assertFalse(j.getBoolean("security_boundary"))
        val a = JSONObject(V.audit())
        assertEquals("backup-producer-reopen-verifier-audit", a.getString("event"))
        assertEquals(1000, a.getInt("injection_cases"))
        assertEquals(750, a.getInt("refused"))
        assertTrue(a.getBoolean("clean"))
        assertFalse(a.getBoolean("installed_in_exporter"))
        assertFalse(a.getBoolean("security_boundary"))
        assertTrue(a.toString().length <= 420)
    }

    @Test fun `chats is always last in the commit order`() {
        assertEquals(RestoreAtomicityPlan.Category.CHATS, A.commitOrder().last())
        assertEquals(4, A.commitOrder().size)
        assertTrue(A.plan(mapOf(RestoreAtomicityPlan.Category.PROVIDERS to RestoreAtomicityPlan.State.FAILED)).chatsLast)
    }

    @Test fun `an empty plan is a noop`() {
        val p = A.plan()
        assertEquals(RestoreAtomicityPlan.Action.NOOP, p.action)
        assertFalse(p.rollbackNeeded)
        assertTrue(p.commitOrder.isEmpty())
    }

    @Test fun `an earlier category failure leaves chats uncommitted`() {
        val p = A.plan(mapOf(RestoreAtomicityPlan.Category.PROVIDERS to RestoreAtomicityPlan.State.FAILED))
        assertEquals(RestoreAtomicityPlan.Action.ROLLBACK_AND_JOURNAL, p.action)
        assertEquals(RestoreAtomicityPlan.Category.PROVIDERS, p.resumeFrom)
        assertTrue(p.rollbackNeeded)
        assertEquals(4, p.journalKeys.size)
        assertEquals("earlier-category-failed-chats-not-committed", p.reason)
    }

    @Test fun `a constraint failure replay leaves zero chats rows`() {
        val (rows, resume) = A.constraintFailureReplay()
        assertEquals(0, rows)
        assertEquals(RestoreAtomicityPlan.Category.PROVIDERS, resume)
    }

    @Test fun `a corrupt journal refuses resume`() {
        val p = A.plan(mapOf(RestoreAtomicityPlan.Category.CHATS to RestoreAtomicityPlan.State.PARTIAL),
            journalHealth = RestoreAtomicityPlan.JournalHealth.CORRUPT)
        assertEquals(RestoreAtomicityPlan.Action.REFUSE_RESUME, p.action)
        assertEquals(null, p.resumeFrom)
        assertFalse(p.rollbackNeeded)
    }

    @Test fun `cancellation mid category keeps a resume journal`() {
        val p = A.plan(results = mapOf(RestoreAtomicityPlan.Category.CHATS to RestoreAtomicityPlan.State.PARTIAL),
            cancelled = true)
        assertEquals(RestoreAtomicityPlan.Action.ROLLBACK_AND_JOURNAL, p.action)
        assertEquals(RestoreAtomicityPlan.Category.CHATS, p.resumeFrom)
        assertTrue(p.rollbackNeeded)
    }

    @Test fun `a valid journal resumes from the partial category`() {
        val p = A.plan(results = mapOf(RestoreAtomicityPlan.Category.MCP to RestoreAtomicityPlan.State.PARTIAL),
            journalHealth = RestoreAtomicityPlan.JournalHealth.VALID)
        assertEquals(RestoreAtomicityPlan.Action.RESUME, p.action)
        assertEquals(RestoreAtomicityPlan.Category.MCP, p.resumeFrom)
        assertEquals(listOf(RestoreAtomicityPlan.Category.MCP, RestoreAtomicityPlan.Category.CHATS), p.commitOrder)
    }

    @Test fun `all categories committed deletes the journal`() {
        val all = A.commitOrder().associateWith { RestoreAtomicityPlan.State.COMMITTED }
        val p = A.plan(all)
        assertEquals(RestoreAtomicityPlan.Action.COMMIT_ALL, p.action)
        assertTrue(p.journalKeys.isEmpty())
        assertFalse(p.rollbackNeeded)
        assertTrue(p.chatsLast)
    }

    @Test fun `an out of order commit is refused`() {
        val p = A.plan(mapOf(RestoreAtomicityPlan.Category.PROVIDERS to RestoreAtomicityPlan.State.FAILED,
            RestoreAtomicityPlan.Category.CHATS to RestoreAtomicityPlan.State.COMMITTED))
        assertEquals(RestoreAtomicityPlan.Action.REFUSE_RESUME, p.action)
        assertTrue(p.rollbackNeeded)
    }

    @Test fun `the atomicity invariants are clean`() {
        assertTrue(A.invariants().isEmpty())
    }

    @Test fun `the atomicity line and audit are parseable`() {
        val j = JSONObject(A.line())
        assertEquals("restore-atomicity-plan", j.getString("event"))
        assertEquals("rollback_and_journal", j.getString("action"))
        assertEquals("providers", j.getString("resume_from"))
        assertTrue(j.getBoolean("chats_last"))
        assertFalse(j.getBoolean("installed_in_importer"))
        assertFalse(j.getBoolean("security_boundary"))
        val a = JSONObject(A.audit())
        assertEquals(4, a.getInt("category_transactions"))
        assertEquals(10000, a.getInt("replay_rows"))
        assertEquals(0, a.getInt("chats_rows_after_failure"))
        assertEquals("restore-journal.json", a.getString("journal"))
        assertEquals(0, a.getInt("invariant_violations"))
        assertFalse(a.getBoolean("installed_in_importer"))
        assertFalse(a.getBoolean("security_boundary"))
    }

    @Test fun `the reference telemetry window has a real denominator`() {
        val w = T.referenceWindow()
        assertEquals(100, w.total)
        assertEquals(97, w.successes)
        assertEquals(3, w.failures)
        assertEquals(0.97, w.successRate, 0.0001)
        assertEquals(149L, w.durationP50)
        assertEquals(198L, w.durationP99)
        assertTrue(w.hasDenominator)
        assertFalse(w.empty)
    }

    @Test fun `an empty window never divides by zero`() {
        val w = T.aggregate(emptyList())
        assertTrue(w.empty)
        assertFalse(w.hasDenominator)
        assertEquals(0.0, w.successRate, 0.0)
        assertEquals(0L, w.durationP50)
        assertEquals(0L, w.durationP99)
    }

    @Test fun `a normal record carries no banned fragment`() {
        assertTrue(T.noSensitiveFields(BackupTelemetrySchema.Record(BackupTelemetrySchema.Event.BACKUP_EXPORT,
            BackupTelemetrySchema.Result.SUCCESS, 0, runIdHash = "h0001")))
    }

    @Test fun `a sensitive injection is detected in the emitted line`() {
        assertFalse(T.noSensitiveFields(BackupTelemetrySchema.Record(BackupTelemetrySchema.Event.BACKUP_EXPORT,
            BackupTelemetrySchema.Result.SUCCESS, 0, runIdHash = "prompt:secret-sessionId")))
        assertFalse(T.noSensitiveFields(BackupTelemetrySchema.Record(BackupTelemetrySchema.Event.BACKUP_IMPORT,
            BackupTelemetrySchema.Result.SUCCESS, 0, runIdHash = "content://user/path")))
    }

    @Test fun `the telemetry line and audit are bounded NDJSON`() {
        val j = JSONObject(T.line())
        assertEquals("backup-telemetry-schema", j.getString("event"))
        assertEquals(100, j.getInt("window_events"))
        assertEquals(0.970, j.getDouble("success_rate"), 0.001)
        assertEquals(149L, j.getLong("duration_p50"))
        assertTrue(j.getBoolean("has_denominator"))
        assertFalse(j.getBoolean("installed_in_sink"))
        assertFalse(j.getBoolean("security_boundary"))
        val a = JSONObject(T.audit())
        assertEquals(3, a.getInt("event_kinds"))
        assertTrue(a.getBoolean("empty_window_no_divzero"))
        assertTrue(a.getBoolean("sensitive_injection_detected"))
        assertFalse(a.getBoolean("installed_in_sink"))
        assertFalse(a.getBoolean("security_boundary"))
        assertTrue(a.toString().length <= 420)
    }

    @Test fun `the four calibrations cover their states`() {
        assertEquals(4, K.ROWS.size)
        assertEquals(4, K.ROWS.map { it.item }.toSet().size)
        assertTrue(K.ROWS.any {
            it.state == BackupContractCalibration.State.STALE_CONSTANT })
        assertTrue(K.ROWS.any {
            it.state == BackupContractCalibration.State.REPEATED_STALE_CONSTANT })
        assertTrue(K.ROWS.any {
            it.state == BackupContractCalibration.State.DOC_DRIFT })
        assertTrue(K.ROWS.any {
            it.state == BackupContractCalibration.State.RESIDUAL_OMISSION })
    }

    @Test fun `the shipped 27 row contract is self consistent`() {
        assertTrue(K.contractSelfConsistent())
        assertEquals("board18-1", BackupSurfaceContract.POLICY_VERSION)
        assertEquals(27, BackupSurfaceContract.Gap.values().size)
        assertEquals(27, BackupSurfaceContract.GAPS.size)
        assertEquals(49, BackupSurfaceContract.requiredGates().size)
        assertEquals(48, BackupSurfaceContract.BACKUP_PRODUCTION_FILES)
        assertEquals(544, BackupSurfaceContract.EXISTING_BACKUP_TESTS)
    }

    @Test fun `the drift numbers are reproducible`() {
        assertEquals(18, K.DRIFT_DELTA)
        assertEquals(30, K.MEASURED_PRODUCTION_FILES)
        assertEquals(559, K.MEASURED_BACKUP_PACKAGE_TESTS)
        assertEquals(60, K.MEASURED_BACKUP_PACKAGE_FILES)
        assertEquals(16, K.ROOM_MIGRATIONS)
        assertEquals(3, K.ROOM_DOWNGRADE_MIGRATIONS)
        assertEquals(21, K.RULE_EXCLUDES)
    }

    @Test fun `the allowBackup regression guard rejects a flipped manifest`() {
        assertTrue(K.allowBackupRegressionVerdict(false, true, true, 21, 21))
        assertFalse(K.allowBackupRegressionVerdict(true, true, true, 21, 21))
        assertFalse(K.allowBackupRegressionVerdict(null, true, true, 21, 21))
        assertFalse(K.allowBackupRegressionVerdict(false, false, true, 21, 21))
        assertFalse(K.allowBackupRegressionVerdict(false, true, false, 21, 21))
        assertFalse(K.allowBackupRegressionVerdict(false, true, true, 20, 21))
    }

    @Test fun `the stale constant guard stays false until the contract is fixed`() {
        assertFalse(K.staleConstantGuard())
    }

    @Test fun `the calibration line keeps the shipped version`() {
        val j = JSONObject(K.line())
        assertEquals("backup-contract-calibration", j.getString("event"))
        assertEquals("board18-1", j.getString("shipped_policy"))
        assertEquals(4, j.getInt("calibrations"))
        assertEquals(27, j.getInt("gaps_rows"))
        assertEquals(49, j.getInt("required_gates"))
        assertTrue(j.getBoolean("contract_self_consistent"))
        assertEquals(18, j.getInt("production_file_drift"))
        assertEquals(15, j.getInt("test_count_drift"))
        assertEquals(16, j.getInt("room_migrations_measured"))
        assertEquals(21, j.getInt("rule_excludes"))
        assertTrue(j.getBoolean("allowbackup_regression_guard"))
        assertFalse(j.getBoolean("stale_constant_guard"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertFalse(j.getBoolean("shipped_version_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `credentials are omitted at every level`() {
        for (l in BackupContentPolicy.Level.values()) {
            val d = C.evaluate(l, BackupContentPolicy.Category.CREDENTIAL)
            assertEquals(BackupContentPolicy.Action.OMIT, d.action)
            assertFalse(d.writes)
        }
    }

    @Test fun `the default level keeps current behaviour`() {
        val d = C.evaluate(BackupContentPolicy.Level.FULL,
            BackupContentPolicy.Category.SESSION_BODY)
        assertEquals(BackupContentPolicy.Action.WRITE, d.action)
        assertEquals("default-full-keeps-current-behaviour", d.reason)
    }

    @Test fun `redact prompt only redacts prompts`() {
        assertEquals(BackupContentPolicy.Action.WRITE_REDACTED,
            C.evaluate(BackupContentPolicy.Level.REDACT_PROMPT,
                BackupContentPolicy.Category.PROMPT).action)
        assertEquals(BackupContentPolicy.Action.WRITE,
            C.evaluate(BackupContentPolicy.Level.REDACT_PROMPT,
                BackupContentPolicy.Category.SESSION_BODY).action)
    }

    @Test fun `metadata only omits content but keeps metadata`() {
        assertEquals(BackupContentPolicy.Action.OMIT,
            C.evaluate(BackupContentPolicy.Level.METADATA_ONLY,
                BackupContentPolicy.Category.PROMPT).action)
        assertEquals(BackupContentPolicy.Action.WRITE,
            C.evaluate(BackupContentPolicy.Level.METADATA_ONLY,
                BackupContentPolicy.Category.SESSION_META).action)
    }

    @Test fun `the content truth table has 20 rows`() {
        assertEquals(20, C.truthTable().size)
        assertEquals(4, C.truthTable().count {
            it.category == BackupContentPolicy.Category.CREDENTIAL &&
                it.action == BackupContentPolicy.Action.OMIT })
    }

    @Test fun `the denylist has a single source of truth`() {
        assertTrue(C.denylistIsSingleSource())
        assertEquals(18, BackupExtractionPolicy.EXCLUDED_SHAREDPREFS.size)
        assertEquals(3, BackupExtractionPolicy.DATABASE_EXCLUDES.size)
    }

    @Test fun `the content policy line and audit are parseable`() {
        val j = JSONObject(C.line())
        assertEquals("backup-content-policy", j.getString("event"))
        assertEquals("redact_prompt", j.getString("level"))
        assertEquals("write_redacted", j.getString("action"))
        assertFalse(j.getBoolean("content_in_audit"))
        assertFalse(j.getBoolean("installed_in_exporter"))
        assertFalse(j.getBoolean("security_boundary"))
        val a = JSONObject(C.audit())
        assertEquals(4, a.getInt("levels"))
        assertEquals(5, a.getInt("categories"))
        assertEquals(20, a.getInt("truth_cases"))
        assertEquals(4, a.getInt("credential_omits"))
        assertTrue(a.getBoolean("single_source"))
        assertFalse(a.getBoolean("installed_in_exporter"))
        assertFalse(a.getBoolean("security_boundary"))
    }

    @Test fun `a first import is allowed`() {
        val d = R.decide("mac0001", "pkg0001", 0L, 1L)
        assertEquals(ImportReplayGuard.Action.ALLOW_FIRST_IMPORT, d.action)
        assertTrue(d.writes)
        assertFalse(d.reauthRequired)
    }

    @Test fun `a repeated import is prompted not stacked`() {
        val k = R.key("mac0001", "pkg0001", 0L)
        val seen = mapOf(k to ImportReplayGuard.Entry(k, 1L))
        val d = R.decide("mac0001", "pkg0001", 0L, 10L, seen)
        assertEquals(ImportReplayGuard.Action.PROMPT_ALREADY_IMPORTED, d.action)
        assertFalse(d.writes)
    }

    @Test fun `an expired replay window allows again`() {
        val k = R.key("mac0001", "pkg0001", 0L)
        val seen = mapOf(k to ImportReplayGuard.Entry(k, 1L))
        assertEquals(ImportReplayGuard.Action.EXPIRED_ALLOW,
            R.decide("mac0001", "pkg0001", 0L, R.WINDOW_MS + 2, seen).action)
    }

    @Test fun `a cross platform import forces reauth`() {
        val d = R.decide("mac0001", "pkg0001", 0L, 1L,
            origin = BackupMigrationBoundaryGuard.Origin.CROSS_PLATFORM)
        assertEquals(ImportReplayGuard.Action.REPLACE_WITH_REAUTH, d.action)
        assertTrue(d.reauthRequired)
    }

    @Test fun `a thousand replays never double import`() {
        val r = R.replay()
        assertEquals(1000, r.cases)
        assertEquals(0, r.doubleImports)
        assertEquals(100, r.crossPlatformReauth)
        assertTrue(r.clean)
    }

    @Test fun `the replay line and audit are parseable`() {
        val j = JSONObject(R.line())
        assertEquals("import-replay-guard", j.getString("event"))
        assertEquals("allow_first_import", j.getString("action"))
        assertFalse(j.getBoolean("package_id_in_audit"))
        assertFalse(j.getBoolean("installed_in_importer"))
        assertFalse(j.getBoolean("security_boundary"))
        val a = JSONObject(R.audit())
        assertEquals(1000, a.getInt("replay_cases"))
        assertEquals(0, a.getInt("double_imports"))
        assertEquals(100, a.getInt("cross_platform_reauth"))
        assertTrue(a.getBoolean("clean"))
        assertFalse(a.getBoolean("installed_in_importer"))
        assertFalse(a.getBoolean("security_boundary"))
    }

    @Test fun `a well formed single file is accepted`() {
        val d = S.decide("b.minisbak", S.MIME, 1024L)
        assertEquals(SingleFileImportPolicy.Verdict.ACCEPT, d.verdict)
        assertTrue(d.accepted)
        assertTrue(d.copyToCacheFirst)
        assertTrue(d.reuseExistingRestorePath)
        assertEquals(SingleFileImportPolicy.Permission.PERSISTABLE_NOT_REQUESTED,
            d.permission)
    }

    @Test fun `the extension and mime whitelists reject`() {
        assertEquals(SingleFileImportPolicy.Verdict.REJECT_EXTENSION,
            S.decide("b.bak", S.MIME, 1024L).verdict)
        assertEquals(SingleFileImportPolicy.Verdict.REJECT_MIME,
            S.decide("b.minisbak", "application/octet-stream", 1024L).verdict)
    }

    @Test fun `an oversized or empty document is rejected`() {
        assertEquals(SingleFileImportPolicy.Verdict.REJECT_SIZE,
            S.decide("b.minisbak", S.MIME, S.MAX_TOTAL_BYTES + 1).verdict)
        assertEquals(SingleFileImportPolicy.Verdict.REJECT_SIZE,
            S.decide("b.minisbak", S.MIME, 0L).verdict)
    }

    @Test fun `a non openable uri and an empty selection are handled`() {
        assertEquals(SingleFileImportPolicy.Verdict.REJECT_NOT_OPENABLE,
            S.decide("b.minisbak", S.MIME, 1024L, openable = false).verdict)
        assertEquals(SingleFileImportPolicy.Verdict.NOOP,
            S.decide(null, null, 0L).verdict)
    }

    @Test fun `the 96 case import table never requests persistable permission`() {
        val r = S.truthTable()
        assertEquals(96, r.cases)
        assertEquals(0, r.persistableRequested)
        assertTrue(r.accepted > 0)
        assertTrue(r.rejected > 0)
        assertTrue(r.clean)
    }

    @Test fun `the single file line and audit are parseable`() {
        val j = JSONObject(S.line())
        assertEquals("single-file-import-policy", j.getString("event"))
        assertEquals("accept", j.getString("verdict"))
        assertEquals("android.intent.action.OPEN_DOCUMENT", j.getString("action"))
        assertFalse(j.getBoolean("installed_in_ui"))
        assertFalse(j.getBoolean("security_boundary"))
        val a = JSONObject(S.audit())
        assertEquals("minisbak", a.getString("extension"))
        assertEquals("application/x-minisbak", a.getString("mime"))
        assertEquals(96, a.getInt("cases"))
        assertEquals(0, a.getInt("persistable_requested"))
        assertTrue(a.getBoolean("clean"))
        assertFalse(a.getBoolean("installed_in_ui"))
        assertFalse(a.getBoolean("security_boundary"))
    }
}
