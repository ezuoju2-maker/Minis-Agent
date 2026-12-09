package com.openminis.app.account.contract

/**
 * Account/credential-surface rate-limit and quota gate (user-sequence board 12).
 *
 * The repo's quota layer is thick but **display-shaped**: `QuotaModels` has 20+
 * vendors, pool kinds, verdicts, freshness windows and thresholds;
 * `QuotaRules` computes `QuotaStatus`, model bindings and refresh back-off;
 * `QuotaStore` exposes `modelView()` / `headline()` / `subjectLevel()`. The one
 * and only `ChatViewModel` reference is `composerQuotaPart()`, which renders a
 * hint in the composer. Nothing on the send path consumes a rejected verdict.
 *
 * `RetryPolicy` meanwhile treats 429 as one label plus a small set of terminal
 * markers (`insufficient_quota`, `quota_exceeded`, `billing`, 余额不足). But a
 * 429 has at least five genuinely different causes [router.one, 腾讯云]:
 * per-minute request/token rate, a spend/billing cap, a free-tier daily cap,
 * upstream provider capacity, and plain acceleration. OpenAI states it
 * plainly: `Retry-After` "does not mean that quota, billing, or other errors
 * that require user action can be resolved by retrying". A loop that treats
 * every 429 alike hammers an exhausted balance until an alert fires.
 *
 * This object closes two gaps without touching the existing parsers:
 *
 *  - `classify429()` maps the five families onto `X-RateLimit-Scope`
 *    (`api_key` / `subject` / `subject_model`), `Retry-After`, and
 *    `X-RateLimit-Remaining/Reset`, producing one decision about whether to
 *    wait, rotate the key, switch the account, fall back to another model, or
 *    ask the user to act.
 *  - `preflight()` turns a `QuotaStatus` into a request-level admission
 *    (ALLOW / WARN / ROUTE / BLOCK / UNKNOWN) with an explicit 92% pre-emptive
 *    routing threshold. A platform "budget" may be only an alert, not a hard
 *    stop, and usage statistics lag — so the gate is local and conservative,
 *    never a claim that the provider will enforce it.
 *
 * Every audit line is redacted NDJSON with `security_boundary: false` — no
 * key, no URL, no prompt body. Pure JVM: no Android, no org.json.
 */
object QuotaScopeGuard {

    const val TAG = "quota-scope-guard"
    const val POLICY_VERSION = "board12-1"
    const val DEFAULT_LOW_PERCENT = 80
    const val DEFAULT_ROUTE_PERCENT = 92
    const val EXHAUSTED_PERCENT = 100
    const val RETRY_AFTER_CAP_MS = 3L * 60_000L
    const val DEFAULT_COOLDOWN_MS = 30_000L

    enum class Family {
        REQUEST_RATE, TOKEN_RATE, SPEND_CAP, FREE_DAILY,
        UPSTREAM_CAPACITY, GENERIC,
    }

    enum class Scope { API_KEY, SUBJECT, SUBJECT_MODEL, UNKNOWN }

    enum class Action {
        RETRY_AFTER, ROTATE_KEY, SWITCH_ACCOUNT, WAIT_RESET,
        USER_ACTION, FALLBACK_MODEL, UNKNOWN,
    }

    data class LimitVerdict(
        val family: Family,
        val scope: Scope,
        val action: Action,
        val retryable: Boolean,
        val fallbackable: Boolean,
        val cooldownMs: Long,
        val resetMs: Long,
        val rule: String,
        val remaining: Long?,
        val limit: Long?,
    ) {
        val needsUserAction: Boolean get() = action == Action.USER_ACTION
        val needsDifferentAccount: Boolean get() =
            action == Action.SWITCH_ACCOUNT || scope == Scope.SUBJECT || scope == Scope.SUBJECT_MODEL
    }

    private val RATE_PATTERNS: List<Triple<String, LimitVerdict, Regex>> = listOf(
        Triple("spend-cap-terminal", LimitVerdict(
            Family.SPEND_CAP, Scope.SUBJECT, Action.USER_ACTION, false, true,
            0L, 0L, "spend-cap-terminal", null, null),
            Regex("""(?i)\b(credit_balance_exhausted|organization_spend_limit_exceeded|project_spend_limit_exceeded|organization_usage_limit_exceeded|insufficient_quota|quota_exceeded|billing_hard_limit|maxSpend|余额不足|额度不足|欠费)\b""")),
        Triple("free-daily-cap", LimitVerdict(
            Family.FREE_DAILY, Scope.SUBJECT, Action.WAIT_RESET, false, true,
            0L, 0L, "free-daily-cap", null, null),
            Regex("""(?i)\b(free.?tier|free.?model|daily.?limit|requests.?per.?day|20\s*requests/minute|50\s*requests/day|free.*daily)\b""")),
        Triple("upstream-capacity", LimitVerdict(
            Family.UPSTREAM_CAPACITY, Scope.SUBJECT_MODEL, Action.FALLBACK_MODEL, true, true,
            DEFAULT_COOLDOWN_MS, 0L, "upstream-capacity", null, null),
            Regex("""(?i)\b(no_available_providers|overloaded_error|RESOURCE_EXHAUSTED|provider_code|model_overloaded|upstream.*capacity|model_not_found)\b""")),
        Triple("token-rate-tpm", LimitVerdict(
            Family.TOKEN_RATE, Scope.API_KEY, Action.RETRY_AFTER, true, true,
            DEFAULT_COOLDOWN_MS, 0L, "token-rate-tpm", null, null),
            Regex("""(?i)\b(TOKEN_QUOTA_EXCEEDED|tokens.?per.?minute|\bTPM\b|token.?rate.?limit|prompt.*too.*long.*rate)\b""")),
        Triple("request-rate-rpm", LimitVerdict(
            Family.REQUEST_RATE, Scope.API_KEY, Action.RETRY_AFTER, true, true,
            DEFAULT_COOLDOWN_MS, 0L, "request-rate-rpm", null, null),
            Regex("""(?i)\b(RATE_LIMIT_EXCEEDED|rate_limit_error|rate_limit_exceeded|too_many_requests|requests.?per.?minute|\bRPM\b)\b""")),
        Triple("generic-429", LimitVerdict(
            Family.GENERIC, Scope.UNKNOWN, Action.RETRY_AFTER, true, true,
            DEFAULT_COOLDOWN_MS, 0L, "generic-429", null, null),
            Regex("""(?i)\b(429|rate.?limit|limit.?exceeded)\b""")),
    )

    fun patternCount(): Int = RATE_PATTERNS.size

    private fun header(headers: Map<String, String>?, name: String): String? {
        if (headers == null) return null
        for ((k, v) in headers) if (k.equals(name, ignoreCase = true)) return v.trim()
        return null
    }

    fun scopeOf(raw: String?): Scope = when (raw?.trim()?.lowercase()) {
        "api_key", "key" -> Scope.API_KEY
        "subject", "account", "organization" -> Scope.SUBJECT
        "subject_model", "model" -> Scope.SUBJECT_MODEL
        else -> Scope.UNKNOWN
    }

    fun retryAfterMs(headers: Map<String, String>?, body: String?): Long? {
        header(headers, "retry-after-ms")?.toDoubleOrNull()?.let {
            return (it).toLong().coerceIn(0L, RETRY_AFTER_CAP_MS)
        }
        header(headers, "retry-after")?.toDoubleOrNull()?.let {
            return (it * 1000).toLong().coerceIn(0L, RETRY_AFTER_CAP_MS)
        }
        val text = body.orEmpty()
        Regex("""(?i)"retry_after_ms"\s*:\s*(\d+)""").find(text)?.groupValues?.get(1)
            ?.toLongOrNull()?.let { return it.coerceIn(0L, RETRY_AFTER_CAP_MS) }
        Regex("""(?i)"retryDelay"\s*:\s*"(\d+(?:\.\d+)?)s"""").find(text)?.groupValues?.get(1)
            ?.toDoubleOrNull()?.let { return (it * 1000).toLong().coerceIn(0L, RETRY_AFTER_CAP_MS) }
        return null
    }

    /** Returns null for a non-429 response; callers keep their existing path. */
    fun classify429(
        status: Int,
        headers: Map<String, String>?,
        body: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): LimitVerdict? {
        if (status != 429) return null
        val text = body.orEmpty()
        val scope = scopeOf(header(headers, "x-ratelimit-scope"))
        val remaining = header(headers, "x-ratelimit-remaining")?.toLongOrNull()
        val limit = header(headers, "x-ratelimit-limit")?.toLongOrNull()
        val resetRaw = header(headers, "x-ratelimit-reset")?.toLongOrNull()
        val resetMs = when {
            resetRaw == null -> 0L
            resetRaw > 1_000_000_000_000L -> (resetRaw - nowMs).coerceAtLeast(0L) // epoch ms
            resetRaw > 1_000_000_000L -> (resetRaw * 1000L - nowMs).coerceAtLeast(0L) // epoch s
            else -> (resetRaw * 1000L).coerceAtLeast(0L) // delta seconds
        }
        val hinted = retryAfterMs(headers, body)
        var chosen: LimitVerdict? = null
        for ((name, template, re) in RATE_PATTERNS) {
            if (re.containsMatchIn(text) || (name == "generic-429" && text.isBlank())) {
                chosen = template.copy(rule = name)
                break
            }
        }
        val base = chosen ?: RATE_PATTERNS.last().second.copy(rule = "unclassified-429")
        val effectiveScope = if (scope != Scope.UNKNOWN) scope else base.scope
        val action = when {
            base.family == Family.SPEND_CAP -> Action.USER_ACTION
            base.family == Family.FREE_DAILY -> Action.WAIT_RESET
            base.family == Family.UPSTREAM_CAPACITY -> Action.FALLBACK_MODEL
            scope == Scope.SUBJECT -> Action.SWITCH_ACCOUNT
            scope == Scope.SUBJECT_MODEL -> Action.SWITCH_ACCOUNT
            scope == Scope.API_KEY -> Action.ROTATE_KEY
            else -> base.action
        }
        val cooldown = when {
            base.family == Family.SPEND_CAP -> 0L
            base.family == Family.FREE_DAILY -> resetMs
            hinted != null -> hinted
            resetMs > 0L -> resetMs.coerceAtMost(RETRY_AFTER_CAP_MS)
            else -> base.cooldownMs
        }
        return base.copy(
            scope = effectiveScope, action = action, cooldownMs = cooldown,
            resetMs = resetMs, remaining = remaining, limit = limit,
        )
    }

    // ---- request-level quota preflight --------------------------------------

    enum class Admission { ALLOW, WARN, ROUTE, BLOCK, UNKNOWN }

    data class QuotaAdmission(
        val modelId: String,
        val status: Admission,
        val reason: String,
        val utilizedPercent: Int?,
        val estimatedTokens: Int,
        val isStale: Boolean,
        val lowPercent: Int,
        val routePercent: Int,
        val suggestion: String,
    ) {
        val admitted: Boolean get() = status != Admission.BLOCK
        val shouldRoute: Boolean get() = status == Admission.ROUTE
        val shouldWarn: Boolean get() = status == Admission.WARN || status == Admission.UNKNOWN
    }

    /**
     * `statusName` is a `QuotaStatus` name (unknown / available / low /
     * rateLimited / exhausted). Keeping it a string makes this object pure JVM
     * and independent of the serialization-heavy quota package.
     *
     * Hard rule: an exhausted or rate-limited pool does not become usable by
     * waiting on the same key. ROUTE at 92% is pre-emptive, not reactive.
     */
    fun preflight(
        modelId: String,
        statusName: String?,
        utilizedPercent: Int? = null,
        isStale: Boolean = false,
        estimatedTokens: Int = 0,
        lowPercent: Int = DEFAULT_LOW_PERCENT,
        routePercent: Int = DEFAULT_ROUTE_PERCENT,
    ): QuotaAdmission {
        val s = statusName?.trim()?.lowercase().orEmpty()
        val pct = utilizedPercent
        val (status, reason, suggestion) = when {
            s == "exhausted" || (pct != null && pct >= EXHAUSTED_PERCENT) ->
                Triple(Admission.BLOCK, "pool-exhausted",
                    "Waiting on the same credential cannot help; switch account or ask the user to top up.")
            s == "ratelimited" ->
                Triple(Admission.ROUTE, "pool-rate-limited",
                    "Route to a healthy model/account and honour the server's Retry-After or reset.")
            pct != null && pct >= routePercent ->
                Triple(Admission.ROUTE, "preemptive-route",
                    "Utilization reached the ${routePercent}% pre-emptive threshold; prefer a healthier account before sending.")
            s == "low" || (pct != null && pct >= lowPercent) ->
                Triple(Admission.WARN, "quota-low",
                    "Approaching the soft limit; a platform budget may be only an alert and usage stats lag.")
            isStale ->
                Triple(Admission.WARN, "quota-snapshot-stale",
                    "Quota snapshot is stale; treat it as advisory, never as a hard guarantee.")
            s == "unknown" || s.isBlank() ->
                Triple(Admission.UNKNOWN, "quota-unknown",
                    "No quota observation is available; do not assume unlimited capacity.")
            else ->
                Triple(Admission.ALLOW, "quota-available", "Proceed.")
        }
        return QuotaAdmission(modelId, status, reason, pct, estimatedTokens,
            isStale, lowPercent, routePercent, suggestion)
    }

    // ---- audit ---------------------------------------------------------------

    fun line(v: LimitVerdict): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"family\":\"").append(v.family.name.lowercase()).append('"')
        append(",\"scope\":\"").append(v.scope.name.lowercase()).append('"')
        append(",\"action\":\"").append(v.action.name.lowercase()).append('"')
        append(",\"rule\":\"").append(esc(v.rule)).append('"')
        append(",\"retryable\":").append(v.retryable)
        append(",\"fallbackable\":").append(v.fallbackable)
        append(",\"cooldown_ms\":").append(v.cooldownMs)
        append(",\"reset_ms\":").append(v.resetMs)
        append(",\"remaining\":").append(v.remaining ?: -1L)
        append(",\"limit\":").append(v.limit ?: -1L)
        append(",\"security_boundary\":false")
        append('}')
    }

    fun admissionLine(a: QuotaAdmission): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append("-preflight\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"model\":\"").append(esc(a.modelId.take(96))).append('"')
        append(",\"status\":\"").append(a.status.name.lowercase()).append('"')
        append(",\"reason\":\"").append(esc(a.reason)).append('"')
        append(",\"utilized_percent\":").append(a.utilizedPercent ?: -1)
        append(",\"estimated_tokens\":").append(a.estimatedTokens)
        append(",\"stale\":").append(a.isStale)
        append(",\"low_percent\":").append(a.lowPercent)
        append(",\"route_percent\":").append(a.routePercent)
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(200) {
        append("{\"rate_rules\":").append(RATE_PATTERNS.size)
        append(",\"families\":").append(Family.values().size)
        append(",\"scopes\":").append(Scope.values().size)
        append(",\"actions\":").append(Action.values().size)
        append(",\"admissions\":").append(Admission.values().size)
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
