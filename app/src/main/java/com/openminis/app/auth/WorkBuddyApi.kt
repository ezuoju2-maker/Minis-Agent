package com.openminis.app.auth

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit

object WorkBuddyApi {
    private const val TAG = "WorkBuddyApi"

    /**
     * 国际版实测可用白名单（2026-09 逐个调用验证）：其余条目都返回
     * 11102 service info not found，因此国际版只暴露这些。
     */
    private val VERIFIED_AVAILABLE = setOf(
        "auto", "fast-model", "balanced-model", "primary-model", "deep-model",
        "gpt-5.5", "gpt-5.4", "gpt-5.3-codex", "gemini-3.1-pro", "kimi-k2.5",
        "gemini-3.0-pro-image", "gemini-3.1-flash-image", "gemini-2.5-flash-image",
        "gpt-5.6-terra", "gpt-5.6-luna", "glm-5.3", "glm-5.2", "hy3",
        "kimi-k3", "kimi-k2.6", "minimax-m3", "gemini-3.5-flash", "deepseek-v4.1-flash", "gpt-5.6-sol",
    )

    /** 账号可见的模型目录（官方服务端权威数据源）。 */
    private const val MODELS_PATH = "/console/enterprises/personal/models"

    const val DOMESTIC_BACKEND = "https://copilot.tencent.com"
    const val INTERNATIONAL_BACKEND = "https://www.codebuddy.ai"
    const val DOMESTIC_DOMAIN = "www.codebuddy.cn"
    const val INTERNATIONAL_DOMAIN = "www.codebuddy.ai"
    const val DOMESTIC_WEB = "https://www.workbuddy.cn"

    val JSON = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private const val CLI_VERSION = "2.169.0"
    private const val PRODUCT_NAME = "CodeBuddy"
    private const val PLATFORM = "CLI"
    const val CLI_UA = "$PLATFORM/$CLI_VERSION $PRODUCT_NAME/$CLI_VERSION"
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"

    fun noAuthHeaders(domain: String): MutableMap<String, String> = mutableMapOf(
        "X-No-Authorization" to "true",
        "X-No-User-Id" to "true",
        "X-No-Enterprise-Id" to "true",
        "X-No-Department-Info" to "true",
        "X-Domain" to domain,
        "User-Agent" to CLI_UA,
    )

    fun pluginHeaders(): Map<String, String> = mapOf(
        "X-Product" to "SaaS",
        "X-Product-Version" to CLI_VERSION,
        "X-IDE-Type" to PLATFORM,
        "X-IDE-Name" to PLATFORM,
        "X-IDE-Version" to CLI_VERSION,
    )

    fun stainlessHeaders(): Map<String, String> = mapOf(
        "X-Stainless-Lang" to "js",
        "X-Stainless-Package-Version" to "6.25.0",
        "X-Stainless-OS" to "Linux",
        "X-Stainless-Arch" to "arm64",
        "X-Stainless-Runtime" to "node",
        "X-Stainless-Runtime-Version" to "v22.11.0",
        "X-Stainless-Retry-Count" to "0",
    )

    fun authHeaders(
        token: String,
        domain: String,
        enterpriseId: String,
        uid: String,
    ): MutableMap<String, String> {
        val h = mutableMapOf(
            "Content-Type" to "application/json",
            "Accept" to "application/json",
            "Authorization" to "Bearer $token",
            "X-Domain" to domain.ifBlank { DOMESTIC_DOMAIN },
            "User-Agent" to CLI_UA,
        )
        if (uid.isNotBlank()) h["X-User-Id"] = uid
        if (enterpriseId.isNotBlank()) {
            h["X-Enterprise-Id"] = enterpriseId
            h["X-Tenant-Id"] = enterpriseId
        }
        h.putAll(pluginHeaders())
        return h
    }

    private fun randomHex(n: Int): String {
        val bytes = ByteArray((n + 1) / 2)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }.take(n)
    }

    fun chatExtraHeaders(conversationId: String): Map<String, String> {
        val messageId = UUID.randomUUID().toString().replace("-", "")
        val conversationRequestId = UUID.randomUUID().toString().replace("-", "")
        val traceId = randomHex(32)
        val spanId = randomHex(16)
        val parentSpanId = randomHex(16)
        return buildMap {
            put("X-Conversation-ID", conversationId)
            put("X-Conversation-Request-ID", conversationRequestId)
            put("X-Conversation-Message-ID", messageId)
            put("X-Request-ID", messageId)
            put("X-Agent-Intent", "craft")
            put("X-Agent-Type", "main")
            putAll(stainlessHeaders())
            put("x-requested-with", "XMLHttpRequest")
            put("X-Agent-Purpose", "conversation")
            put("X-Agent-Runtime", "other")
            put("X-Private-Data", "false")
            put("x-codebuddy-request", "1")
            put("X-Root-Request-ID", messageId)
            put("traceparent", "00-$traceId-$spanId-01")
            put("b3", "$traceId-$spanId-1-$parentSpanId")
            put("X-B3-TraceId", traceId)
            put("X-B3-ParentSpanId", parentSpanId)
            put("X-B3-SpanId", spanId)
            put("X-B3-Sampled", "1")
            put("X-Trace-ID", traceId)
            put(
                "baggage",
                "codebuddy.session_id=$conversationId,codebuddy.conversation_request_id=$conversationRequestId"
            )
        }
    }

    private fun request(url: String, method: String, body: JSONObject?, headers: Map<String, String>): Request {
        val b = body?.toString()?.toRequestBody(JSON)
        return Request.Builder().url(url).method(method, b).apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
    }

    private data class RawResponse(val code: Int, val text: String)

    private fun execute(url: String, method: String, body: JSONObject?, headers: Map<String, String>): RawResponse {
        val resp = client.newCall(request(url, method, body, headers)).execute()
        val code = resp.code
        val text = resp.body?.string().orEmpty()
        resp.close()
        return RawResponse(code, text)
    }

    private fun unwrap(text: String): JSONObject {
        val root = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
        if (root.has("code") && root.optInt("code", -1) != 0) {
            val code = root.optInt("code", -1)
            val msg = root.optString("msg", root.optString("message", "上游请求失败"))
            throw IOException("上游返回错误 $code：$msg")
        }
        val data = root.optJSONObject("data")
        if (data != null) {
            listOf("code", "msg", "message").forEach { k ->
                if (!data.has(k) && root.has(k)) data.put(k, root.get(k))
            }
            return data
        }
        val result = root.optJSONObject("result")
        return result ?: root
    }

    private fun describeBody(text: String): String {
        val t = text.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return ""
        val msg = runCatching {
            val o = JSONObject(t)
            o.optString("msg", o.optString("message", ""))
        }.getOrDefault("")
        return if (msg.isNotBlank()) "，上游说明「${msg.take(100)}」" else "，响应「${t.take(100)}」"
    }

    data class LoginSession(val region: String, val backend: String, val domain: String, val state: String, val authUrl: String)

    data class Account(
        val accessToken: String,
        val refreshToken: String?,
        val uid: String,
        val domain: String,
        val enterpriseId: String,
        val region: String,
        val backend: String,
        val conversationId: String = UUID.randomUUID().toString(),
        val nickname: String = "",
    )

    suspend fun beginLogin(region: String): LoginSession = withContext(Dispatchers.IO) {
        val backend = if (region == "international") INTERNATIONAL_BACKEND else DOMESTIC_BACKEND
        val domain = if (region == "international") INTERNATIONAL_DOMAIN else DOMESTIC_DOMAIN
        val resp = execute(
            "$backend/v2/plugin/auth/state?platform=CLI",
            "POST", JSONObject(), noAuthHeaders(domain)
        )
        if (resp.code !in 200..299) {
            throw Exception("WorkBuddy 登录请求失败 (HTTP ${resp.code}): ${resp.text.take(160)}")
        }
        val data = unwrap(resp.text)
        val state = data.optString("state", "")
        val url = data.optString("authUrl", "").ifEmpty { data.optString("auth_url", "") }
        if (state.isBlank() || url.isBlank()) {
            throw Exception("WorkBuddy 登录接口未返回 state/authUrl: ${resp.text.take(160)}")
        }
        LoginSession(region, backend, domain, state, url)
    }

    suspend fun pollToken(session: LoginSession): Account? = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(session.state, "UTF-8")
        val noAuth = noAuthHeaders(session.domain)
        val tokenResp = execute(
            "${session.backend}/v2/plugin/auth/token?state=$encoded", "GET", null, noAuth
        )
        if (tokenResp.code !in 200..299) return@withContext null
        val token = try { unwrap(tokenResp.text) } catch (_: Exception) { return@withContext null }
        val access = token.optString("accessToken", "").ifEmpty { token.optString("access_token", "") }
        if (access.isBlank()) return@withContext null
        val domain = token.optString("domain", "").ifBlank { session.domain }
        val entId = token.optString("enterpriseId", "")

        val h = noAuth.toMutableMap().apply {
            put("Authorization", "Bearer $access")
            put("X-Domain", domain)
            if (entId.isNotBlank()) {
                put("X-Enterprise-Id", entId)
                put("X-Tenant-Id", entId)
            }
        }
        val profileResp = execute(
            "${session.backend}/v2/plugin/login/account?state=$encoded", "GET", null, h
        )
        val profile = if (profileResp.code in 200..299) {
            runCatching { unwrap(profileResp.text) }.getOrDefault(JSONObject())
        } else JSONObject()
        val uid = profile.optString("uid", "").ifEmpty { token.optString("uid", "") }
        Account(
            accessToken = access,
            refreshToken = token.optString("refreshToken", "").ifEmpty { token.optString("refresh_token", "") }.ifEmpty { null },
            uid = uid,
            domain = domain,
            enterpriseId = entId.ifEmpty { profile.optString("enterpriseId", "") },
            region = session.region,
            backend = session.backend,
            nickname = profile.optString("nickname", "").ifEmpty { profile.optString("username", "") },
        )
    }

    suspend fun refreshAccessToken(account: Account): Account? = withContext(Dispatchers.IO) {
        val h = authHeaders(account.accessToken, account.domain, account.enterpriseId, account.uid)
        val resp = execute(
            "${account.backend}/v2/plugin/auth/token/refresh", "POST", JSONObject(), h
        )
        if (resp.code !in 200..299) return@withContext null
        val data = runCatching { unwrap(resp.text) }.getOrNull() ?: return@withContext null
        val access = data.optString("accessToken", "").ifEmpty { data.optString("access_token", "") }
        if (access.isBlank()) return@withContext null
        account.copy(
            accessToken = access,
            refreshToken = data.optString("refreshToken", "").ifEmpty { account.refreshToken ?: "" }.ifEmpty { null },
            enterpriseId = data.optString("enterpriseId", "").ifBlank { account.enterpriseId },
        )
    }

    data class ModelsResult(val models: List<WorkBuddyModel>, val error: String?, val fetchedAt: Long = System.currentTimeMillis())

    data class WorkBuddyModel(
        val id: String,
        val displayName: String,
        val contextWindow: Int? = null,
        val maxOutputTokens: Int? = null,
        val creditsPerCall: Double? = null,
        val vendor: String? = null,
        val supportsVision: Boolean = false,
        val supportsTools: Boolean = false,
        val supportsReasoning: Boolean = false,
        val onlyReasoning: Boolean = false,
        val recommended: Boolean = false,
    )

    /**
     * 模型目录只认服务端这一份：`GET /console/enterprises/personal/models`（CLI 身份）。
     * 官方桌面/CLI 自带的 product*.json 与 `/v3/config` 都会带出账号根本调不通的条目
     * （codewise-*、hy4-preview-x 之类，选中即 11102 service info not found），因此不再参与合并。
     */
    suspend fun fetchModelsDetailed(account: Account): ModelsResult = withContext(Dispatchers.IO) {
        val h = authHeaders(account.accessToken, account.domain, account.enterpriseId, account.uid)
        val hosts = linkedSetOf(
            account.backend,
            "https://" + account.domain.ifBlank { DOMESTIC_DOMAIN },
        )
        var lastError: String? = null
        var models: List<WorkBuddyModel> = emptyList()
        for (host in hosts) {
            val resp = try {
                execute(host + MODELS_PATH, "GET", null, h)
            } catch (e: Exception) {
                lastError = e.message
                continue
            }
            if (resp.code !in 200..299) {
                Log.w(TAG, "models $host$MODELS_PATH HTTP ${resp.code}: ${resp.text.take(160)}")
                lastError = "HTTP ${resp.code}" + describeBody(resp.text)
                continue
            }
            val parsed = parseModelsResponse(resp.text)
            if (parsed.models.isNotEmpty()) {
                models = parsed.models
                break
            }
            lastError = parsed.error
        }
        val international = account.backend.contains("codebuddy.ai", ignoreCase = true)
        val cleaned = models
            .map { m ->
                // 国际版 default-model 与 auto 等价，统一暴露成 auto，避免同一模型出现两次
                if (international && m.id == "default-model") m.copy(id = "auto", displayName = "Auto") else m
            }
            .filter { m -> !international || m.id in VERIFIED_AVAILABLE }
            .distinctBy { it.id }
            .distinctBy { it.displayName.trim().lowercase() }
            .sortedWith(compareBy({ if (it.id == "auto") 0 else 1 }, { it.id }))
            .let { list ->
                if (list.any { it.id == "auto" }) list
                else listOf(WorkBuddyModel(id = "auto", displayName = "Auto", supportsReasoning = true, onlyReasoning = true)) + list
            }
        ModelsResult(
            models = cleaned,
            error = if (cleaned.isEmpty()) lastError ?: "模型接口未返回数据" else null,
        )
    }

    /** 上游会把同一个模型写成 `codebuddy/xxx`、`default` 等别名，比对前先归一。 */
    private fun publicModelId(raw: String): String {
        val trimmed = raw.trim()
        val lower = trimmed.lowercase()
        val rest = when {
            lower.startsWith("codebuddy/") -> trimmed.substring("codebuddy/".length)
            lower.startsWith("codebuddy:") -> trimmed.substring("codebuddy:".length)
            else -> trimmed
        }.trim()
        val base = if (rest.isEmpty() || rest.equals("default", true) || rest.equals("codebuddy", true)) {
            "auto"
        } else rest.lowercase()
        return base.replace(Regex("-(20\\d{6}|v?\\d{1,2}-20\\d{2})$"), "")
    }

    private fun parseModelsResponse(text: String): ModelsResult {
        return try {
            val bare = runCatching { JSONArray(text) }.getOrNull()
            if (bare != null) {
                val parsed = parseModels(bare, emptySet())
                return if (parsed.isEmpty()) ModelsResult(emptyList(), "模型列表为空")
                else ModelsResult(parsed, null)
            }
            val root = runCatching { JSONObject(text) }.getOrNull()
                ?: return ModelsResult(emptyList(), "模型响应不是 JSON")
            val arr = mergeModelArrays(root)
            if (arr.length() == 0) return ModelsResult(emptyList(), "模型响应缺少 models 字段")
            val data = unwrap(text)
            val parsed = parseModels(arr, recommendedIds(arr, data))
            if (parsed.isEmpty()) ModelsResult(emptyList(), "账号下没有可用模型")
            else ModelsResult(parsed, null)
        } catch (e: Exception) {
            ModelsResult(emptyList(), e.message ?: "模型解析失败")
        }
    }

    /** 把响应里所有「像模型列表」的数组都收上来合并；只取第一个会漏掉大部分模型。 */
    private fun collectModelArrays(node: Any?, depth: Int, out: MutableList<JSONArray>) {
        if (depth > 6) return
        when (node) {
            is JSONArray -> {
                if (looksLikeModels(node)) {
                    out.add(node)
                } else {
                    for (i in 0 until node.length()) collectModelArrays(node.opt(i), depth + 1, out)
                }
            }
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) collectModelArrays(node.opt(keys.next()), depth + 1, out)
            }
        }
    }

    private fun mergeModelArrays(node: Any?): JSONArray {
        val arrays = mutableListOf<JSONArray>()
        collectModelArrays(node, 0, arrays)
        val merged = JSONArray()
        val seen = HashSet<String>()
        for (arr in arrays) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank {
                    obj.optString("modelId").ifBlank {
                        obj.optString("model").ifBlank { obj.optString("modelName").ifBlank { obj.optString("key") } }
                    }
                }.trim()
                if (id.isEmpty()) continue
                if (!seen.add(id.lowercase())) continue
                merged.put(obj)
            }
        }
        return merged
    }

    private fun looksLikeModels(arr: JSONArray): Boolean {
        if (arr.length() == 0) return false
        val first = arr.optJSONObject(0) ?: return false
        return sequenceOf("id", "modelId", "model", "modelName", "name", "key")
            .any { first.optString(it, "").isNotBlank() }
    }

    private fun recommendedIds(models: JSONArray, data: JSONObject): Set<String> {
        val out = linkedSetOf<String>()
        val agents = data.optJSONArray("agents") ?: JSONArray()
        for (i in 0 until agents.length()) {
            val agent = agents.optJSONObject(i) ?: continue
            if (!agent.optString("name").equals("cli", true)) continue
            val ids = agent.optJSONArray("models") ?: JSONArray()
            for (j in 0 until ids.length()) {
                when (val entry = ids.opt(j)) {
                    is JSONObject -> out += entry.optString("id", entry.optString("modelId"))
                    is String -> out += entry
                }
            }
        }
        data.optJSONArray("cli_recommended")?.let { arr ->
            for (j in 0 until arr.length()) arr.opt(j)?.toString()?.let(out::add)
        }
        for (i in 0 until models.length()) {
            val m = models.optJSONObject(i) ?: continue
            if (m.optBoolean("recommended", false) || m.optBoolean("cliRecommended", false)) {
                out += m.optString("id", m.optString("modelId"))
            }
        }
        out.remove("")
        return out
    }

    suspend fun fetchModels(account: Account): List<WorkBuddyModel> = fetchModelsDetailed(account).models

    private fun parseModels(models: JSONArray, recommended: Set<String>): List<WorkBuddyModel> {
        val out = mutableListOf<WorkBuddyModel>()
        for (i in 0 until models.length()) {
            val m = models.optJSONObject(i) ?: continue
            val id = sequenceOf("id", "modelId", "model", "modelName", "name", "key")
                .map { m.optString(it, "") }
                .firstOrNull { it.isNotBlank() }
                ?: continue
            if (isUnavailable(m)) continue
            if (isImageOnlyModel(m)) continue
            val name = sequenceOf("displayName", "name", "title", "label")
                .map { m.optString(it, "") }
                .firstOrNull { it.isNotBlank() } ?: id
            val reasoning = m.optJSONObject("reasoning") ?: JSONObject()
            val vision = (m.optBoolean("supportsImages", false) || m.optBoolean("supportsVision", false)) &&
                !m.optBoolean("disabledMultimodal", false)
            out += WorkBuddyModel(
                id = id,
                displayName = name,
                contextWindow = sequenceOf("maxInputTokens", "contextWindow", "contextLength", "maxContextTokens")
                    .map { m.optInt(it, 0) }
                    .firstOrNull { it > 0 },
                maxOutputTokens = sequenceOf("maxOutputTokens", "maxOutputLength")
                    .map { m.optInt(it, 0) }
                    .firstOrNull { it > 0 },
                creditsPerCall = parseCredits(m.opt("credits")),
                vendor = m.optString("vendor", "").ifBlank { null },
                supportsVision = vision,
                supportsTools = m.optBoolean("supportsToolCall", false) || m.optBoolean("supportsTools", false),
                supportsReasoning = reasoning.optBoolean("supportsReasoning", m.optBoolean("supportsReasoning", false)),
                onlyReasoning = reasoning.optBoolean("onlyReasoning", m.optBoolean("onlyReasoning", false)),
                recommended = recommended.contains(id),
            )
        }
        return out.distinctBy { it.id }
    }

    /** 布尔/字符串/数字混写的开关字段统一读法。 */
    private fun flag(raw: Any?): Boolean? = when (raw) {
        is Boolean -> raw
        is Number -> raw.toInt() != 0
        is String -> when (raw.trim().lowercase()) {
            "true", "1", "yes", "y", "on" -> true
            "false", "0", "no", "n", "off" -> false
            else -> null
        }
        else -> null
    }

    private val negativeFlags = listOf(
        "disabled", "isDisabled", "deprecated", "isDeprecated",
        "hidden", "isHidden", "deleted", "isDeleted", "offline",
    )
    private val positiveFlags = listOf(
        "enabled", "isEnabled", "available", "isAvailable",
        "visible", "isVisible", "published", "isPublished",
        "usable", "isUsable", "online", "isOnline",
    )
    private val deadStatus = setOf(
        "disabled", "offline", "deprecated", "hidden", "unavailable",
        "deleted", "coming_soon", "comingsoon", "maintenance", "retired",
    )

    /** 预览版、实验版、内部灰度这些上游没接入的条目，选了只会报 11102。 */
    private fun isExperimental(m: JSONObject, id: String): Boolean {
        val label = (id + " " + m.optString("name", "") + " " + m.optString("displayName", "")).lowercase()
        val tokens = listOf(
            "preview", "beta", "alpha", "experimental", "-exp", "exp-", "trial",
            "canary", "internal", "sandbox", "playground", "preview-", "预览", "内测",
        )
        if (tokens.any { label.contains(it) }) return true
        return id.lowercase().endsWith("-x")
    }

    /** tags 里只有 text-to-image 的模型走图像接口，聊天选它必然失败。 */
    private fun isImageOnlyModel(m: JSONObject): Boolean {
        val tags = m.optJSONArray("tags") ?: return false
        var imageTag = false
        var chatTag = false
        for (i in 0 until tags.length()) {
            val t = tags.optString(i, "").trim().lowercase()
            if (t == "text-to-image") imageTag = true
            if (t == "text" || t == "chat" || t == "text-generation" || t == "vision" ||
                t == "code" || t == "coding"
            ) chatTag = true
        }
        return imageTag && !chatTag
    }

    private fun isUnavailable(m: JSONObject): Boolean {
        if (negativeFlags.any { flag(m.opt(it)) == true }) return true
        if (positiveFlags.any { flag(m.opt(it)) == false }) return true
        val status = m.optString("status", "").ifBlank { m.optString("state", "") }
        return status.isNotBlank() && status.trim().lowercase() in deadStatus
    }

    private fun parseCredits(raw: Any?): Double? {
        if (raw == null) return null
        val token = raw.toString().trim().removePrefix("x").removePrefix("X").trim()
            .substringBefore(" ").substringBefore("credits").trim()
        return token.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    data class CreditPackage(
        val name: String,
        val total: Double,
        val remaining: Double,
        val expireAt: Long? = null,
    )

    data class Credits(
        val remaining: Double?,
        val total: Double?,
        val expireAt: Long? = null,
        val packages: List<CreditPackage> = emptyList(),
        val error: String? = null,
    )

    suspend fun fetchCredits(account: Account): Credits = withContext(Dispatchers.IO) {
        val h = mutableMapOf(
            "Content-Type" to "application/json",
            "Accept" to "application/json",
            "Authorization" to "Bearer ${account.accessToken}",
            "X-Domain" to account.domain.ifBlank { DOMESTIC_DOMAIN },
            "User-Agent" to BROWSER_UA,
            "Referer" to "https://${account.domain}/",
        ).apply {
            if (account.uid.isNotBlank()) put("X-User-Id", account.uid)
            if (account.enterpriseId.isNotBlank()) {
                put("X-Enterprise-Id", account.enterpriseId)
                put("X-Tenant-Id", account.enterpriseId)
            }
        }
        val hosts = linkedSetOf(account.backend, "https://${account.domain}")
        val probes = listOf(
            "/billing/meter/get-user-resource-summary" to JSONObject(),
            "/billing/meter/get-user-resource-paid-packages" to
                JSONObject().put("PageNumber", 1).put("PageSize", 100),
        )
        var lastError: String? = null
        for (host in hosts) {
            for ((path, body) in probes) {
                val resp = try { execute(host + path, "POST", body, h) } catch (e: Exception) {
                    lastError = e.message; continue
                }
                if (resp.code !in 200..299) { lastError = "额度接口返回 HTTP ${resp.code}" + describeBody(resp.text); continue }
                val root = try { JSONObject(resp.text) } catch (_: Exception) { continue }
                val packages = extractPackages(root)
                if (packages.length() > 0) {
                    return@withContext aggregateCredits(packages)
                }
            }
        }
        Credits(null, null, error = lastError ?: "额度接口未返回数据")
    }

    private fun extractPackages(root: JSONObject): JSONArray {
        val data = root.optJSONObject("data") ?: root
        data.optJSONArray("Packages")?.let { if (it.length() > 0) return it }
        data.optJSONObject("Response")?.optJSONObject("Data")?.optJSONArray("Packages")
            ?.let { if (it.length() > 0) return it }
        for (key in listOf("Accounts", "accounts", "packages", "PackageList")) {
            data.optJSONArray(key)?.let { if (it.length() > 0) return it }
        }
        for (key in listOf("Summary", "summary", "UserResource", "UserResourceSummary")) {
            data.optJSONObject(key)?.let { return JSONArray().put(it) }
        }
        val keys = data.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k.contains("Capacity", ignoreCase = true) || k.contains("Credit", ignoreCase = true)) {
                if (!data.isNull(k) && data.optDouble(k, Double.NaN).isFinite()) {
                    return JSONArray().put(data)
                }
            }
        }
        return JSONArray()
    }

    private fun aggregateCredits(packages: JSONArray): Credits {
        var remain = 0.0
        var total = 0.0
        var expire: Long? = null
        val list = mutableListOf<CreditPackage>()
        for (i in 0 until packages.length()) {
            val a = packages.optJSONObject(i) ?: continue
            val cycle = firstDouble(a, "CycleTotalCapacity", "CycleCapacitySize", "CycleTotalCredit")
            val r = if (cycle > 0) firstDouble(a, "CycleRemainCapacity", "CycleCapacityRemain", "CycleRemainCredit")
                    else firstDouble(a, "RemainCapacity", "CapacityRemain", "RemainCredit", "Remain")
            val t = if (cycle > 0) cycle else firstDouble(a, "TotalCapacity", "CapacitySize", "TotalCredit", "Total")
            remain += r; total += t
            val rawExpiry = listOf("ExpireTime", "PackageEndTime", "EndTime", "CycleEndTime")
                .firstNotNullOfOrNull { k -> a.opt(k)?.toString()?.toDoubleOrNull() }
            val sec = rawExpiry?.takeIf { it > 0 }?.let {
                if (it > 10_000_000_000L) (it / 1000).toLong() else it.toLong()
            }
            if (sec != null) expire = expire?.coerceAtMost(sec) ?: sec
            if (t > 0 || r > 0) {
                list += CreditPackage(
                    name = sequenceOf("PackageName", "Name", "Title", "ResourceName", "CapacityName", "Type")
                        .map { a.optString(it, "") }
                        .firstOrNull { it.isNotBlank() }
                        ?: if (cycle > 0) "周期额度" else "资源包",
                    total = t,
                    remaining = r,
                    expireAt = sec,
                )
            }
        }
        return Credits(
            remaining = if (remain != 0.0 || total != 0.0) remain else null,
            total = if (total != 0.0) total else null,
            expireAt = expire,
            packages = list,
        )
    }

    private fun firstDouble(obj: JSONObject, vararg keys: String): Double {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val v = obj.optDouble(k, Double.NaN)
            if (!v.isNaN()) return v
        }
        return 0.0
    }

    data class CheckinResult(
        val alreadyChecked: Boolean,
        val message: String,
        val gained: Double?,
        val credits: Credits?,
    )

    private data class Attempt(
        val label: String,
        val status: Int,
        val body: String,
    ) {
        val code: Int? get() = runCatching { JSONObject(body).optInt("code", -999) }.getOrNull()?.takeIf { it != -999 }
        val upstreamMsg: String get() = runCatching {
            val o = JSONObject(body)
            o.optString("msg", o.optString("message", ""))
        }.getOrDefault("")
        val oneLine: String
            get() {
                val parts = mutableListOf("$label → HTTP $status")
                code?.let { parts += "业务码 $it" }
                upstreamMsg.takeIf { it.isNotBlank() }?.let { parts += "上游说明「${it.take(90)}」" }
                if (code == null && upstreamMsg.isBlank() && body.isNotBlank()) {
                    parts += "响应片段「${body.replace(Regex("\\s+"), " ").take(90)}」"
                }
                return parts.joinToString("，")
            }
    }

    private fun detailOf(action: String, attempts: List<Attempt>, hint: String): String = buildString {
        append(action).append("没有成功。")
        if (attempts.isEmpty()) {
            append("\n没有收到任何响应（网络层就失败了）。")
        } else {
            append("\n依次尝试了 ").append(attempts.size).append(" 个接口，结果如下：")
            attempts.forEach { append("\n· ").append(it.oneLine) }
        }
        append("\n").append(hint)
    }

    private fun webHeaders(account: Account): MutableMap<String, String> = mutableMapOf(
        "Content-Type" to "application/json",
        "Accept" to "application/json",
        "Authorization" to "Bearer ${account.accessToken}",
        "X-Domain" to account.domain.ifBlank { DOMESTIC_DOMAIN },
        "User-Agent" to BROWSER_UA,
        "Origin" to "https://${account.domain}",
        "Referer" to "https://${account.domain}/",
    ).apply {
        if (account.uid.isNotBlank()) put("X-User-Id", account.uid)
        if (account.enterpriseId.isNotBlank()) {
            put("X-Enterprise-Id", account.enterpriseId)
            put("X-Tenant-Id", account.enterpriseId)
        }
    }

    suspend fun checkin(account: Account, beforeRemain: Double?): CheckinResult = withContext(Dispatchers.IO) {
        data class Probe(val label: String, val url: String, val web: Boolean, val body: JSONObject)

        val webUrl = "https://${account.domain}"
        val probes = listOf(
            Probe("插件身份 · /v2/billing/meter/daily-checkin", "${account.backend}/v2/billing/meter/daily-checkin", false, JSONObject()),
            Probe("网页身份 · /v2/billing/meter/daily-checkin", "${account.backend}/v2/billing/meter/daily-checkin", true, JSONObject()),
            Probe("网页身份 · $webUrl/billing/meter/daily-checkin", "$webUrl/billing/meter/daily-checkin", true,
                JSONObject().put("timezone", "Asia/Shanghai")),
            Probe("插件身份 · /billing/meter/daily-checkin", "${account.backend}/billing/meter/daily-checkin", false,
                JSONObject().put("timezone", "Asia/Shanghai")),
        )
        val attempts = mutableListOf<Attempt>()
        for (probe in probes) {
            val headers = if (probe.web) webHeaders(account)
            else authHeaders(account.accessToken, account.domain, account.enterpriseId, account.uid)
                .apply { put("User-Agent", BROWSER_UA) }
            val resp = try {
                execute(probe.url, "POST", probe.body, headers)
            } catch (e: Exception) {
                attempts += Attempt(probe.label, 0, e.message.orEmpty())
                continue
            }
            val root = runCatching { JSONObject(resp.text) }.getOrDefault(JSONObject())
            val msg = root.optString("msg", root.optString("message", ""))
            val already = msg.contains("已签到") || msg.contains("already", true)
            val code = if (resp.code in 200..299) root.optInt("code", 0) else -1
            if (already) {
                val after = runCatching { fetchCredits(account) }.getOrNull()
                return@withContext CheckinResult(true, "今日已签到", null, after)
            }
            if (resp.code !in 200..299 || code != 0) {
                attempts += Attempt(probe.label, resp.code, resp.text)
                continue
            }
            val after = runCatching { fetchCredits(account) }.getOrNull()
            val gained = if (beforeRemain != null && after?.remaining != null) {
                (after.remaining - beforeRemain).takeIf { it > 0 }
            } else null
            return@withContext CheckinResult(
                alreadyChecked = false,
                message = "签到成功",
                gained = gained,
                credits = after,
            )
        }
        throw IOException(
            detailOf(
                action = "每日签到",
                attempts = attempts,
                hint = "可能原因：该账号今天已经签到过（部分版本用报错表示）、登录凭证过期、账号未开通签到活动、或上游这一版换了接口形态。" +
                    "\n建议：先点「刷新数据」确认登录仍有效，再点「重新登录」换一张新凭证重试；仍然失败时，请把上面这段文字完整发给我，我按业务码和上游说明定位。",
            )
        )
    }

    suspend fun claimReward(account: Account, kind: String): Double? = withContext(Dispatchers.IO) {
        val (action, barePath) = when (kind) {
            "gift" -> "领取新手礼包" to "/billing/meter/claim-gift"
            "compensation" -> "领取活动补偿" to "/billing/meter/claim-compensation"
            else -> return@withContext null
        }
        val candidates = listOf(
            account.backend + barePath to false,
            account.backend + barePath to true,
            "https://${account.domain}$barePath" to true,
            account.backend + "/v2$barePath" to false,
        )
        val attempts = mutableListOf<Attempt>()
        for ((url, web) in candidates) {
            val headers = if (web) webHeaders(account)
            else authHeaders(account.accessToken, account.domain, account.enterpriseId, account.uid)
            val resp = try {
                execute(url, "POST", JSONObject(), headers)
            } catch (e: Exception) {
                attempts += Attempt(url, 0, e.message.orEmpty())
                continue
            }
            if (resp.code !in 200..299) {
                val a = Attempt(url, resp.code, resp.text)
                if (a.upstreamMsg.contains("已领取") || a.upstreamMsg.contains("already", true) ||
                    a.upstreamMsg.contains("已领完") || a.upstreamMsg.contains("不存在")
                ) {
                    return@withContext 0.0
                }
                attempts += a
                continue
            }
            val root = runCatching { JSONObject(resp.text) }.getOrDefault(JSONObject())
            val code = root.optInt("code", 0)
            val msg = root.optString("msg", root.optString("message", ""))
            if (code != 0 || msg.contains("已领取") || msg.contains("already", true)) {
                if (msg.contains("已领取") || msg.contains("already", true)) return@withContext 0.0
                attempts += Attempt(url, resp.code, resp.text)
                continue
            }
            val data = runCatching { unwrap(resp.text) }.getOrDefault(root)
            return@withContext firstDouble(data, "credit", "credits", "amount").takeIf { it > 0 }
        }
        throw IOException(
            detailOf(
                action = action,
                attempts = attempts,
                hint = "可能原因：这个礼包/补偿不在当前账号的发放范围内（很常见，不代表出错）、登录凭证过期、或接口改版。" +
                    "\n建议：这类福利是活动定向发放的，账号没有资格时上游会直接拒绝；先点「刷新数据」确认登录仍有效，再试一次。",
            )
        )
    }

    data class Streak(
        val current: Int,
        val longest: Int?,
        val monthDays: Int?,
        val makeupCards: Int?,
        val checkedToday: Boolean? = null,
        val lastDate: String? = null,
        val raw: String? = null,
    )

    suspend fun fetchStreak(account: Account): Streak? = withContext(Dispatchers.IO) {
        val h = authHeaders(account.accessToken, account.domain, account.enterpriseId, account.uid)
        val resp = try {
            execute("${account.backend}/activity/growth/streak", "GET", null, h)
        } catch (_: Exception) {
            return@withContext null
        }
        if (resp.code !in 200..299) return@withContext null
        val data = runCatching { unwrap(resp.text) }.getOrNull() ?: return@withContext null
        val current = sequenceOf("streak", "current_streak", "days", "continuous_days")
            .map { data.optInt(it, 0) }
            .firstOrNull { it > 0 }
        val longest = sequenceOf("longest", "max_streak", "longest_streak")
            .map { data.optInt(it, 0) }.firstOrNull { it > 0 }
        val monthDays = sequenceOf("month_days", "month_days_count", "checked_days")
            .map { data.optInt(it, 0) }.firstOrNull { it > 0 }
        val checkedToday = sequenceOf(
            "today_checked", "checked_today", "today_checked_in", "is_checked_in_today",
            "has_checked_in", "today_checkin", "checkedInToday",
        ).mapNotNull { flag(data.opt(it)) }.firstOrNull()
        val lastDate = sequenceOf(
            "last_checkin_date", "last_check_in_date", "last_sign_date",
            "last_date", "lastCheckinDate", "lastSignDate",
        ).map { data.optString(it, "") }
            .firstOrNull { it.length >= 10 && it[4] == '-' }?.take(10)
        if (current == null && longest == null && monthDays == null && checkedToday == null && lastDate == null) {
            return@withContext null
        }
        Streak(
            current = current ?: 0,
            longest = longest,
            monthDays = monthDays,
            makeupCards = data.optJSONObject("makeup_cards")?.optInt("balance", 0),
            checkedToday = checkedToday,
            lastDate = lastDate,
        )
    }

    data class DayCell(val date: String, val score: Int)

    suspend fun fetchHeatmap(account: Account): List<DayCell>? = withContext(Dispatchers.IO) {
        val h = authHeaders(account.accessToken, account.domain, account.enterpriseId, account.uid)
        val resp = try {
            execute("${account.backend}/activity/growth/heatmap", "GET", null, h)
        } catch (_: Exception) {
            return@withContext null
        }
        if (resp.code !in 200..299) return@withContext null
        val data = runCatching { unwrap(resp.text) }.getOrNull() ?: return@withContext null
        val arr = data.optJSONArray("heatmap")
            ?: data.optJSONArray("cells")
            ?: data.optJSONArray("days")
            ?: data.optJSONArray("list")
            ?: data.optJSONArray("data")
            ?: firstArray(data)
            ?: return@withContext null
        val out = mutableListOf<DayCell>()
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val date = c.optString("date", "").ifBlank { c.optString("day", "") }.take(10)
            if (date.length < 10) continue
            out += DayCell(date, c.optInt("score", c.optInt("credits", 0)))
        }
        out.sortedBy { it.date }.takeIf { it.isNotEmpty() }
    }

    private fun firstArray(obj: JSONObject): JSONArray? {
        val keys = obj.keys()
        while (keys.hasNext()) {
            obj.optJSONArray(keys.next())?.let { if (it.length() > 0) return it }
        }
        return null
    }
}
