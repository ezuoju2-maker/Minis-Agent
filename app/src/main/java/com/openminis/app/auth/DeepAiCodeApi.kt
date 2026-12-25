package com.openminis.app.auth

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * DeepAI Code（deepai.org 的编码平台）。
 *
 * 协议与 `magpie-deepaicode` 0.2.9 / `dsh-deepai-freemodel` 的开源实现保持一致：
 *  - 登录：浏览器打开 `<origin>/deepai_code/desktop_auth/?state=&port=`，回调
 *    `http://127.0.0.1:<port>/auth-callback?code=...`，再 `POST /deepai_code/desktop_auth/exchange/`
 *    换回 `api_key`（账号名 username / 是否 Pro）。
 *  - 鉴权：`Api-Key` 请求头（不是 Authorization）。
 *  - 车道：`X-DeepAI-Code-Theos`（当前 "4"，按 [LANE_PROBE_SEQUENCE] 探测）。
 *  - 机器指纹：`X-DeepAI-Code-Machine` = sha256(小写原始设备标识)，每日免费 Theos 按它分配。
 *  - 实例号：`X-DeepAI-Code-Instance` = 32 位随机 hex（与桌面端一致，每次安装一个）。
 *  - 聊天：`/deepai_code/chat/completions`（OpenAI 兼容，SSE；思维链在 `reasoning` 字段）。
 *  - 每日签到 / 额度：`GET /deepai_code/theos`（`balance`/`granted` 是字符串，`refresh_at` 是 ISO）。
 *  - 无效 Key 会 302 跳登录页 → 所有请求都禁止跟随重定向。
 */
object DeepAiCodeApi : BuiltInPlatformApi {
    override val displayName: String = "DeepAI Code"
    override val supportsCheckin: Boolean = true

    /** 单一全球站，没有地区切换。 */
    override val regions: List<BuiltInRegion> = listOf(BuiltInRegion(BuiltInRegion.DEFAULT, "全球站"))

    private const val TAG = "DeepAiCodeApi"

    const val ORIGIN = "https://api.deepai.org"
    const val DIRECT_BASE = "$ORIGIN/deepai_code"
    const val CHAT_BASE = DIRECT_BASE

    /** 插件自己的 UA（上游 WAF 会拦 `user-agent: node`，所有直连请求显式带这个）。 */
    const val USER_AGENT = "magpie-deepaicode/0.2.9"

    const val DEFAULT_LANE = "4"
    val LANE_PROBE_SEQUENCE = listOf("4", "5", "6", "8", "12", "3", "2")

    const val HEADER_KEY = "Api-Key"
    const val HEADER_LANE = "X-DeepAI-Code-Theos"
    const val HEADER_INSTANCE = "X-DeepAI-Code-Instance"
    const val HEADER_MACHINE = "X-DeepAI-Code-Machine"
    const val HEADER_AFFINITY = "X-Session-Affinity"

    /** 请求体整形时补写的最简 system（上游校验「请求必须像桌面端发出的」）。 */
    const val SHAPE_SYSTEM_MESSAGE = "You are a coding agent."

    private const val EXCHANGE_PATH = "/desktop_auth/exchange/"
    private const val THEOS_PATH = "/theos"
    private const val MODELS_PATH = "/models"

    private const val PREFS_IDENTITY = "deepai_identity"
    private const val PREFS_CHECKIN = "deepai_checkin"

    @Volatile
    private var appContext: Context? = null

    fun bind(context: Context) {
        appContext = context.applicationContext
    }

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()
    }

    private data class Resp(val code: Int, val text: String)

    // ------------------------------------------------------------------ identity

    private fun randomHex(bytes: Int): String {
        val b = ByteArray(bytes)
        SecureRandom().nextBytes(b)
        return b.joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { String.format(Locale.US, "%02x", it) }

    /** sha256(小写原始设备标识)。Android 上用 ANDROID_ID 作为稳定的设备标识。 */
    @SuppressLint("HardwareIds")
    fun machineFingerprint(context: Context): String {
        val raw = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().trim().ifBlank { "minis-agent" }
        return sha256Hex(raw.lowercase(Locale.US))
    }

    /** 每次安装一个 32 位 hex 实例号（同桌面端 DEEPAI_LANE_HEADERS 的生成方式）。 */
    fun instanceId(context: Context): String {
        val sp = context.getSharedPreferences(PREFS_IDENTITY, Context.MODE_PRIVATE)
        sp.getString("instance", null)?.takeIf { it.length == 32 }?.let { return it }
        val fresh = randomHex(16)
        sp.edit().putString("instance", fresh).apply()
        return fresh
    }

    private fun identityOf(account: BuiltInAccount): Triple<String, String, String> {
        val ctx = appContext
        val machine = account.extra["machine"]?.takeIf { it.isNotBlank() }
            ?: ctx?.let { machineFingerprint(it) } ?: sha256Hex("minis-agent")
        val instance = account.extra["instance"]?.takeIf { it.isNotBlank() }
            ?: ctx?.let { instanceId(it) } ?: randomHex(16)
        val lane = account.extra["lane"]?.takeIf { it.isNotBlank() } ?: DEFAULT_LANE
        return Triple(machine, instance, lane)
    }

    fun authHeaders(key: String, machine: String, instance: String, lane: String): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "application/json"
        if (key.isNotBlank()) headers[HEADER_KEY] = key
        headers[HEADER_LANE] = lane.ifBlank { DEFAULT_LANE }
        if (instance.isNotBlank()) headers[HEADER_INSTANCE] = instance
        if (machine.isNotBlank()) headers[HEADER_MACHINE] = machine
        return headers
    }

    // ------------------------------------------------------------------ http

    private fun call(
        url: String,
        key: String = "",
        machine: String = "",
        instance: String = "",
        lane: String = DEFAULT_LANE,
        postJson: JSONObject? = null,
    ): Resp {
        val builder = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        for ((k, v) in authHeaders(key, machine, instance, lane)) builder.header(k, v)
        if (postJson != null) {
            builder.header("Content-Type", "application/json")
            builder.post(postJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else {
            builder.get()
        }
        http.newCall(builder.build()).execute().use { r ->
            return Resp(r.code, r.body?.string().orEmpty())
        }
    }

    private fun snippet(text: String, max: Int = 240): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= max) flat else flat.take(max) + "…"
    }

    private fun errorCodeOf(text: String): String {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return ""
        val err = root.opt("error")
        return when (err) {
            is JSONObject -> err.optString("code", "") + " " + err.optString("message", "")
            is String -> err
            else -> root.optString("code", "") + " " + root.optString("message", "")
        }.trim()
    }

    private fun describeFailure(stage: String, resp: Resp): String {
        val detail = errorCodeOf(resp.text).ifBlank { snippet(resp.text) }
        return when {
            resp.code == 401 -> "${stage}失败：API Key 无效或已失效（HTTP 401）"
            resp.code == 302 || resp.code == 303 -> "${stage}失败：登录已失效（HTTP ${resp.code} 跳转到登录页，请重新登录）"
            resp.code == 426 -> "${stage}失败：车道版本不受支持（HTTP 426，$detail）"
            resp.code == 403 && resp.text.contains("check-in", ignoreCase = true) ->
                "${stage}失败：今天的签到重启次数超限，明天自动恢复（聊天不受影响）"
            resp.code == 403 && resp.text.contains("social_login", ignoreCase = true) ->
                "${stage}失败：该账号不是 Google / Apple 登录的账号（上游要求社交登录）"
            resp.code == 403 -> "${stage}失败：HTTP 403 $detail"
            else -> "${stage}失败：HTTP ${resp.code}" + if (detail.isNotBlank()) " $detail" else ""
        }
    }

    // ------------------------------------------------------------------ login

    private class PendingLogin(val state: String, val createdAt: Long = System.currentTimeMillis()) {
        var server: OAuthCallbackServer? = null
        @Volatile var code: String? = null
        @Volatile var error: String? = null
        @Volatile var timestamp: Long = 0L
    }

    @Volatile
    private var pending: PendingLogin? = null

    private fun cancelPending() {
        val p = pending ?: return
        pending = null
        runCatching { p.server?.stop() }
    }

    private fun pickFreePort(): Int = runCatching {
        ServerSocket(0).use { it.localPort }
    }.getOrDefault(53682)

    override suspend fun beginLogin(region: String): BuiltInLoginStart = withContext(Dispatchers.IO) {
        cancelPending()
        val state = randomHex(16)
        val port = pickFreePort()
        val holder = PendingLogin(state)
        val server = OAuthCallbackServer(
            port = port,
            fallbackPorts = emptyList(),
            onError = { err ->
                if (pending === holder) {
                    holder.error = err.description?.takeIf { it.isNotBlank() } ?: err.error
                }
            },
            onCode = { code, cbState ->
                if (pending === holder && (cbState.isNullOrBlank() || cbState == state)) {
                    holder.code = code
                    holder.timestamp = System.currentTimeMillis()
                }
            },
        )
        holder.server = server
        pending = holder
        server.start()
        // 等监听起来（本地回环绑定通常 <100ms）。绑不上时退回 port=0 的桌面端兜底：
        // 此时仍可把浏览器地址栏里的 code 粘贴进「授权码」入口。
        var waited = 0
        while (waited < 1500 && server.boundPort == port) {
            if (isListening(port)) break
            Thread.sleep(40)
            waited += 40
        }
        val bound = if (isListening(port)) port else pickFreePort()
        val authUrl = "$ORIGIN/deepai_code/desktop_auth/?state=$state&port=$bound"
        Log.i(TAG, "beginLogin stateLength=${state.length} port=$bound")
        BuiltInLoginStart(
            authUrl = authUrl,
            userCode = null,
            session = BuiltInAccount(
                platform = "deepai",
                accessToken = "",
                refreshToken = null,
                uid = "",
                region = BuiltInRegion.DEFAULT,
                extra = mapOf("state" to state, "port" to "$port"),
            ),
        )
    }

    private fun isListening(port: Int): Boolean = runCatching {
        java.net.Socket().use { s ->
            s.connect(java.net.InetSocketAddress("127.0.0.1", port), 120)
            true
        }
    }.getOrDefault(false)

    override suspend fun pollLogin(state: BuiltInAccount): BuiltInAccount? = withContext(Dispatchers.IO) {
        val p = pending ?: return@withContext null
        if (state.extra["state"]?.isNotBlank() == true && state.extra["state"] != p.state) return@withContext null
        p.error?.let { err ->
            cancelPending()
            throw IllegalStateException("浏览器授权失败：$err")
        }
        val code = p.code ?: return@withContext null
        cancelPending()
        completeLogin(code)
    }

    private fun completeLogin(code: String): BuiltInAccount {
        val exchange = call(
            "$DIRECT_BASE$EXCHANGE_PATH",
            postJson = JSONObject().put("code", code.trim()),
        )
        if (exchange.code !in 200..299) throw IllegalStateException(describeFailure("换取 API Key", exchange))
        val root = runCatching { JSONObject(exchange.text) }.getOrNull()
            ?: throw IllegalStateException("换取 API Key 失败：响应不是 JSON")
        val apiKey = root.optString("api_key", "").trim()
        if (apiKey.isEmpty() || apiKey.any { it.isWhitespace() }) {
            throw IllegalStateException("换取 API Key 失败：响应里没有有效的 api_key")
        }
        val username = root.optString("username", "").trim()
        val isPro = root.optBoolean("is_pro", false)
        val ctx = appContext
        val machine = ctx?.let { machineFingerprint(it) } ?: sha256Hex("minis-agent")
        val instance = ctx?.let { instanceId(it) } ?: randomHex(16)
        val lane = probeLane(apiKey, machine, instance)
        // 用 /theos 验证一次 Key（失败不阻塞登录，除非明确 401/302）。
        val theos = call("$DIRECT_BASE$THEOS_PATH", apiKey, machine, instance, lane)
        if (theos.code == 401 || theos.code == 302 || theos.code == 303) {
            throw IllegalStateException(describeFailure("验证 API Key", theos))
        }
        return BuiltInAccount(
            platform = "deepai",
            accessToken = apiKey,
            refreshToken = null,
            uid = username.ifBlank { "deepai" },
            nickname = username,
            expiresAt = 0L,
            region = BuiltInRegion.DEFAULT,
            extra = mapOf(
                "machine" to machine,
                "instance" to instance,
                "lane" to lane,
                "username" to username,
                "is_pro" to if (isPro) "1" else "0",
            ),
        )
    }

    private fun probeLane(key: String, machine: String, instance: String): String {
        for (lane in LANE_PROBE_SEQUENCE) {
            val r = call("$DIRECT_BASE$MODELS_PATH", key, machine, instance, lane)
            if (r.code in 200..299) return lane
            if (r.code != 426 && r.code != 405) return DEFAULT_LANE
        }
        return DEFAULT_LANE
    }

    override suspend fun refresh(account: BuiltInAccount): BuiltInAccount? = account

    // ------------------------------------------------------------------ catalog

    override suspend fun fetchModels(account: BuiltInAccount): BuiltInModels = withContext(Dispatchers.IO) {
        val (machine, instance, lane) = identityOf(account)
        val resp = runCatching {
            call("$DIRECT_BASE$MODELS_PATH", account.accessToken, machine, instance, lane)
        }.getOrElse { e ->
            return@withContext BuiltInModels(emptyList(), "读取模型目录失败：${e.message ?: e.javaClass.simpleName}")
        }
        if (resp.code !in 200..299) {
            return@withContext BuiltInModels(emptyList(), describeFailure("读取模型目录", resp))
        }
        val root = runCatching { JSONObject(resp.text) }.getOrNull()
            ?: return@withContext BuiltInModels(emptyList(), "模型目录响应不是 JSON")
        val arr = root.optJSONArray("models") ?: JSONArray()
        val models = ArrayList<BuiltInModel>(arr.length())
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val id = m.optString("id", "").trim()
            if (id.isEmpty()) continue
            val name = m.optString("name", "").trim().ifBlank { id }
            val input = ArrayList<String>()
            m.optJSONArray("input")?.let { a -> for (j in 0 until a.length()) a.optString(j).takeIf { it.isNotBlank() }?.let { input += it } }
            val theos = m.optString("theosPerRequest", "").trim()
            val free = theos == "0" || (!m.has("theosPerRequest") && !m.optBoolean("premier", false))
            val ctxWindow = if (m.has("contextWindow") && !m.isNull("contextWindow")) m.optInt("contextWindow") else null
            val maxOut = if (m.has("maxTokens") && !m.isNull("maxTokens")) m.optInt("maxTokens") else null
            models += BuiltInModel(
                id = id,
                name = name,
                vendor = null,
                contextWindow = ctxWindow?.takeIf { it > 0 },
                maxOutputTokens = maxOut?.takeIf { it > 0 },
                vision = input.contains("image"),
                reasoning = m.optBoolean("reasoning", false),
                free = free,
                priceFactor = null,
                recommended = false,
                tools = true,
                onlyReasoning = false,
                reasoningLevels = emptyList(),
                tag = if (free) null else if (theos.isNotBlank() && theos != "0") "$theos Theos" else null,
            )
        }
        if (models.isEmpty()) {
            return@withContext BuiltInModels(emptyList(), "账号下没有可用模型")
        }
        // 免费模型排在前面，其次按 Theos 消耗从低到高。
        val sorted = models.sortedWith(
            compareBy<BuiltInModel> { if (it.free) 0 else 1 }
                .thenBy { it.tag?.replace(Regex("[^0-9.]"), "")?.toDoubleOrNull() ?: 0.0 }
                .thenBy { it.id },
        )
        BuiltInModels(sorted, null)
    }

    // ------------------------------------------------------------------ quota

    private fun trimDecimal(raw: String): String {
        val v = raw.replace(",", "").trim().toDoubleOrNull() ?: return raw.trim()
        return if (v == v.toLong().toDouble()) v.toLong().toString()
        else String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
    }

    private fun parseRefreshLocal(iso: String): String? {
        val raw = iso.trim()
        if (raw.isEmpty()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        )
        for (p in patterns) {
            val parsed = runCatching {
                val fmt = SimpleDateFormat(p, Locale.US)
                fmt.timeZone = TimeZone.getTimeZone("UTC")
                fmt.parse(raw)
            }.getOrNull()
            if (parsed != null) {
                val out = SimpleDateFormat("HH:mm", Locale.getDefault())
                return out.format(Date(parsed.time))
            }
        }
        return null
    }

    private data class Theos(
        val enabled: Boolean,
        val balance: String,
        val granted: String,
        val refreshAt: String,
        val lane: String,
    )

    private fun fetchTheos(account: BuiltInAccount): Theos {
        val (machine, instance, lane) = identityOf(account)
        val resp = call("$DIRECT_BASE$THEOS_PATH", account.accessToken, machine, instance, lane)
        if (resp.code !in 200..299) throw IllegalStateException(describeFailure("查询额度", resp))
        val root = runCatching { JSONObject(resp.text) }.getOrNull()
            ?: throw IllegalStateException("查询额度失败：响应不是 JSON")
        return Theos(
            enabled = root.optBoolean("enabled", true),
            balance = root.optString("balance", "").ifBlank { "0" },
            granted = root.optString("granted", "").ifBlank { "0" },
            refreshAt = root.optString("refresh_at", ""),
            lane = root.optString("lane_version", "").ifBlank { lane },
        )
    }

    override suspend fun fetchQuota(account: BuiltInAccount): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val t = runCatching { fetchTheos(account) }.getOrNull() ?: return@withContext emptyList()
        val rows = ArrayList<Pair<String, String>>()
        rows += "站点" to "api.deepai.org"
        rows += "套餐" to if (account.extra["is_pro"] == "1") "DeepAI Pro" else "免费 Theos"
        val reset = parseRefreshLocal(t.refreshAt)
        rows += "周期" to (if (reset != null) "每日 $reset 重置" else "每日")
        rows += "剩余额度" to trimDecimal(t.balance)
        rows += "总额度" to trimDecimal(t.granted)
        if (t.enabled) rows += "签到" to "每日 Theos 自动发放"
        rows
    }

    // ------------------------------------------------------------------ check-in

    private fun todayIso(): String = CheckinWeek.isoOf()

    private fun loadClaimedDates(context: Context): MutableSet<String> {
        val raw = context.getSharedPreferences(PREFS_CHECKIN, Context.MODE_PRIVATE)
            .getString("dates", null) ?: return LinkedHashSet()
        val out = LinkedHashSet<String>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.length == 10 }?.let { out += it }
        }
        return out
    }

    private fun saveClaimedDates(context: Context, dates: Set<String>) {
        val sorted = dates.sorted().takeLast(90)
        context.getSharedPreferences(PREFS_CHECKIN, Context.MODE_PRIVATE)
            .edit().putString("dates", JSONArray(sorted).toString()).apply()
    }

    private fun recordClaim(context: Context, dateIso: String) {
        val dates = loadClaimedDates(context)
        if (dates.add(dateIso)) saveClaimedDates(context, dates)
    }

    private fun streakOf(dates: Set<String>): Int {
        if (dates.isEmpty()) return 0
        var streak = 0
        val cal = Calendar.getInstance()
        // 今天没签就从昨天开始算连续天数。
        if (!dates.contains(CheckinWeek.isoOf(cal.timeInMillis))) cal.add(Calendar.DAY_OF_MONTH, -1)
        while (true) {
            val iso = CheckinWeek.isoOf(cal.timeInMillis)
            if (!dates.contains(iso)) break
            streak++
            cal.add(Calendar.DAY_OF_MONTH, -1)
        }
        return streak
    }

    private fun grantedInt(granted: String): Int = granted.toDoubleOrNull()?.toInt() ?: 0

    private fun buildCheckin(account: BuiltInAccount, t: Theos, justClaimed: Boolean): BuiltInCheckin {
        val ctx = appContext
        val granted = grantedInt(t.granted)
        val claimed = granted > 0
        if (claimed && ctx != null) recordClaim(ctx, todayIso())
        val dates = if (ctx != null) loadClaimedDates(ctx) else LinkedHashSet()
        val canClaim = t.enabled && !claimed
        val week = CheckinWeek.build(
            claimedDates = dates,
            todayIso = todayIso(),
            canClaimToday = canClaim,
        )
        val balanceText = trimDecimal(t.balance)
        val grantedText = trimDecimal(t.granted)
        val reset = parseRefreshLocal(t.refreshAt)
        val msg = buildString {
            if (claimed) {
                if (justClaimed) append("已领取今日 $grantedText Theos") else append("今日已发放 $grantedText Theos")
                append(" · 余额 $balanceText Theos")
            } else if (t.enabled) {
                append("点「每日签到」领取今日免费 Theos 额度")
            } else {
                append("今日免费 Theos 尚未开启")
            }
            if (reset != null) append(" · 每日 $reset 重置")
        }
        return BuiltInCheckin(
            days = emptyList(),
            streak = streakOf(dates),
            canClaim = canClaim,
            claimedToday = claimed,
            message = msg,
            error = null,
            week = week,
            pointsToday = if (claimed) granted else 0,
        )
    }

    override suspend fun fetchCheckin(account: BuiltInAccount): BuiltInCheckin = withContext(Dispatchers.IO) {
        try {
            val t = fetchTheos(account)
            buildCheckin(account, t, justClaimed = false)
        } catch (e: Exception) {
            BuiltInCheckin(error = e.message ?: "读取签到状态失败")
        }
    }

    override suspend fun claimCheckin(account: BuiltInAccount): BuiltInCheckin = withContext(Dispatchers.IO) {
        try {
            val t = fetchTheos(account)
            if (grantedInt(t.granted) <= 0 && !t.enabled) {
                return@withContext BuiltInCheckin(
                    canClaim = false,
                    claimedToday = false,
                    error = "今天的免费 Theos 尚未开放领取，请稍后再试",
                )
            }
            buildCheckin(account, t, justClaimed = true)
        } catch (e: Exception) {
            BuiltInCheckin(error = e.message ?: "签到失败")
        }
    }

    // ------------------------------------------------------------------ chat shaping

    /**
     * 把 OpenAI 形状的请求体整形成桌面端能接受的样子：
     *  1. 第一条消息必须是 system / developer（缺省时补 "You are a coding agent."）。
     *  2. 图片与文本不能混在同一条 content 数组里 → 拆成连续的独立 user 消息。
     *  3. 带上 prompt_cache_key（会话 id），影响上游调度。
     */
    fun shapeChatBody(body: JSONObject, sessionId: String?) {
        val arr = body.optJSONArray("messages") ?: return
        val original = ArrayList<JSONObject>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { original += it }

        val out = JSONArray()
        val first = original.firstOrNull()
        if (first == null || first.optString("role") !in setOf("system", "developer")) {
            out.put(JSONObject().put("role", "system").put("content", SHAPE_SYSTEM_MESSAGE))
        }
        for (m in original) {
            val content = m.opt("content")
            if (m.optString("role") == "user" && content is JSONArray) {
                val hasImage = (0 until content.length()).any {
                    content.optJSONObject(it)?.optString("type") == "image_url"
                }
                val hasText = (0 until content.length()).any {
                    content.optJSONObject(it)?.optString("type") == "text"
                }
                if (hasImage && hasText) {
                    var textBucket = JSONArray()
                    fun flushText() {
                        if (textBucket.length() == 0) return
                        out.put(JSONObject().put("role", "user").put("content", textBucket))
                        textBucket = JSONArray()
                    }
                    for (j in 0 until content.length()) {
                        val part = content.optJSONObject(j) ?: continue
                        if (part.optString("type") == "image_url") {
                            flushText()
                            out.put(JSONObject().put("role", "user").put("content", JSONArray().put(part)))
                        } else {
                            textBucket.put(part)
                        }
                    }
                    flushText()
                    continue
                }
            }
            out.put(m)
        }
        body.put("messages", out)

        val sid = sessionId?.trim().orEmpty()
        if (sid.isNotEmpty() && !body.has("prompt_cache_key")) {
            body.put("prompt_cache_key", sid.take(64))
        }
    }
}