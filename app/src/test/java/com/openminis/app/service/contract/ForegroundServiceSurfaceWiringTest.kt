package com.openminis.app.service.contract

import com.openminis.app.ProductionSources
import com.openminis.app.service.contract.ForegroundServiceSurfaceContract.Gap
import com.openminis.app.service.contract.ForegroundServiceSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ForegroundServiceSurfaceWiringTest {

    private val M = ForegroundServiceSurfaceContract

    // ---- 26-capability contract ---------------------------------------------

    @Test fun `there are 26 capabilities with 18 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(26, M.GAPS.size)
        assertEquals(18, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(26, p + part + a)
        assertEquals(18, M.PROVIDED_COUNT)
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

    @Test fun `the eighteen pre existing FGS capabilities are provided`() {
        for (g in listOf(
            Gap.FGS_PERMISSION_AND_TYPE_DECLARATION, Gap.TYPED_START_FOREGROUND,
            Gap.SERVICECOMPAT_START_FOREGROUND, Gap.BACKGROUND_START_REFUSAL_CATCH,
            Gap.ANDROID15_ON_TIMEOUT, Gap.FGS_TIMEOUT_UNCAUGHT_BACKSTOP,
            Gap.POST_NOTIFICATIONS_RUNTIME_CHECK, Gap.NOTIFICATION_CHANNELS,
            Gap.TRAMPOLINE_SAFE_CONTENT_INTENT, Gap.NOTIFICATION_HYGIENE_FLAGS,
            Gap.PROMOTED_ONGOING_BUILD, Gap.PROMOTED_CAPABILITY_CACHE,
            Gap.WAKELOCK_WITH_DEADLINE, Gap.OVERLAY_PERMISSION_GUIDANCE,
            Gap.BOOT_AND_PACKAGE_REARM, Gap.TRIM_MEMORY_RELEASE,
            Gap.FGS_LIFECYCLE_STOP, Gap.ACCUMULATED_BOARD16_CONTRACT,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.FGS_BACKGROUND_START_EXEMPTIONS))
        assertEquals(Status.PARTIAL, M.status(Gap.NOTIFICATION_CAPABILITY_STATE))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.FSI_PERMISSION_AND_PREFLIGHT, Gap.BLOCK_STATE_BROADCASTS,
            Gap.LOCKED_BOOT_NFC_COMPANION, Gap.MISSING_TYPE_EXCEPTION_HANDLING,
            Gap.FGS_TASK_MANAGER_STOP_ORCHESTRATION,
            Gap.WORKMANAGER_EXPEDITED_ALTERNATIVE,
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

    @Test fun `the exemption evidence names the real wiring`() {
        val f = M.BY_GAP.getValue(Gap.FGS_BACKGROUND_START_EXEMPTIONS)
        assertTrue(f.evidence.contains("TIME_SET"))
        assertTrue(f.evidence.contains("AndroidManifest.xml"))
        assertTrue(f.evidence.contains("AlarmReceiver.onReceive"))
        assertTrue(f.evidence.contains("re-arms every alarm"))
        assertTrue(f.evidence.contains("clock_change_rearm_gap"))
        assertTrue(f.residual.contains("ADVISORY"))
        assertTrue(f.residual.contains("342"))
        assertTrue(f.mitigation.contains("ForegroundServiceStartPolicy.evaluate"))
    }

    @Test fun `the notification evidence names the real spine`() {
        val f = M.BY_GAP.getValue(Gap.NOTIFICATION_CAPABILITY_STATE)
        assertTrue(f.evidence.contains("342"))
        assertTrue(f.evidence.contains("POST_NOTIFICATIONS"))
        assertTrue(f.residual.contains("POST_PROMOTED_NOTIFICATIONS"))
        assertTrue(f.residual.contains("canUseFullScreenIntent"))
    }

    @Test fun `the FSI gap cites the Android 14 Play policy`() {
        val f = M.BY_GAP.getValue(Gap.FSI_PERMISSION_AND_PREFLIGHT)
        assertTrue(f.residual.contains("Android 14"))
        assertTrue(f.residual.contains("alarm"))
        assertTrue(f.mitigation.contains("compliant-by-omission"))
    }

    @Test fun `the task manager gap cites the process removal semantics`() {
        val f = M.BY_GAP.getValue(Gap.FGS_TASK_MANAGER_STOP_ORCHESTRATION)
        assertTrue(f.residual.contains("process is removed") ||
            f.residual.contains("whole process"))
        assertTrue(f.residual.contains("still fire"))
    }

    @Test fun `the WorkManager gap records why it was NOT added`() {
        val f = M.BY_GAP.getValue(Gap.WORKMANAGER_EXPEDITED_ALTERNATIVE)
        assertTrue(f.evidence.contains("0 hits"))
        assertTrue(f.residual.contains("WorkManager"))
        assertTrue(f.mitigation.contains("does NOT introduce WorkManager"))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
            "fgs_permission_and_type_declaration", "typed_start_foreground",
            "servicecompat_start_foreground", "background_start_refusal_catch",
            "android15_on_timeout", "fgs_timeout_uncaught_backstop",
            "post_notifications_runtime_check", "notification_channels",
            "trampoline_safe_content_intent", "notification_hygiene_flags",
            "promoted_ongoing_build", "promoted_capability_cache",
            "wakelock_with_deadline", "overlay_permission_guidance",
            "boot_and_package_rearm", "trim_memory_release",
            "fgs_lifecycle_stop", "accumulated_board16_contract",
            "clock_change_actions_declared", "clock_change_receiver_rearm",
            "clock_change_early_return", "fgs_exemption_matrix",
            "api31_background_start_gate", "api34_type_required_gate",
            "api35_datasync_timeout_gate", "advisory_verdict_not_a_second_gate",
            "post_notifications_runtime_gate", "channel_importance_gate",
            "promoted_capability_ttl_cache", "promoted_characteristics_self_check",
            "raw_promoted_extra_gap", "typed_promoted_builder_gap",
            "block_state_listener_gap", "fsi_preflight_gap",
            "fsi_declaration_gap", "fsi_runtime_check_gap",
            "fsi_settings_route_gap", "app_block_broadcast_gap",
            "channel_block_broadcast_gap", "locked_boot_gap",
            "nfc_transaction_gap", "companion_device_gap",
            "missing_type_exception_gap", "fgs_task_manager_stop_gap",
            "workmanager_expedited_gap", "notification_slo_gap",
            "fgs_notification_surface_audit_line",
            "fgs_task_manager_resumption_gap",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(48, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("fgs-notification-surface", j.getString("event"))
        assertEquals("board17-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(3, j.getInt("services"))
        assertEquals(3, j.getInt("fgs_permissions"))
        assertEquals(342, j.getInt("existing_service_tests"))
        assertEquals(8, j.getInt("notifiers"))
        assertEquals(26, j.getInt("capabilities"))
        assertEquals(18, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(48, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names")
            .contains("fgs_task_manager_stop_orchestration"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no label prompt or url`() {
        val s = M.line()
        assertFalse(s.contains("label"))
        assertFalse(s.contains("prompt"))
        assertFalse(s.contains("https://"))
    }

    // ---- pure JVM / numbering -----------------------------------------------

    @Test fun `all four new objects stay pure JVM`() {
        for (f in listOf(
            "service/contract/ForegroundServiceStartPolicy.kt",
            "service/contract/NotificationCapabilityGuard.kt",
            "service/contract/SystemBroadcastRecoveryGuard.kt",
            "service/contract/ForegroundServiceSurfaceContract.kt",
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
            "service/contract/ForegroundServiceSurfaceContract.kt")
        assertTrue(s.contains("no `board 17` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("board 16"))
        assertTrue(s.contains("grows from 47 to"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `the contract separates board 16 from board 17`() {
        val s = ProductionSources.read(
            "service/contract/ForegroundServiceSurfaceContract.kt")
        assertTrue(s.contains("SCOPE LINE"))
        assertTrue(s.contains("board 16 is \"scheduled tasks\""))
        assertTrue(s.contains("ScheduledTaskManager"))
    }

    // ---- wiring -------------------------------------------------------------

    @Test fun `the manifest declares all four clock actions`() {
        val s = manifest()
        for (a in listOf("android.intent.action.TIME_SET",
            "android.intent.action.DATE_CHANGED",
            "android.intent.action.TIMEZONE_CHANGED",
            "android.intent.action.LOCALE_CHANGED")) {
            assertTrue(a, s.contains(a))
        }
        assertTrue(s.contains("android.permission.FOREGROUND_SERVICE_SPECIAL_USE"))
        assertTrue(s.contains("android.permission.FOREGROUND_SERVICE_DATA_SYNC"))
        assertTrue(s.contains("android.permission.POST_PROMOTED_NOTIFICATIONS"))
        assertFalse(s.contains("USE_EXACT_ALARM"))
    }

    @Test fun `all three services declare a foregroundServiceType`() {
        val s = manifest()
        assertEquals(3, countOccurrences(s, "android:foregroundServiceType"))
        assertTrue(s.contains("android:foregroundServiceType=\"specialUse\""))
        assertEquals(2, countOccurrences(s,
            "android:foregroundServiceType=\"dataSync\""))
    }

    @Test fun `AlarmReceiver rearms and returns early on clock broadcasts`() {
        val s = ProductionSources.read("offload/AlarmReceiver.kt")
        assertTrue(s.contains("SystemBroadcastRecoveryGuard"))
        assertTrue(s.contains("recovery.isRecoveryAction(intent.action)"))
        assertTrue(s.contains("recovery.line(verdict)"))
        assertTrue(s.contains("startPolicy.onSystemBroadcast(intent.action)"))
        assertTrue(s.contains("clock-change rescheduleAll failed"))
        assertTrue(s.contains("spurious"))
    }

    @Test fun `AgentForegroundService emits an advisory verdict but keeps its guard`() {
        val s = ProductionSources.read("service/AgentForegroundService.kt")
        assertTrue(s.contains("ForegroundServiceStartPolicy.line("))
        assertTrue(s.contains("isAppForeground()"))
        assertTrue(s.contains("return try {"))
        assertTrue(s.contains("} catch (e: IllegalStateException) {"))
    }

    @Test fun `ChatViewModel emits all ten accumulated contract lines`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        for (x in listOf(
            "ProviderWireContract.RequestShape(needsTools = true)",
            "AccountSurfaceContract.line(", "SessionSurfaceContract.line(",
            "UiSurfaceContract.line(", "LanguageSurfaceContract.line(",
            "ScheduledTaskSurfaceContract.line(", "ScriptLanguageDetector",
            "RecurrenceGuard", "ScheduledRunReliabilityGuard",
            "ForegroundServiceSurfaceContract.line(",
            "NotificationCapabilityGuard", "ForegroundServiceStartPolicy",
            "SystemBroadcastRecoveryGuard",
        )) {
            assertTrue("missing $x", s.contains(x))
        }
    }

    @Test fun `ChatViewModel emits the three board 17 audits`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(s.contains("notifGuard.line(notifGuard.inspect())"))
        assertTrue(s.contains("fgsPolicy.audit()"))
        assertTrue(s.contains("recovery.audit()"))
    }

    @Test fun `the pure JVM board 16 targets stay untouched`() {
        for (f in listOf("scheduled/ScheduledTaskManager.kt",
            "scheduled/ScheduledTask.kt", "scheduled/ScheduledTaskAlarmReceiver.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f took a board 17 dependency",
                s.contains("ForegroundServiceStartPolicy") ||
                    s.contains("SystemBroadcastRecoveryGuard") ||
                    s.contains("NotificationCapabilityGuard") ||
                    s.contains("ForegroundServiceSurfaceContract"))
        }
    }

    // ---- accumulated source contracts --------------------------------------

    @Test fun `boards 08 through 16 contracts keep their version strings`() {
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
        )) {
            assertTrue("$f $v", ProductionSources.read(f).contains("POLICY_VERSION = \"$v\""))
        }
        assertEquals("board17-1", M.POLICY_VERSION)
    }

    @Test fun `the board 15 and 16 wirings are still on source`() {
        assertTrue(ProductionSources.read("agent/SoulStore.kt")
            .contains("file?.metadata?.lang"))
        assertTrue(ProductionSources.read("i18n/LocaleWrap.kt")
            .contains("BidiLanguageGuard"))
        assertTrue(ProductionSources.read("offload/AlarmReceiver.kt")
            .contains("ExactAlarmPermissionGuard"))
    }

    @Test fun `the board 17 zero hit gaps are still zero in production code`() {
        // Comments / strings name the missing APIs on purpose; strip them and
        // check compiled-shaped code only, EXCLUDING the new contract package.
        val whole = StringBuilder()
        for (f in listOf("service/AgentForegroundService.kt",
            "service/BackupForegroundService.kt", "service/OAuthWaitService.kt",
            "service/DynamicIslandSupport.kt", "offload/AlarmReceiver.kt",
            "ui/chat/ChatViewModel.kt", "scheduled/ScheduledTaskManager.kt")) {
            whole.append(strip(ProductionSources.read(f)))
        }
        for (pat in listOf("USE_FULL_SCREEN_INTENT", "setFullScreenIntent",
            "canUseFullScreenIntent", "ACTION_APP_BLOCK_STATE_CHANGED",
            "ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED",
            "WorkManager", "ACTION_LOCKED_BOOT_COMPLETED",
            "REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND")) {
            assertFalse("unexpected real hit: $pat", whole.contains(pat))
        }
    }

    @Test fun `docs permissions gained the board 17 section`() {
        val s = permissionsDoc()
        for (marker in listOf(
            "# Permission budget", "## Rules",
            "## Device action budget (board 07)", "## Verification",
            "## Background services and notifications (user-sequence board 17 / board17-1)",
            "26 capabilities: 18 PROVIDED / 2 PARTIAL / 6 ABSENT",
            "grows from 47 to **48**", "board17-1",
            "no `board 17` label", "Document-baseline note (the sixth direction)",
            "Scope line", "18 capabilities already shipped",
            "342 existing `@Test` methods", "Three real gaps",
            "ForegroundServiceStartPolicy.kt",
            "NotificationCapabilityGuard.kt",
            "SystemBroadcastRecoveryGuard.kt",
            "ForegroundServiceSurfaceContract.kt",
            "2 real behaviour changes", "byte-identical to HEAD",
            "No real Kotlin build locally", "security_boundary: false",
            "board 13", "board 12", "(board 04)", "board 16",
            "clock_change_rearm_gap",
        )) {
            assertTrue("docs/permissions.md missing $marker", s.contains(marker))
        }
    }

    @Test fun `the accumulated board 13 14 15 16 docs keep their sections`() {
        val arch = doc("architecture.md")
        if (arch.isNotEmpty()) {
            assertTrue(arch.contains(
                "## Session persistence (user-sequence board 13 / board13-1)"))
            assertTrue(arch.contains(
                "## UI and streaming rendering (user-sequence board 14 / board14-1)"))
        }
        val i18n = doc("i18n.md")
        if (i18n.isNotEmpty()) {
            assertTrue(i18n.contains("## 语言行为（用户序列板块 15 / board15-1）"))
        }
        val loop = doc("agent-loop.md")
        if (loop.isNotEmpty()) {
            assertTrue(loop.contains(
                "## 9. Scheduled tasks (user-sequence board 16 / board16-1)"))
        }
    }

    private fun doc(name: String): String {
        for (p in listOf(File("../docs/" + name), File("docs/" + name))) {
            if (p.isFile) return p.readText()
        }
        return ""
    }

    private fun permissionsDoc(): String = doc("permissions.md")

    private fun manifest(): String {
        for (p in listOf("../app/src/main/AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml")) {
            val f = java.io.File(p)
            if (f.isFile) return f.readText()
        }
        return ""
    }

    private fun countOccurrences(s: String, needle: String): Int {
        var n = 0; var i = 0
        while (true) {
            i = s.indexOf(needle, i)
            if (i < 0) return n
            n++; i += needle.length
        }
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
