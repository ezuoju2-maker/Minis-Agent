package com.openminis.app.account.contract

/**
 * "Nine OAuth" residue audit (board 12 full rewalk, user point 6).
 *
 * The user suspected some of the nine OAuth managers were historical residue
 * that the app never uses, and explicitly required "verify before cleaning,
 * do NOT delete live configuration". Verification order: production reference
 * count -> UI reachability -> ConfigBuiltins / ProviderFactory registration
 * -> only then consider deletion.
 *
 * Reading `main` gave the opposite of the suspicion: all eight managers have
 * real production references (ProviderRepository, ProviderFactory,
 * AddProviderScreen, QuotaStore, TokenRefreshCoordinator, ChatViewModel and
 * the Anthropic adapter), and a full-repo zero-reference scan over
 * auth / github / cloudflare / account found NO dead OAuth file. The only
 * zero-reference class is `service/AgentNotificationContent.kt`, which
 * belongs to board 17 and is deliberately untouched here.
 *
 * The correct cleanup is therefore conceptual, not destructive: separate the
 * eight **custom-provider OAuth managers** from the three **built-in browser
 * login platforms** (WorkBuddy / Qoder / MiniMax Code), publish the
 * per-file reference evidence, and assert ZERO deletions. `deletedFiles = 0`
 * is a first-class result, not a missing action.
 *
 * Pure JVM: no Android, no org.json, no source parsing at runtime.
 */
object OAuthResidueAudit {

    const val TAG = "oauth-residue-audit"
    const val POLICY_VERSION = "board12-2"
    const val MANAGER_COUNT = 8
    const val BUILTIN_PLATFORM_COUNT = 3
    const val DELETED_FILES = 0
    const val REGRESSION_GROUPS = 8

    enum class Verdict { IN_USE, DEAD }

    data class ManagerFact(
        val className: String,
        val productionReferences: List<String>,
        val uiReachable: Boolean,
        val registeredInFactory: Boolean,
        val verdict: Verdict,
    )

    private fun inUse(
        name: String,
        refs: List<String>,
        ui: Boolean = true,
        factory: Boolean = true,
    ) = ManagerFact(name, refs, ui, factory, Verdict.IN_USE)

    val MANAGERS: List<ManagerFact> = listOf(
        inUse("ClaudeOAuthManager", listOf(
            "OAuthManager", "ProviderRepository", "AnthropicProvider",
            "QuotaStore", "ChatViewModel", "AddProviderScreen",
        )),
        inUse("OpenAIOAuthManager", listOf(
            "OAuthManager", "TokenRefreshCoordinator", "ProviderFactory",
            "ProviderRepository", "QuotaStore", "AddProviderScreen",
        )),
        inUse("XAIOAuthManager", listOf(
            "AccountSurfaceContract", "TokenRefreshCoordinator", "OAuthManager",
            "ProviderRepository", "ProviderFactory", "AddProviderScreen",
        )),
        inUse("OpenRouterOAuthManager", listOf(
            "AccountSurfaceContract", "TokenRefreshCoordinator", "AddProviderScreen",
        )),
        inUse("WorkBuddyOAuthManager", listOf(
            "TokenRefreshCoordinator", "OAuthManager", "ProviderFactory",
            "ProviderRepository", "BuiltInAccountScreen", "ProviderDetailScreen",
        )),
        inUse("KimiOAuthManager", listOf(
            "OAuthManager", "ProviderRepository", "ProviderFactory",
            "QuotaStore", "AddProviderScreen",
        )),
        inUse("CopilotOAuthManager", listOf(
            "OAuthManager", "ProviderRepository", "ProviderFactory", "AddProviderScreen",
        )),
        inUse("GeminiOAuthManager", listOf(
            "AccountSurfaceContract", "ProviderRepository", "NetworkCoverageTest",
        ), ui = false, factory = false),
    )

    val BUILTIN_PLATFORMS = listOf("workbuddy", "qoder", "minimax")

    /** Must all be green before any future deletion of a confirmed dead class. */
    val REGRESSION_CHECKS = listOf(
        "ProviderFactory.oauth_dispatch",
        "ProviderRepository.credential_persistence",
        "QuotaStore.vendor_quota_mapping",
        "TokenRefreshCoordinator.refresh_wiring",
        "AddProviderScreen.ui_entry",
        "OAuthManager_and_adapter_unit_tests",
        "AndroidManifest.OAuthRedirectActivity",
        "BackupCredentialRestore.round_trip",
    )

    /** Four ordered gates, applied before a deletion is even considered. */
    val DELETION_GATES = listOf(
        "reference_count_is_zero",
        "no_reachable_ui_entry",
        "no_ConfigBuiltins_or_ProviderFactory_reference",
        "no_test_or_backup_reference",
    )

    /** The one class outside this board that the scan found unreferenced. */
    val OUT_OF_SCOPE_ZERO_REFERENCE = "service/AgentNotificationContent.kt (board 17)"

    fun invariants(facts: List<ManagerFact> = MANAGERS): List<String> = buildList {
        if (facts.size != MANAGER_COUNT) add("MANAGER_COUNT_MISMATCH:${facts.size}")
        for (f in facts) {
            if (f.verdict == Verdict.IN_USE && f.productionReferences.isEmpty()) {
                add("IN_USE_WITHOUT_REFERENCES:${f.className}")
            }
            if (f.verdict == Verdict.DEAD && f.productionReferences.isNotEmpty()) {
                add("DEAD_WITH_REFERENCES:${f.className}")
            }
            if (f.productionReferences.size != f.productionReferences.toSet().size) {
                add("DUPLICATE_REFERENCE:${f.className}")
            }
        }
        if (DELETED_FILES != 0) add("LIVE_CONFIG_DELETED:$DELETED_FILES")
        if (REGRESSION_CHECKS.size != REGRESSION_GROUPS) add("REGRESSION_GROUP_COUNT")
        if (BUILTIN_PLATFORMS.size != BUILTIN_PLATFORM_COUNT) add("BUILTIN_COUNT")
    }

    fun line(): String {
        val violations = invariants()
        val totalRefs = MANAGERS.sumOf { it.productionReferences.size }
        return buildString(720) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"managers_audited\":").append(MANAGERS.size)
            append(",\"managers_in_use\":").append(MANAGERS.count { it.verdict == Verdict.IN_USE })
            append(",\"managers_dead\":").append(MANAGERS.count { it.verdict == Verdict.DEAD })
            append(",\"production_references_total\":").append(totalRefs)
            append(",\"builtin_browser_login_platforms\":").append(BUILTIN_PLATFORM_COUNT)
            append(",\"builtin_platform_ids\":\"").append(
                BUILTIN_PLATFORMS.joinToString(",")).append('"')
            append(",\"deleted_files\":").append(DELETED_FILES)
            append(",\"deletion_gates\":").append(DELETION_GATES.size)
            append(",\"regression_groups\":").append(REGRESSION_GROUPS)
            append(",\"invariant_violations\":").append(violations.size)
            append(",\"zero_reference_out_of_scope\":\"").append(
                OUT_OF_SCOPE_ZERO_REFERENCE.take(96)).append('"')
            append(",\"conclusion\":\"nine-oauth-was-a-mixed-label-eight-custom-provider-managers-plus-base-class-none-dead\"")
            append(",\"evidence_note\":\"per-file-reference-count-from-main-source-no-destructive-cleanup\"")
            append('}')
        }
    }
}
