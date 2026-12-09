package com.openminis.app.backup.contract

import com.openminis.app.ProductionSources
import com.openminis.app.backup.contract.BackupSurfaceContract.Gap
import com.openminis.app.backup.contract.BackupSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BackupSurfaceWiringTest {

    private val M = BackupSurfaceContract

    // ---- 27-capability contract ---------------------------------------------

    @Test fun `there are 27 capabilities with 19 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(27, M.GAPS.size)
        assertEquals(19, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(27, p + part + a)
        assertEquals(19, M.PROVIDED_COUNT)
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

    @Test fun `the nineteen pre existing backup capabilities are provided`() {
        for (g in listOf(
            Gap.VERSIONED_PACKAGE_FORMAT, Gap.END_TO_END_ENCRYPTION,
            Gap.CATEGORY_JSONL_EXPORT, Gap.FILE_TREE_EXPORT_WITH_CONTAINMENT,
            Gap.CONSUMER_SIDE_INTEGRITY_VERIFY, Gap.CATEGORY_TRANSACTION_ATOMICITY,
            Gap.CANCELLATION_ROLLBACK, Gap.WAL_CHECKPOINT_AFTER_CHATS,
            Gap.CREDENTIAL_SLOT_POLICY, Gap.KEYSTORE_RESTORE_FAILURE_HANDLING,
            Gap.EIGHTEEN_SHAREDPREF_EXCLUSIONS, Gap.DUAL_RULE_MANIFEST_MOUNT,
            Gap.ALLOW_BACKUP_FALSE_DECISION, Gap.ROOM_V14_MIGRATION_CHAIN,
            Gap.NEWER_DATABASE_GUIDANCE, Gap.SAF_EXPORT_AND_OPEN_OUTPUT_STREAM,
            Gap.RCLONE_AND_LOCAL_FOLDER_DELIVERY,
            Gap.BACKUP_HISTORY_AND_RESULT_STATE,
            Gap.ACCUMULATED_BOARD17_CONTRACT,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.PLATFORM_EXTRACTION_RULE_COVERAGE))
        assertEquals(Status.PARTIAL, M.status(Gap.POST_RESTORE_DEVICE_BOUND_STATE))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.INCLUDE_WHITELIST_AND_REQUIRE_FLAGS,
            Gap.BACKUP_AGENT_AND_KV_BACKUP, Gap.BMGR_AND_D2D_DEVICE_TEST,
            Gap.PRODUCER_REOPEN_VERIFICATION, Gap.ACTION_OPEN_DOCUMENT_IMPORT,
            Gap.BACKUP_QUOTA_AND_SLO,
        )) {
            assertEquals("$g", Status.ABSENT, M.status(g))
        }
        assertEquals(6, M.absent().size)
    }

    @Test fun `all six ABSENT rows are repo wide zero hits`() {
        for (g in M.absent()) {
            assertTrue("$g", M.BY_GAP.getValue(g).evidence.contains("0 hits"))
        }
    }

    @Test fun `the extraction evidence names the real wiring`() {
        val f = M.BY_GAP.getValue(Gap.PLATFORM_EXTRACTION_RULE_COVERAGE)
        assertTrue(f.evidence.contains("minis.db-wal"))
        assertTrue(f.evidence.contains("disableIfNoEncryptionCapabilities"))
        assertTrue(f.evidence.contains("allowBackup=\"false\""))
        assertTrue(f.residual.contains("defence-in-depth"))
        assertTrue(f.mitigation.contains("hypotheticalFlip"))
    }

    @Test fun `the post restore evidence names the real wiring`() {
        val f = M.BY_GAP.getValue(Gap.POST_RESTORE_DEVICE_BOUND_STATE)
        assertTrue(f.evidence.contains("rescheduleAll"))
        assertTrue(f.evidence.contains("BackupViewModel"))
        assertTrue(f.evidence.contains("boards 16/17"))
        assertTrue(f.residual.contains("SLO"))
    }

    @Test fun `the keystore evidence names the device local key`() {
        val f = M.BY_GAP.getValue(Gap.KEYSTORE_RESTORE_FAILURE_HANDLING)
        assertTrue(f.evidence.contains("EncryptedPrefsFactory"))
        assertTrue(f.evidence.contains("AEADBadTagException"))
        assertTrue(f.evidence.contains("plaintext"))
    }

    @Test fun `the WAL evidence states the structural impossibility`() {
        val f = M.BY_GAP.getValue(Gap.CATEGORY_JSONL_EXPORT)
        assertTrue(f.evidence.contains("WAL"))
        assertTrue(f.evidence.contains("JSONL"))
    }

    @Test fun `the producer reopen gap names the compensating control`() {
        val f = M.BY_GAP.getValue(Gap.PRODUCER_REOPEN_VERIFICATION)
        assertTrue(f.residual.contains("verifyIntegrity"))
        assertTrue(f.residual.contains("structurally absent") ||
            f.residual.contains("torn-WAL"))
        assertTrue(f.mitigation.contains("CONSISTENT_WITH_GAPS"))
    }

    @Test fun `the WorkManager cross board boundary is not reintroduced`() {
        val f = M.BY_GAP.getValue(Gap.ACCUMULATED_BOARD17_CONTRACT)
        assertTrue(f.evidence.contains("26 capabilities"))
        assertTrue(f.evidence.contains("48 requiredGates"))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
            "versioned_package_format", "end_to_end_encryption",
            "category_jsonl_export", "file_tree_export_with_containment",
            "consumer_side_integrity_verify", "category_transaction_atomicity",
            "cancellation_rollback", "wal_checkpoint_after_chats",
            "credential_slot_policy", "keystore_restore_failure_handling",
            "eighteen_sharedpref_exclusions", "dual_rule_manifest_mount",
            "allow_backup_false_decision", "room_v14_migration_chain",
            "newer_database_guidance", "saf_export_and_open_output_stream",
            "rclone_and_local_folder_delivery",
            "backup_history_and_result_state",
            "accumulated_board17_contract",
            "database_domain_excludes", "cloud_encryption_required_flag",
            "sharedpref_exclusions_preserved", "allow_backup_stays_false",
            "defence_in_depth_not_live_config", "five_domains_modelled",
            "two_channels_modelled", "nine_exclusion_classes_modelled",
            "post_restore_reschedule_all", "restore_consistency_verdict",
            "consumer_verify_before_write", "four_category_transactions",
            "cancel_deletes_empty_sessions", "wal_quiesced_after_chats",
            "device_token_regeneration_gap", "restore_slo_gap",
            "include_whitelist_gap", "require_flags_gap",
            "file_domain_gap", "external_domain_gap", "root_domain_gap",
            "backup_agent_gap", "bmgr_test_gap", "d2d_device_test_gap",
            "producer_reopen_gap", "vacuum_into_gap",
            "integrity_check_pragma_gap", "open_document_import_gap",
            "backup_quota_gap", "backup_migration_surface_audit_line",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(49, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("backup-migration-surface", j.getString("event"))
        assertEquals("board18-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(48, j.getInt("backup_production_files"))
        assertEquals(544, j.getInt("existing_backup_tests"))
        assertEquals(70, j.getInt("existing_backup_test_files"))
        assertEquals(2, j.getInt("rule_files"))
        assertEquals(27, j.getInt("capabilities"))
        assertEquals(19, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(49, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names")
            .contains("producer_reopen_verification"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no passphrase label or url`() {
        val s = M.line()
        assertFalse(s.contains("passphrase"))
        assertFalse(s.contains("label"))
        assertFalse(s.contains("https://"))
    }

    // ---- pure JVM / numbering -----------------------------------------------

    @Test fun `all four new objects stay pure JVM`() {
        for (f in listOf(
            "backup/contract/BackupExtractionPolicy.kt",
            "backup/contract/BackupRestoreConsistencyGuard.kt",
            "backup/contract/BackupMigrationBoundaryGuard.kt",
            "backup/contract/BackupSurfaceContract.kt",
        )) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f audit", s.contains("security_boundary"))
        }
    }

    @Test fun `the contract documents the numbering landscape`() {
        val s = ProductionSources.read(
            "backup/contract/BackupSurfaceContract.kt")
        assertTrue(s.contains("no `board 18` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("board 16"))
        assertTrue(s.contains("board17-1"))
        assertTrue(s.contains("grows from 48"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `the contract separates board 13 17 and 18`() {
        val s = ProductionSources.read(
            "backup/contract/BackupSurfaceContract.kt")
        assertTrue(s.contains("SCOPE LINE"))
        assertTrue(s.contains("board 13 owns session persistence"))
        assertTrue(s.contains("board 17 owns the foreground-service"))
        assertTrue(s.contains("BackupExporter"))
    }

    // ---- wiring -------------------------------------------------------------

    @Test fun `the manifest keeps allowBackup false and both rule mounts`() {
        val s = manifest()
        assertTrue(s.contains("android:allowBackup=\"false\""))
        assertTrue(s.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertTrue(s.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
    }

    @Test fun `both rule files declare the three database excludes`() {
        for (f in listOf("backup_rules.xml", "data_extraction_rules.xml")) {
            val s = ruleText(f)
            for (name in listOf("minis.db", "minis.db-wal", "minis.db-shm")) {
                assertTrue("$f $name", s.contains("path=\"$name\""))
            }
            assertTrue("$f database domain", s.contains("domain=\"database\""))
        }
    }

    @Test fun `cloud backup requires encryption but D2D does not`() {
        val s = ruleText("data_extraction_rules.xml")
        assertTrue(s.contains(
            "<cloud-backup disableIfNoEncryptionCapabilities=\"true\">"))
        assertTrue(s.contains("<device-transfer>"))
        assertFalse(s.contains(
            "<device-transfer disableIfNoEncryptionCapabilities"))
    }

    @Test fun `all 21 excludes per channel are indented`() {
        val s = ruleText("data_extraction_rules.xml")
        val lines = s.lines().filter { it.contains("<exclude ") }
        assertEquals(42, lines.size)
        for (l in lines) assertTrue(l, l.startsWith("        <exclude "))
    }

    @Test fun `BackupViewModel rearms alarms after a successful restore`() {
        val s = ProductionSources.read("ui/settings/backup/BackupViewModel.kt")
        assertTrue(s.contains("BackupRestoreConsistencyGuard"))
        assertTrue(s.contains("rescheduleAll()"))
        assertTrue(s.contains("runCatching"))
        assertTrue(s.contains("withContext(Dispatchers.IO)"))
    }

    @Test fun `ChatViewModel emits all eleven accumulated contract lines`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        for (x in listOf(
            "ProviderWireContract.RequestShape(needsTools = true)",
            "AccountSurfaceContract.line(", "SessionSurfaceContract.line(",
            "UiSurfaceContract.line(", "LanguageSurfaceContract.line(",
            "ScheduledTaskSurfaceContract.line(", "ScriptLanguageDetector",
            "RecurrenceGuard", "ScheduledRunReliabilityGuard",
            "ForegroundServiceSurfaceContract.line(",
            "NotificationCapabilityGuard", "ForegroundServiceStartPolicy",
            "SystemBroadcastRecoveryGuard", "BackupSurfaceContract.line(",
            "BackupExtractionPolicy", "BackupMigrationBoundaryGuard",
            "BackupRestoreConsistencyGuard",
        )) {
            assertTrue("missing $x", s.contains(x))
        }
    }

    @Test fun `the pure JVM board 16 and 17 targets stay untouched`() {
        for (f in listOf("scheduled/ScheduledTaskManager.kt",
            "scheduled/ScheduledTask.kt", "scheduled/ScheduledTaskAlarmReceiver.kt",
            "service/BackupForegroundService.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f took a board 18 dependency",
                s.contains("BackupExtractionPolicy") ||
                    s.contains("BackupRestoreConsistencyGuard") ||
                    s.contains("BackupSurfaceContract") ||
                    s.contains("MigrationBoundaryGuard"))
        }
    }

    // ---- accumulated source contracts --------------------------------------

    @Test fun `boards 08 through 17 contracts keep their version strings`() {
        for ((f, v) in listOf(
            "mcp/McpSurfaceContract.kt" to "board08-1",
            "skills/guard/SkillSurfaceContract.kt" to "board09-1",
            "memory/guard/MemorySurfaceContract.kt" to "board10-1",
            "provider/contract/ModelAccessSurfaceContract.kt" to "board11-1",
            "account/contract/AccountSurfaceContract.kt" to "board12-1",
            "data/session/contract/SessionSurfaceContract.kt" to "board13-1",
            "ui/chat/contract/UiSurfaceContract.kt" to "board14-1",
            "i18n/contract/LanguageSurfaceContract.kt" to "board15-1",
            "scheduled/contract/ScheduledTaskSurfaceContract.kt" to "board16-1",
            "service/contract/ForegroundServiceSurfaceContract.kt" to "board17-1",
        )) {
            assertTrue("$f $v",
                ProductionSources.read(f).contains("POLICY_VERSION = \"$v\""))
        }
        assertEquals("board18-1", M.POLICY_VERSION)
    }

    @Test fun `the board 15 16 and 17 wirings are still on source`() {
        assertTrue(ProductionSources.read("agent/SoulStore.kt")
            .contains("file?.metadata?.lang"))
        assertTrue(ProductionSources.read("offload/AlarmReceiver.kt")
            .contains("ExactAlarmPermissionGuard"))
        assertTrue(ProductionSources.read("offload/AlarmReceiver.kt")
            .contains("SystemBroadcastRecoveryGuard"))
        assertTrue(ProductionSources.read("service/AgentForegroundService.kt")
            .contains("return try {"))
    }

    @Test fun `the board 18 zero hit gaps are still zero in production code`() {
        val whole = StringBuilder()
        for (f in listOf("backup/BackupImporter.kt", "backup/BackupExporter.kt",
            "backup/BackupCrypto.kt", "backup/BackupFormat.kt",
            "ui/settings/backup/BackupViewModel.kt",
            "ui/chat/ChatViewModel.kt", "offload/AlarmReceiver.kt")) {
            whole.append(strip(ProductionSources.read(f)))
        }
        for (pat in listOf("BackupAgent", "BackupAgentHelper", "fullBackupOnly",
            "VACUUM INTO", "PRAGMA integrity_check", "verifyByReopen",
            "ACTION_OPEN_DOCUMENT\"", "bmgr", "adb backup",
            "androidx.work", "WorkManager")) {
            assertFalse("unexpected real hit: $pat", whole.contains(pat))
        }
    }

    @Test fun `docs architecture gained the board 18 section`() {
        val s = doc("architecture.md")
        for (marker in listOf(
            "# Architecture notes", "## Layers", "## Known debt: `ChatViewModel`",
            "## Request path, once",
            "## Session persistence (user-sequence board 13 / board13-1)",
            "## UI and streaming rendering (user-sequence board 14 / board14-1)",
            "## Backup and migration (user-sequence board 18 / board18-1)",
            "27 capabilities: 19 PROVIDED / 2 PARTIAL / 6 ABSENT",
            "grows from 48 to **49**", "board18-1",
            "no `board 18` label",
            "Document-baseline note (the seventh direction, a COMBINATION)",
            "404-line locally accumulated", "Scope line",
            "19 capabilities already shipped", "544 existing `@Test` methods",
            "Three real gaps", "BackupExtractionPolicy.kt",
            "BackupRestoreConsistencyGuard.kt",
            "BackupMigrationBoundaryGuard.kt", "BackupSurfaceContract.kt",
            "2 real behaviour changes", "byte-identical to HEAD",
            "No real Kotlin build locally", "security_boundary: false",
            "board 13", "board 12", "(board 04)", "board 16", "board17-1",
            "disableIfNoEncryptionCapabilities", "minis.db-wal",
        )) {
            assertTrue("docs/architecture.md missing $marker", s.contains(marker))
        }
    }

    @Test fun `the accumulated board 15 16 17 docs keep their sections`() {
        val i18n = doc("i18n.md")
        if (i18n.isNotEmpty()) {
            assertTrue(i18n.contains("## 语言行为（用户序列板块 15 / board15-1）"))
        }
        val loop = doc("agent-loop.md")
        if (loop.isNotEmpty()) {
            assertTrue(loop.contains(
                "## 9. Scheduled tasks (user-sequence board 16 / board16-1)"))
        }
        val perm = doc("permissions.md")
        if (perm.isNotEmpty()) {
            assertTrue(perm.contains(
                "## Background services and notifications (user-sequence board 17 / board17-1)"))
        }
    }

    private fun doc(name: String): String {
        for (p in listOf(File("../docs/" + name), File("docs/" + name))) {
            if (p.isFile) return p.readText()
        }
        return ""
    }

    private fun manifest(): String {
        for (p in listOf("../app/src/main/AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml")) {
            val f = File(p)
            if (f.isFile) return f.readText()
        }
        return ""
    }

    private fun ruleText(name: String): String {
        for (p in listOf("../app/src/main/res/xml/" + name,
            "app/src/main/res/xml/" + name)) {
            val f = File(p)
            if (f.isFile) return f.readText()
        }
        return ""
    }

    private fun strip(src: String): String {
        val out = StringBuilder(); var i = 0; val n = src.length
        while (i < n) {
            val c = src[i]
            if (c == '/' && i + 1 < n && src[i + 1] == '/') {
                val j = src.indexOf('\n', i + 2); i = if (j < 0) n else j; continue
            }
            if (c == '/' && i + 1 < n && src[i + 1] == '*') {
                val j = src.indexOf("*/", i + 2); i = if (j < 0) n else j + 2; continue
            }
            if (c == '"' && src.startsWith("\"\"\"", i)) {
                val j = src.indexOf("\"\"\"", i + 3); i = if (j < 0) n else j + 3
                out.append(' '); continue
            }
            if (c == '"') {
                i++
                while (i < n) {
                    if (src[i] == '\\') { i += 2; continue }
                    if (src[i] == '"') { i++; break }
                    i++
                }
                out.append(' '); continue
            }
            out.append(c); i++
        }
        return out.toString()
    }
}
