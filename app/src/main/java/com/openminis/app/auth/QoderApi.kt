package com.openminis.app.auth

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.channelFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.text.SimpleDateFormat
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec

object QoderApi : BuiltInPlatformApi {
    override val displayName: String = "Qoder"

    override val regions: List<BuiltInRegion> = listOf(BuiltInRegion.CN, BuiltInRegion.INTL)

    private const val TAG = "QoderApi"

    private const val MAX_QUEUE_WAITS = 4

    const val WEBSITE_CN = "https://qoder.cn"
    const val WEBSITE_INTL = "https://qoder.com"
    const val OPENAPI_CN = "https://openapi.qoder.com.cn"
    const val OPENAPI_INTL = "https://openapi.qoder.sh"
    const val GATEWAY_CN = "https://gateway.qoder.com.cn/qsvr"
    const val GATEWAY_INTL = "https://api2.qoder.sh/qsvr"

    const val CLIENT_ID = "732aef47-9cf2-46a2-95fe-4cebb5d0d1fa"
    const val REDIRECT_URI = "qoder-app://"
    const val UA = "Qoder/1.1.94 (Windows; x64) node/20"
    private const val COSY_VERSION = "1.1.72"
    private const val CLIENT_VERSION = "1.1.94"
    private const val MODEL_LIST_URL = "https://api3.qoder.sh/algo/api/v2/model/list?Encode=1"

    private fun isIntl(region: String) = region == BuiltInRegion.INTL.id

    private fun authBase(region: String): String =
        if (isIntl(region)) WEBSITE_INTL else WEBSITE_CN

    private fun openApiBase(region: String): String =
        if (isIntl(region)) OPENAPI_INTL else OPENAPI_CN

    private fun gatewayBase(region: String): String =
        if (isIntl(region)) GATEWAY_INTL else GATEWAY_CN

    fun chatBase(region: String): String = gatewayBase(region) + "/model/v1"

    val DEFAULT_CHAT_BASE: String = GATEWAY_CN + "/model/v1"

    fun siteOf(account: BuiltInAccount): String =
        if (isIntl(account.region)) "qoder.com" else "qoder.cn"

    private const val COSY_PUBLIC_KEY =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDA8iMH5c02LilrsERw9t6Pv5Nc" +
            "4k6Pz1EaDicBMpdpxKduSZu5OANqUq8er4GM95omAGIOPOh+Nx0spthYA2BqGz+l" +
            "6HRkPJ7S236FZz73In/KVuLnwI8JJ2CbuJap8kvheCCZpmAWpb/cPx/3Vr/J6I17" +
            "XcW+ML9FoCI6AOvOzwIDAQAB"

    private val MODELS_ALIAS = mapOf(
        "qwen3.8-flash" to "qwen-flash",
        "qwen3.7-plus" to "qmodel",
        "kimi-k2.7-code" to "kmodel",
        "deepseek-v4-pro" to "dmodel",
        "minimax-m2.5" to "mmodel",
    )

    /**
     * The catalog endpoints are the only source of model metadata, and they fail in ways that
     * have nothing to do with the account: the COSY signature changes, the gateway moves, a
     * captcha-gated endpoint answers 403. When both catalogs are down the account page used to
     * show zero models, so a perfectly valid Qoder login looked broken and no model could be
     * selected at all.
     *
     * These five are the aliases the chat endpoint already understands. Metadata stays
     * conservative (no invented context windows); `tools = true` because the agent loop always
     * sends tools and a text-only entry would silently get none.
     */
    private val FALLBACK_MODELS = listOf(
        BuiltInModel("qwen3.8-flash", "Qwen3.8 Flash", vendor = "Qwen", tools = true),
        BuiltInModel("qwen3.7-plus", "Qwen3.7 Plus", vendor = "Qwen", tools = true),
        BuiltInModel("kimi-k2.7-code", "Kimi K2.7 Code", vendor = "Moonshot", tools = true, reasoning = true),
        BuiltInModel("deepseek-v4-pro", "DeepSeek V4 Pro", vendor = "DeepSeek", tools = true, reasoning = true),
        BuiltInModel("minimax-m2.5", "MiniMax M2.5", vendor = "MiniMax", tools = true),
    )

    internal fun fallbackModels(): List<BuiltInModel> = FALLBACK_MODELS

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun md5Hex(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun randomAscii(n: Int): String {
        val alphabet = ('a'..'z') + ('A'..'Z') + ('0'..'9') + listOf('-', '.', '_', '~')
        val rnd = SecureRandom()
        return (1..n).map { alphabet[rnd.nextInt(alphabet.size)] }.joinToString("")
    }

    private fun challengeFor(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
        return Base64.encodeToString(digest, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
    }

    private fun execute(url: String, method: String, body: String?, headers: Map<String, String>): Pair<Int, String> {
        val rb = Request.Builder().url(url)
        headers.forEach { (k, v) -> rb.header(k, v) }
        if (method == "POST") rb.post(okhttp3.RequestBody.create(null, body ?: "{}"))
        else rb.get()
        client.newCall(rb.build()).execute().use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }

    override suspend fun beginLogin(region: String): BuiltInLoginStart = withContext(Dispatchers.IO) {
        val verifier = randomAscii(64)
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val machineId = UUID.randomUUID().toString()
        val url = authBase(region) + "/device/selectAccounts?" + listOf(
            "challenge" to challengeFor(verifier),
            "challenge_method" to "S256",
            "nonce" to nonce,
            "machine_id" to machineId,
            "client_id" to CLIENT_ID,
            "redirect_uri" to REDIRECT_URI,
        ).joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }
        BuiltInLoginStart(
            authUrl = url,
            session = BuiltInAccount(
                platform = "qoder",
                accessToken = "",
                refreshToken = null,
                uid = "",
                region = if (region == BuiltInRegion.INTL.id) BuiltInRegion.INTL.id else BuiltInRegion.CN.id,
                extra = mapOf("verifier" to verifier, "nonce" to nonce, "machineId" to machineId),
            ),
        )
    }

    @Volatile
    var lastPollNote: String? = null
        private set

    override val pollNote: String? get() = lastPollNote

    override suspend fun pollLogin(state: BuiltInAccount): BuiltInAccount? = withContext(Dispatchers.IO) {
        val nonce = state.extra["nonce"].orEmpty()
        val verifier = state.extra["verifier"].orEmpty()
        if (nonce.isBlank() || verifier.isBlank()) {
            lastPollNote = "登录会话缺少 nonce/verifier，请重新发起登录"
            return@withContext null
        }
        val url = openApiBase(state.region) + "/api/v1/deviceToken/poll?" + listOf(
            "nonce" to nonce, "verifier" to verifier, "challenge_method" to "S256",
        ).joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }
        val (code, text) = try {
            execute(url, "GET", null, mapOf("User-Agent" to UA, "Accept" to "application/json"))
        } catch (e: Exception) {
            lastPollNote = "轮询请求失败：${e.message}"
            Log.w(TAG, "poll error: ${e.message}")
            return@withContext null
        }
        if (code == 404) {
            lastPollNote = "等待浏览器完成授权（HTTP 404 = 官方约定的 pending）"
            return@withContext null
        }
        if (code == 401) {
            lastPollNote = "等待浏览器完成授权（HTTP 401）"
            return@withContext null
        }
        if (code !in 200..299) {
            lastPollNote = "授权接口返回 HTTP $code" + upstreamSnippet(text)
            return@withContext null
        }
        val root = runCatching { JSONObject(text) }.getOrNull() ?: run {
            lastPollNote = "授权接口返回的不是 JSON"
            return@withContext null
        }
        val data = root.optJSONObject("data") ?: root
        val token0 = data.optString("token", "")
            .ifEmpty { data.optString("access_token", "") }
            .ifEmpty { data.optString("accessToken", "") }
        if (token0.isBlank()) {
            lastPollNote = "等待浏览器完成授权"
            return@withContext null
        }
        lastPollNote = null
        val user = data.optJSONObject("user") ?: JSONObject()
        BuiltInAccount(
            platform = "qoder",
            accessToken = token0,
            refreshToken = data.optString("refresh_token", "")
                .ifEmpty { data.optString("refreshToken", "") }.ifEmpty { null },
            uid = user.optString("uid", "").ifEmpty { data.optString("uid", "") },
            nickname = user.optString("name", "")
                .ifEmpty { user.optString("nickname", "") }
                .ifEmpty { user.optString("email", "") },
            expiresAt = parseEpoch(data.opt("expires_at") ?: data.opt("expiresAt")),
            region = state.region,
            extra = mapOf("machineId" to state.extra["machineId"].orEmpty()),
        )
    }

    override suspend fun refresh(account: BuiltInAccount): BuiltInAccount? = withContext(Dispatchers.IO) {
        val rt = account.refreshToken ?: return@withContext null
        val body = JSONObject().put("refresh_token", rt)
        lastPollNote = null
        val (code, text) = try {
            execute(
                openApiBase(account.region) + "/api/v1/deviceToken/refresh", "POST", body.toString(),
                mapOf("Content-Type" to "application/json", "User-Agent" to UA),
            )
        } catch (e: Exception) {
            lastPollNote = "刷新令牌请求失败：${e.message}"
            return@withContext null
        }
        if (code !in 200..299) return@withContext null
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return@withContext null
        val data = root.optJSONObject("data") ?: root
        val token = data.optString("token", "")
            .ifEmpty { data.optString("access_token", "") }
            .ifEmpty { data.optString("accessToken", "") }
        if (token.isBlank()) return@withContext null
        account.copy(
            accessToken = token,
            refreshToken = data.optString("refresh_token", "")
                .ifEmpty { data.optString("refreshToken", "") }.ifEmpty { account.refreshToken },
            expiresAt = parseEpoch(data.opt("expires_at") ?: data.opt("expiresAt")),
        )
    }

    private fun parseEpoch(raw: Any?): Long {
        val s = raw?.toString() ?: return 0L
        val v = s.toDoubleOrNull() ?: return 0L
        return if (v > 10_000_000_000L) v.toLong() else (v * 1000).toLong()
    }

    private fun cosyHeaders(url: String, uid: String, token: String, machineId: String): Map<String, String> {
        val aes = randomAscii(16).toByteArray()
        val identity = JSONObject()
            .put("uid", uid)
            .put("security_oauth_token", token)
            .put("name", "")
            .put("aid", "")
            .put("email", "")
            .toString()
        val aesCipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        aesCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aes, "AES"), IvParameterSpec(aes))
        val info = b64(aesCipher.doFinal(identity.toByteArray()))

        val pub = KeyFactory.getInstance("RSA").generatePublic(
            X509EncodedKeySpec(Base64.decode(COSY_PUBLIC_KEY, Base64.DEFAULT))
        )
        val rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        rsa.init(Cipher.ENCRYPT_MODE, pub)
        val cosyKey = b64(rsa.doFinal(aes))

        val ts = (System.currentTimeMillis() / 1000).toString()
        val payload = JSONObject()
            .put("version", "v1")
            .put("requestId", UUID.randomUUID().toString())
            .put("info", info)
            .put("cosyVersion", COSY_VERSION)
            .put("ideVersion", "")
            .toString()
        val payloadB64 = b64(payload.toByteArray())

        val path = url.toHttpUrlPath().removePrefix("/algo")
        val body = ""
        val sig = md5Hex(listOf(payloadB64, cosyKey, ts, body, path).joinToString("\n"))
        val mid = machineId.ifBlank { UUID.randomUUID().toString() }
        return mapOf(
            "Authorization" to "Bearer COSY.$payloadB64.$sig",
            "Cosy-Key" to cosyKey,
            "Cosy-User" to uid,
            "Cosy-Date" to ts,
            "Cosy-Version" to COSY_VERSION,
            "Cosy-Machineid" to mid,
            "Cosy-Machinetoken" to mid,
            "Cosy-Machinetype" to "5",
            "Cosy-Machineos" to "x86_64_windows",
            "Cosy-Clienttype" to "5",
            "Cosy-Clientip" to "127.0.0.1",
            "Cosy-Bodyhash" to md5Hex(body),
            "Cosy-Bodylength" to "0",
            "Cosy-Sigpath" to path,
            "Cosy-Data-Policy" to "disagree",
            "Cosy-Organization-Id" to "",
            "Cosy-Organization-Tags" to "",
            "Login-Version" to "v2",
            "X-Request-Id" to UUID.randomUUID().toString(),
            "Accept" to "application/json",
            "User-Agent" to UA,
        )
    }

    private fun String.toHttpUrlPath(): String =
        runCatching { java.net.URL(this).path }.getOrDefault("/")

    override suspend fun fetchModels(account: BuiltInAccount): BuiltInModels = withContext(Dispatchers.IO) {
        val fromV2 = fetchModelsV2(account)
        if (fromV2.models.isNotEmpty()) return@withContext fromV2
        val fromV3 = fetchModelsV3(account)
        if (fromV3.models.isNotEmpty()) {
            return@withContext BuiltInModels(
                fromV3.models,
                fromV2.error?.let { "全量目录暂不可用，以下为精简目录。\n$it" },
            )
        }
        // Both catalogs are down. Keep the account usable instead of showing an empty list:
        // the five aliases below are exactly what chatStream knows how to route, and the
        // error text says why the official metadata is missing.
        val why = listOfNotNull(fromV2.error, fromV3.error).joinToString("\n")
        BuiltInModels(
            FALLBACK_MODELS,
            "官方模型目录不可用，已改用内置的 5 个常用模型（仍可直接对话）。\n$why",
        )
    }

    private fun fetchModelsV2(account: BuiltInAccount): BuiltInModels {
        val candidates = if (isIntl(account.region)) listOf(
            "https://api3.qoder.sh/algo/api/v2/model/list?Encode=1",
            "https://gateway.qoder.com.cn/algo/api/v2/model/list?Encode=1",
        ) else listOf(
            "https://gateway.qoder.com.cn/algo/api/v2/model/list?Encode=1",
            "https://api3.qoder.sh/algo/api/v2/model/list?Encode=1",
        )
        var lastErr: String? = null
        for (url in candidates) {
            val r = fetchModelsV2From(url, account)
            if (r.models.isNotEmpty()) return r
            lastErr = r.error
        }
        return BuiltInModels(emptyList(), lastErr ?: "全量模型目录不可用")
    }

    private fun resolveUid(account: BuiltInAccount): String {
        account.uid.ifBlank { account.extra["uid"].orEmpty() }.takeIf { it.isNotBlank() }?.let { return it }
        val url = openApiBase(account.region) + "/api/v1/userinfo"
        val (code, text) = try {
            execute(url, "GET", null, mapOf(
                "Authorization" to "Bearer ${account.accessToken}",
                "Accept" to "application/json", "User-Agent" to UA,
            ))
        } catch (e: Exception) { return "" }
        if (code !in 200..299) return ""
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return ""
        val d = root.optJSONObject("data") ?: root
        return d.optString("id", "")
            .ifEmpty { d.optString("uid", "") }
            .ifEmpty { d.optString("user_id", "") }
    }

    private fun fetchModelsV2From(url: String, account: BuiltInAccount): BuiltInModels {
        val uid = resolveUid(account)
        if (uid.isBlank()) {
            return BuiltInModels(emptyList(), "全量模型目录需要账号 uid，但用户信息接口没有返回（令牌或站点可能不匹配）")
        }
        val mid = account.extra["machineId"].orEmpty().ifBlank { UUID.randomUUID().toString() }
        val headers = cosyHeaders(url, uid, account.accessToken, mid).toMutableMap()
        headers["User-Agent"] = UA
        val (code, text) = try {
            execute(url, "GET", null, headers)
        } catch (e: Exception) {
            return BuiltInModels(emptyList(), "全量模型目录请求失败：${e.message}")
        }
        if (code !in 200..299) {
            return BuiltInModels(
                emptyList(),
                "全量模型目录返回 HTTP $code" + upstreamSnippet(text) +
                    "\n可能原因：账号 uid 缺失、令牌与站点不匹配，或官方签名协议更新。",
            )
        }
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return BuiltInModels(emptyList(), "全量模型目录响应不是 JSON")
        val arr = root.optJSONArray("chat")
            ?: root.optJSONArray("qcode")
            ?: root.optJSONArray("models")
            ?: return BuiltInModels(emptyList(), "全量模型目录响应缺少 chat 字段" + upstreamSnippet(text))
        val out = parseModelArray(arr)
        return BuiltInModels(out.distinctBy { it.id }, if (out.isEmpty()) "全量目录里没有启用的模型" else null)
    }

    private fun fetchModelsV3(account: BuiltInAccount): BuiltInModels {
        val headers = mapOf(
            "Authorization" to "Bearer ${account.accessToken}",
            "Accept" to "application/json",
            "User-Agent" to UA,
            "Cosy-ClientType" to "13",
            "Cosy-Version" to CLIENT_VERSION,
            "X-Request-Id" to UUID.randomUUID().toString(),
        )
        val urls = listOf(
            gatewayBase(account.region) + "/api/v3/model/list?categories=qcode",
            gatewayBase(account.region) + "/api/v3/model/list",
        )
        var best = emptyList<BuiltInModel>()
        var lastErr: String? = null
        for (url in urls) {
            val (code, text) = try {
                execute(url, "GET", null, headers)
            } catch (e: Exception) {
                lastErr = "精简模型目录请求失败：${e.message}"
                continue
            }
            if (code !in 200..299) {
                lastErr = "模型目录返回 HTTP $code" + upstreamSnippet(text) +
                    "\n可能原因：令牌与所选站点不匹配，或官方客户端协议更新。"
                continue
            }
            val root = runCatching { JSONObject(text) }.getOrNull() ?: continue
            val arr = root.optJSONArray("qcode")
                ?: root.optJSONArray("chat")
                ?: root.optJSONArray("models") ?: continue
            val parsed = parseModelArray(arr).distinctBy { it.id }
            if (parsed.size > best.size) best = parsed
        }
        return if (best.isNotEmpty()) BuiltInModels(best)
        else BuiltInModels(emptyList(), lastErr ?: "模型目录没有可用模型")
    }

    private fun parseModelArray(arr: org.json.JSONArray): List<BuiltInModel> {
        val out = mutableListOf<BuiltInModel>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            if (m.optBoolean("enable", true) == false) continue
            val key = m.optString("key", "").ifEmpty { m.optString("id", "") }
            if (key.isBlank()) continue
            var ctx = m.optInt("default_context_window", 0)
            m.optJSONObject("context_config")?.let { cc ->
                val keys = cc.keys()
                while (keys.hasNext()) {
                    val w = cc.optJSONObject(keys.next())?.optInt("token_count", 0) ?: 0
                    if (w > ctx) ctx = w
                }
            }
            if (ctx <= 0) ctx = m.optInt("max_input_tokens", 0)
            val pf = m.optDouble("price_factor", Double.NaN)
            val vision = m.optBoolean("is_vl", false) || m.optBoolean("support_image", false) ||
                m.optBoolean("supports_vision", false)
            val reasoning = m.optBoolean("is_reasoning", false) || m.optBoolean("support_reasoning", false)
            out += BuiltInModel(
                id = key,
                name = m.optString("display_name", "").ifEmpty { key },
                vendor = m.optString("vendor", "").ifEmpty { m.optString("provider", "").ifEmpty { null } },
                contextWindow = ctx.takeIf { it > 0 },
                maxOutputTokens = m.optInt("max_output_tokens", 0).takeIf { it > 0 },
                vision = vision,
                reasoning = reasoning,
                free = pf == 0.0,
                priceFactor = pf.takeIf { it.isFinite() && pf != 0.0 },
                recommended = m.optBoolean("is_recommended", false) || m.optBoolean("recommended", false),
                tools = m.optBoolean("is_tool", false) || m.optBoolean("support_tools", false) ||
                    m.optBoolean("tool_call", false),
                onlyReasoning = m.optBoolean("only_reasoning", false),
                reasoningLevels = if (reasoning) listOf("low", "medium", "high", "xhigh", "max") else emptyList(),
            )
        }
        return out
    }

    private fun upstreamSnippet(text: String): String {
        val t = text.trim().replace(Regex("\\s+"), " ")
        if (t.isBlank()) return ""
        val msg = runCatching {
            val o = JSONObject(t)
            o.optString("msg", o.optString("message", ""))
        }.getOrDefault("")
        return if (msg.isNotBlank()) "，上游说明「${msg.take(100)}」" else "，响应「${t.take(100)}」"
    }

    override suspend fun fetchQuota(account: BuiltInAccount): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val open = openApiBase(account.region)
        val auth = mapOf("Authorization" to "Bearer ${account.accessToken}", "User-Agent" to UA, "Accept" to "application/json")
        val rows = mutableListOf<Pair<String, String>>()
        rows += "站点" to siteOf(account)

        runCatching { execute("$open/api/v2/user/plan", "GET", null, auth) }.getOrNull()?.let { (code, text) ->
            if (code in 200..299) {
                val d = runCatching { JSONObject(text).optJSONObject("data") ?: JSONObject(text) }.getOrNull()
                if (d != null) {
                    sequenceOf("plan_tier_name", "plan_name", "name", "plan", "tier")
                        .map { d.optString(it, "") }.firstOrNull { it.isNotBlank() }
                        ?.let { rows += "套餐" to prettyValue("plan", it) }
                    d.opt("expiresAt")?.let { rows += "到期" to prettyDate(it.toString()) }
                    d.opt("is_paid_plan")?.let { rows += "付费类型" to if (it == true || "$it" == "true") "付费订阅" else "免费版" }
                    val dk = d.keys()
                    while (dk.hasNext()) {
                        val k = dk.next()
                        val label = quotaLabel(k) ?: continue
                        val v = d.opt(k)
                        val value = when (v) {
                            is Number -> trimNum(v.toDouble())
                            is Boolean -> if (v) "是" else "否"
                            is String -> if (v.isNotBlank()) prettyValue(k, v) else null
                            else -> null
                        }
                        if (value != null) rows += label to value
                        if (rows.size >= 9) break
                    }
                }
            }
        }

        var sumRemain: Double? = null
        var sumTotal: Double? = null
        var sumUsed: Double? = null
        var pct: Double? = null
        fun nameOf(k: String) = k.lowercase().replace("_", "")

        fun collect(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = node.opt(k)
                        val n = (v as? Number)?.toDouble()
                        if (n != null && n.isFinite() && n >= 0) {
                            when (nameOf(k)) {
                                "total", "totalquota", "quotatotal", "totalcredits", "totalcredit",
                                "monthlyquota", "allocation", "granted" ->
                                    sumTotal = (sumTotal ?: 0.0) + n
                                "remaining", "remain", "remainingquota", "quotaremaining", "left",
                                "leftquota", "balance", "available", "availablequota" ->
                                    sumRemain = (sumRemain ?: 0.0) + n
                                "used", "usedquota", "quotaused", "consumed", "usage", "usedcredits",
                                "usedcredit", "spent" ->
                                    sumUsed = (sumUsed ?: 0.0) + n
                                "totalusagepercentage", "usagepercentage", "usedpercentage",
                                "usedpercent", "usedrate", "percent" ->
                                    pct = n
                            }
                        }
                        collect(v)
                    }
                }
                is JSONArray -> for (i in 0 until node.length()) collect(node.opt(i))
            }
        }
        for (u in listOf("$open/api/v2/quota/usage", "$open/sash/api/v2/me/usage",
                         "$open/api/v2/user/quota", "$open/sash/api/v2/me/quota")) {
            runCatching { execute(u, "GET", null, auth) }.getOrNull()?.let { (code, text) ->
                if (code in 200..299) {
                    val parsed = runCatching { JSONObject(text) }.getOrNull() ?: return@let
                    collect(parsed.opt("data") ?: parsed)
                }
            }
            if (sumRemain != null && sumTotal != null && (sumUsed != null || pct != null)) break
        }
        // 只拿到“已用比例”时，用总量换算已用
        if (sumUsed == null && pct != null && sumTotal != null && sumTotal!! > 0) {
            sumUsed = sumTotal!! * pct!! / 100.0
        }
        if (sumUsed == null && sumRemain != null && sumTotal != null) {
            sumUsed = (sumTotal!! - sumRemain!!).coerceAtLeast(0.0)
        }
        if (sumRemain == null && sumTotal != null && sumUsed != null) {
            sumRemain = (sumTotal!! - sumUsed!!).coerceAtLeast(0.0)
        }
        if (sumTotal != null && sumTotal!! > 0) {
            rows += "剩余额度" to trimNum(sumRemain ?: 0.0)
            rows += "总额度" to trimNum(sumTotal!!)
            if (sumUsed != null) rows += "已用额度" to trimNum(sumUsed!!)
            val usedPct = pct ?: sumUsed?.let { (it / sumTotal!! * 100.0).coerceIn(0.0, 100.0) }
            if (usedPct != null) {
                rows += "已用占比" to trimNum(usedPct)
                rows += "剩余占比" to trimNum((100.0 - usedPct).coerceIn(0.0, 100.0))
            }
        }
        rows.distinctBy { it.first }
    }

    private fun prettyValue(key: String, raw: String): String = when {
        key.equals("userType", true) || key.equals("user_type", true) -> when (raw) {
            "personal_professional_trial" -> "个人专业版（试用）"
            "personal_professional" -> "个人专业版"
            "personal_free", "free" -> "免费版"
            "team", "enterprise" -> "团队/企业版"
            else -> raw.replace("_", " ").replace(Regex("\\b\\w"), { it.value.uppercase() })
        }
        key.equals("plan", true) || key.contains("tier", true) -> when {
            raw.equals("Pro Trial", true) -> "专业试用版（Pro Trial）"
            raw.equals("Pro", true) -> "专业版（Pro）"
            raw.equals("Free", true) -> "免费版（Free）"
            else -> raw
        }
        else -> if (raw.length > 28) raw.take(26) + "…" else raw
    }

    private fun quotaLabel(key: String): String? = when (key) {
        "plan_tier_name", "plan_name", "name", "plan", "tier" -> null
        "is_paid_plan" -> null
        "expiresAt", "expire_at", "expires_at", "end_time" -> null
        "expire_time" -> "到期"
        "usage_type", "usageType" -> "计费方式"
        "credits" -> "积分类别"
        "total_usage_percentage", "usage_percentage", "totalUsagePercentage" -> "已用占比"
        "remaining", "remain", "quota_remaining" -> "剩余额度"
        "total", "quota_total" -> "总额度"
        "used", "quota_used" -> "已用额度"
        "user_id", "uid", "userId" -> null
        "user_type", "userType" -> "账号类型"
        "machine_id", "device_id" -> null
        else -> if (key.length <= 24 && !key.contains("token", true) &&
            !key.contains("id", true)) key else null
    }

    private fun prettyDate(raw: String): String {
        val v = raw.toDoubleOrNull() ?: return raw
        val ms = if (v > 100_000_000_000.0) v.toLong() else (v * 1000).toLong()
        if (ms <= 0) return raw
        return runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
        }.getOrDefault(raw)
    }

    private fun trimNum(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else String.format("%.2f", v).trimEnd('0').trimEnd('.')

    fun chatEndpoint(region: String): String = chatBase(region) + "/chat/completions"

    fun upstreamModelId(id: String): String = MODELS_ALIAS[id] ?: id


    private const val COSY_CUSTOM_ALPHABET =
        "_doRTgHZBKcGVjlvpC,@aFSx#DPuNJme&i*MzLOEn)sUrthbf%Y^w.(kIQyXqWA!"
    private const val COSY_STD_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val COSY_CUSTOM_PAD = '$'

    internal fun cosyEncode(plaintext: ByteArray): String {
        val std = Base64.encodeToString(plaintext, Base64.NO_WRAP)
        val n = std.length
        val a = n / 3
        val rearranged = std.substring(n - a) + std.substring(a, n - a) + std.substring(0, a)
        val out = StringBuilder(rearranged.length)
        for (ch in rearranged) {
            val idx = COSY_STD_ALPHABET.indexOf(ch)
            out.append(when {
                ch == '=' -> COSY_CUSTOM_PAD
                idx >= 0 -> COSY_CUSTOM_ALPHABET[idx]
                else -> ch
            })
        }
        return out.toString()
    }


    private const val COSY_APPCODE = "cosy"
    private const val COSY_SECRET_B64 = "d2FyLCB3YXIgbmV2ZXIgY2hhbmdlcw=="
    private const val CHAT_COSY_VERSION = "0.1.43"

    private data class QoderJobToken(
        val id: String,
        val name: String,
        val securityOauthToken: String,
        val refreshToken: String,
        val userType: String,
        val expireTime: Long,
    )

    private data class CosyFingerprint(
        val machineId: String, val machineType: String, val machineToken: String,
    )

    private fun deriveFingerprint(seed: String): CosyFingerprint = CosyFingerprint(
        machineId = md5Hex("machine:$seed"),
        machineType = md5Hex("machinetype:$seed").take(18),
        machineToken = sha512B64Url("machinetoken:$seed").take(43),
    )

    private fun sha512B64Url(s: String): String =
        Base64.encodeToString(MessageDigest.getInstance("SHA-512").digest(s.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)

    private fun signLegacy(date: String): String =
        md5Hex("$COSY_APPCODE&$COSY_SECRET_B64&$date")

    private fun rfc1123Now(): String {
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("GMT")
        return fmt.format(Date())
    }

    private fun jobTokenBody(credential: String): String {
        val isRefresh = credential.startsWith("drt-")
        val inner = JSONObject()
            .put("personalToken", if (isRefresh) "" else credential)
            .put("securityOauthToken", "")
            .put("refreshToken", if (isRefresh) credential else "")
            .put("needRefresh", isRefresh)
            .put("authInfo", JSONObject())
        val outer = JSONObject().put("payload", inner.toString()).put("encodeVersion", "1")
        return cosyEncode(outer.toString().toByteArray(Charsets.UTF_8))
    }

    private val jobTokenCache = java.util.concurrent.ConcurrentHashMap<String, QoderJobToken>()

    private fun exchangeJobToken(account: BuiltInAccount): QoderJobToken? {
        val deviceToken = account.accessToken.orEmpty()
        if (deviceToken.isBlank()) return null
        jobTokenCache[deviceToken]?.let { cached ->
            if (cached.expireTime <= 0 || cached.expireTime > System.currentTimeMillis() + 60_000) return cached
        }
        val url = openApiBase(account.region) + "/api/v1/me/jobToken"
        val clientIds = listOf(CLIENT_ID, "e883ade2-e6e3-4d6d-adf7-f92ceff5fdcb").distinct()
        for (cid in clientIds) {
            val headers = mapOf(
                "Authorization" to "Bearer $deviceToken",
                "Content-Type" to "application/json",
                "Accept" to "application/json",
                "Accept-Encoding" to "identity",
                "User-Agent" to UA,
                "cosy-clienttype" to "10",
            )
            val (code, text) = execute(url, "POST", JSONObject().put("clientId", cid).toString(), headers)
            if (code != 200) continue
            val root = runCatching { JSONObject(text) }.getOrNull() ?: continue
            val tok = root.optString("token", "")
                .ifEmpty { root.optString("device_token", "") }
                .ifEmpty { root.optString("access_token", "") }
            if (tok.isBlank()) continue
            val jt = QoderJobToken(
                id = "",
                name = "",
                securityOauthToken = tok,
                refreshToken = root.optString("refresh_token", "").ifEmpty { root.optString("refreshToken", "") },
                userType = "",
                expireTime = parseEpoch(root.opt("expire_time") ?: root.opt("expires_at") ?: root.opt("expireTime")),
            )
            jobTokenCache[deviceToken] = jt
            return jt
        }
        return null
    }

    /**
     * Board 12: the old `chatToken()` silently fell back to the device token
     * when the job-token exchange failed, so "login succeeded but the model
     * is unavailable" had no diagnostic signal. The token value stays out of
     * every log; only the source label is emitted.
     */
    internal fun chatTokenWithSource(account: BuiltInAccount): Pair<String, String> {
        val deviceToken = account.accessToken.orEmpty()
        val jt = runCatching { exchangeJobToken(account) }.getOrNull()
        val job = jt?.securityOauthToken?.takeIf { it.isNotBlank() }
        return when {
            job != null -> job to "job_token"
            deviceToken.isNotBlank() -> deviceToken to "device_token_fallback"
            else -> "" to "missing"
        }
    }

    private fun chatToken(account: BuiltInAccount): String =
        chatTokenWithSource(account).first

    internal data class QoderChatMessage(val role: String, val text: String, val images: List<String> = emptyList())

    internal data class QoderChatDelta(
        val role: String = "",
        val content: String = "",
        val reasoning: String = "",
        val toolCalls: JSONArray? = null,
        val inputTokens: Int = 0,
        val outputTokens: Int = 0,
        val cachedTokens: Int? = null,
        val finishReason: String = "",
    )

    internal class QoderChatException(message: String, val businessCode: String? = null) : Exception(message)

    /**
     * The upstream answers 403 with `code 10605` and `isQueued: true` while a model slot is busy.
     * That is a wait, not a failure: retrying after `retryAfterSeconds` normally succeeds, whereas
     * the old code surfaced it as "上游信封错误 HTTP 403" with 300 characters of escaped JSON.
     */
    internal class QoderQueuedException(message: String, val retryAfterMs: Long) : Exception(message)

    private val QUEUE_RETRY_KEYS = listOf(
        "retryAfterSeconds", "retryAfterSec", "retry_after_seconds", "retry_after", "retryAfter",
        "waitSeconds", "queueWaitSeconds",
    )

    /**
     * Upstream nests the real error inside `message` as an escaped JSON string, sometimes twice
     * (`{"code":"403","message":"{\"code\":\"10605\",...}"}`). Peel it until only words remain,
     * otherwise every log line and every UI banner is unreadable.
     */
    internal fun readableUpstream(raw: String, max: Int = 240): String {
        var text = raw.trim()
        repeat(3) {
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: return@repeat
            val next = obj.optString("message", "")
                .ifBlank { obj.optString("body", "") }
                .ifBlank { obj.optJSONObject("error")?.optString("message", "").orEmpty() }
                .ifBlank { obj.optString("error_description", "") }
            if (next.isBlank() || next == text) return@repeat
            text = next
        }
        return text.take(max)
    }

    /** Milliseconds to wait when the payload is a queue notice; null when it is a real error. */
    internal fun queueDelayMs(raw: String, defaultMs: Long = 5_000L): Long? {
        // The notice is nested up to three levels deep: {"code":"403","message":"{\"code\":\"10605\",
        // \"message\":\"{\\\"isQueued\\\":true,\\\"retryAfterSeconds\\\":3}"}"}. Collect every
        // level first, then look for the flag and the delay across all of them.
        val chain = ArrayList<JSONObject>(4)
        var node: JSONObject? = runCatching { JSONObject(raw) }.getOrNull()
        while (chain.size < 4) {
            val current = node ?: break
            chain.add(current)
            // The stream envelope puts the payload in `body`; a plain API error uses `message`.
            val message = current.optString("message", "").ifBlank { current.optString("body", "") }
            node = if (message.trimStart().startsWith("{")) {
                runCatching { JSONObject(message) }.getOrNull()
            } else {
                null
            }
        }
        val queued = chain.any {
            it.optBoolean("isQueued", false) ||
                it.optInt("isQueued", 0) == 1 ||
                it.optString("code", "").contains("10605") ||
                it.optString("errorCode", "").contains("10605")
        }
        if (!queued) return null
        val seconds = chain.asSequence()
            .flatMap { level -> QUEUE_RETRY_KEYS.asSequence().map { level.optDouble(it, 0.0) } }
            .firstOrNull { it > 0.0 }
        val ms = if (seconds != null) (seconds * 1000).toLong() else defaultMs
        return ms.coerceIn(500L, 60_000L)
    }

    private fun chatPath(): String =
        "/algo/api/v2/service/pro/sse/agent_chat_generation?FetchKeys=llm_model_result&AgentId=agent_common&Encode=1"

    private fun randId(): String = UUID.randomUUID().toString()

    private fun chatHeaders(url: String, encodedBody: String, token: String,
                            uid: String, machineId: String, modelKey: String,
                            nickname: String): Map<String, String> {
        val aes = randomAscii(16).toByteArray()
        val identity = JSONObject()
            .put("uid", uid)
            .put("aid", "")
            .put("name", nickname)
            .put("email", "")
            .put("security_oauth_token", token)
            .toString()
        val aesCipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        aesCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aes, "AES"), IvParameterSpec(aes))
        val info = b64(aesCipher.doFinal(identity.toByteArray(Charsets.UTF_8)))
        val pub = KeyFactory.getInstance("RSA").generatePublic(
            X509EncodedKeySpec(Base64.decode(COSY_PUBLIC_KEY, Base64.DEFAULT)))
        val rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        rsa.init(Cipher.ENCRYPT_MODE, pub)
        val cosyKey = b64(rsa.doFinal(aes))
        val ts = (System.currentTimeMillis() / 1000).toString()
        val payload = JSONObject()
            .put("version", "v1")
            .put("requestId", randId())
            .put("info", info)
            .put("cosyVersion", COSY_VERSION)
            .put("ideVersion", "")
            .toString()
        val payloadB64 = b64(payload.toByteArray(Charsets.UTF_8))
        val path = java.net.URL(url).path.removePrefix("/algo")
        val sig = md5Hex(listOf(payloadB64, cosyKey, ts, encodedBody, path).joinToString("\n"))
        val mid = machineId.ifBlank { randId() }
        return mapOf(
            "Authorization" to "Bearer COSY.$payloadB64.$sig",
            "Cosy-Key" to cosyKey,
            "Cosy-User" to uid,
            "Cosy-Date" to ts,
            "Cosy-Version" to COSY_VERSION,
            "Cosy-Machineid" to mid,
            "Cosy-Machinetoken" to mid,
            "Cosy-Machinetype" to "5",
            "Cosy-Clienttype" to "10",
            "Cosy-Clientip" to "127.0.0.1",
            "Cosy-Scene" to "app",
            "Cosy-Business-Product" to "app",
            "Cosy-Business-Type" to "agent",
            "Cosy-Bodyhash" to md5Hex(encodedBody),
            "Cosy-Bodylength" to encodedBody.length.toString(),
            "Cosy-Sigpath" to path,
            "Cosy-Data-Policy" to "disagree",
            "Cosy-Organization-Id" to "",
            "Cosy-Organization-Tags" to "",
            "Login-Version" to "v2",
            "X-Request-Id" to randId(),
            "X-Model-Key" to modelKey,
            "X-Model-Source" to "system",
            "Cache-Control" to "no-cache",
            "Accept" to "text/event-stream",
            "Accept-Encoding" to "identity",
            "Content-Type" to "application/json",
            "User-Agent" to UA,
        )
    }

    private fun buildChatBody(
        modelKey: String,
        messages: List<QoderChatMessage>,
        stream: Boolean,
        tools: JSONArray? = null,
        systemText: String? = null,
        enableThinking: Boolean = false,
        reasoningEffort: String? = null,
        maxTokens: Int = 32_000,
        temperature: Double? = null,
        displayName: String = modelKey,
        vision: Boolean = false,
        reasoning: Boolean = false,
        contextWindow: Int? = null,
    ): String {
        val sysText = buildString {
            append("You are a Qoder agent. Use the instructions below and the tools available to you to assist the user.")
            if (!systemText.isNullOrBlank()) {
                append("\n\n")
                append(systemText)
            }
        }
        fun textBlock(t: String) = JSONObject().put("type", "text").put("text", t)
        val sysBlock = textBlock(sysText)

        fun contentArray(m: QoderChatMessage): JSONArray {
            val arr = JSONArray()
            for (url in m.images) {
                arr.put(JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", url)))
            }
            if (m.text.isNotBlank()) arr.put(textBlock(m.text))
            return arr
        }

        val qoderMsgs = JSONArray()
        qoderMsgs.put(JSONObject().put("role", "system").put("content", JSONArray().put(sysBlock)))
        for (m in messages) {
            if (m.role == "system" || m.role == "developer") continue
            if (m.role != "user" && m.role != "assistant") continue
            val content = contentArray(m)
            if (content.length() == 0) continue
            qoderMsgs.put(JSONObject().put("role", m.role).put("content", content))
        }

        val prompt = messages.lastOrNull { it.role == "user" }?.text.orEmpty()
        val req = randId()
        val taskId = randId()
        val seedMsg = messages.firstOrNull { it.role == "user" }?.text.orEmpty()
        val sessionId = "s-" + md5Hex(seedMsg).take(32)
        val modelConfigObj = JSONObject()
            .put("key", modelKey)
            .put("display_name", displayName)
            .put("model", "")
            .put("format", "openai")
            .put("is_vl", vision)
            .put("is_reasoning", reasoning)
            .put("api_key", "")
            .put("url", "")
            .put("source", "system")
            .put("max_input_tokens", contextWindow ?: 200_000)
        return JSONObject()
            .put("request_id", req)
            .put("request_set_id", taskId)
            .put("chat_record_id", req)
            .put("session_id", sessionId)
            .put("parameters", JSONObject()
                .put("enable_thinking", enableThinking)
                .put("max_tokens", maxTokens.coerceIn(1, 64_000))
                .apply {
                    // 官方 /effort 支持 low/medium/high/xhigh/max
                    if (enableThinking && !reasoningEffort.isNullOrBlank()) {
                        put("reasoning_effort", reasoningEffort)
                    }
                    if (temperature != null) put("temperature", temperature)
                })
            .put("business", JSONObject()
                .put("product", "app")
                .put("version", COSY_VERSION)
                .put("type", "agent")
                .put("id", taskId)
                .put("name", prompt.take(30).ifEmpty { "hi" })
                .put("begin_at", System.currentTimeMillis())
                .put("stage", "start")
                .put("model_key", modelKey))
            .put("agent_id", "agent_common")
            .put("task_id", "common")
            .put("session_type", "app")
            .put("model_config", modelConfigObj)
            .put("system", JSONArray().put(sysBlock))
            .put("messages", qoderMsgs)
            .put("stream", stream)
            .apply {
                if (tools != null && tools.length() > 0) put("tools", tools)
            }
            .toString()
    }

    internal fun parseChatDelta(payload: String): QoderChatDelta? {
        val wrapper = runCatching { JSONObject(payload) }.getOrNull() ?: return null
        // Normally the SSE frame is an envelope: {"statusCodeValue":200,"body":"{...}"}.
        // Some gateway revisions stream the OpenAI payload directly; treat it as the body
        // instead of dropping every token on the floor and reporting an empty turn.
        val plain = wrapper.has("choices") || wrapper.has("usage") || wrapper.has("error")
        val scv = if (plain) 200 else wrapper.optInt("statusCodeValue", 200)
        if (scv != 200) {
            val detail = wrapper.optString("body", payload)
            queueDelayMs(detail)?.let {
                throw QoderQueuedException("上游排队中，等待 ${it / 1000}s 后自动重试", it)
            }
            throw QoderChatException("上游信封错误 HTTP $scv: ${readableUpstream(detail)}")
        }
        val inner: JSONObject = if (plain) {
            wrapper
        } else {
            val innerStr = wrapper.optString("body", "")
            if (innerStr.isBlank()) return null
            runCatching { JSONObject(innerStr) }.getOrNull() ?: return null
        }
        val code = inner.optString("code", "")
        if (code.isNotBlank() && code != "0") {
            queueDelayMs(inner.toString())?.let {
                throw QoderQueuedException("上游排队中，等待 ${it / 1000}s 后自动重试", it)
            }
            throw QoderChatException("上游业务错误 code=$code: ${readableUpstream(inner.toString())}", code)
        }
        val usage = inner.optJSONObject("usage")
        val inTok = usage?.optInt("prompt_tokens", 0) ?: 0
        val outTok = usage?.optInt("completion_tokens", 0) ?: 0
        val cached = usage?.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens", -1)
        val cachedV = if (cached != null && cached >= 0) cached else null
        val choices = inner.optJSONArray("choices") ?: return if (inTok > 0 || outTok > 0)
            QoderChatDelta(inputTokens = inTok, outputTokens = outTok, cachedTokens = cachedV) else null
        for (i in 0 until choices.length()) {
            val choice = choices.optJSONObject(i) ?: continue
            val finish = choice.optString("finish_reason", "")
            val d = choice.optJSONObject("delta")
            if (d == null) {
                if (finish.isNotBlank()) return QoderChatDelta(finishReason = finish)
                continue
            }
            val role = d.optString("role", "")
            val content = d.optString("content", "")
            val reasoning = d.optString("reasoning_content", "")
            val tools = d.optJSONArray("tool_calls")?.takeIf { it.length() > 0 }
            if (role.isNotBlank() || content.isNotBlank() || reasoning.isNotBlank() ||
                tools != null || finish.isNotBlank()
            ) {
                return QoderChatDelta(role, content, reasoning, tools, inTok, outTok, cachedV, finish)
            }
        }
        return null
    }

    internal fun chatStream(account: BuiltInAccount, modelKey: String,
                            messages: List<QoderChatMessage>,
                            tools: JSONArray? = null,
                            systemText: String? = null,
                            enableThinking: Boolean = false,
                            reasoningEffort: String? = null,
                            maxTokens: Int = 32_000,
                            temperature: Double? = null,
                            displayName: String = modelKey,
                            vision: Boolean = false,
                            reasoning: Boolean = false,
                            contextWindow: Int? = null): Flow<QoderChatDelta> = channelFlow {
        val uid = resolveUid(account)
        if (uid.isBlank()) throw QoderChatException("无法获取账号 uid，无法进行对话")
        val (token, tokenSource) = withContext(Dispatchers.IO) { chatTokenWithSource(account) }
        Log.i(TAG, "{\"event\":\"qoder-chat-token\",\"source\":\"$tokenSource\"}")
        if (token.isBlank()) throw QoderChatException("账号缺少对话凭据，请重新登录 Qoder")
        val mid = account.extra["machineId"].orEmpty().ifBlank { randId() }
        val gateway = gatewayBase(account.region).removeSuffix("/qsvr")
        val url = gateway + chatPath()
        val body = buildChatBody(
            modelKey, messages, stream = true,
            tools = tools, systemText = systemText, enableThinking = enableThinking,
            reasoningEffort = reasoningEffort,
            maxTokens = maxTokens,
            temperature = temperature,
            displayName = displayName,
            vision = vision,
            reasoning = reasoning,
            contextWindow = contextWindow,
        )
        val encoded = cosyEncode(body.toByteArray(Charsets.UTF_8))
        val headers = chatHeaders(url, encoded, token, uid, mid, modelKey, account.nickname.orEmpty())
        val rb = Request.Builder().url(url)
        headers.forEach { (k, v) -> rb.header(k, v) }
        rb.post(encoded.toRequestBody("application/json".toMediaType()))
        // A 403 with code 10605 is the upstream queue, not a broken account: wait and resend.
        // Without this the user sees a wall of escaped JSON for something that clears in seconds.
        var queueWaits = 0
        var emitted = false
        while (true) {
            emitted = false
            try {
                com.openminis.app.network.SessionGuard.acquire("qoder")
                client.newCall(rb.build()).execute().use { resp ->
                    if (resp.code != 200) {
                        val err = resp.body?.string().orEmpty()
                        com.openminis.app.network.SessionGuard.observe("qoder", resp.code, err)
                        queueDelayMs(err)?.let { throw QoderQueuedException("上游排队中（HTTP ${resp.code}）", it) }
                        val code = runCatching { JSONObject(err).optString("code", "") }.getOrNull().orEmpty()
                        throw QoderChatException(
                            "聊天请求失败 HTTP ${resp.code}: ${readableUpstream(err)}",
                            code.ifBlank { null },
                        )
                    }
                    val reader = resp.body?.byteStream()?.bufferedReader(Charsets.UTF_8)
                        ?: throw QoderChatException("聊天响应没有 body")
                    reader.useLines { lines ->
                        for (line in lines) {
                            val trimmed = line.trim()
                            if (!trimmed.startsWith("data:")) continue
                            val data = trimmed.removePrefix("data:").trim()
                            if (data.isEmpty() || data == "[DONE]") continue
                            parseChatDelta(data)?.let { send(it); emitted = true }
                        }
                    }
                }
                return@channelFlow
            } catch (queued: QoderQueuedException) {
                // Retry only while nothing has been streamed: replaying mid-answer would duplicate text.
                if (emitted || queueWaits >= MAX_QUEUE_WAITS) {
                    throw QoderChatException(
                        "上游一直在排队（已等待 $queueWaits 次）。稍后重试，或换一个模型。",
                        "10605",
                    )
                }
                queueWaits++
                delay(queued.retryAfterMs)
            }
        }
    }

    override val supportsCheckin: Boolean = true

    private fun dailyBase(region: String): String = openApiBase(region)

    private fun campaignHeaders(account: BuiltInAccount, post: Boolean = false): Map<String, String> {
        val h = mutableMapOf(
            "authorization" to "Bearer ${account.accessToken}",
            "accept" to "application/json",
            "accept-language" to "zh-CN",
            "cosy-clienttype" to "10",
            "clienttype" to "10",
            "user-agent" to UA,
            "X-Request-Id" to UUID.randomUUID().toString(),
            "origin" to if (isIntl(account.region)) WEBSITE_INTL else WEBSITE_CN,
            "referer" to ((if (isIntl(account.region)) WEBSITE_INTL else WEBSITE_CN) + "/"),
        )
        if (post) h["content-type"] = "application/json"
        return h
    }

    private data class QoderCampaign(
        val id: String,
        val claimable: Boolean,
        val claimed: Boolean,
        val points: Int,
    )

    private val DAILY_ACTIONS = setOf(
        "", "CLAIM_BENEFIT", "CLAIMBENEFIT", "SIGN_IN", "SIGNIN", "CHECK_IN", "CHECKIN",
        "DAILY_CHECK_IN", "DAILY_CHECKIN", "DAILY_SIGN_IN", "DAILY_SIGNIN", "DAILY_BENEFIT",
        "DAILY_REWARD", "LOGIN", "LOGIN_REWARD",
    )

    /** 把秒/毫秒/ISO 三种时间写法统一成毫秒；0 表示没有。 */
    private fun timeMs(node: JSONObject, vararg keys: String): Long {
        for (k in keys) {
            if (!node.has(k)) continue
            val v = node.opt(k)
            val n = when (v) {
                is Number -> v.toLong()
                is String -> v.toDoubleOrNull()?.toLong()
                    ?: runCatching {
                        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
                            .apply { timeZone = TimeZone.getTimeZone("UTC") }
                            .parse(v.replace("Z", ""))?.time
                    }.getOrNull()
                else -> null
            } ?: continue
            if (n <= 0) continue
            return if (n < 100_000_000_000L) n * 1000 else n
        }
        return 0
    }

    private fun parseCampaignList(text: String): List<QoderCampaign> {
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: runCatching { JSONArray(text) }.getOrNull()
            ?: return emptyList()
        val now = System.currentTimeMillis()
        val out = LinkedHashMap<String, QoderCampaign>()

        fun pointsOf(c: JSONObject): Int =
            c.optJSONObject("benefit")?.optInt("amount", 0)
                ?: c.optJSONObject("reward")?.optInt("amount", 0)
                ?: c.optInt("points", 0)

        fun visit(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val keys = node.keys()
                    while (keys.hasNext()) visit(node.opt(keys.next()))
                    val id = sequenceOf("campaignId", "campaign_id", "id", "activityId", "activity_id")
                        .map { node.optString(it, "") }.firstOrNull { it.isNotBlank() }
                    val status = sequenceOf("claimStatus", "claim_status", "status", "state")
                        .map { node.optString(it, "") }.firstOrNull { it.isNotBlank() } ?: ""
                    val action = sequenceOf("actionType", "action_type", "campaignType", "type")
                        .map { node.optString(it, "") }.firstOrNull { it.isNotBlank() } ?: ""
                    val hasBenefit = node.has("benefit") || node.has("reward") || node.has("points")
                    if (id == null || !hasBenefit) return
                    if (action.uppercase() !in DAILY_ACTIONS) return
                    val start = timeMs(node, "startAt", "start_at", "startTime", "start_time")
                    val end = timeMs(node, "endAt", "end_at", "endTime", "end_time")
                    if (start in 1L until now) return
                    if (end in 1L until now) return
                    val st = status.uppercase()
                    var claimable = st in setOf("CLAIMABLE", "AVAILABLE", "CAN_CLAIM", "UNCLAIMED",
                        "PENDING", "NOT_CLAIMED", "INIT", "0")
                    var claimed = st in setOf("CLAIMED", "CLAIMED_TODAY", "RECEIVED", "DONE",
                        "FINISHED", "ALREADY_CLAIMED", "1")
                    // 有些版本不给状态字符串，只给布尔
                    if (!claimable && !claimed) {
                        val b = when {
                            node.has("claimed") -> node.optBoolean("claimed", false)
                            node.has("isClaimed") -> node.optBoolean("isClaimed", false)
                            node.has("is_claimed") -> node.optBoolean("is_claimed", false)
                            else -> null
                        }
                        if (b == true) claimed = true else if (b == false) claimable = true
                    }
                    if (!claimable && !claimed) return
                    out[id] = QoderCampaign(id, claimable, claimed, pointsOf(node))
                }
                is JSONArray -> for (i in 0 until node.length()) visit(node.opt(i))
            }
        }
        visit(root)
        return out.values.toList()
    }

    private fun buildCheckin(campaigns: List<QoderCampaign>): BuiltInCheckin {
        val canClaim = campaigns.any { it.claimable }
        val claimed = campaigns.any { it.claimed }
        val claimedToday = claimed && !canClaim
        val points = campaigns.firstOrNull { it.claimable }?.points
            ?: campaigns.firstOrNull { it.claimed }?.points
            ?: 0
        val today = CheckinWeek.isoOf()
        val week = CheckinWeek.build(
            claimedDates = if (claimedToday) setOf(today) else emptySet(),
            todayIso = today,
            canClaimToday = canClaim,
            points = if (claimedToday || canClaim) mapOf(today to points) else emptyMap(),
        )
        val message = when {
            canClaim -> "今日可领取 +$points"
            claimedToday -> "今日已签到 +$points"
            else -> "暂无签到活动"
        }
        return BuiltInCheckin(
            days = emptyList(),
            streak = 0,
            canClaim = canClaim,
            claimedToday = claimedToday,
            message = message,
            week = week,
            pointsToday = if (claimedToday || canClaim) points else 0,
        )
    }

    /** 主接口解析不到活动时，再试几个等价地址；返回第一个有内容的。 */
    private fun fetchCampaignsWithFallback(account: BuiltInAccount): Triple<Int, String, String> {
        val urls = listOf(
            "/sash/api/v1/me/campaigns?clientType=10&forceRefresh=true",
            "/sash/api/v1/me/campaigns?clientType=10",
            "/sash/api/v1/me/campaigns?forceRefresh=true",
            "/sash/api/v1/me/campaigns",
            "/sash/api/v1/campaigns/me?clientType=10",
        ).map { dailyBase(account.region) + it }
        var lastCode = -1
        var lastText = ""
        for (u in urls) {
            val (c, t) = try {
                execute(u, "GET", null, campaignHeaders(account))
            } catch (e: Exception) {
                -1 to (e.message ?: "网络错误")
            }
            lastCode = c
            lastText = t
            if (c == 401 || c == 403) return Triple(c, t, u)
            if (c in 200..299 && parseCampaignList(t).isNotEmpty()) return Triple(c, t, u)
        }
        return Triple(lastCode, lastText, urls.last())
    }

    private fun nowHour(): Int = runCatching {
        val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        cal.get(java.util.Calendar.HOUR_OF_DAY)
    }.getOrDefault(12)

    override suspend fun fetchCheckin(account: BuiltInAccount): BuiltInCheckin = withContext(Dispatchers.IO) {
        val (code, text, lastUrl) = fetchCampaignsWithFallback(account)
        if (code == -1) return@withContext BuiltInCheckin(error = text)
        if (code == 401 || code == 403) {
            return@withContext BuiltInCheckin(
                error = "签到活动返回 HTTP $code" + upstreamSnippet(text) +
                    if (isIntl(account.region)) "\n国际版签到需要官方客户端的设备风控身份（UMID），本应用无法生成。" else "",
            )
        }
        if (code !in 200..299) {
            return@withContext BuiltInCheckin(
                error = "签到活动返回 HTTP $code（$lastUrl）" + upstreamSnippet(text),
            )
        }
        val campaigns = parseCampaignList(text)
        val base = buildCheckin(campaigns)
        if (campaigns.isNotEmpty()) return@withContext base
        // 解析为空：把上游到底返回了什么摊开，别让用户只看到“没有活动”
        val head = text.trim().replace(Regex("\\s+"), " ").take(160)
        val hint = if (nowHour() < 10) "官方 10:00 发放，现在还没到点"
                   else "10:00 已过，接口没给出可领取活动（可能已领完，或活动字段变了）"
        return@withContext base.copy(message = "$hint\nHTTP 200，返回：${if (head.isBlank()) "（空）" else head}")
    }

    override suspend fun claimCheckin(account: BuiltInAccount): BuiltInCheckin = withContext(Dispatchers.IO) {
        val (code, text, lastUrl) = fetchCampaignsWithFallback(account)
        if (code == -1) return@withContext BuiltInCheckin(error = text)
        if (code !in 200..299) {
            return@withContext BuiltInCheckin(
                error = "签到活动返回 HTTP $code（$lastUrl）" + upstreamSnippet(text),
            )
        }
        val campaigns = parseCampaignList(text)
        val claimable = campaigns.filter { it.claimable }
        if (claimable.isEmpty()) {
            val head = text.trim().replace(Regex("\\s+"), " ").take(160)
            val msg = when {
                campaigns.any { it.claimed } -> "今日已签到，无需重复领取"
                nowHour() < 10 -> "还没到 10:00，官方这一轮还没发"
                else -> "10:00 已过，但接口没给出可领取活动；HTTP 200 返回：${if (head.isBlank()) "（空）" else head}"
            }
            return@withContext buildCheckin(campaigns).copy(message = msg)
        }
        var gained = 0
        var already = false
        var lastErr: String? = null
        for (c in claimable) {
            val (cc, ct) = try {
                execute(
                    dailyBase(account.region) + "/sash/api/v1/me/campaigns/${c.id}/claim?clientType=10",
                    "POST", "{}", campaignHeaders(account, post = true),
                )
            } catch (e: Exception) {
                lastErr = e.message
                continue
            }
            val replayed = runCatching { JSONObject(ct) }.getOrNull()?.let { o ->
                o.optBoolean("replayed", false) ||
                    o.optString("result", "") == "ALREADY_CLAIMED" ||
                    o.optString("status", "") == "CLAIMED" ||
                    (o.optJSONObject("data")?.optString("status", "") == "CLAIMED")
            } ?: false
            when {
                cc == 409 || replayed -> already = true
                cc in 200..299 -> gained += c.points
                else -> lastErr = "HTTP $cc" + upstreamSnippet(ct)
            }
        }
        val base = buildCheckin(campaigns)
        base.copy(
            streak = maxOf(1, base.streak),
            canClaim = false, claimedToday = true,
            message = when {
                gained > 0 -> "签到成功，+${gained} 积分"
                already -> "今日已签到（活动已领取）"
                else -> "签到未完成：${lastErr ?: "未知原因"}"
            },
        )
    }

    internal fun errorOf(e: Exception): IOException = IOException(e.message ?: "Qoder 请求失败")
}
