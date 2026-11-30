package com.openminis.app.auth

import com.openminis.app.data.model.LLMModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

object YuanbaoApi {

    const val BASE = "https://yuanbao.tencent.com"
    const val AGENT_ID = "naQivTmsDa"
    const val DEFAULT_MODEL = "hunyuan_omnipotent_hy4"

    private const val DEVICE_ID = "1ab0712372310014e0be7a9d6cac79ea48252092b9"
    private const val QIMEI = "7e3e0772e0be7a9d6cac79ea00000003f1ab07"
    private const val USKEY =
        "DCAxFeb05pDmvvCtOP3B8IOqDrUH5%2F8iba2rGlUpGHRtKIb47nMQesTDg30q2WNwYweR85Vp52Fp%0A" +
            "vrekG7RB%2FIOoXrNY4vR3bMujZpBICN7jK3Ag2vJoGx%2B%2F4TQ3sXJ1eqyAkc%2Fp4IDwudOpN8OG8Vmi%0A" +
            "DKUMy%2BP3ab1sPIdWXoc5dQUl2LVmdxrv4TQ3sXJ1eS4X7cw052X5%2B9tnYHHXnwtzBrIK9%2BZ9bLxi%0A" +
            "PxJCUf4qbX%2BgwbA7OBMwkpFq002mcl7G8GJ061DmrvH8OOgT8VQvD%2FIE4N8iZ62rGlSQC%2FejLXJw%0A" +
            "h%2Ba3e16%2FyBCq2WN2eT7G5kwWmAZrskEsZHQV8Cm%2FJ%2BKO4%2FF5fL%2F9NArCWdRzNsLxq%2Bxte2wl8xWt%0A" +
            "03rmeJtR7Huq5VFnrdY3PeFQ7hQzWaUKz%2BkpaMw0ZxLHDKc3GQJ3l%2BboeBw18wiqsFTmdx7R9G%2Fq%0A" +
            "4UDmubZbP7DSpVQkCd2dhdD2bPBiOx2eCnjwLiMfhM%2FoYJKz4BOqw3BoYwsL5kfp%2F1Drzre%2BPc3B%0A" +
            "8JE%2FAdLYjuy1Kr%2BpNhudEuHiaXolm6%2BpHxBzzIyugQSkHqgczGM3rA8t0LzgfYXMzTX7R6qd%2BbCo%0A" +
            "K%2BI%2BcwoHC4m2L1w11Lh2LSxQnI3kjClkeh5L8Ylp5qRq9uC0NeiA8U82QNoO9MF0bufjGhqTW%2Fcl%0A" +
            "GsNyq%2BTqYISz4xE8002mewiR%2Bn%2BjnSXs3Lnpb4QAypFMZYf7vLkrN%2FvsYFaFE67rdp9hmfTgcJw3%0A" +
            "82cpish1PT7f5k%2Fg7Vgrk%2Fe1NcPb810%2FCfpf9MZvfLxjGl%2FDTdRwLDJ6lKy%3D"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val plain = "application/json;charset=UTF-8".toMediaType()
    private val textPlain = "text/plain;charset=UTF-8".toMediaType()

    data class Session(
        val cookie: String,
        val userId: String,
        val anonymous: Boolean = userId.startsWith("a_did_"),
    ) {
        val isValid: Boolean get() = cookie.contains("hy_token=") && cookie.contains("hy_user=")
        val isSignedIn: Boolean get() = isValid && !anonymous
    }

    data class UserInfo(val userId: String, val nickname: String, val anonymous: Boolean)

    fun sessionOf(cookie: String): Session? {
        val c = cookie.trim()
        if (c.isEmpty()) return null
        val user = Regex("hy_user=([^;\\s]+)").find(c)?.groupValues?.getOrNull(1).orEmpty()
        val s = Session(c, user)
        return if (s.isValid) s else null
    }

    private fun baseHeaders(builder: Request.Builder, session: Session) {
        builder
            .header("cookie", session.cookie)
            .header("origin", BASE)
            .header("referer", "$BASE/chat/$AGENT_ID")
            .header("x-requested-with", "XMLHttpRequest")
            .header("x-agentid", AGENT_ID)
            .header("x-platform", "iOS")
            .header("x-webversion", "2.95.0")
            .header("x-source", "web")
            .header("x-instance-id", "5")
            .header("x-language", "zh-CN")
            .header("x-os_version", "iOS(18.7)-WebKit")
            .header("x-commit-tag", "bb1b57ff")
            .header("x-web-third-source", "main")
            .header("x-webdriver", "0")
            .header(
                "user-agent",
                "Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) " +
                    "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.6.2 Mobile/15E148 Safari/604.1",
            )
    }

    suspend fun userInfo(session: Session, netTag: String?): UserInfo? =
        withContext(Dispatchers.IO) {
            val rb = Request.Builder().url("$BASE/api/getuserinfo").get()
            baseHeaders(rb, session)
            val resp = com.openminis.app.network.NetworkHttp
                .client(netTag, client).newCall(rb.build()).execute()
            resp.use { r ->
                if (!r.isSuccessful) return@withContext null
                val txt = r.body?.string().orEmpty()
                val o = runCatching { JSONObject(txt) }.getOrNull() ?: return@withContext null
                val uid = o.optString("userId")
                val type = o.optString("userType")
                val name = o.optString("nickName").ifBlank { o.optString("userName") }
                UserInfo(
                    userId = uid,
                    nickname = name,
                    anonymous = type == "anonUser" || uid.startsWith("a_did_") || uid.isBlank(),
                )
            }
        }

    private fun loginHeaders(builder: Request.Builder) {
        builder
            .header("origin", BASE)
            .header("referer", "$BASE/login")
            .header("x-requested-with", "XMLHttpRequest")
            .header("x-agentid", AGENT_ID)
            .header("x-platform", "iOS")
            .header("x-webversion", "2.95.0")
            .header("x-source", "web")
            .header("x-instance-id", "5")
            .header("x-language", "zh-CN")
            .header("x-device-id", DEVICE_ID)
            .header("x-hy92", QIMEI)
            .header("x-hy93", DEVICE_ID)
            .header("x-uskey", USKEY)
            .header("content-type", "application/json;charset=UTF-8")
            .header(
                "user-agent",
                "Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) " +
                    "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.6.2 Mobile/15E148 Safari/604.1",
            )
    }

    private fun errorText(txt: String, code: Int): String {
        val o = runCatching { JSONObject(txt) }.getOrNull()
        val err = o?.optJSONObject("error")
        val msg = err?.optString("message").orEmpty().ifBlank {
            o?.optString("message").orEmpty().ifBlank { "" }
        }
        return when {
            msg.isNotBlank() -> msg
            code == 401 -> "登录态无效"
            else -> "请求失败（HTTP $code）"
        }
    }

    suspend fun requestSmsCode(
        phone: String,
        area: String,
        ticket: String,
        randstr: String,
        netTag: String?,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("phoneNumber", phone)
                .put("captchaTicket", ticket)
                .put("captchaRandstr", randstr)
                .put("businessId", 4)
                .put("phoneArea", area)
                .put("captchaType", 9)
                .put("v", 1)
                .toString()
            val rb = Request.Builder()
                .url("$BASE/api/login/getverificationcode")
                .post(body.toRequestBody(plain))
            loginHeaders(rb)
            com.openminis.app.network.NetworkHttp.client(netTag, client)
                .newCall(rb.build()).execute().use { r ->
                    val txt = r.body?.string().orEmpty()
                    val o = runCatching { JSONObject(txt) }.getOrNull()
                    val errCode = o?.optJSONObject("error")?.optString("code").orEmpty()
                    val rc = o?.optInt("code", -1) ?: -1
                    val ok = r.isSuccessful && (errCode.isEmpty() || errCode == "0") && (rc == 0 || rc == -1)
                    if (!ok) throw IllegalStateException(errorText(txt, r.code))
                }
        }
    }

    suspend fun loginByPhoneCode(
        phone: String,
        area: String,
        code: String,
        netTag: String?,
    ): Session? = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("phoneNumber", phone)
            .put("verificationCode", code)
            .put("phoneArea", area)
            .put("type", "phone")
            .put("apiFeature", "team")
            .put(
                "anonInheritAssets",
                JSONObject().put("conversation", true),
            )
            .toString()
        val rb = Request.Builder()
            .url("$BASE/api/joint/login")
            .post(body.toRequestBody(plain))
        loginHeaders(rb)
        com.openminis.app.network.NetworkHttp.client(netTag, client)
            .newCall(rb.build()).execute().use { r ->
                val txt = r.body?.string().orEmpty()
                if (!r.isSuccessful) return@use null
                val o = runCatching { JSONObject(txt) }.getOrNull() ?: return@use null
                val token = o.optString("token")
                if (token.isBlank()) return@use null
                val rawCookie = r.headers("Set-Cookie").joinToString("; ") { it.substringBefore(';') }
                val uid = Regex("hy_user=([^;\\s]+)").find(rawCookie)
                    ?.groupValues?.getOrNull(1).orEmpty()
                if (uid.isBlank()) return@use null
                sessionOf("hy_user=$uid; hy_token=$token; hy_source=web")
            }
    }

    suspend fun nicknameOf(session: Session, netTag: String?): String? =
        userInfo(session, netTag)?.nickname?.ifBlank { null }

    suspend fun fetchModels(session: Session, netTag: String?): List<LLMModel> =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("agentId", AGENT_ID).toString()
            val rb = Request.Builder()
                .url("$BASE/api/agent/model/list")
                .post(body.toRequestBody(plain))
            baseHeaders(rb, session)
            rb.header("content-type", "application/json;charset=UTF-8")
            rb.header("x-id", session.userId)
            rb.header("x-exp-params", "enableNewPcStyle=2")
            rb.header("x-ybuitest", "0")
            rb.header("x-sequence", "1")
            rb.header("x-device-id", DEVICE_ID)
            rb.header("x-hy92", QIMEI)
            rb.header("x-hy93", DEVICE_ID)
            rb.header("x-uskey", USKEY)
            val resp = com.openminis.app.network.NetworkHttp
                .client(netTag, client).newCall(rb.build()).execute()
            resp.use { r ->
                val txt = r.body?.string().orEmpty()
                if (!r.isSuccessful) return@withContext emptyList()
                val arr = runCatching { JSONObject(txt).optJSONArray("modelList") }.getOrNull()
                    ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("chatModelId")
                        if (id.isBlank()) continue
                        val name = o.optString("modelName").ifBlank { id }
                        val desc = o.optString("modelDesc")
                        add(
                            LLMModel(
                                id = id,
                                displayName = name,
                                provider = "元宝",
                                contextWindow = null,
                                maxOutputTokens = null,
                            ),
                        )
                        val subs = o.optJSONArray("subModelList")
                        if (subs != null) {
                            for (j in 0 until subs.length()) {
                                val sub = subs.optJSONObject(j) ?: continue
                                val subId = sub.optString("chatModelId")
                                if (subId.isBlank()) continue
                                val subName = sub.optString("modelName").ifBlank { "深度思考" }
                                val subDesc = sub.optString("modelDesc")
                                add(
                                    LLMModel(
                                        id = subId,
                                        displayName = "$name $subName",
                                        provider = "元宝",
                                        contextWindow = null,
                                        maxOutputTokens = null,
                                        supportsReasoning = true,
                                    ),
                                )
                            }
                        }
                    }
                }.distinctBy { it.id }
            }
        }

    suspend fun createConversation(session: Session, netTag: String?): String? =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("agentId", AGENT_ID).toString()
            val rb = Request.Builder()
                .url("$BASE/api/user/agent/conversation/create")
                .post(body.toRequestBody(plain))
            baseHeaders(rb, session)
            rb.header("content-type", "application/json;charset=UTF-8")
            val resp = com.openminis.app.network.NetworkHttp
                .client(netTag, client).newCall(rb.build()).execute()
            resp.use { r ->
                val txt = r.body?.string().orEmpty()
                if (!r.isSuccessful) return@withContext null
                runCatching { JSONObject(txt).optString("id") }.getOrNull()?.takeIf { it.isNotBlank() }
            }
        }

    data class Delta(
        val text: String? = null,
        val reasoning: String? = null,
        val promptTokens: Int = 0,
        val completionTokens: Int = 0,
        val stopReason: String? = null,
    )

    private fun modelAlias(chatModelId: String): String = when {
        chatModelId.startsWith("deep_seek") -> "deep_seek"
        else -> "gpt_175B_0404"
    }

    fun chatStream(
        session: Session,
        conversationId: String,
        prompt: String,
        chatModelId: String,
        netTag: String?,
    ): Flow<Delta> = callbackFlow {
        val body = JSONObject().apply {
            put("model", modelAlias(chatModelId))
            put("prompt", prompt)
            put("plugin", "")
            put("displayPrompt", prompt)
            put("displayPromptType", 1)
            put("agentId", AGENT_ID)
            put("isTemporary", false)
            put("projectId", "")
            put("chatModelId", chatModelId)
            put("supportFunctions", JSONArray().put("openAutoSearchSwitch").put("autoInternetSearch"))
            put("docOpenid", "")
            put(
                "options",
                JSONObject().put(
                    "imageIntention",
                    JSONObject()
                        .put("needIntentionModel", true)
                        .put("backendUpdateFlag", 2)
                        .put("intentionStatus", true),
                ),
            )
            put("multimedia", JSONArray())
            put("supportHint", 1)
            put(
                "chatModelExtInfo",
                JSONObject()
                    .put("modelId", chatModelId)
                    .put("agentModeModelSetting", JSONObject().put("modelId", chatModelId))
                    .put("supportFunctions", JSONObject().put("internetSearch", ""))
                    .put("internetSearch", "autoInternetSearch")
                    .toString(),
            )
            put("applicationIdList", JSONArray())
            put("version", "v2")
            put("extReportParams", null)
            put("isAtomInput", false)
            put("conversationId", conversationId)
            put("offsetOfHour", 8)
            put("offsetOfMinute", 0)
        }.toString()

        val rb = Request.Builder()
            .url("$BASE/api/chat/$conversationId")
            .post(body.toRequestBody(textPlain))
        baseHeaders(rb, session)
        rb.header("content-type", "text/plain;charset=UTF-8")
        rb.header("chat_version", "v1")
        rb.header("x-input-type", "text")
        rb.header("x-event-input-type", "11")
        rb.header("x-timestamp", System.currentTimeMillis().toString())
        rb.header("x-device-id", DEVICE_ID)
        rb.header("x-hy92", QIMEI)
        rb.header("x-hy93", DEVICE_ID)
        rb.header("x-uskey", USKEY)

        val call = com.openminis.app.network.NetworkHttp.client(netTag, client).newCall(rb.build())
        val seen = HashMap<String, String>()

        fun emitText(cmpid: String, raw: String) {
            if (raw.isEmpty()) return
            val prev = seen[cmpid].orEmpty()
            when {
                raw.startsWith(prev) -> {
                    val suffix = raw.substring(prev.length)
                    if (suffix.isNotEmpty()) trySend(Delta(text = suffix))
                    seen[cmpid] = raw
                }
                prev.startsWith(raw) -> Unit
                else -> {
                    if (prev.isNotEmpty()) trySend(Delta(text = raw))
                    else trySend(Delta(text = raw))
                    seen[cmpid] = prev + raw
                }
            }
        }

        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    trySend(Delta(text = null, stopReason = "http_${resp.code}"))
                    close()
                    return@use
                }
                val reader = BufferedReader(InputStreamReader(resp.body!!.byteStream(), Charsets.UTF_8))
                var line: String?
                while (true) {
                    line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val payload = trimmed.removePrefix("data:").trim()
                    if (payload == "[DONE]") break
                    if (payload.startsWith("[")) continue
                    val json = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                    when (json.optString("type")) {
                        "error" -> {
                            trySend(Delta(stopReason = "error:" + json.optString("msg")))
                            break
                        }
                        "meta" -> {
                            val u = json.optJSONObject("tokenUsageInfo")
                            trySend(
                                Delta(
                                    promptTokens = u?.optInt("promptTokens", 0) ?: 0,
                                    completionTokens = u?.optInt("completionTokens", 0) ?: 0,
                                    stopReason = json.optString("stopReason").ifBlank { "stop" },
                                ),
                            )
                        }
                        "deepSearch" -> {
                            val contents = json.optJSONArray("contents")
                            if (contents != null) {
                                for (i in 0 until contents.length()) {
                                    val c = contents.optJSONObject(i) ?: continue
                                    val t = c.optString("msg").ifBlank { c.optString("text") }
                                    if (t.isNotEmpty()) trySend(Delta(reasoning = t))
                                }
                            }
                        }
                        "deepSearchAgent" -> {
                            val contents = json.optJSONArray("contents")
                            if (contents != null) {
                                for (i in 0 until contents.length()) {
                                    val c = contents.optJSONObject(i) ?: continue
                                    val type = c.optString("type")
                                    val t = c.optString("text")
                                    val id = c.optString("cmpid").ifBlank { "0" }
                                    if (type == "text") emitText("t$id", t)
                                    else if (type == "think") emitText("r$id", t)
                                }
                            }
                        }
                        "text" -> {
                            val t = json.optString("msg").ifBlank { json.optString("text") }
                            if (t.isNotEmpty()) trySend(Delta(text = t))
                        }
                        "think" -> {
                            val t = json.optString("msg").ifBlank { json.optString("text") }
                            if (t.isNotEmpty()) trySend(Delta(reasoning = t))
                        }
                    }
                }
                close()
            }
        } catch (e: Exception) {
            trySend(Delta(stopReason = "exception:" + (e.message ?: e.javaClass.simpleName)))
            close()
        }
        awaitClose { call.cancel() }
    }

    suspend fun retryConversation(session: Session, netTag: String?, old: String?): String? {
        if (!old.isNullOrBlank()) return old
        repeat(3) { i ->
            val id = createConversation(session, netTag)
            if (id != null) return id
            delay(1_500L * (i + 1))
        }
        return null
    }
}
