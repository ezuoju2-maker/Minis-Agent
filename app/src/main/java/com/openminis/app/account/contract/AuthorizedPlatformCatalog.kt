package com.openminis.app.account.contract

/**
 * Globally researched "open phone browser -> sign in -> call the model"
 * candidates (board 12 full rewalk, user point 4).
 *
 * Verdict rule, applied to every row: (a) first-party browser account
 * authorisation, (b) the issued credential can be sent to that platform's
 * public model-inference endpoint, (c) no computer and no second device.
 * A row that fails any one of the three is NOT_SUITABLE, regardless of how
 * popular the brand is. Community reverse-engineering wrappers are never
 * promoted to "official", and no unverified vendor numbers enter a score.
 *
 * Only one row passes all three with A-level first-party documentation:
 * OpenRouter OAuth PKCE, whose headless mode needs no loopback server at all
 * and is therefore the best fit for Android 13 non-root. It is recorded as a
 * READY_CANDIDATE (a verified integration plan), NOT as "already shippable":
 * a real client configuration and a real-account replay are still required.
 *
 * Pure JVM: no Android, no org.json, no network, no stub interfaces.
 */
object AuthorizedPlatformCatalog {

    const val TAG = "authorized-platform-catalog"
    const val POLICY_VERSION = "board12-2"
    const val READY_CANDIDATE_COUNT = 1
    const val OPENROUTER_CODE_TTL_SECONDS = 600L
    const val OPENROUTER_AUTH_PATH = "https://openrouter.ai/auth"
    const val OPENROUTER_EXCHANGE_PATH = "/api/v1/auth/keys"
    const val OPENROUTER_INFERENCE_PATH = "/api/v1/chat/completions"
    const val OPENROUTER_KEY_PREFIX = "sk-or-v1-"

    enum class Grade { A, A_MINUS, B, C }
    enum class Suitability { READY_CANDIDATE, NOT_SUITABLE, UNVERIFIED }

    data class PlatformFact(
        val id: String,
        val name: String,
        val grade: Grade,
        val suitability: Suitability,
        val authPath: String,
        val callbackForm: String,
        val noComputerRequired: Boolean,
        val credentialCallsInference: Boolean,
        val reason: String,
    )

    val FACTS: List<PlatformFact> = listOf(
        PlatformFact(
            "openrouter", "OpenRouter", Grade.A, Suitability.READY_CANDIDATE,
            "OAuth 2.0 authorization code + PKCE S256",
            "localhost-any-port | public-URL | headless(no callback, one-time code on screen)",
            true, true,
            "Official PKCE docs: localhost callbacks on any port, a headless mode with no callback_url whose code is single-use and expires after 10 minutes, and an /api/v1/auth/keys exchange that yields a user-controlled sk-or-v1- API key usable on /api/v1/chat/completions.",
        ),
        PlatformFact(
            "claude_code", "Claude / Claude Code", Grade.A, Suitability.NOT_SUITABLE,
            "claude.ai account browser login", "browser login + locally cached credential",
            true, false,
            "Anthropic's own help centre says subscription-plan usage is intended for Anthropic native apps (web/desktop/mobile/Claude Code); ANTHROPIC_API_KEY is the Console API credential. An account OAuth token is not a general model API key.",
        ),
        PlatformFact(
            "codex_cli", "OpenAI / Codex CLI", Grade.B, Suitability.NOT_SUITABLE,
            "ChatGPT account PKCE / gateway OAuth", "http://127.0.0.1:43127/callback (no device-code fallback)",
            true, false,
            "The OAuth token authenticates the Codex backend / an enterprise gateway, not a standalone public inference API key; the gateway docs explicitly say there is no device-code fallback.",
        ),
        PlatformFact(
            "gemini_cli", "Google Gemini CLI", Grade.A_MINUS, Suitability.NOT_SUITABLE,
            "Google account login", "browser on a machine able to reach the CLI",
            false, false,
            "First-party auth guide requires a browser on a machine communicating with the terminal; credentials are cached locally for Cloud Code / Code Assist endpoints, not a documented portable model API key.",
        ),
        PlatformFact(
            "github_copilot", "GitHub Copilot", Grade.B, Suitability.NOT_SUITABLE,
            "RFC 8628 device flow", "user_code + verification_uri (secondary device)",
            false, false,
            "Device flow explicitly needs a second device / interaction surface, and inference additionally requires a minted short-lived session token plus IDE fingerprint headers. RFC 8628 itself says it is not intended to replace RFC 8252 on capable devices like smartphones.",
        ),
        PlatformFact(
            "cloudflare_wrangler", "Cloudflare Wrangler (connector reference)", Grade.A,
            Suitability.NOT_SUITABLE,
            "localhost:8976 OAuth or --device (RFC 8628)", "loopback or user-code approval",
            false, false,
            "Official 2026-08-04 changelog documents the device flow for Wrangler login. It is an operations login, not a model platform, and the device variant may need another machine.",
        ),
        PlatformFact(
            "workbuddy", "WorkBuddy (built-in)", Grade.A, Suitability.READY_CANDIDATE,
            "browser account login", "app-internal browser callback",
            true, true,
            "Existing built-in platform; official model-configuration docs list GLM/Kimi/DeepSeek/MiniMax models and OpenAI-compatible custom providers.",
        ),
        PlatformFact(
            "qoder", "Qoder (built-in)", Grade.A, Suitability.READY_CANDIDATE,
            "browser account login + device-token poll", "app-internal callback / poll",
            true, true,
            "Existing built-in platform; chat path and five alias mappings are present in source. Platform-side catalogue / ticket instability is NOT excluded without a real-account replay.",
        ),
        PlatformFact(
            "minimax_code", "MiniMax Code (built-in)", Grade.A, Suitability.READY_CANDIDATE,
            "browser account login + OAuth2 token", "app-internal callback / poll",
            true, true,
            "Existing built-in platform; beginLogin / pollLogin / refresh / fetchModels / messagesBase are all present in source.",
        ),
    )

    /** Console-API-key-only vendors: no verified browser OAuth path this round. */
    val UNVERIFIED_CONSOLE_ONLY = listOf(
        "qwen", "zhipu_glm", "deepseek", "moonshot_kimi", "minimax_console",
        "siliconflow", "volcengine_ark", "baidu_qianfan",
        "groq", "cerebras", "together", "fireworks",
    )

    val NOT_SUITABLE_REASONS = listOf(
        "device_flow_only_requires_secondary_device",
        "account_oauth_token_not_usable_on_public_inference_endpoint",
        "desktop_or_second_terminal_callback_required",
        "private_backend_endpoint_not_a_documented_model_api",
        "client_fingerprint_impersonation_from_third_party_bundle",
        "console_api_key_only_no_verified_browser_oauth",
    )

    /** Deliberately not implemented; no stub interface is exposed. */
    val UNSUITABLE_INTEGRATIONS = listOf(
        "real_three_account_replay_proxy",
        "desktop_oauth_callback_server",
        "dynamic_client_registration",
        "cloud_token_relay",
        "resident_node_or_python_auth_server",
        "proot_guest_auth_proxy",
        "dcr_or_dpop_requires_platform_support",
        "default_on_active_capability_probe",
    )

    fun invariants(facts: List<PlatformFact> = FACTS): List<String> = buildList {
        val newReady = facts.filter {
            it.suitability == Suitability.READY_CANDIDATE &&
                it.id !in setOf("workbuddy", "qoder", "minimax_code")
        }
        if (newReady.size != READY_CANDIDATE_COUNT) {
            add("NEW_READY_COUNT:${newReady.size}")
        }
        for (f in facts) {
            if (f.suitability == Suitability.READY_CANDIDATE && f.grade == Grade.C) {
                add("C_GRADE_MARKED_READY:${f.id}")
            }
            if (f.suitability == Suitability.READY_CANDIDATE &&
                (!f.noComputerRequired || !f.credentialCallsInference)
            ) {
                add("READY_WITHOUT_THREE_CRITERIA:${f.id}")
            }
            if (f.suitability == Suitability.UNVERIFIED && f.credentialCallsInference) {
                add("UNVERIFIED_CLAIMS_INFERENCE:${f.id}")
            }
            if (f.reason.isBlank()) add("MISSING_REASON:${f.id}")
        }
        if (facts.map { it.id }.toSet().size != facts.size) add("DUPLICATE_PLATFORM_ID")
    }

    fun line(): String {
        val v = invariants()
        return buildString(760) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"facts\":").append(FACTS.size)
            append(",\"new_ready_candidates\":").append(READY_CANDIDATE_COUNT)
            append(",\"new_ready_candidate_id\":\"openrouter\"")
            append(",\"not_suitable\":").append(FACTS.count { it.suitability == Suitability.NOT_SUITABLE })
            append(",\"unverified_console_only\":").append(UNVERIFIED_CONSOLE_ONLY.size)
            append(",\"not_suitable_reasons\":").append(NOT_SUITABLE_REASONS.size)
            append(",\"unsuitable_integrations\":").append(UNSUITABLE_INTEGRATIONS.size)
            append(",\"pkce_code_challenge_method\":\"S256\"")
            append(",\"headless_code_ttl_seconds\":").append(OPENROUTER_CODE_TTL_SECONDS)
            append(",\"key_prefix\":\"").append(OPENROUTER_KEY_PREFIX).append('"')
            append(",\"invariant_violations\":").append(v.size)
            append(",\"real_account_replay\":false")
            append(",\"evidence_note\":\"a-level-first-party-docs-only-c-grade-is-unverified-no-stub-interfaces\"")
            append('}')
        }
    }
}
