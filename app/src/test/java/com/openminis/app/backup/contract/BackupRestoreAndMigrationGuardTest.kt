package com.openminis.app.backup.contract

import com.openminis.app.ProductionSources
import com.openminis.app.backup.contract.BackupMigrationBoundaryGuard.CredentialPolicy
import com.openminis.app.backup.contract.BackupMigrationBoundaryGuard.FormatVerdict
import com.openminis.app.backup.contract.BackupMigrationBoundaryGuard.Origin
import com.openminis.app.backup.contract.BackupMigrationBoundaryGuard.Risk
import com.openminis.app.backup.contract.BackupMigrationBoundaryGuard.SchemaVerdict
import com.openminis.app.backup.contract.BackupRestoreConsistencyGuard.Gap
import com.openminis.app.backup.contract.BackupRestoreConsistencyGuard.Risk as CRisk
import com.openminis.app.backup.contract.BackupRestoreConsistencyGuard.Stage
import com.openminis.app.backup.contract.BackupRestoreConsistencyGuard.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRestoreAndMigrationGuardTest {

    private val R = BackupRestoreConsistencyGuard
    private val M = BackupMigrationBoundaryGuard

    // ---- restore consistency ladder ----------------------------------------

    @Test fun `six stages four risks four verdicts nine gaps`() {
        assertEquals(6, Stage.values().size)
        assertEquals(4, CRisk.values().size)
        assertEquals(4, Verdict.values().size)
        assertEquals(9, Gap.values().size)
        assertEquals(6, R.stages().size)
        assertEquals(9, R.gaps().size)
    }

    @Test fun `the WAL checkpoint string is the shipped pragma`() {
        assertEquals("PRAGMA wal_checkpoint(TRUNCATE)", R.WAL_CHECKPOINT)
        assertEquals(4, R.CATEGORY_TRANSACTION_COUNT)
        assertEquals("BackupPackageReader.verifyIntegrity(manifest)",
            R.CONSUMER_VERIFY)
        assertEquals("verify-by-reopen", R.MISSING_PRODUCER_VERIFY)
    }

    @Test fun `shipped restore is consistent with gaps and writable`() {
        val d = R.shipped()
        assertEquals(Verdict.CONSISTENT_WITH_GAPS, d.verdict)
        assertEquals(CRisk.DEGRADED, d.risk)
        assertTrue(d.writable)
        assertTrue(d.manifestVerified)
        assertTrue(d.transactional)
        assertTrue(d.cancellationRollback)
        assertTrue(d.walQuiesced)
        assertFalse(d.producerReopened)
        assertTrue(d.alarmsRearmed)
        assertFalse(d.deviceTokensRegenerated)
        assertEquals(5, d.stages.size)
        assertEquals("consumer-side-verify-integrity-compensates-missing-producer-reopen",
            d.reason)
    }

    @Test fun `a refused restore is blocked and not writable`() {
        val d = R.refused(3)
        assertEquals(Verdict.REFUSE, d.verdict)
        assertEquals(CRisk.BLOCKED, d.risk)
        assertFalse(d.writable)
        assertEquals("manifest-or-transaction-integrity-failed", d.reason)
    }

    @Test fun `a missing manifest verify refuses`() {
        assertEquals(Verdict.REFUSE,
            R.evaluate(manifestVerified = false).verdict)
    }

    @Test fun `a non transactional restore refuses`() {
        assertEquals(Verdict.REFUSE,
            R.evaluate(transactional = false).verdict)
    }

    @Test fun `a producer reopened archive is fully consistent`() {
        val d = R.evaluate(producerReopened = true)
        assertEquals(Verdict.CONSISTENT, d.verdict)
        assertEquals(CRisk.READY, d.risk)
        assertTrue(d.producerReopened)
        assertEquals(6, d.stages.size)
    }

    @Test fun `shipped gaps include four producer side and five device side`() {
        val g = R.shipped().gaps
        assertEquals(9, g.size)
        assertTrue(Gap.PRODUCER_REOPEN_VERIFY in g)
        assertTrue(Gap.VACUUM_INTO in g)
        assertTrue(Gap.INTEGRITY_CHECK_PRAGMA in g)
        assertTrue(Gap.SQLITE_BACKUP_API in g)
        assertTrue(Gap.FCM_TOKEN_REGENERATION in g)
        assertTrue(Gap.RESTORE_SLO in g)
    }

    @Test fun `a reopened archive drops the four producer gaps`() {
        val g = R.evaluate(producerReopened = true,
            deviceTokensRegenerated = true).gaps
        assertEquals(3, g.size)
        assertFalse(Gap.PRODUCER_REOPEN_VERIFY in g)
        assertTrue(Gap.ADB_BACKUP_TEST in g)
    }

    @Test fun `post restore rearm stage is active in the shipped state`() {
        assertTrue(Stage.POST_RESTORE_REARM in R.shipped().stages)
        assertFalse(Stage.PRODUCER_REOPEN_VERIFY in R.shipped().stages)
    }

    @Test fun `the consistency line is parseable NDJSON`() {
        val j = org.json.JSONObject(R.line(R.shipped()))
        assertEquals("backup-restore-consistency", j.getString("event"))
        assertEquals("board18-1", j.getString("policy_version"))
        assertEquals("consistent_with_gaps", j.getString("verdict"))
        assertEquals("degraded", j.getString("risk"))
        assertEquals(5, j.getInt("stages"))
        assertTrue(j.getBoolean("wal_quiesced"))
        assertFalse(j.getBoolean("producer_reopened"))
        assertTrue(j.getBoolean("alarms_rearmed"))
        assertFalse(j.getBoolean("device_tokens_regenerated"))
        assertEquals(9, j.getInt("gaps"))
        assertTrue(j.getBoolean("writable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `consistency audit pins the shipped primitives`() {
        val j = org.json.JSONObject(R.audit())
        assertEquals(6, j.getInt("stages"))
        assertEquals(4, j.getInt("risks"))
        assertEquals(4, j.getInt("verdicts"))
        assertEquals(9, j.getInt("gaps"))
        assertEquals(4, j.getInt("category_transactions"))
        assertEquals("PRAGMA wal_checkpoint(TRUNCATE)",
            j.getString("wal_checkpoint"))
        assertEquals("BackupPackageReader.verifyIntegrity(manifest)",
            j.getString("consumer_verify"))
        assertEquals("verify-by-reopen", j.getString("missing_producer_verify"))
        assertEquals("board18-1", j.getString("policy_version"))
    }

    // ---- migration boundary -------------------------------------------------

    @Test fun `format encryption and schema constants`() {
        assertEquals("minisbak/1", M.FORMAT)
        assertEquals("minisbak", M.FORMAT_EXTENSION)
        assertEquals("application/x-minisbak", M.FORMAT_MIME)
        assertEquals("minisbak-enc/1", M.ENCRYPTION_SCHEME)
        assertEquals(64L * 1024 * 1024, M.MAX_SHARD_BYTES)
        assertEquals(600_000, M.PBKDF2_ITERATIONS)
        assertEquals(16, M.SALT_BYTES)
        assertEquals(14, M.ROOM_VERSION)
        assertEquals(14, M.CODE_DB_VERSION)
    }

    @Test fun `one supported format and four credential policies`() {
        assertEquals(1, M.supportedFormats().size)
        assertEquals(4, M.credentialPolicies().size)
        assertTrue(M.supportedFormats().contains(M.FORMAT))
    }

    @Test fun `exact format accepts and the minisbak family is tolerated`() {
        assertEquals(FormatVerdict.ACCEPT, M.formatDecision("minisbak/1"))
        assertEquals(FormatVerdict.ACCEPT_WITH_TOLERANCE,
            M.formatDecision("minisbak/2"))
        assertEquals(FormatVerdict.REJECT, M.formatDecision("other/1"))
        assertEquals(FormatVerdict.REJECT,
            M.formatDecision("minisbak/2", tolerant = false))
    }

    @Test fun `schema decisions for older equal and newer builds`() {
        assertEquals(SchemaVerdict.PROCEED, M.schemaDecision(13))
        assertEquals(SchemaVerdict.PROCEED, M.schemaDecision(14))
        assertEquals(SchemaVerdict.SHOW_NEWER_DB_GUIDANCE, M.schemaDecision(15))
    }

    @Test fun `credential decisions follow BackupCredentialRestore policy`() {
        assertEquals(CredentialPolicy.REPLACE_API_KEY,
            M.credentialDecision(false, false, false, true))
        assertEquals(CredentialPolicy.REPLACE_WITH_REAUTH,
            M.credentialDecision(false, true, false, true))
        assertEquals(CredentialPolicy.KEEP_LOCAL,
            M.credentialDecision(true, true, false, true))
        assertEquals(CredentialPolicy.REPLACE_WITH_REAUTH,
            M.credentialDecision(true, true, true, true))
        assertEquals(CredentialPolicy.REPLACE_API_KEY,
            M.credentialDecision(true, false, false, true))
        assertEquals(CredentialPolicy.REJECT_UNSUPPORTED_SLOT,
            M.credentialDecision(false, false, false, false))
    }

    @Test fun `a normal encrypted cross device import is ready and importable`() {
        val d = M.evaluate()
        assertEquals(FormatVerdict.ACCEPT, d.formatVerdict)
        assertEquals(SchemaVerdict.PROCEED, d.schemaVerdict)
        assertEquals(Risk.READY, d.risk)
        assertEquals(Origin.SAME_PLATFORM_OTHER_DEVICE, d.origin)
        assertTrue(d.encrypted)
        assertTrue(d.importable)
        assertFalse(d.newerBuild)
        assertEquals("format-schema-and-credential-boundaries-satisfied", d.reason)
    }

    @Test fun `a newer on disk schema blocks the import and shows guidance`() {
        val d = M.evaluate(onDiskVersion = 15)
        assertEquals(SchemaVerdict.SHOW_NEWER_DB_GUIDANCE, d.schemaVerdict)
        assertEquals(Risk.BLOCKED, d.risk)
        assertTrue(d.newerBuild)
        assertFalse(d.importable)
        assertEquals("on-disk-schema-from-newer-build-show-guidance", d.reason)
    }

    @Test fun `an unsupported format is rejected`() {
        val d = M.evaluate(format = "other/1")
        assertEquals(FormatVerdict.REJECT, d.formatVerdict)
        assertEquals(Risk.BLOCKED, d.risk)
        assertFalse(d.importable)
    }

    @Test fun `a forward tolerant family format is degraded but importable`() {
        val d = M.evaluate(format = "minisbak/2")
        assertEquals(FormatVerdict.ACCEPT_WITH_TOLERANCE, d.formatVerdict)
        assertEquals(Risk.DEGRADED, d.risk)
        assertTrue(d.importable)
    }

    @Test fun `an unsupported credential slot blocks the import`() {
        assertEquals(Risk.BLOCKED,
            M.evaluate(slotSupported = false).risk)
    }

    @Test fun `the boundary line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line(M.evaluate()))
        assertEquals("backup-migration-boundary", j.getString("event"))
        assertEquals("board18-1", j.getString("policy_version"))
        assertEquals("accept", j.getString("format_verdict"))
        assertEquals("proceed", j.getString("schema_verdict"))
        assertEquals("replace_api_key", j.getString("credential_policy"))
        assertEquals("same_platform_other_device", j.getString("origin"))
        assertEquals("ready", j.getString("risk"))
        assertEquals("minisbak/1", j.getString("format"))
        assertTrue(j.getBoolean("encrypted"))
        assertEquals(14, j.getInt("on_disk_version"))
        assertEquals(14, j.getInt("code_version"))
        assertTrue(j.getBoolean("importable"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `boundary audit pins every constant`() {
        val j = org.json.JSONObject(M.audit())
        assertEquals("minisbak/1", j.getString("format"))
        assertEquals("application/x-minisbak", j.getString("mime"))
        assertEquals("minisbak-enc/1", j.getString("encryption_scheme"))
        assertEquals(64L * 1024 * 1024, j.getLong("max_shard_bytes"))
        assertEquals(600_000, j.getInt("pbkdf2_iterations"))
        assertEquals(16, j.getInt("salt_bytes"))
        assertEquals(14, j.getInt("room_version"))
        assertEquals(14, j.getInt("code_db_version"))
        assertEquals(1, j.getInt("supported_formats"))
        assertEquals(4, j.getInt("credential_policies"))
        assertEquals(4, j.getInt("format_verdicts"))
        assertEquals(3, j.getInt("schema_verdicts"))
        assertEquals(4, j.getInt("origins"))
        assertEquals(4, j.getInt("risks"))
        assertEquals("board18-1", j.getString("policy_version"))
    }

    // ---- pure JVM / source boundary -----------------------------------------

    @Test fun `both guards stay pure JVM`() {
        for (f in listOf("backup/contract/BackupRestoreConsistencyGuard.kt",
            "backup/contract/BackupMigrationBoundaryGuard.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f audit", s.contains("security_boundary"))
        }
    }

    @Test fun `the 544 JVM test targets stay byte clean`() {
        for (f in listOf("backup/BackupImporter.kt", "backup/BackupCrypto.kt",
            "backup/BackupExporter.kt", "backup/BackupFormat.kt",
            "backup/BackupCredentialRestore.kt",
            "util/EncryptedPrefsFactory.kt", "data/db/AppDatabase.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f took a board 18 dependency",
                s.contains("SurfaceContract") ||
                    s.contains("ExtractionPolicy") ||
                    s.contains("ConsistencyGuard") ||
                    s.contains("MigrationBoundaryGuard"))
        }
    }

    @Test fun `BackupImporter still owns the consistency primitives`() {
        val s = ProductionSources.read("backup/BackupImporter.kt")
        assertTrue(s.contains("verifyIntegrity(manifest)"))
        assertTrue(s.contains("db.withTransaction"))
        assertTrue(s.contains("PRAGMA wal_checkpoint(TRUNCATE)"))
        assertTrue(s.contains("deleteEmptySessions"))
    }

    @Test fun `BackupViewModel really rearms alarms after restore`() {
        val s = ProductionSources.read("ui/settings/backup/BackupViewModel.kt")
        assertTrue(s.contains("BackupRestoreConsistencyGuard"))
        assertTrue(s.contains("restoreGuard.line(restoreGuard.shipped())"))
        assertTrue(s.contains("ScheduledTaskManager(getApplication())"))
        assertTrue(s.contains("rescheduleAll()"))
        assertTrue(s.contains("post-restore rescheduleAll failed"))
    }

    @Test fun `ChatViewModel emits the boundary and consistency audits`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(s.contains("boundary.line(boundary.evaluate())"))
        assertTrue(s.contains("boundary.audit()"))
        assertTrue(s.contains("restoreConsistency.audit()"))
    }
}
