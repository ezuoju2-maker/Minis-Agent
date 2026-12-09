package com.openminis.app.account.contract

/**
 * Machine-readable capability contract for the account / authorization /
 * quota surface (user-sequence board 12).
 *
 * Boards 08 / 09 / 10 / 11 declared 17 (9/2/6), 18 (10/2/6), 19 (11/2/6)
 * and 20 (12/2/6). Board 12 declares **21 (13/2/6)** — one more PROVIDED row.
 * `requiredGates()` grows from 42 to **43**.
 *
 * Numbering note: the repo's internal `board` labels are a different
 * coordinate system. `docs/security.md` already has a section titled
 * "MCP cross-server isolation (board 12)", and the remote `main` commit says
 * "(board 13)". This contract uses the user's 24-board sequence and the
 * policy version `board12-1`; no historical label is renamed.
 *
 * This surface is unusually well built. Eight OAuth managers, PKCE S256,
 * strict one-time state, three device flows, a loopback callback with a
 * foreground gate, MCP OAuth discovery/storage, encrypted prefs, a redaction
 * layer, backup credential restore, fatal-refresh detection with a stale
 * rotation guard, a 19-vendor quota model, a full refresh/back-off gate and
 * a quota UI. Declaring any of that ABSENT would erase existing work.
 *
 * The 2 PARTIAL rows are exactly the two directions board 12 improves without
 * finishing:
 *  - **Refresh coordination** gains `TokenRefreshCoordinator` (single-flight,
 *    generation, rotation conflict, clock skew, recursion cap), but four
 *    managers still bypass the base-class wiring and there is no cross-process
 *    lock.
 *  - **429 / quota admission** gains `QuotaScopeGuard` (five families,
 *    `X-RateLimit-Scope`, pre-emptive routing), but the classifier does not
 *    rewire the HTTP/SSE parsers and the preflight reads a display-shaped
 *    `QuotaStatus` snapshot that can be stale.
 *
 * The 6 ABSENT rows are repo-wide zero hits or documented limitations:
 * credential-leak incident orchestration, RFC 9207 `iss` / mix-up protection,
 * per-request identity and cost attribution, a per-key hard budget gate,
 * a multi-account process-isolation matrix, and token revocation broadcast.
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * org.json, no network.
 */
object AccountSurfaceContract {

    const val TAG = "account-surface"
    const val POLICY_VERSION = "board12-1"
    const val OAUTH_MANAGERS = 8
    const val QUOTA_VENDORS = 19
    const val MANAGERS_WITHOUT_LOCK = 4
    const val RATE_FAMILIES = 5
    const val ROUTE_PERCENT = 92

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        MULTI_PROVIDER_OAUTH,
        PKCE_S256,
        STATE_ONE_TIME_STRICT,
        DEVICE_FLOW,
        LOOPBACK_CALLBACK_FOREGROUND,
        MCP_OAUTH_DISCOVERY,
        ENCRYPTED_CREDENTIAL_STORAGE,
        OAUTH_LOG_REDACTION,
        BACKUP_CREDENTIAL_RESTORE,
        REFRESH_REJECTION_REAUTH,
        QUOTA_MODEL_VENDOR_ADAPTERS,
        QUOTA_REFRESH_GATE,
        QUOTA_DISPLAY_UI,
        TOKEN_REFRESH_COORDINATION,
        RATE_LIMIT_SCOPE_QUOTA_PREFLIGHT,
        CREDENTIAL_LEAK_INCIDENT,
        RFC9207_ISS_MIXUP,
        PER_REQUEST_COST_ATTRIBUTION,
        PER_KEY_HARD_BUDGET_GATE,
        MULTI_ACCOUNT_ISOLATION_MATRIX,
        TOKEN_REVOCATION_BROADCAST,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.MULTI_PROVIDER_OAUTH, Status.PROVIDED,
            "auth/OAuthManager.forInstance() dispatches seven ProviderTypes to Claude / OpenAI / xAI / KimiCode / GitHubCopilot / WorkBuddy managers; auth/ also holds GeminiOAuthManager, OpenRouterOAuthManager, XAIOAuthManager, QoderApi, MiniMaxCodeApi and BuiltInAccountStore — eight manager implementations behind one abstract base"),
        GapFact(Gap.PKCE_S256, Status.PROVIDED,
            "OAuthManager.generatePKCE() uses SecureRandom 64 bytes, Base64-URL without padding, SHA-256 challenge and emits code_challenge_method=S256; generateHexPKCE() is the 32-byte variant; buildTokenParams() sends code_verifier"),
        GapFact(Gap.STATE_ONE_TIME_STRICT, Status.PROVIDED,
            "OAuthManager.generateState() uses SecureRandom 32 bytes and stateMatches() requires a non-blank expected value and exact equality (no prefix, no case folding); the callback refuses a mismatch; OAuthStateCheckTest and OAuthReturnToAppTest pin it"),
        GapFact(Gap.DEVICE_FLOW, Status.PROVIDED,
            "auth/CopilotDeviceFlow.kt, auth/KimiDeviceFlow.kt, github/GitHubDeviceSession.kt and auth/WorkBuddyApi.kt implement RFC 8628-style device code + polling; CopilotDeviceFlowTest, KimiDeviceFlowTest and QoderQueueTest pin the poll / slow-down / queue behaviour"),
        GapFact(Gap.LOOPBACK_CALLBACK_FOREGROUND, Status.PROVIDED,
            "auth/OAuthCallbackServer.kt, OAuthRedirectActivity.kt, OAuthTabLauncher.kt, OAuthForegroundGate.kt plus service/OAuthWaitService.kt and OAuthWaitKeepAlive.kt; OAuthCallbackServerTest, OAuthForegroundExchangeTest, Review0923OAuthLoopbackForegroundTest and OAuthWaitKeepAliveTest pin the loopback + foreground exchange"),
        GapFact(Gap.MCP_OAUTH_DISCOVERY, Status.PROVIDED,
            "mcp/oauth/ holds MCPOAuthConfig, MCPOAuthDiscovery, MCPOAuthController, MCPOAuthSignInLogic, MCPOAuthStorage, MCPOAuthStore and McpPkce; McpOAuthDiscoveryTest, McpOAuthGuardsTest, McpOAuthTokenExchangeTest and McpOAuthSignInTest pin discovery, guards and exchange"),
        GapFact(Gap.ENCRYPTED_CREDENTIAL_STORAGE, Status.PROVIDED,
            "util/EncryptedPrefsFactory.safeCreate(context, \"oauth_prefs\") backs every OAuthManager read/write (oauth_tokens_\$instanceId, manual_bearer_token); no plaintext SharedPreferences for tokens; CloudflareTokenKeeper and Review0923TokenHostPinningTest cover the token-host surface"),
        GapFact(Gap.OAUTH_LOG_REDACTION, Status.PROVIDED,
            "auth/OAuthLogRedaction.kt masks URL params and JSON secret fields (access_token / refresh_token / code / state / code_verifier / device_code / api_key / client_secret) into <len=…>; OAuthManager.sanitizeBody() masks token endpoint bodies; OAuthLogRedactionTest and OAuthSecretRedactionTest pin it"),
        GapFact(Gap.BACKUP_CREDENTIAL_RESTORE, Status.PROVIDED,
            "backup/BackupCredentialRestore.kt, BackupCrypto.kt, BackupProviderMerge.kt and BackupProviderWire.kt carry credentials across backup/restore; BackupCredentialRestoreTest, RestoreCredentialsNoticeTest and CloudflareCredentialTest pin the restore notice, decode tolerance and credential round-trip"),
        GapFact(Gap.REFRESH_REJECTION_REAUTH, Status.PROVIDED,
            "OAuthManager.DEFAULT_FATAL_REFRESH_CODES (invalid_grant / invalid_token / invalid_request / unauthorized_client / refresh_token_reused), isRefreshRejected(), refreshedTokens() preserving a non-rotated refresh token, and markNeedsReauth() which refuses to mark re-login when the token was already rotated; OAuthRefreshRejectedTest and CodexAccountIdRefreshTest pin it"),
        GapFact(Gap.QUOTA_MODEL_VENDOR_ADAPTERS, Status.PROVIDED,
            "quota/QuotaModels.kt defines 19 QuotaVendor values, QuotaPool.Kind (prepaidBalance / spendCap / allowance / usageWindow / rateLimit), QuotaPool.Verdict (allowed / warning / rejected), QuotaThresholds(lowPercent=80), provenance + confidence + binding-evidence rank; QuotaAdapters.kt parses hard_limit_usd and spendCap pools"),
        GapFact(Gap.QUOTA_REFRESH_GATE, Status.PROVIDED,
            "quota/QuotaRules.kt QuotaRefreshGate decides Allowed / ServerCooldown / TooSoon / Backoff / ForcedDebounce / CredentialRejected with a five-step backoff ladder and Retry-After cooldown; QuotaCapabilityGate.shouldProbe() and QuotaFreshnessPolicy handle stale snapshots; QuotaRelayTest and QuotaSubscriptionTest pin it"),
        GapFact(Gap.QUOTA_DISPLAY_UI, Status.PROVIDED,
            "quota/QuotaStore.kt exposes modelView() / headline() / subjectLevel() / poolsOf(); QuotaModelResolver binds pools to models with specificity and evidence rank; ui/quota/ProviderQuotaSection.kt, QuotaUi.kt, QuotaPickerHints.kt and ChatViewModel.composerQuotaPart() render the composer hint; QuotaHintsTest and QuotaHeadlineCurrencyTest pin it"),

        GapFact(Gap.TOKEN_REFRESH_COORDINATION, Status.PARTIAL,
            "board 12 adds TokenRefreshCoordinator: per-provider IDLE / REFRESHING / COOLDOWN / REAUTH_REQUIRED, one LEAD per generation with WAIT merging, generation checks that reject stale write-backs, ROTATION_CONFLICT that never marks re-auth, a configurable clock-skew window and a three-failure recursion cap; the OAuthManager base refreshToken() is wired to it",
            residual = "only Claude / Gemini / Copilot / Kimi carry a per-instance Mutex; OpenAIOAuthManager and OpenRouterOAuthManager inherit the unlocked base path, XAIOAuthManager overrides refreshToken() and WorkBuddyOAuthManager overrides validAccessToken() — 4 managers bypass the coordinator; no cross-process or distributed lock, no DPoP binding, in-memory state only",
            mitigation = "the base-class wiring covers the inheriting managers; every begin / success / failure emits a redacted NDJSON line with generation and reason, and a stale generation can never overwrite a newer token"),
        GapFact(Gap.RATE_LIMIT_SCOPE_QUOTA_PREFLIGHT, Status.PARTIAL,
            "board 12 adds QuotaScopeGuard: five 429 families (request rate / token rate / spend cap / free daily / upstream capacity), X-RateLimit-Scope (api_key / subject / subject_model), Retry-After and X-RateLimit-Remaining/Reset parsing, and a request-level preflight (ALLOW / WARN / ROUTE / BLOCK / UNKNOWN) with an 80% warn and 92% pre-emptive route threshold",
            residual = "the classifier does not rewire HttpErrorClassifier or the SSE parsers, so runtime LLMError objects are unchanged; preflight reads a display-shaped QuotaStatus snapshot that can be stale; a platform budget may be only an alert with lagging usage statistics, so this gate is advisory, not a claim of provider enforcement; no detached budget ledger",
            mitigation = "ChatViewModel logs quota-preflight and quota-429 lines and folds ROUTE / needsUserAction into the fallback decision; an exhausted pool returns BLOCK instead of being retried"),

        GapFact(Gap.CREDENTIAL_LEAK_INCIDENT, Status.ABSENT,
            "0 hits for suspectedLeak / credentialIncident / rotationPlan / revoke on the auth path; agent/guard/SecretScan.kt recognises nine credential shapes and OAuthLogRedaction masks logs, but there is no incident state machine",
            residual = "the 2026 checklist requires: mark suspected → record exposure time/place → create a replacement through a controlled flow → switch workloads → revoke the old key → search source history / CI logs / artifacts / dashboards / backups → correlate provider usage with user activity → notify owners → remove the root cause. None of that orchestration exists",
            mitigation = "SecretScan refuses live credentials in outbound tool arguments; OAuthLogRedaction and sanitizeBody keep logs and backups from becoming a new copy of the secret"),
        GapFact(Gap.RFC9207_ISS_MIXUP, Status.ABSENT,
            "0 hits for iss / issuerCheck / mix_up / RFC 9207 in auth/ and mcp/oauth/; stateMatches() validates state but not the authorization-server issuer",
            residual = "with multiple IdPs a callback carrying only code + state cannot prove which AS issued it; a mix-up attack sends the code and verifier to an attacker-controlled token endpoint. PKCE does not help because the verifier is actively sent. RFC 9207 adds the iss parameter that should be compared to the issuer originally requested",
            mitigation = "state is generated with SecureRandom and compared with exact equality, and the loopback callback is pinned to a fixed local port/path, which narrows but does not close the mix-up window"),
        GapFact(Gap.PER_REQUEST_COST_ATTRIBUTION, Status.ABSENT,
            "0 hits for credentialId / tenant_id / feature_name / perTenant on the usage path; board 11's CostAttribution emits redaction-safe token attributes and RunTrace carries a traceId",
            residual = "2026 gateway guidance requires every LLM call tagged with timestamp, request_id, tenant / user, feature, model, token counts, latency, status and retry count, so a cost spike can be traced to a feature or an account. Here the tokens are counted but not attributed to the credential, session or feature that caused them",
            mitigation = "CostAttribution's redaction-safe span attributes and RunTrace.traceId are the raw signals a future attribution layer would join on"),
        GapFact(Gap.PER_KEY_HARD_BUDGET_GATE, Status.ABSENT,
            "0 hits for preflightQuota / quotaPreflight / max_budget / hardLimit on the send path; QuotaPool.Kind.spendCap and QuotaAdapters' hard_limit_usd are parsed for display, and RetryPolicy recognises a few terminal quota markers",
            residual = "no local soft/hard spend cap, no per-key request or TPM ceiling enforced before sending, no 50–80% alert threshold owned by the app, and no acknowledgement that provider usage statistics lag; the four-layer spend guard is the last line of defence and it is missing",
            mitigation = "QuotaScopeGuard.preflight() returns BLOCK for an exhausted pool and ROUTE at 92%, and classify429() maps credit_balance_exhausted / organization_spend_limit_exceeded to USER_ACTION instead of RETRY_AFTER"),
        GapFact(Gap.MULTI_ACCOUNT_ISOLATION_MATRIX, Status.ABSENT,
            "ProviderInstance has id / credentialType / isEnabled and EncryptedPrefsFactory keys tokens by instanceId, but there is no single-instance-single-account isolation matrix: no independent directory, port, Unix user or credential scope per account",
            residual = "the 2026 multi-account literature requires isolated config dirs, 0700 permissions, local file locks and an explicit 'OAuth bundles never enter git / CI / logs / databases' rule; without it a noisy workload can exhaust a shared account and a restore can cross-wire two accounts",
            mitigation = "credentials are already namespaced by instanceId in encrypted prefs, and GroupResolveCredentialFilterTest / GroupResolveCredentialFilterTest pin credential filtering across model groups"),
        GapFact(Gap.TOKEN_REVOCATION_BROADCAST, Status.ABSENT,
            "OAuthManager.logout() removes three local prefs keys (oauth_tokens_ / manual_bearer / needsReauth) and marks QuotaStore.credentialsChanged(); there is no revocation endpoint call, no blacklist and no cross-client invalidation broadcast",
            residual = "refresh-token rotation races, a revoked token still cached elsewhere, and a logout on one client are not visible to another; the token remains valid upstream until it expires",
            mitigation = "markNeedsReauth() keeps credentials but flags re-login after a fatal refresh, and needsReauth() is checked before a request; QuotaStore.credentialsChanged() invalidates the local quota view"),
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
            "multi_provider_oauth", "pkce_s256", "state_one_time_strict",
            "device_flow", "loopback_callback_foreground", "mcp_oauth_discovery",
            "encrypted_credential_storage", "oauth_log_redaction", "backup_credential_restore",
            "refresh_rejection_reauth", "quota_model_vendor_adapters", "quota_refresh_gate",
            "quota_display_ui", "accumulated_board11_contract",
        )
        if (status(Gap.TOKEN_REFRESH_COORDINATION) != Status.PROVIDED) {
            gates += listOf("refresh_single_flight", "refresh_generation", "rotation_conflict",
                "clock_skew_window", "refresh_recursion_cap", "refresh_cooldown_retry_after",
                "reauth_required_state", "refresh_audit_line", "unified_coverage_gap")
        }
        if (status(Gap.RATE_LIMIT_SCOPE_QUOTA_PREFLIGHT) != Status.PROVIDED) {
            gates += listOf("429_five_families", "ratelimit_scope_header", "retry_after_reset",
                "quota_preflight", "route_at_92_percent", "spend_cap_not_hard_stop",
                "quota_staleness_gap", "classifier_not_wired_to_parser")
        }
        gates += listOf(
            "credential_incident_gap", "revoke_rotation_playbook_gap",
            "rfc9207_iss_gap", "idp_mixup_gap",
            "per_request_identity_gap", "per_feature_cost_gap",
            "per_key_hard_budget_gap", "budget_alert_delay_gap",
            "multi_account_isolation_gap", "credential_scope_gap",
            "token_revocation_broadcast_gap", "revocation_blacklist_gap",
        )
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No key, no URL, no token. */
    fun line(modelId: String = ""): String = buildString(760) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(MAX_NAME_CHARS))).append('"')
        }
        append(",\"oauth_managers\":").append(OAUTH_MANAGERS)
        append(",\"quota_vendors\":").append(QUOTA_VENDORS)
        append(",\"managers_without_lock\":").append(MANAGERS_WITHOUT_LOCK)
        append(",\"rate_families\":").append(RATE_FAMILIES)
        append(",\"route_percent\":").append(ROUTE_PERCENT)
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

    private const val MAX_NAME_CHARS = 96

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
