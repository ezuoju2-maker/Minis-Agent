package com.openminis.app.ui.chat.contract

/**
 * Saved-state and process-death recovery policy for the chat UI
 * (user-sequence board 14).
 *
 * Do not confuse this with the session *data* store. Board 13 already
 * documented that `AppDatabase` v14 + `ChatRepository.appendMessage()` is the
 * durable source of truth for messages, and that Room/SQLite transactions
 * give atomic commits. This object is about the thin UI layer ABOVE it:
 * which tiny values belong in `SavedStateHandle`, which must be re-derived
 * from the data layer, and what should happen to a half-finished stream after
 * the process was killed.
 *
 * `SavedStateHandle` / `getStateFlow(` are **0 hits** in the entire `main`
 * source set. `ChatScreen.kt` has eight `rememberSaveable` slots but all of
 * them are local composable state: `pendingCameraUri`,
 * `pendingCameraFilePath`, `placeholderIndex`, `composerHasFocusedBefore`,
 * `LargeContentGuard.expanded`, `SubAgentRunDetail.expanded` / `draft` and
 * `UserAskCard.expanded`. `ChatViewModelStore` is a `ViewModelStore` cache
 * with NORMAL/CHILD pools (8/6), aliases, eviction, `holdWhileViewed` and
 * trim-memory handling — it survives a configuration change in memory but
 * NOT a system-initiated process death. `activeSessionId`, scroll index /
 * offset and the interrupted-stream state have no saved-state contract.
 *
 * Android's guidance is explicit: ViewModel state survives configuration
 * changes but not process death; use `SavedStateHandle` (or
 * `rememberSaveable`) for SMALL, simple UI element state only, store complex
 * or large objects in local persistence, and keep just their unique IDs in
 * saved state so the screen can be regenerated from the data layer after
 * recreation [citation:6][citation:16][citation:26]. That is exactly the
 * shape board 13's Room store enables, and exactly the shape this policy
 * enforces.
 *
 * Pure JVM, state-free, advisory: it does NOT install a real
 * `SavedStateHandle` (that is the ABSENT row in `UiSurfaceContract`). Every
 * line is redacted NDJSON with `security_boundary: false` — field names,
 * slot kinds and counters only, never a value.
 */
object UiStateRecoveryGuard {

    const val TAG = "ui-state-recovery"
    const val POLICY_VERSION = "board14-1"

    /** Bundle is not a data store. Keep this deliberately small. */
    const val MAX_SAVED_BUNDLE_BYTES = 8 * 1024
    const val MAX_SAVED_TEXT_CHARS = 4_096

    enum class Slot { SAVED, DERIVE_FROM_STORE, FORBIDDEN }
    enum class Origin { IN_MEMORY_HIT, CONFIG_CHANGE, PROCESS_DEATH, COLD_START }
    enum class StreamResume { NONE, RESUME_FROM_DB, START_FRESH, SHOW_INTERRUPTED }

    data class SlotVerdict(
        val field: String,
        val slot: Slot,
        val reason: String,
    ) {
        val mayPersist: Boolean get() = slot == Slot.SAVED
    }

    data class RecoveryVerdict(
        val origin: Origin,
        val streamResume: StreamResume,
        val needsSavedSessionId: Boolean,
        val needsScrollRestore: Boolean,
        val reason: String,
    ) {
        val afterProcessDeath: Boolean get() = origin == Origin.PROCESS_DEATH
    }

    private val SAVED_FIELDS = setOf(
        "activeSessionId", "draftSessionId", "scrollIndex", "scrollOffset",
        "draftText", "composerFocus", "inputMode", "selectedFolderId",
    )

    private val FORBIDDEN_FIELDS = setOf(
        "messages", "partsJson", "parts_json", "streamBuffer", "toolBlocks",
        "markdownCache", "flatItems", "blockSig", "frozenRows", "usageRows",
        "mediaAttachments", "providerConfig",
    )

    /** Board 13's durable store owns these; the Bundle must only carry IDs. */
    fun classify(field: String): SlotVerdict {
        val key = field.trim()
        return when {
            key in FORBIDDEN_FIELDS -> SlotVerdict(key, Slot.FORBIDDEN,
                "large-or-derived-object-must-stay-in-room")
            key in SAVED_FIELDS -> SlotVerdict(key, Slot.SAVED,
                "small-ui-element-state-or-id")
            else -> SlotVerdict(key, Slot.DERIVE_FROM_STORE,
                "unknown-field-derive-from-data-layer")
        }
    }

    fun bundleSizeOk(bytes: Int): Boolean =
        bytes in 0..MAX_SAVED_BUNDLE_BYTES

    fun savedTextOk(chars: Int): Boolean =
        chars in 0..MAX_SAVED_TEXT_CHARS

    /**
     * Four distinct restart shapes. A cache hit needs no recovery at all; a
     * configuration change keeps the ViewModel in memory; a process death
     * must re-derive everything from the saved ID + the data layer; a cold
     * start has neither.
     */
    fun recover(
        hasInMemoryViewModel: Boolean,
        hasSavedSessionId: Boolean,
        isProcessDeath: Boolean,
        streamWasActive: Boolean,
    ): RecoveryVerdict {
        val origin = when {
            hasInMemoryViewModel -> Origin.IN_MEMORY_HIT
            isProcessDeath -> Origin.PROCESS_DEATH
            hasSavedSessionId -> Origin.CONFIG_CHANGE
            else -> Origin.COLD_START
        }
        val resume = when {
            origin == Origin.IN_MEMORY_HIT -> StreamResume.NONE
            origin == Origin.COLD_START -> StreamResume.START_FRESH
            streamWasActive -> StreamResume.SHOW_INTERRUPTED
            else -> StreamResume.RESUME_FROM_DB
        }
        val reason = when (origin) {
            Origin.IN_MEMORY_HIT -> "viewmodel-store-cache-hit"
            Origin.PROCESS_DEATH -> "process-death-rederive-from-room"
            Origin.CONFIG_CHANGE -> "configuration-change-state-in-memory"
            Origin.COLD_START -> "cold-start-no-saved-state"
        }
        return RecoveryVerdict(
            origin = origin,
            streamResume = resume,
            needsSavedSessionId = origin == Origin.PROCESS_DEATH || origin == Origin.CONFIG_CHANGE,
            needsScrollRestore = origin == Origin.PROCESS_DEATH,
            reason = reason,
        )
    }

    fun slotLine(v: SlotVerdict): String = buildString(260) {
        append("{\"event\":\"").append(TAG).append("-slot\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"field\":\"").append(esc(v.field.take(48))).append('"')
        append(",\"slot\":\"").append(v.slot.name.lowercase()).append('"')
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun line(v: RecoveryVerdict): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"origin\":\"").append(v.origin.name.lowercase()).append('"')
        append(",\"stream_resume\":\"").append(v.streamResume.name.lowercase()).append('"')
        append(",\"needs_saved_session_id\":").append(v.needsSavedSessionId)
        append(",\"needs_scroll_restore\":").append(v.needsScrollRestore)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(200) {
        append("{\"saved_fields\":").append(SAVED_FIELDS.size)
        append(",\"forbidden_fields\":").append(FORBIDDEN_FIELDS.size)
        append(",\"slots\":").append(Slot.values().size)
        append(",\"origins\":").append(Origin.values().size)
        append(",\"resume_states\":").append(StreamResume.values().size)
        append(",\"max_bundle_bytes\":").append(MAX_SAVED_BUNDLE_BYTES)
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
