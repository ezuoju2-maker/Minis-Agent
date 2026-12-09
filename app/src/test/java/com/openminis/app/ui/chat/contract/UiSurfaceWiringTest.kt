package com.openminis.app.ui.chat.contract

import com.openminis.app.ProductionSources
import com.openminis.app.ui.chat.contract.UiStateRecoveryGuard.Origin
import com.openminis.app.ui.chat.contract.UiStateRecoveryGuard.Slot
import com.openminis.app.ui.chat.contract.UiStateRecoveryGuard.StreamResume
import com.openminis.app.ui.chat.contract.UiSurfaceContract.Gap
import com.openminis.app.ui.chat.contract.UiSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UiSurfaceWiringTest {

    private val R = UiStateRecoveryGuard
    private val M = UiSurfaceContract

    // ---- saved-state slot whitelist -----------------------------------------

    @Test fun `the eight small UI fields may be saved`() {
        for (f in listOf("activeSessionId", "draftSessionId", "scrollIndex",
            "scrollOffset", "draftText", "composerFocus", "inputMode",
            "selectedFolderId")) {
            val v = R.classify(f)
            assertEquals(f, Slot.SAVED, v.slot)
            assertTrue(f, v.mayPersist)
        }
    }

    @Test fun `large or derived objects are forbidden from the bundle`() {
        for (f in listOf("messages", "partsJson", "parts_json", "streamBuffer",
            "toolBlocks", "markdownCache", "flatItems", "blockSig", "frozenRows",
            "usageRows", "mediaAttachments", "providerConfig")) {
            val v = R.classify(f)
            assertEquals(f, Slot.FORBIDDEN, v.slot)
            assertFalse(f, v.mayPersist)
        }
        assertTrue(R.classify("messages").reason.contains("room"))
    }

    @Test fun `an unknown field is derived from the data layer`() {
        val v = R.classify("someNewUiFlag")
        assertEquals(Slot.DERIVE_FROM_STORE, v.slot)
        assertFalse(v.mayPersist)
    }

    @Test fun `field names are trimmed before classification`() {
        assertEquals(Slot.SAVED, R.classify("  scrollIndex  ").slot)
    }

    @Test fun `a bundle at the cap is allowed`() {
        assertTrue(R.bundleSizeOk(0))
        assertTrue(R.bundleSizeOk(R.MAX_SAVED_BUNDLE_BYTES))
    }

    @Test fun `a bundle over the cap is rejected`() {
        assertFalse(R.bundleSizeOk(R.MAX_SAVED_BUNDLE_BYTES + 1))
        assertFalse(R.bundleSizeOk(-1))
    }

    @Test fun `saved text is capped`() {
        assertTrue(R.savedTextOk(R.MAX_SAVED_TEXT_CHARS))
        assertFalse(R.savedTextOk(R.MAX_SAVED_TEXT_CHARS + 1))
    }

    // ---- four restart origins -----------------------------------------------

    @Test fun `an in memory ViewModel needs no recovery`() {
        val v = R.recover(true, false, false, false)
        assertEquals(Origin.IN_MEMORY_HIT, v.origin)
        assertEquals(StreamResume.NONE, v.streamResume)
        assertFalse(v.needsSavedSessionId)
        assertFalse(v.needsScrollRestore)
        assertEquals("viewmodel-store-cache-hit", v.reason)
    }

    @Test fun `process death re derives from Room`() {
        val v = R.recover(false, true, true, false)
        assertEquals(Origin.PROCESS_DEATH, v.origin)
        assertTrue(v.afterProcessDeath)
        assertEquals(StreamResume.RESUME_FROM_DB, v.streamResume)
        assertTrue(v.needsSavedSessionId)
        assertTrue(v.needsScrollRestore)
        assertEquals("process-death-rederive-from-room", v.reason)
    }

    @Test fun `process death with a half finished stream shows interrupted`() {
        val v = R.recover(false, true, true, true)
        assertEquals(Origin.PROCESS_DEATH, v.origin)
        assertEquals(StreamResume.SHOW_INTERRUPTED, v.streamResume)
    }

    @Test fun `a configuration change keeps the id but not the scroll`() {
        val v = R.recover(false, true, false, false)
        assertEquals(Origin.CONFIG_CHANGE, v.origin)
        assertEquals(StreamResume.RESUME_FROM_DB, v.streamResume)
        assertTrue(v.needsSavedSessionId)
        assertFalse(v.needsScrollRestore)
    }

    @Test fun `a cold start has nothing to recover`() {
        val v = R.recover(false, false, false, false)
        assertEquals(Origin.COLD_START, v.origin)
        assertEquals(StreamResume.START_FRESH, v.streamResume)
        assertFalse(v.needsSavedSessionId)
        assertEquals("cold-start-no-saved-state", v.reason)
    }

    @Test fun `an in memory hit wins over process death flags`() {
        assertEquals(Origin.IN_MEMORY_HIT,
            R.recover(true, true, true, true).origin)
    }

    // ---- recovery audit lines ------------------------------------------------

    @Test fun `the recovery line is parseable NDJSON`() {
        val v = R.recover(false, true, true, true)
        val j = org.json.JSONObject(R.line(v))
        assertEquals("ui-state-recovery", j.getString("event"))
        assertEquals("board14-1", j.getString("policy_version"))
        assertEquals("process_death", j.getString("origin"))
        assertEquals("show_interrupted", j.getString("stream_resume"))
        assertTrue(j.getBoolean("needs_saved_session_id"))
        assertTrue(j.getBoolean("needs_scroll_restore"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the slot line is parseable NDJSON and has no value`() {
        val j = org.json.JSONObject(R.slotLine(R.classify("activeSessionId")))
        assertEquals("ui-state-recovery-slot", j.getString("event"))
        assertEquals("activeSessionId", j.getString("field"))
        assertEquals("saved", j.getString("slot"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("session-123"))
    }

    @Test fun `audit reports the whitelist and blacklist sizes`() {
        val j = org.json.JSONObject(R.audit())
        assertEquals(8, j.getInt("saved_fields"))
        assertEquals(12, j.getInt("forbidden_fields"))
        assertEquals(3, j.getInt("slots"))
        assertEquals(4, j.getInt("origins"))
        assertEquals(4, j.getInt("resume_states"))
        assertEquals(8192, j.getInt("max_bundle_bytes"))
        assertEquals("board14-1", j.getString("policy_version"))
    }

    // ---- 23-capability contract ---------------------------------------------

    @Test fun `there are 23 capabilities with 15 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(23, M.GAPS.size)
        assertEquals(15, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(23, p + part + a)
        assertEquals(15, M.PROVIDED_COUNT)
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

    @Test fun `the fifteen pre existing UI capabilities are provided`() {
        for (g in listOf(
            Gap.STABLE_ROW_KEYS_CONTENT_TYPES, Gap.LAZY_LIST_STATE,
            Gap.DERIVED_STATE_SNAPSHOT_FLOW, Gap.FLOW_BACKPRESSURE_SAMPLING,
            Gap.INCREMENTAL_MARKDOWN_PREFIX, Gap.STREAMING_FADE_REVEAL,
            Gap.THINKING_CHUNKING, Gap.SCROLL_FOLLOW_USER_OVERRIDE,
            Gap.TOOL_CARD_STATES, Gap.LARGE_CONTENT_GUARD,
            Gap.SELECTION_CLIPBOARD, Gap.KATEX_TABLE_INLINE_HTML,
            Gap.STREAM_PERF_TELEMETRY, Gap.VIEWMODEL_STORE_POOLS,
            Gap.COMPOSER_AND_SEARCH_UI,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL,
            M.status(Gap.FRAME_PACING_RECOMPOSITION_OBSERVABILITY))
        assertEquals(Status.PARTIAL, M.status(Gap.STREAMING_A11Y_AND_SAVED_STATE))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.LIVE_REGION_SEMANTICS_WIRING, Gap.SAVED_STATE_HANDLE_RECOVERY,
            Gap.RECOMPOSITION_SKIP_TELEMETRY,
            Gap.COMPOSE_COMPILER_STABILITY_REPORT,
            Gap.ADAPTIVE_FRAME_PACED_COMMIT,
            Gap.MACROBENCHMARK_SCREENSHOT_REGRESSION,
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

    @Test fun `the pacing evidence names the two real sample literals`() {
        val f = M.BY_GAP.getValue(Gap.FRAME_PACING_RECOMPOSITION_OBSERVABILITY)
        assertTrue(f.evidence.contains("StreamFrameBudget"))
        assertTrue(f.evidence.contains("16.6"))
        assertTrue(f.evidence.contains("droppedByConflation"))
        assertTrue(f.residual.contains(".sample(120L)"))
        assertTrue(f.residual.contains(".sample(80L)"))
        assertTrue(f.residual.contains("0 hits"))
        assertTrue(f.mitigation.contains("assertable"))
    }

    @Test fun `the a11y evidence names both new guards`() {
        val f = M.BY_GAP.getValue(Gap.STREAMING_A11Y_AND_SAVED_STATE)
        assertTrue(f.evidence.contains("StreamA11yGuard"))
        assertTrue(f.evidence.contains("UiStateRecoveryGuard"))
        assertTrue(f.evidence.contains("DOUBLE_RISK"))
        assertTrue(f.residual.contains("LiveRegionMode"))
        assertTrue(f.residual.contains("SavedStateHandle"))
        assertTrue(f.residual.contains("0 hits"))
    }

    @Test fun `the live region gap names Polite and first frame timing`() {
        val f = M.BY_GAP.getValue(Gap.LIVE_REGION_SEMANTICS_WIRING)
        assertTrue(f.residual.contains("LiveRegionMode.Polite"))
        assertTrue(f.residual.contains("LaunchedEffect(Unit)"))
        assertTrue(f.residual.contains("aria-relevant"))
    }

    @Test fun `the saved state gap names the official shape`() {
        val f = M.BY_GAP.getValue(Gap.SAVED_STATE_HANDLE_RECOVERY)
        assertTrue(f.residual.contains("configuration changes"))
        assertTrue(f.residual.contains("unique IDs"))
        assertTrue(f.residual.contains("data layer"))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
            "stable_row_keys_content_types", "lazy_list_state", "derived_state_snapshot_flow",
            "flow_backpressure_sampling", "incremental_markdown_prefix", "streaming_fade_reveal",
            "thinking_chunking", "scroll_follow_user_override", "tool_card_states",
            "large_content_guard", "selection_clipboard", "katex_table_inline_html",
            "stream_perf_telemetry", "viewmodel_store_pools", "composer_and_search_ui",
            "accumulated_board13_contract",
            "frame_budget_16ms", "adaptive_sample_backoff", "conflate_drop_count",
            "stream_end_flush", "jank_classification", "recomposition_counter_gap",
            "compiler_report_gap", "sample_literals_unchanged",
            "polite_live_region", "announce_throttle", "first_frame_guard",
            "dual_announce_risk", "saved_state_whitelist", "bundle_size_cap",
            "process_death_rederive", "interrupted_stream_resume",
            "live_region_semantics_gap", "talkback_stream_gap",
            "saved_state_handle_gap", "active_session_restore_gap",
            "recomposition_skip_gap", "layout_inspector_counter_gap",
            "compiler_stability_gap", "immutable_stable_gap",
            "frame_paced_commit_gap", "token_coalescing_gap",
            "macrobenchmark_gap", "screenshot_golden_gap", "ui_surface_audit_line",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(45, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("ui-surface", j.getString("event"))
        assertEquals("board14-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(137, j.getInt("ui_chat_main_files"))
        assertEquals(233, j.getInt("ui_chat_tests"))
        assertEquals(12, j.getInt("flat_item_types"))
        assertEquals(23, j.getInt("capabilities"))
        assertEquals(15, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(45, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("saved_state_handle_recovery"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no chunk text`() {
        val s = M.line()
        assertFalse(s.contains("parts_json"))
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("TOP-SECRET"))
    }

    // ---- pure JVM / wiring ---------------------------------------------------

    @Test fun `all four new objects stay pure JVM`() {
        for (f in listOf(
            "ui/chat/contract/StreamFrameBudget.kt",
            "ui/chat/contract/StreamA11yGuard.kt",
            "ui/chat/contract/UiStateRecoveryGuard.kt",
            "ui/chat/contract/UiSurfaceContract.kt",
        )) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f audit", s.contains("security_boundary"))
        }
    }

    @Test fun `the contract documents the numbering landscape`() {
        val s = ProductionSources.read("ui/chat/contract/UiSurfaceContract.kt")
        assertTrue(s.contains("no `board 14` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `ChatScreen consumes frame and a11y verdicts`() {
        val s = ProductionSources.read("ui/chat/ChatScreen.kt")
        assertTrue(s.contains("StreamFrameBudget"))
        assertTrue(s.contains("StreamA11yGuard"))
        assertTrue(s.contains("frameBudget.observe("))
        assertTrue(s.contains("a11y.regionFor("))
        assertTrue(s.contains("flattenNs / 1_000_000.0"))
        assertTrue(s.contains(".conflate().sample(80L)") ||
            (s.contains(".conflate()") && s.contains(".sample(80L)")))
    }

    @Test fun `ChatViewModelStore consumes the recovery verdict`() {
        val s = ProductionSources.read("ui/chat/ChatViewModelStore.kt")
        assertTrue(s.contains("UiStateRecoveryGuard"))
        assertTrue(s.contains("guard.recover("))
        assertTrue(s.contains("guard.slotLine("))
        assertTrue(s.contains("hasSavedSessionId = false"))
    }

    @Test fun `ChatViewModel emits the board 14 contract line`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(s.contains("UiSurfaceContract.line("))
        assertTrue(s.contains("SessionSurfaceContract.line("))
        assertTrue(s.contains("AccountSurfaceContract.line("))
        assertTrue(s.contains("ModelAccessSurfaceContract.line("))
    }

    // ---- accumulated source contracts ---------------------------------------

    @Test fun `boards 08 through 13 contracts keep their version strings`() {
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
        assertTrue(ProductionSources.read("data/session/contract/SessionSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board13-1\""))
        assertEquals("board14-1", M.POLICY_VERSION)
    }

    @Test fun `the pre existing streaming pipeline is still on source`() {
        assertTrue(ProductionSources.read("ui/chat/ChatFlatItems.kt")
            .contains("abstract val contentType: String"))
        assertTrue(ProductionSources.read("ui/chat/StreamingMarkdownText.kt")
            .contains("fun stableParsePrefixEnd("))
        assertTrue(ProductionSources.read("ui/chat/StreamingMarkdownText.kt")
            .contains("fun isSealedBoundary("))
        assertTrue(ProductionSources.read("ui/chat/ThinkingChunking.kt")
            .contains("BreakIterator"))
        assertTrue(ProductionSources.read("ui/chat/ChatNestedScrollFollow.kt")
            .contains("fun followMaySnap("))
        assertTrue(ProductionSources.read("ui/chat/StreamFollowDeadband.kt")
            .contains("SHRINK_DEADBAND_PX = 24f"))
        assertTrue(ProductionSources.read("ui/chat/ChatViewModelStore.kt")
            .contains("MAX_CACHED_NORMAL = 8"))
        assertTrue(ProductionSources.read("ui/chat/ChatViewModelStore.kt")
            .contains("MAX_CACHED_CHILD = 6"))
    }

    @Test fun `the board 11 12 13 send path wiring is untouched`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("ProviderWireContract.RequestShape(needsTools = true)"))
        assertTrue(vm.contains("if (!admission.admitted) continue"))
        assertTrue(vm.contains("accountGuard.classify429("))
        assertTrue(vm.contains("if (!quotaAdmission.admitted) continue"))
        assertTrue(vm.contains("SessionSurfaceContract.line("))
    }

    @Test fun `the board 13 persistence wiring is untouched`() {
        val repo = ProductionSources.read("data/repository/ChatRepository.kt")
        assertTrue(repo.contains("orderGuard.allocate("))
        assertTrue(repo.contains("ledger.append("))
        assertTrue(repo.contains("fingerprintOf("))
        assertTrue(ProductionSources.read("data/session/contract/SessionSurfaceContract.kt")
            .contains("22 (14/2/6)"))
    }

    @Test fun `the three board 14 zero hit gaps are still zero in production code`() {
        val whole = StringBuilder()
        for (f in listOf("ui/chat/ChatScreen.kt", "ui/chat/ChatViewModel.kt",
            "ui/chat/ChatViewModelStore.kt", "ui/chat/StreamingMarkdownText.kt",
            "ui/chat/ChatFlatItems.kt")) {
            whole.append(ProductionSources.read(f))
        }
        assertFalse(whole.contains("liveRegion = LiveRegionMode"))
        // The wiring comment names the missing API on purpose; only an
        // actual constructor / import / getStateFlow call would count.
        assertFalse(whole.contains("SavedStateHandle("))
        assertFalse(whole.contains("import androidx.lifecycle.SavedStateHandle"))
        assertFalse(whole.contains("getStateFlow("))
        assertFalse(whole.contains("recompositionCount"))
        assertFalse(whole.contains("Macrobenchmark"))
    }

    @Test fun `architecture docs gained the board 14 section`() {
        val doc = listOf(File("../docs/architecture.md"),
            File("docs/architecture.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        for (marker in listOf(
            "# Architecture notes", "## Layers", "## Known debt: `ChatViewModel`",
            "## Request path, once",
            "## Session persistence (user-sequence board 13 / board13-1)",
            "## UI and streaming rendering (user-sequence board 14 / board14-1)",
            "23 capabilities: 15 PROVIDED / 2 PARTIAL",
            "grows from 44 to **45**", "board14-1",
            "no `board 14` label", "Sandbox runtime audit (board 13)",
            "LiveRegionMode.Polite", "SavedStateHandle", ".sample(120L)",
            "No real Kotlin build locally", "security_boundary: false",
            "StreamFrameBudget.kt", "StreamA11yGuard.kt",
            "UiStateRecoveryGuard.kt", "UiSurfaceContract.kt",
        )) {
            assertTrue("docs/architecture.md missing $marker", s.contains(marker))
        }
    }

    @Test fun `the security docs keep the board 12 section`() {
        val doc = listOf(File("../docs/security.md"),
            File("docs/security.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        assertTrue(s.contains("## 十二、账号授权与配额（用户序列板块 12 / board12-1）"))
        assertTrue(s.contains("21 项能力：13 PROVIDED / 2 PARTIAL / 6 ABSENT"))
    }
}
