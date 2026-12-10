package com.openminis.app.scheduled.contract

import com.openminis.app.ProductionSources
import com.openminis.app.scheduled.contract.ScheduledTaskSurfaceContract.Gap
import com.openminis.app.scheduled.contract.ScheduledTaskSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScheduledTaskSurfaceWiringTest {

    private val M = ScheduledTaskSurfaceContract

    // ---- 25-capability contract ---------------------------------------------

    @Test fun `there are 25 capabilities with 17 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(25, M.GAPS.size)
        assertEquals(17, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(25, p + part + a)
        assertEquals(17, M.PROVIDED_COUNT)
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

    @Test fun `the seventeen pre existing scheduled capabilities are provided`() {
        for (g in listOf(
            Gap.EXACT_ALARM_PERMISSION_DECLARATION, Gap.CAN_SCHEDULE_EXACT_CHECK,
            Gap.INEXACT_FALLBACK_PATH, Gap.SECURITY_EXCEPTION_FALLBACK,
            Gap.BOOT_AND_PACKAGE_REPLACED_RECOVERY, Gap.RESCHEDULE_ALL,
            Gap.PENDING_INTENT_IMMUTABLE, Gap.TRIGGER_AND_REPEAT_MODEL,
            Gap.RUN_NOW_CLAIM_IDEMPOTENCY, Gap.EARLY_SLACK_AND_SLOT_GUARD,
            Gap.ON_COMPLETION_TRIGGERS, Gap.RUN_HISTORY_BOUND,
            Gap.TARGET_MODE_DELIVERY, Gap.NOTIFICATION_CHANNEL_AND_POST_GUARD,
            Gap.BATTERY_OPTIMIZATION_GUIDANCE, Gap.SETTINGS_GUIDANCE_UI,
            Gap.ACCUMULATED_BOARD15_CONTRACT,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.EXACT_ALARM_PERMISSION_RECOVERY))
        assertEquals(Status.PARTIAL, M.status(Gap.SCHEDULE_PERSISTENCE_AND_CLOCK))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.STANDARD_RECURRENCE_GRAMMAR, Gap.EXPLICIT_TIMEZONE_AND_DST,
            Gap.CLOCK_CHANGE_REARM, Gap.FAILURE_RETRY_POLICY,
            Gap.MISFIRE_AND_RUN_TELEMETRY, Gap.UNIFIED_PERSISTENT_SCHEDULER,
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

    @Test fun `the permission recovery evidence names the real wiring`() {
        val f = M.BY_GAP.getValue(Gap.EXACT_ALARM_PERMISSION_RECOVERY)
        assertTrue(f.evidence.contains("SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"))
        assertTrue(f.evidence.contains("AndroidManifest.xml"))
        assertTrue(f.evidence.contains("AlarmReceiver.onReceive"))
        assertTrue(f.evidence.contains("rescheduleAll"))
        assertTrue(f.residual.contains("revocation sends NO broadcast"))
        assertTrue(f.residual.contains("setAlarmClock"))
        assertTrue(f.mitigation.contains("canScheduleExactAlarms"))
    }

    @Test fun `the persistence evidence names the self built spine`() {
        val f = M.BY_GAP.getValue(Gap.SCHEDULE_PERSISTENCE_AND_CLOCK)
        assertTrue(f.evidence.contains("ScheduledTaskStore"))
        assertTrue(f.evidence.contains("goAsync"))
        assertTrue(f.evidence.contains("145"))
        assertTrue(f.residual.contains("TIME_SET"))
        assertTrue(f.residual.contains("TIMEZONE_CHANGED"))
    }

    @Test fun `the recurrence gap cites the explicit timezone guidance`() {
        val f = M.BY_GAP.getValue(Gap.STANDARD_RECURRENCE_GRAMMAR)
        assertTrue(f.evidence.contains("CalendarContract.Events.RRULE"))
        assertTrue(f.residual.contains("TZID"))
        assertTrue(f.residual.contains("DST"))
    }

    @Test fun `the retry gap cites the three retry and five failure policy`() {
        val f = M.BY_GAP.getValue(Gap.FAILURE_RETRY_POLICY)
        assertTrue(f.residual.contains("three times") || f.residual.contains("dead-letter"))
        assertTrue(f.residual.contains("five consecutive failures"))
    }

    @Test fun `the unified scheduler gap records why WorkManager was NOT added`() {
        val f = M.BY_GAP.getValue(Gap.UNIFIED_PERSISTENT_SCHEDULER)
        assertTrue(f.residual.contains("15-minute minimum"))
        assertTrue(f.mitigation.contains("does NOT introduce WorkManager"))
        assertTrue(f.mitigation.contains("board 17"))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
            "exact_alarm_permission_declaration", "can_schedule_exact_check",
            "inexact_fallback_path", "security_exception_fallback",
            "boot_and_package_replaced_recovery", "reschedule_all",
            "pending_intent_immutable", "trigger_and_repeat_model",
            "run_now_claim_idempotency", "early_slack_and_slot_guard",
            "on_completion_triggers", "run_history_bound",
            "target_mode_delivery", "notification_channel_and_post_guard",
            "battery_optimization_guidance", "settings_guidance_ui",
            "accumulated_board15_contract",
            "permission_state_broadcast_declared",
            "permission_state_broadcast_receiver", "fresh_can_schedule_recheck",
            "revoke_no_broadcast_state", "foreground_broadcast_fgs_exemption",
            "inexact_to_exact_recovery", "ui_launched_effect_recheck",
            "min_api_31_gate", "boot_receiver_rearm", "persisted_task_store",
            "goasync_handoff_timeout", "session_hold_reentry_guard",
            "no_explicit_tzid", "no_time_set_rearm",
            "timezone_change_sandbox_only", "no_workmanager_persistence",
            "recurrence_rrule_gap", "recurrence_cron_gap", "tzid_gap",
            "bymonthday_bysetpos_gap", "count_until_exdate_gap",
            "dst_wall_clock_gap", "clock_change_rearm_gap",
            "retry_backoff_gap", "dead_letter_gap",
            "consecutive_failure_pause_gap", "misfire_telemetry_gap",
            "workmanager_unified_scheduler_gap", "run_slo_monitoring_gap",
            "scheduled_task_surface_audit_line",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(47, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("scheduled-task-surface", j.getString("event"))
        assertEquals("board16-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(4, j.getInt("trigger_kinds"))
        assertEquals(4, j.getInt("repeat_modes"))
        assertEquals(4, j.getInt("target_modes"))
        assertEquals(145, j.getInt("existing_scheduled_tests"))
        assertEquals(50, j.getInt("max_run_history"))
        assertEquals(25, j.getInt("capabilities"))
        assertEquals(17, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(47, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("failure_retry_policy"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no task label or prompt`() {
        val s = M.line()
        assertFalse(s.contains("label"))
        assertFalse(s.contains("prompt"))
        assertFalse(s.contains("https://"))
    }

    // ---- pure JVM / numbering -----------------------------------------------

    @Test fun `all four new objects stay pure JVM`() {
        for (f in listOf(
            "scheduled/contract/ExactAlarmPermissionGuard.kt",
            "scheduled/contract/RecurrenceGuard.kt",
            "scheduled/contract/ScheduledRunReliabilityGuard.kt",
            "scheduled/contract/ScheduledTaskSurfaceContract.kt",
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
            "scheduled/contract/ScheduledTaskSurfaceContract.kt")
        assertTrue(s.contains("no `board 16` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("grows from 46 to"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `the contract separates board 16 from board 17`() {
        val s = ProductionSources.read(
            "scheduled/contract/ScheduledTaskSurfaceContract.kt")
        assertTrue(s.contains("board 17"))
        assertTrue(s.contains("SCOPE LINE"))
        assertTrue(s.contains("AgentForegroundService"))
    }

    // ---- wiring -------------------------------------------------------------

    @Test fun `the manifest declares the permission state action`() {
        val s = manifest()
        assertTrue(s.contains(
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"))
        assertTrue(s.contains("android.permission.SCHEDULE_EXACT_ALARM"))
        assertTrue(s.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(s.contains("android.intent.action.MY_PACKAGE_REPLACED"))
        assertFalse(s.contains("USE_EXACT_ALARM"))
    }

    @Test fun `AlarmReceiver rechecks then reschedules on the permission broadcast`() {
        val s = ProductionSources.read("offload/AlarmReceiver.kt")
        assertTrue(s.contains("ExactAlarmPermissionGuard"))
        assertTrue(s.contains("exactGuard.ACTION"))
        assertTrue(s.contains("canScheduleExactAlarms()"))
        assertTrue(s.contains("exactGuard.onBroadcast(intent.action, canSchedule)"))
        assertTrue(s.contains("exactGuard.line(verdict)"))
        assertTrue(s.contains("verdict.shouldReschedule"))
        assertTrue(s.contains("rescheduleAll()"))
        assertTrue(s.contains("Intent.ACTION_BOOT_COMPLETED"))
    }

    @Test fun `ChatViewModel emits all nine accumulated contract lines`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        for (x in listOf(
            "ProviderWireContract.RequestShape(needsTools = true)",
            "AccountSurfaceContract.line(", "SessionSurfaceContract.line(",
            "UiSurfaceContract.line(", "LanguageSurfaceContract.line(",
            "ScheduledTaskSurfaceContract.line(", "ScriptLanguageDetector",
            "RecurrenceGuard", "ScheduledRunReliabilityGuard",
        )) {
            assertTrue("missing $x", s.contains(x))
        }
    }

    @Test fun `ChatViewModel emits a recurrence verdict and a reliability audit`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(s.contains("recurrence.line("))
        assertTrue(s.contains("recurrence.inspect(com.openminis.app.scheduled.contract.RecurrenceGuard.Kind.DAILY)"))
        assertTrue(s.contains("reliability.audit()"))
    }

    @Test fun `the pure JVM scheduled unit test targets stay untouched`() {
        for (f in listOf("scheduled/ScheduledTaskManager.kt",
            "scheduled/ScheduledTask.kt", "scheduled/ScheduledTaskAlarmReceiver.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f took a contract dependency",
                s.contains("SurfaceContract") ||
                    s.contains("ReliabilityGuard") ||
                    s.contains("RecurrenceGuard") ||
                    s.contains("ExactAlarmPermissionGuard"))
        }
    }

    // ---- accumulated source contracts --------------------------------------

    @Test fun `boards 08 through 15 contracts keep their version strings`() {
        for ((f, v) in listOf(
            "mcp/McpSurfaceContract.kt" to "board08-1",
            "skills/guard/SkillSurfaceContract.kt" to "board09-1",
            "memory/guard/MemorySurfaceContract.kt" to "board10-1",
            "provider/contract/ModelAccessSurfaceContract.kt" to "board11-1",
            "account/contract/AccountSurfaceContract.kt" to "board12-1",
            "data/session/contract/SessionSurfaceContract.kt" to "board13-1",
            "ui/chat/contract/UiSurfaceContract.kt" to "board14-1",
            "i18n/contract/LanguageSurfaceContract.kt" to "board15-1",
        )) {
            assertTrue("$f $v", ProductionSources.read(f).contains("POLICY_VERSION = \"$v\""))
        }
        assertEquals("board16-1", M.POLICY_VERSION)
    }

    @Test fun `the board 15 language wiring is still on source`() {
        assertTrue(ProductionSources.read("agent/SoulStore.kt")
            .contains("file?.metadata?.lang"))
        assertTrue(ProductionSources.read("i18n/LocaleWrap.kt")
            .contains("BidiLanguageGuard"))
        assertTrue(ProductionSources.read("speech/TtsLocaleResolver.kt")
            .contains("fun scriptLocale("))
    }

    @Test fun `the six board 16 zero hit gaps are still zero in production code`() {
        // Comments / strings name the missing APIs on purpose; strip them and
        // check compiled-shaped code only, EXCLUDING the new contract package.
        val whole = StringBuilder()
        for (f in listOf("scheduled/ScheduledTaskManager.kt",
            "scheduled/ScheduledTask.kt", "scheduled/ScheduledTaskAlarmReceiver.kt",
            "scheduled/ScheduledRunNow.kt", "offload/AlarmReceiver.kt",
            "ui/chat/ChatViewModel.kt")) {
            whole.append(strip(ProductionSources.read(f)))
        }
        for (pat in listOf("WorkManager", "PeriodicWorkRequest", "JobScheduler",
            "setAlarmClock", "BYSETPOS", "BackoffPolicy", "deadLetter",
            "ACTION_TIME_SET", "ACTION_DATE_CHANGED")) {
            assertFalse("unexpected real hit: $pat", whole.contains(pat))
        }
    }

    @Test fun `docs agent-loop gained the board 16 section`() {
        val doc = listOf(File("../docs/agent-loop.md"),
            File("docs/agent-loop.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        for (marker in listOf(
            "# Agent loop", "## 1. One turn, in order", "## 5. Trace",
            "## 8. Run-level progress watchdog",
            "## 9. Scheduled tasks (user-sequence board 16 / board16-1)",
            "25 capabilities: 17 PROVIDED / 2 PARTIAL / 6 ABSENT",
            "grows from 46 to **47**", "board16-1",
            "no `board 16` label", "Document-baseline note (the fifth direction)",
            "Scope line", "board 17", "17 capabilities already shipped",
            "145 existing `@Test` methods", "Three real gaps",
            "ExactAlarmPermissionGuard.kt", "RecurrenceGuard.kt",
            "ScheduledRunReliabilityGuard.kt",
            "ScheduledTaskSurfaceContract.kt", "1 real behaviour change",
            "byte-identical to HEAD", "No real Kotlin build locally",
            "security_boundary: false", "board 13", "board 12", "(board 04)",
            "SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )) {
            assertTrue("docs/agent-loop.md missing $marker", s.contains(marker))
        }
    }

    @Test fun `the accumulated board 13 14 15 docs keep their sections`() {
        val arch = listOf(File("../docs/architecture.md"),
            File("docs/architecture.md")).firstOrNull { it.isFile }
        if (arch != null) {
            val s = arch.readText()
            assertTrue(s.contains(
                "## Session persistence (user-sequence board 13 / board13-1)"))
            assertTrue(s.contains(
                "## UI and streaming rendering (user-sequence board 14 / board14-1)"))
        }
        val i18n = listOf(File("../docs/i18n.md"),
            File("docs/i18n.md")).firstOrNull { it.isFile }
        if (i18n != null) {
            assertTrue(i18n.readText().contains(
                "## 语言行为（用户序列板块 15 / board15-1）"))
        }
        val sec = listOf(File("../docs/security.md"),
            File("docs/security.md")).firstOrNull { it.isFile }
        if (sec != null) {
            assertTrue(sec.readText().contains(
                "## 十二、账号授权与配额（用户序列板块 12 / board12-1）"))
        }
    }

    private fun manifest(): String {
        for (p in listOf("../app/src/main/AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml")) {
            val f = java.io.File(p)
            if (f.isFile) return f.readText()
        }
        return ""
    }

    // A small Kotlin-aware lexer so comments do not fake a zero-hit result.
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
