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
        val arr = json.optJSONArray("result") ?: return@withContext emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id", "")
            if (id.isEmpty()) null else Account(id, o.optString("name", id))
        }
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

    suspend fun verify(token: String): Account? = withContext(Dispatchers.IO) {
        val (status, json) = get("$API_BASE/user/tokens/verify", token)
        if (status in 200..299 && json.optBoolean("success", false)) {
            accounts(token).firstOrNull()
        } else {
            null
        }
    }
}
