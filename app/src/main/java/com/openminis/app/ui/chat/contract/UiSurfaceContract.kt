package com.openminis.app.ui.chat.contract

/**
 * Machine-readable capability contract for the UI / streaming-rendering
 * surface (user-sequence board 14).
 *
 * Boards 08 / 09 / 10 / 11 / 12 / 13 declared 17 (9/2/6), 18 (10/2/6),
 * 19 (11/2/6), 20 (12/2/6), 21 (13/2/6) and 22 (14/2/6). Board 14 declares
 * **23 (15/2/6)** — one more PROVIDED row. `requiredGates()` grows from 44
 * to **45**.
 *
 * Numbering note: `docs/` has no `board 14` label at all (0 hits), so this
 * board adds no new collision. The historical ones remain and are NOT
 * renamed: `docs/roadmap.md` + `docs/sandbox-execution.md` use `board 13`
 * for sandbox runtime audit, `docs/mcp.md` + `docs/security.md` use
 * `board 12` for MCP isolation, `docs/security.md` has four `(board 04)`
 * sections, and the remote `main` commit message itself says `(board 13)`.
 * This contract uses the user's 24-board sequence and `board14-1`.
 *
 * This surface is the thickest UI layer in the repo: 137 `ui/chat` main
 * Kotlin files, 233 UI/chat tests, 12 stable `FlatChatItem` key/contentType
 * pairs, two real `conflate().sample(...)` pipelines, a sealed-prefix
 * incremental Markdown parser, six streaming-fade timing regressions, a
 * grapheme-safe thinking chunker, a user-scroll-aware follow state machine,
 * a bounded ViewModel store with two pools, and self-built stream/frame
 * telemetry. Declaring any of that ABSENT would erase existing work.
 *
 * The 2 PARTIAL rows are exactly the two directions board 14 improves
 * without finishing:
 *  - **Frame pacing / recomposition observability** gains `StreamFrameBudget`
 *    (16.6 ms budget, adaptive sample backoff, explicit `conflate()`
 *    DROP_OLDEST loss counting, stream-end flush), but `ChatScreen`'s 120L /
 *    80L literals are untouched and no Compose recomposition counter exists.
 *  - **Streaming accessibility / saved state** gains `StreamA11yGuard`
 *    (Polite live region, throttled announcements, first-frame guard,
 *    dual-announce risk detection) and `UiStateRecoveryGuard` (SavedStateHandle
 *    whitelist, 8 KiB bundle cap, four restart origins), but neither a
 *    `semantics { liveRegion = ... }` modifier nor a real `SavedStateHandle`
 *    is installed.
 *
 * The 6 ABSENT rows are repo-wide zero hits or documented limitations, all
 * verified with `git grep` against HEAD.
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object UiSurfaceContract {

    const val TAG = "ui-surface"
    const val POLICY_VERSION = "board14-1"
    const val UI_CHAT_MAIN_FILES = 137
    const val UI_CHAT_TESTS = 233
    const val FLAT_ITEM_TYPES = 12
    const val PROVIDED_COUNT = 15
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        STABLE_ROW_KEYS_CONTENT_TYPES,
        LAZY_LIST_STATE,
        DERIVED_STATE_SNAPSHOT_FLOW,
        FLOW_BACKPRESSURE_SAMPLING,
        INCREMENTAL_MARKDOWN_PREFIX,
        STREAMING_FADE_REVEAL,
        THINKING_CHUNKING,
        SCROLL_FOLLOW_USER_OVERRIDE,
        TOOL_CARD_STATES,
        LARGE_CONTENT_GUARD,
        SELECTION_CLIPBOARD,
        KATEX_TABLE_INLINE_HTML,
        STREAM_PERF_TELEMETRY,
        VIEWMODEL_STORE_POOLS,
        COMPOSER_AND_SEARCH_UI,
        FRAME_PACING_RECOMPOSITION_OBSERVABILITY,
        STREAMING_A11Y_AND_SAVED_STATE,
        LIVE_REGION_SEMANTICS_WIRING,
        SAVED_STATE_HANDLE_RECOVERY,
        RECOMPOSITION_SKIP_TELEMETRY,
        COMPOSE_COMPILER_STABILITY_REPORT,
        ADAPTIVE_FRAME_PACED_COMMIT,
        MACROBENCHMARK_SCREENSHOT_REGRESSION,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.STABLE_ROW_KEYS_CONTENT_TYPES, Status.PROVIDED,
            "ui/chat/ChatFlatItems.kt declares an abstract `key` + `contentType` on sealed FlatChatItem and overrides 12 pairs: user / header / scheduled / callback / text / mdblock / thinking / tool / toolgroup / info / typing / error, each keyed by message.id + block.id (never an index). ChatRowKeyStabilityTest pins identity [citation:5][citation:15]"),
        GapFact(Gap.LAZY_LIST_STATE, Status.PROVIDED,
            "ChatScreen.kt / ChatAssistantMessageUI.kt / ChatFlatItems.kt import rememberLazyListState and LazyListState; ChatModels.kt holds LazyListState; ChatScreen traces every scroll with tracedScrollToItem(\"SEND-PATH/settle\", ...) / \"FAB-DOWN/settle\" / \"RESUME-BANNER/settle\""),
        GapFact(Gap.DERIVED_STATE_SNAPSHOT_FLOW, Status.PROVIDED,
            "ChatAssistantMessageUI.kt, ChatComposerWidgets.kt, ChatFlatItems.kt import derivedStateOf + snapshotFlow + collectLatest + withFrameNanos; ChatAssistantMessageUI:937 builds snapshotFlow { Triple(scrollState.value, maxValue, userDragging) } to derive userScrolledAway, and :953 snapshotFlow { scrollState.maxValue } to follow growth. This is the official high-frequency -> low-frequency filter [citation:1][citation:11][citation:21]"),
        GapFact(Gap.FLOW_BACKPRESSURE_SAMPLING, Status.PROVIDED,
            "ChatScreen.kt:1209 builds ScrollFollowKey with filterNotNull().distinctUntilChanged().conflate().sample(120L); ChatScreen.kt:2141 drives the frozen/live row split with combine(flowOf(messages), streamingById, toolFold.changes).conflate().sample(80L); ChatScreen:1289 uses collectLatest; TerminalSession.kt and TailscaleLoginFlow.kt declare MutableSharedFlow with BufferOverflow.DROP_OLDEST. conflate() == buffer(0, DROP_OLDEST) [citation:4][citation:14]"),
        GapFact(Gap.INCREMENTAL_MARKDOWN_PREFIX, Status.PROVIDED,
            "ui/chat/StreamingMarkdownText.kt:1178 stableParsePrefixEnd() + :1189 isSealedBoundary() track unclosed code fences, display-math spans and indented fences; IncrementalParseState caches prefixLength / prefixBlocks / prefixHash with prefixFingerprint invalidation on a non-append edit. MarkdownIncrementalParseTest and Review0923IncrementalParseEquivalenceTest assert incremental replay == full parse across paragraphs, fences, lists, tables and math [citation:2][citation:12][citation:22]"),
        GapFact(Gap.STREAMING_FADE_REVEAL, Status.PROVIDED,
            "ui/chat/StreamingFade.kt defines LocalAppendOnlyFade, FadeBirth.FadeAll / SeedAll / SeedPrefix(shown), fadeBirthPlan(), bounded FadeShownText (64 fragments x 6 texts) and a Channel-based append-only fade; StreamGrowReveal.kt handles growth; six timing regressions: StreamingFadeLostWakeTest / ReentryTest / RelayoutTest / SeedTest / TimingTest plus StreamGrowRevealTest"),
        GapFact(Gap.THINKING_CHUNKING, Status.PROVIDED,
            "ui/chat/ThinkingChunking.kt chunks at 40 lines / 4000 chars with java.text.BreakIterator grapheme boundaries, protects ZWJ / variation selectors / emoji modifiers / tag sequences from being split, initialCount() caps at 10 KiB, paceAfter() degrades to batch=1 when a frame exceeds SLOW_BATCH_MS=500; ThinkingFullDialog.kt, ThinkingRowSettle.kt, ThinkingAutoCollapseTest and ThinkingChunkingTest pin it [citation:7][citation:27]"),
        GapFact(Gap.SCROLL_FOLLOW_USER_OVERRIDE, Status.PROVIDED,
            "ChatNestedScrollFollow.kt has HOLD_MS=300, isChildUserScroll(), childScrollActive(), followMaySnap(userScrolledAway, listScrollInProgress, childScrollActive) and StopFlingAtEdgeConnection; StreamFollowDeadband.kt suppresses shrink within 24px / 250ms; ReadingAnchor.kt, ToggleAnchor.kt, SettleAfterInteractionGate.kt and ChatNestedScrollFollowTest complete the state machine. User scroll-up is a deliberate opt-out from auto-follow [citation:3][citation:13][citation:23]"),
        GapFact(Gap.TOOL_CARD_STATES, Status.PROVIDED,
            "ToolBlockStatus with SUCCESS drives isDone colouring in ChatAssistantMessageUI.kt:651 and ChatComposerWidgets.kt:833; ToolFoldPlanner.kt / ToolFoldRows.kt / ToolGroupRow.kt / TaskCardFrame.kt / ChatToolDetailUI.kt / ToolDiffCard.kt / ToolDurationWire.kt / ToolTitleReminder.kt own folding, grouping, args preview, diff preview, duration and reminders, with ToolFoldPlannerTest / ToolGroupRowAlignTest / TaskCardMetricsTest / ToolDurationPersistTest"),
        GapFact(Gap.LARGE_CONTENT_GUARD, Status.PROVIDED,
            "LargeContentGuard.kt uses rememberSaveable(stableKey) for expanded state and a threshold gate; LargeContentGuardThresholdTest pins the boundary; ChatHotPathDiagnosticsTest and EvictionGuard.kt cover the hot path"),
        GapFact(Gap.SELECTION_CLIPBOARD, Status.PROVIDED,
            "MinisTextKitSelection.kt / MinisTextKitGesture.kt / MinisMarkdownTextToolbar.kt / MarkdownClipboard.kt / SelectionDocumentOrder.kt / MessageBoundsRegistry.kt / BubbleRowLocator.kt own document-order selection, toolbar geometry and bounds; AtomicCellSelectionTest, MouseSelectionTest, SelectionOffscreenOrderTest, CopyPlainTextTest, SelectionToolbarLayoutTest pin them"),
        GapFact(Gap.KATEX_TABLE_INLINE_HTML, Status.PROVIDED,
            "ui/markdown/KaTeXView.kt + KatexWebViewPool.kt + DollarMathRules + LatexCodeMask; TableColumnPlanner.kt / TableHScrollStates / TableGridAlignment; InlineHtmlTags.kt stripForPreview; DiffPreviewParser.kt; backed by DollarMathRulesTest, KatexBitmapClampTest, KaTeXCacheKeyThemeTest, TableColumnAlignTest, TablePipeArtifactTest, ListNestedTableParseTest, InlineHtmlTagsTest, FencedCodeIndentTest"),
        GapFact(Gap.STREAM_PERF_TELEMETRY, Status.PROVIDED,
            "diagnostics/StreamPerfMonitor.kt records turnStart/tick/turnEnd with flatten nanos (avg + max), frozen-row reuse hits, GC count / bytes freed and turn duration; StreamJitterProbe.kt probes jitter; JankDiagStats.kt computes frames / fps / janky / over100ms; ChatScreen.kt:2147 calls StreamPerfMonitor.turnStart(sessionId) at the first streaming tick"),
        GapFact(Gap.VIEWMODEL_STORE_POOLS, Status.PROVIDED,
            "ChatViewModelStore.kt owns a LinkedHashMap<String, ViewModelStore> with NORMAL(8)/CHILD(6) pools, aliases + aliasGeneration, busyKeys() from SessionActivityTracker + hasWorkInFlight + pendingSends + viewers, holdWhileViewed(), eviction and trim-memory; ChatViewModelStoreDualPoolTest / EvictionTest / TrimMemoryTest + Review0923ViewModelStoreRealTest + UiMessagesSubListCmeTest pin it"),
        GapFact(Gap.COMPOSER_AND_SEARCH_UI, Status.PROVIDED,
            "ComposerHintCarousel.kt / ComposerPlaceholderRotation.kt / QueuedPromptBatching.kt / SendReturnModeMenu.kt own the composer; ui/chat/search/ChatSearchEngine.kt / ChatSearchController.kt / ChatSearchHighlights.kt / ChatSearchMarkdown.kt / ChatSearchUnits.kt own transcript search with ChatSearchWiringTest / ChatSearchJumpHoldsTest"),

        GapFact(Gap.FRAME_PACING_RECOMPOSITION_OBSERVABILITY, Status.PARTIAL,
            "board 14 adds StreamFrameBudget: a 16.6 ms FRAME_BUDGET_MS / JANK_MS / SEVERE_JANK_MS=100 policy, observe() that backs the 120L scroll / 80L flatten sample period off on a slow frame, coalesceBudget() per frame, droppedByConflation() that explicitly counts `conflate()` DROP_OLDEST loss, and flush() that never drops the final chunk",
            residual = "ChatScreen.kt:1210 and :2142 still carry bare `.sample(120L)` / `.sample(80L)` literals with no link to the frame budget and no adaptive backoff; `recompositionCount` / `skippedCount` / `compositionCount` / `Macrobenchmark` / `composables.txt` are 0 hits repo-wide, so Compose's own composition and skip counters are not measured — StreamPerfMonitor measures OUR flattening code, not recomposition; the guard is pure JVM and advisory, not wired into the collector's sample period",
            mitigation = "ChatScreen emits a redacted pacing verdict on the streaming tick; the 16.6 ms budget, jank classification and DROP_OLDEST loss count become assertable inside a JVM test instead of living in two magic numbers"),
        GapFact(Gap.STREAMING_A11Y_AND_SAVED_STATE, Status.PARTIAL,
            "board 14 adds StreamA11yGuard (LiveRegion.NONE/POLITE/ASSERTIVE, 700 ms throttle, 240-char cap, first-frame guard, duplicate suppression, dual-announce DOUBLE_RISK detection, stream-end FLUSH) and UiStateRecoveryGuard (8-field SAVED whitelist, 12-field FORBIDDEN blacklist, 8 KiB bundle cap, 4096-char text cap, four restart origins IN_MEMORY_HIT / CONFIG_CHANGE / PROCESS_DEATH / COLD_START and four stream-resume states)",
            residual = "`LiveRegionMode` / `liveRegion =` / `Role.Log` / `aria-relevant` / `announceForAccessibility` are 0 hits in main; `SavedStateHandle` / `getStateFlow(` are 0 hits in main. Neither a Compose `semantics { liveRegion = ... }` modifier nor a real `SavedStateHandle` is installed, so both guards are advisory log-only policies. ChatScreen's eight rememberSaveable slots are local composable state (camera URI, placeholderIndex, composerHasFocusedBefore, expanded, draft), not activeSessionId / scroll index / offset / interrupted-stream state; ChatViewModelStore is an in-memory ViewModelStore cache that does not survive process death",
            mitigation = "ChatScreen emits a11y region + announce verdicts, ChatViewModelStore emits a recovery verdict, and the whitelist makes the official rule executable: keep small IDs in saved state, re-derive complex objects from board 13's Room store [citation:6][citation:16][citation:26]"),

        GapFact(Gap.LIVE_REGION_SEMANTICS_WIRING, Status.ABSENT,
            "0 hits for LiveRegionMode / `liveRegion =` / Role.Log / aria-relevant / announceForAccessibility in the entire main source set; only static contentDescription labels exist",
            residual = "a streaming transcript needs `role=\"log\"` + `aria-relevant=\"additions\"` semantics so screen readers announce new messages; Android's equivalent is a `semantics { heading(); contentDescription = ...; liveRegion = LiveRegionMode.Polite }` region, fired after the first committed frame (LaunchedEffect(Unit)), with Assertive reserved for urgent interruptions and no simultaneous manual announceForAccessibility or the title is read twice [citation:8][citation:13][citation:18]. The repo has LazyReadAloudPlayer but no live-region announcement policy for in-flight text",
            mitigation = "StreamA11yGuard supplies the region mode, throttle, first-frame guard and dual-announce detection as an assertable verdict; the modifier itself is not installed"),
        GapFact(Gap.SAVED_STATE_HANDLE_RECOVERY, Status.ABSENT,
            "0 hits for SavedStateHandle / getStateFlow( in main; ChatViewModelStore holds ViewModelStore objects in a LinkedHashMap and is cleared on process death",
            residual = "ViewModel state survives configuration changes but NOT system-initiated process death; the guidance is to keep only small simple UI state or unique IDs in SavedStateHandle / rememberSaveable, persist complex objects locally, and regenerate screen state from the data layer after recreation [citation:6][citation:16][citation:26]. activeSessionId, scroll index/offset and a half-finished stream have no saved-state contract, so a killed process returns to a cold screen and the interrupted turn has no explicit UI outcome",
            mitigation = "UiStateRecoveryGuard makes the whitelist and the four restart origins explicit; board 13's Room store is the durable side that a real SavedStateHandle would re-derive from"),
        GapFact(Gap.RECOMPOSITION_SKIP_TELEMETRY, Status.ABSENT,
            "0 hits for recompositionCount / skippedCount / compositionCount in main; no per-composable composition or skip counter is collected",
            residual = "Android Studio's Layout Inspector shows two columns per node — recompositions and skipped recompositions — and Reset lets you measure a specific interaction; the Compose compiler report emits -composables.txt (restartable / skippable) and -classes.txt (stability) [citation:9][citation:19]. StreamPerfMonitor's flatten nanos / frozen hits / GC are self-built hot-path metrics and cannot detect a Composable that is restarting because its parameter is unstable",
            mitigation = "StreamFrameBudget classifies frame time as SMOOTH / JANKY / SEVERE and logs it, which is the closest runtime signal available today"),
        GapFact(Gap.COMPOSE_COMPILER_STABILITY_REPORT, Status.ABSENT,
            "0 hits for composables.txt / classes.txt / ComposeCompilerReport / Macrobenchmark in main; no compiler flag enables stability inference output and no CI step parses it",
            residual = "without the compiler report there is no way to assert that a frequently-streaming Composable is skippable, or that a data class crossing the boundary is @Stable / @Immutable; guidance warns against premature blanket optimisation but recommends the report once a real stability problem is measured [citation:9][citation:15]. Only 233 unit tests exist; none of them is a Compose compiler or screenshot regression",
            mitigation = "the 12 FlatChatItem keys/contentTypes and derivedStateOf/snapshotFlow usage follow the stable-identity practice, but that is a code convention, not a measured assertion"),
        GapFact(Gap.ADAPTIVE_FRAME_PACED_COMMIT, Status.ABSENT,
            "0 hits for withFrameNanos-driven token commit / adaptive frame pacing in main; ChatScreen.kt:1210 `.sample(120L)` and :2142 `.sample(80L)` are the only pacing constants; `withFrameNanos` is used for scroll-by and a no-op await, not for token commit",
            residual = "streaming guidance buffers very small tokens and commits at animation-frame cadence (16.6 ms / 60 Hz, or a 30 FPS smoothing pass), rather than at a hardcoded wall-clock sample; `conflate()` never suspends the emitter but silently overwrites the oldest buffered value, so a busy collector loses intermediate states with no count [citation:4][citation:7][citation:12][citation:24]. There is no adaptive response to a slow frame and no forced flush of the last chunk when the stream closes",
            mitigation = "StreamFrameBudget.observe() computes the backoff, coalesceBudget() the per-frame allowance and flush() the end-of-stream settle; ChatScreen still uses its original literals"),
        GapFact(Gap.MACROBENCHMARK_SCREENSHOT_REGRESSION, Status.ABSENT,
            "0 hits for Macrobenchmark / screenshot test / baseline profile regression in main and docs; docs/roadmap.md item 3 says release builds still disable shrinking and item 2 says lint is unusable on the current toolchain",
            residual = "there is no real-device frame-time regression, no Compose screenshot golden set, no 16 KB page / cold-start trace gate beyond the CI APK check; a streaming UI regression can only be caught by hand today. The existing 233 JVM tests are pure state-machine tests, not rendering tests",
            mitigation = "StreamPerfMonitor + JankDiagStats already emit fps / janky / over100ms and flatten timing at runtime, which is the raw material a future Macrobenchmark assertion would consume"),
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
            "stable_row_keys_content_types", "lazy_list_state", "derived_state_snapshot_flow",
            "flow_backpressure_sampling", "incremental_markdown_prefix", "streaming_fade_reveal",
            "thinking_chunking", "scroll_follow_user_override", "tool_card_states",
            "large_content_guard", "selection_clipboard", "katex_table_inline_html",
            "stream_perf_telemetry", "viewmodel_store_pools", "composer_and_search_ui",
            "accumulated_board13_contract",
        )
        if (status(Gap.FRAME_PACING_RECOMPOSITION_OBSERVABILITY) != Status.PROVIDED) {
            gates += listOf("frame_budget_16ms", "adaptive_sample_backoff", "conflate_drop_count",
                "stream_end_flush", "jank_classification", "recomposition_counter_gap",
                "compiler_report_gap", "sample_literals_unchanged")
        }
        if (status(Gap.STREAMING_A11Y_AND_SAVED_STATE) != Status.PROVIDED) {
            gates += listOf("polite_live_region", "announce_throttle", "first_frame_guard",
                "dual_announce_risk", "saved_state_whitelist", "bundle_size_cap",
                "process_death_rederive", "interrupted_stream_resume")
        }
        gates += listOf(
            "live_region_semantics_gap", "talkback_stream_gap",
            "saved_state_handle_gap", "active_session_restore_gap",
            "recomposition_skip_gap", "layout_inspector_counter_gap",
            "compiler_stability_gap", "immutable_stable_gap",
            "frame_paced_commit_gap", "token_coalescing_gap",
            "macrobenchmark_gap", "screenshot_golden_gap",
        )
        gates += "ui_surface_audit_line"
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No message text, no chunk text. */
    fun line(modelId: String = ""): String = buildString(820) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(96))).append('"')
        }
        append(",\"ui_chat_main_files\":").append(UI_CHAT_MAIN_FILES)
        append(",\"ui_chat_tests\":").append(UI_CHAT_TESTS)
        append(",\"flat_item_types\":").append(FLAT_ITEM_TYPES)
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
