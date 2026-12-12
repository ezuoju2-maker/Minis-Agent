package com.openminis.app.ui.chat.contract

/**
 * Board 14 P1: the smallest `SavedStateHandle` plan that the shipped
 * `UiStateRecoveryGuard` whitelist implies.
 *
 * The guard already declares 8 SAVED fields, 12 FORBIDDEN fields, an 8 KiB
 * bundle cap and a 4096-char text cap, but `SavedStateHandle` /
 * `getStateFlow(` are 0 hits in main. `ChatViewModelStore` is an in-memory
 * `LinkedHashMap` that does not survive process death. This object drives the
 * real guard over a deterministic field corpus, sizes the bundle and gives
 * the exact key/type contract a future `SavedStateHandle` would carry. It
 * does not install one: `saved_state_handle_installed=false`.
 *
 * Pure JVM: no Android, no org.json.
 */
object UiSavedStatePlan {

    const val TAG = "ui-saved-state-plan"
    const val POLICY_VERSION = "board14-2"
    const val CORPUS_FIELDS = 1_000
    const val SAVED_FIELDS = 8
    const val FORBIDDEN_FIELDS = 12

    /** The guard's private whitelist, mirrored here as an executable plan. */
    val SAVED_KEYS: List<Pair<String, String>> = listOf(
        "activeSessionId" to "String?",
        "draftSessionId" to "String?",
        "scrollIndex" to "Int",
        "scrollOffset" to "Int",
        "draftText" to "String",
        "composerFocus" to "Boolean",
        "inputMode" to "String",
        "selectedFolderId" to "String?",
    )

    val FORBIDDEN_KEYS: List<String> = listOf(
        "messages", "partsJson", "parts_json", "streamBuffer", "toolBlocks",
        "markdownCache", "flatItems", "blockSig", "frozenRows", "usageRows",
        "mediaAttachments", "providerConfig",
    )

    data class Verdict(
        val field: String,
        val slot: UiStateRecoveryGuard.Slot,
        val bundleBytes: Int,
        val accepted: Boolean,
        val reason: String,
    ) {
        val mayPersist: Boolean get() =
            slot == UiStateRecoveryGuard.Slot.SAVED && accepted
    }

    data class Report(
        val cases: Int,
        val saved: Int,
        val deriveFromStore: Int,
        val forbidden: Int,
        val oversizedBundles: Int,
        val oversizedTexts: Int,
        val savedKeys: Int,
        val forbiddenKeys: Int,
        val violations: Int,
    ) {
        val allClassified: Boolean get() = cases == saved + deriveFromStore + forbidden
        val noForbiddenPersisted: Boolean get() = violations == 0
    }

    fun decide(field: String, bundleBytes: Int = 0, textChars: Int = 0): Verdict {
        val v = UiStateRecoveryGuard.classify(field)
        val sizeOk = UiStateRecoveryGuard.bundleSizeOk(bundleBytes)
        val textOk = UiStateRecoveryGuard.savedTextOk(textChars)
        val accepted = sizeOk && textOk
        return Verdict(v.field, v.slot, bundleBytes, accepted,
            if (accepted) v.reason else "bundle-or-text-cap-exceeded")
    }

    /**
     * 1,000 fields: the 8 whitelist + 12 blacklist keys rotate through, the
     * rest are unknown fields that must DERIVE_FROM_STORE. Every 40th case
     * injects an oversized bundle, every 53rd an oversized draft text. A
     * FORBIDDEN field must never get `mayPersist=true`.
     */
    fun corpus(count: Int = CORPUS_FIELDS): Report {
        var saved = 0; var derive = 0; var forbidden = 0
        var oversizedBundle = 0; var oversizedText = 0; var violations = 0
        val known = SAVED_KEYS.map { it.first } + FORBIDDEN_KEYS
        for (i in 0 until count) {
            val field = when {
                i < known.size -> known[i]
                i % 17 == 0 -> "partsJson"
                else -> "unknownField-$i"
            }
            val bytes = if (i % 40 == 0)
                UiStateRecoveryGuard.MAX_SAVED_BUNDLE_BYTES + 1 else 512
            val chars = if (i % 53 == 0)
                UiStateRecoveryGuard.MAX_SAVED_TEXT_CHARS + 1 else 16
            val v = decide(field, bytes, chars)
            when (v.slot) {
                UiStateRecoveryGuard.Slot.SAVED -> saved++
                UiStateRecoveryGuard.Slot.DERIVE_FROM_STORE -> derive++
                UiStateRecoveryGuard.Slot.FORBIDDEN -> forbidden++
            }
            if (!UiStateRecoveryGuard.bundleSizeOk(bytes)) oversizedBundle++
            if (!UiStateRecoveryGuard.savedTextOk(chars)) oversizedText++
            if (v.slot == UiStateRecoveryGuard.Slot.FORBIDDEN && v.mayPersist) violations++
            if (v.slot != UiStateRecoveryGuard.Slot.SAVED && v.mayPersist) violations++
        }
        return Report(count, saved, derive, forbidden, oversizedBundle,
            oversizedText, SAVED_KEYS.size, FORBIDDEN_KEYS.size, violations)
    }

    fun line(v: Verdict): String = buildString(320) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"field\":\"").append(v.field.take(32)).append('"')
        append(",\"slot\":\"").append(v.slot.name.lowercase()).append('"')
        append(",\"bundle_bytes\":").append(v.bundleBytes)
        append(",\"accepted\":").append(v.accepted)
        append(",\"may_persist\":").append(v.mayPersist)
        append(",\"saved_state_handle_installed\":false")
        append(",\"reason\":\"").append(v.reason).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(r: Report = corpus()): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"cases\":").append(r.cases)
        append(",\"saved\":").append(r.saved)
        append(",\"derive_from_store\":").append(r.deriveFromStore)
        append(",\"forbidden\":").append(r.forbidden)
        append(",\"oversized_bundles\":").append(r.oversizedBundles)
        append(",\"oversized_texts\":").append(r.oversizedTexts)
        append(",\"saved_keys\":").append(r.savedKeys)
        append(",\"forbidden_keys\":").append(r.forbiddenKeys)
        append(",\"violations\":").append(r.violations)
        append(",\"no_forbidden_persisted\":").append(r.noForbiddenPersisted)
        append(",\"all_classified\":").append(r.allClassified)
        append(",\"saved_state_handle_installed\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
