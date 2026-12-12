package com.openminis.app.cloudflare

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

object CloudflareDeviceFlow {

    private const val TAG = "CloudflareDevice"

    const val DEVICE_URL = "https://dash.cloudflare.com/oauth2/device/auth"
    const val TOKEN_URL = "https://dash.cloudflare.com/oauth2/token"
    const val API_BASE = "https://api.cloudflare.com/client/v4"

    const val CLIENT_ID = "54d11594-84e4-41aa-b438-e81b8fa78ee7"

    private const val USER_AGENT = "Minis-Agent/2.0 (Android)"

    val MAX_SCOPE = listOf(
        "account:read", "user:read",
        "workers:write", "workers:read",
        "workers_kv:write", "workers_routes:write", "workers_scripts:write",
        "workers_tail:read", "workers_observability:write",
        "d1:write", "pages:write", "pages:read",
        "zone:read", "ssl_certs:write", "logpush:write",
        "ai:write", "ai:read", "vectorize:write", "images:write",
        "queues:write", "pipelines:write", "secrets_store:write",
        "access:write", "dex:write", "browser:write", "email_routing:write",
        "billing:read", "offline_access",
    ).joinToString(" ")

    data class Authorization(
        val deviceCode: String,
        val userCode: String,
        val verificationUri: String,
        val verificationUriComplete: String,
        val expiresInSeconds: Long,
        val intervalSeconds: Long,
    ) {
        val openUrl: String get() = verificationUriComplete.ifEmpty { verificationUri }
    }

    data class Token(
        val accessToken: String,
        val refreshToken: String,
        val expiresInSeconds: Long,
        val scope: String = "",
    ) {
        val expiresAt: Long get() = if (expiresInSeconds > 0) System.currentTimeMillis() + expiresInSeconds * 1000L else 0L
    }

    data class Account(val id: String, val name: String)

    sealed class PollResult {
        data class Done(val token: Token) : PollResult()
        object Pending : PollResult()
        object SlowDown : PollResult()
        /** Body was not the JSON we expect (edge page, proxy rewrite) — retry rather than fail. */
        object Unreadable : PollResult()
        data class Failed(val message: String) : PollResult()
    }

    fun parse(json: JSONObject): Authorization? {
        val deviceCode = json.optString("device_code", "").ifEmpty { return null }
        val userCode = json.optString("user_code", "").ifEmpty { return null }
        val uri = json.optString("verification_uri", "")
        val complete = json.optString("verification_uri_complete", "")
        return Authorization(
            deviceCode = deviceCode,
            userCode = userCode,
            verificationUri = uri.ifEmpty { "https://dash.cloudflare.com/oauth2/device/verify" },
            verificationUriComplete = complete,
            expiresInSeconds = json.optLong("expires_in", 0L).takeIf { it > 0 } ?: 300L,
            intervalSeconds = json.optLong("interval", 0L).takeIf { it > 0 } ?: 5L,
        )
    }

    fun classify(json: JSONObject, httpOK: Boolean): PollResult {
        if (httpOK) {
            val token = json.optString("access_token", "")
            if (token.isNotEmpty()) {
                return PollResult.Done(
                    Token(
                        accessToken = token,
                        refreshToken = json.optString("refresh_token", ""),
                        expiresInSeconds = json.optLong("expires_in", 0L),
                        scope = json.optString("scope", ""),
                    )
                )
            }
        }
        val error = json.optString("error", "").lowercase().ifEmpty { "" }
        val description = json.optString("error_description", "").ifEmpty { error }
        return when (error) {
            "authorization_pending" -> PollResult.Pending
            "slow_down" -> PollResult.SlowDown
            "access_denied" -> PollResult.Failed("已在 Cloudflare 上拒绝授权")
            "expired_token" -> PollResult.Failed("验证码已过期，重新发起")
            "device_flow_disabled" -> PollResult.Failed("该客户端未开启 Device Flow / device flow is disabled")
            "invalid_scope" -> PollResult.Failed("scope 不被该客户端允许")
            "invalid_client", "unauthorized_client" -> PollResult.Failed("客户端标识无效")
            "invalid_grant" -> PollResult.Failed("device_code 已被使用或失效，重新发起")
            "invalid_request" -> PollResult.Failed("请求被拒绝：${description.ifEmpty { "参数不合法" }}")
            "" -> PollResult.Unreadable
            else -> PollResult.Failed(description.ifEmpty { error })
        }
    }

    private fun post(url: String, fields: Map<String, String>, bearer: String? = null): Pair<Int, JSONObject> {
        val body = fields.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
        val headers = mutableMapOf(
            "Accept" to "application/json",
            "Content-Type" to "application/x-www-form-urlencoded",
            "User-Agent" to USER_AGENT,
        )
        if (bearer != null) headers["Authorization"] = "Bearer $bearer"
        val response = com.openminis.app.network.NetworkUrlRequest.open(
            tag = com.openminis.app.network.NetworkHttp.DEFAULT_TAG,
            url = url,
            method = "POST",
            headers = headers,
            body = body.toByteArray(),
            connectTimeoutMs = 20000,
            readTimeoutMs = 20000,
        )
        val text = runCatching { response.text() }.getOrNull().orEmpty()
        val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
        val code = response.code
        runCatching { response.close() }
        return code to json
    }

    private fun get(url: String, bearer: String): Pair<Int, JSONObject> {
        val response = com.openminis.app.network.NetworkUrlRequest.open(
            tag = com.openminis.app.network.NetworkHttp.DEFAULT_TAG,
            url = url,
            method = "GET",
            headers = mapOf(
                "Accept" to "application/json",
                "Authorization" to "Bearer $bearer",
                "User-Agent" to USER_AGENT,
            ),
            connectTimeoutMs = 20000,
            readTimeoutMs = 20000,
        )
        val text = runCatching { response.text() }.getOrNull().orEmpty()
        val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
        val code = response.code
        runCatching { response.close() }
        return code to json
    }

    private fun enc(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    suspend fun start(): Authorization = withContext(Dispatchers.IO) {
        val (status, json) = post(DEVICE_URL, mapOf("client_id" to CLIENT_ID, "scope" to MAX_SCOPE))
        if (status !in 200..299) {
            val desc = json.optString("error_description", "")
                .ifEmpty { json.optString("error", "device authorization failed") }
            throw Exception("Cloudflare 授权发起失败：$desc")
        }
        parse(json) ?: throw Exception("Cloudflare 返回的设备码不完整")
    }

    suspend fun await(
        auth: Authorization,
        onPoll: (PollResult) -> Unit = {},
    ): PollResult.Done = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + auth.expiresInSeconds * 1000L
        var interval = auth.intervalSeconds
        var failures = 0
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val attempt = runCatching {
                post(
                    TOKEN_URL,
                    mapOf(
                        "client_id" to CLIENT_ID,
                        "device_code" to auth.deviceCode,
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                    ),
                )
            }
            if (attempt.isFailure) {
                failures += 1
                Log.w(TAG, "poll failure #$failures: ${attempt.exceptionOrNull()?.message}")
                if (failures >= 12) throw Exception("网络连不上 Cloudflare，检查代理后重试")
                interval = (interval + 2L).coerceAtMost(30L)
                continue
            }
            val (status, json) = attempt.getOrThrow()
            val result = classify(json, status in 200..299)
            if (result is PollResult.Unreadable) {
                failures += 1
                Log.w(TAG, "unreadable token reply #$failures (HTTP $status)")
                if (failures >= 6) throw Exception("Cloudflare 返回了无法解析的响应（HTTP $status），检查代理是否改写了请求")
                interval = (interval + 1L).coerceAtMost(15L)
                continue
            }
            failures = 0
            onPoll(result)
            when (result) {
                is PollResult.Done -> return@withContext result
                PollResult.Pending -> Unit
                PollResult.SlowDown -> interval += 5L
                is PollResult.Failed -> throw Exception(result.message)
                PollResult.Unreadable -> Unit
            }
        }
        throw Exception("验证码已过期，重新发起")
    }

    suspend fun accounts(token: String): List<Account> = withContext(Dispatchers.IO) {
        val (status, json) = get("$API_BASE/accounts?per_page=50", token)
        if (status !in 200..299) return@withContext emptyList()
        parseAccounts(json)
    }

    /**
     * What kind of credential this string is. Wrangler's device flow returns a `cfoat_`
     * OAuth access token, which is NOT a user API token — `/user/tokens/verify` answers
     * "Invalid API Token" for it even while every real call works. Treating that reply as
     * "token invalid" is what made the app report a broken connector after a good login.
     */
    enum class Credential { OAUTH_WRANGLER, USER_TOKEN, ACCOUNT_TOKEN, GLOBAL_KEY, UNKNOWN }

    fun credentialOf(token: String): Credential = when {
        token.startsWith("cfoat_") -> Credential.OAUTH_WRANGLER
        token.startsWith("cfut_") -> Credential.USER_TOKEN
        token.startsWith("cfat_") -> Credential.ACCOUNT_TOKEN
        token.startsWith("cfk_") -> Credential.GLOBAL_KEY
        else -> Credential.UNKNOWN
    }

    sealed class State {
        abstract val usable: Boolean
        data class Ok(val accounts: List<Account>, val email: String) : State() {
            override val usable: Boolean get() = true
        }

        /** The credential works, the login just cannot see any account (no Workers signup). */
        data class NoAccount(val email: String) : State() {
            override val usable: Boolean get() = true
        }

        data class Rejected(val status: Int, val detail: String) : State() {
            override val usable: Boolean get() = false
        }

        data class Unreachable(val detail: String) : State() {
            override val usable: Boolean get() = false
        }
    }

    private fun parseAccounts(json: JSONObject): List<Account> {
        val arr = json.optJSONArray("result") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id", "")
            if (id.isEmpty()) null else Account(id, o.optString("name", id))
        }
    }

    private fun errorText(json: JSONObject, status: Int): String {
        val err = json.optJSONArray("errors")?.optJSONObject(0)
        val code = err?.optInt("code", 0) ?: 0
        val message = err?.optString("message", "").orEmpty()
        val tail = if (code == 9109 || code == 1000) "（Token 已过期或被撤销，需要重新授权）" else ""
        return (message.ifEmpty { "HTTP $status" }) + tail
    }

    /**
     * Liveness check that works for both credential kinds: ask for something every
     * usable token can read. Never use /user/tokens/verify here — it only knows API tokens.
     */
    suspend fun probe(token: String): State = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext State.Rejected(401, "没有 Token")
        val got = runCatching { get("$API_BASE/accounts?per_page=50", token) }.getOrNull()
            ?: return@withContext State.Unreachable("连不上 api.cloudflare.com")
        val (status, json) = got
        when {
            status in 200..299 && json.optBoolean("success", false) -> {
                val list = parseAccounts(json)
                if (list.isEmpty()) State.NoAccount(email(token)) else State.Ok(list, email(token))
            }
            status == 401 || status == 403 -> State.Rejected(status, errorText(json, status))
            status == 429 || status >= 500 -> State.Unreachable("Cloudflare 返回 HTTP $status")
            else -> State.Rejected(status, errorText(json, status))
        }
    }

    /** Refresh result that keeps the reason, so a revoked grant can be surfaced instead of retried forever. */
    sealed class Refresh {
        data class Ok(val token: Token) : Refresh()
        data class Rejected(val detail: String) : Refresh()
        data class Transient(val detail: String) : Refresh()
    }

    suspend fun refreshDetailed(refreshToken: String): Refresh = withContext(Dispatchers.IO) {
        if (refreshToken.isBlank()) return@withContext Refresh.Rejected("没有 refresh token")
        val got = runCatching {
            post(
                TOKEN_URL,
                mapOf(
                    "client_id" to CLIENT_ID,
                    "refresh_token" to refreshToken,
                    "grant_type" to "refresh_token",
                ),
            )
        }.getOrNull() ?: return@withContext Refresh.Transient("连不上 dash.cloudflare.com")
        val (status, json) = got
        val token = json.optString("access_token", "")
        if (status in 200..299 && token.isNotEmpty()) {
            return@withContext Refresh.Ok(
                Token(
                    accessToken = token,
                    refreshToken = json.optString("refresh_token", "").ifEmpty { refreshToken },
                    expiresInSeconds = json.optLong("expires_in", 0L),
                    scope = json.optString("scope", ""),
                )
            )
        }
        val detail = errorText(json, status)
        if (status in 400..499) Refresh.Rejected(detail) else Refresh.Transient(detail)
    }

    /** Exchange a refresh token for a new access token (rotating refresh tokens are returned too). */
    suspend fun refresh(refreshToken: String): Token? = withContext(Dispatchers.IO) {
        if (refreshToken.isBlank()) return@withContext null
        val (status, json) = post(
            TOKEN_URL,
            mapOf(
                "client_id" to CLIENT_ID,
                "refresh_token" to refreshToken,
                "grant_type" to "refresh_token",
            ),
        )
        if (status !in 200..299) {
            Log.w(TAG, "refresh failed HTTP $status ${json.optString("error")}")
            return@withContext null
        }
        val token = json.optString("access_token", "")
        if (token.isEmpty()) return@withContext null
        Token(
            accessToken = token,
            refreshToken = json.optString("refresh_token", "").ifEmpty { refreshToken },
            expiresInSeconds = json.optLong("expires_in", 0L),
            scope = json.optString("scope", ""),
        )
    }

    /** Account label for the token owner; used when the token can see no account list. */
    suspend fun email(token: String): String = withContext(Dispatchers.IO) {
        val (status, json) = get("$API_BASE/user", token)
        if (status !in 200..299) return@withContext ""
        json.optJSONObject("result")?.optString("email", "").orEmpty()
    }

    suspend fun verify(token: String): Account? = when (val state = probe(token)) {
        is State.Ok -> state.accounts.firstOrNull()
        else -> null
    }
}
