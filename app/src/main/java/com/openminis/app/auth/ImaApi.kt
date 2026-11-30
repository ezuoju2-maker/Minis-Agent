package com.openminis.app.auth

import com.openminis.app.data.model.LLMModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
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
import java.util.UUID
import java.util.concurrent.TimeUnit

object ImaApi {

    const val BASE = "https://ima.qq.com"
    const val ROBOT_TYPE = 10000
    private const val APP_VERSION = "2.6.20.0693"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val plain = "application/json;charset=UTF-8".toMediaType()

    data class Session(val cookie: String) {
        fun valueOf(key: String): String =
            Regex("$key=([^;\\s]+)").find(cookie)?.groupValues?.getOrNull(1).orEmpty()

        val uid: String get() = valueOf("IMA-UID")
        val token: String get() = valueOf("IMA-TOKEN")
        val refreshToken: String get() = valueOf("IMA-REFRESH-TOKEN")
        val guid: String get() = valueOf("IMA-GUID")
        val q36: String get() = valueOf("IMA-Q36")

        val isValid: Boolean get() = uid.isNotBlank() && token.isNotBlank()

        fun withTokens(newToken: String, newRefresh: String): Session {
            val kept = cookie.split(";")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .filterNot { it.startsWith("IMA-TOKEN=") || it.startsWith("IMA-REFRESH-TOKEN=") }
            return Session((kept + "IMA-TOKEN=$newToken" + "IMA-REFRESH-TOKEN=$newRefresh").joinToString("; "))
        }
    }

    fun sessionOf(cookie: String): Session? {
        val s = Session(cookie.trim())
        return if (s.isValid) s else null
    }

    private fun bkn(token: String): String {
        var h = 5381
        for (ch in token) h = h * 33 + ch.code
        return (h and 0x7FFFFFFF).toString()
    }

    private fun imaCookie(session: Session): String = buildString {
        append("IMA-UID=").append(session.uid)
        append("; IMA-TOKEN=").append(session.token)
        if (session.refreshToken.isNotBlank()) append("; IMA-REFRESH-TOKEN=").append(session.refreshToken)
        if (session.guid.isNotBlank()) append("; IMA-GUID=").append(session.guid)
        if (session.q36.isNotBlank()) append("; IMA-Q36=").append(session.q36)
        append("; UID-TYPE=0; TOKEN-TYPE=14; APP-VERSION=").append(APP_VERSION)
    }

    private fun headers(builder: Request.Builder, session: Session) {
        builder
            .header("x-ima-cookie", imaCookie(session))
            .header("x-ima-bkn", bkn(session.token))
            .header("from_browser_ima", "1")
            .header("origin", BASE)
            .header("referer", "$BASE/")
            .header("content-type", "application/json;charset=UTF-8")
            .header(
                "user-agent",
                "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) " +
                    "Chrome/140.0.0.0 Mobile Safari/537.36",
            )
    }

    private fun payloadOf(raw: String): JSONObject? = runCatching { JSONObject(raw) }.getOrNull()

    private fun errorOf(obj: JSONObject?, code: Int): String {
        val msg = obj?.optString("msg").orEmpty()
        val ret = obj?.optString("code").orEmpty()
        return when {
            msg.isNotBlank() -> msg
            code == 401 -> "登录态已失效，请重新登录"
            else -> "请求失败（HTTP $code）"
        }.let { if (ret.isNotBlank() && ret != "0" && it.isNotBlank()) "$it（$ret）" else it }
    }

    suspend fun fetchModels(session: Session, netTag: String?): List<LLMModel> = withContext(Dispatchers.IO) {
        runCatching {
            val rb = Request.Builder()
                .url("$BASE/cgi-bin/model_manage/get_models")
                .post(JSONObject().put("scene", 1).toString().toRequestBody(plain))
            headers(rb, session)
            com.openminis.app.network.NetworkHttp.client(netTag, client)
                .newCall(rb.build()).execute().use { r ->
                    val txt = r.body?.string().orEmpty()
                    val root = payloadOf(txt) ?: return@use emptyList()
                    val arr = root.optJSONArray("models") ?: JSONArray()
                    (0 until arr.length()).mapNotNull { i ->
                        val m = arr.optJSONObject(i) ?: return@mapNotNull null
                        val id = m.optString("model_id")
                        if (id.isBlank()) return@mapNotNull null
                        val type = m.optInt("model_type", 0)
                        LLMModel(
                            id = "$id#$type",
                            displayName = m.optString("model_name").ifBlank { id },
                            provider = "ima",
                            supportsReasoning = true,
                        )
                    }
                }
        }.getOrDefault(emptyList())
    }

    suspend fun initSession(session: Session, netTag: String?, title: String): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject()
                    .put("env_info", JSONObject().put("interact_type", 2).put("robot_type", ROBOT_TYPE))
                    .put("name", title.take(20).ifBlank { "New chat" })
                    .put("msgs_limit", 5)
                    .toString()
                val rb = Request.Builder()
                    .url("$BASE/cgi-bin/session_logic/init_session")
                    .post(body.toRequestBody(plain))
                headers(rb, session)
                com.openminis.app.network.NetworkHttp.client(netTag, client)
                    .newCall(rb.build()).execute().use { r ->
                        val root = payloadOf(r.body?.string().orEmpty()) ?: return@use null
                        root.optString("session_id").ifBlank { null }
                    }
            }.getOrNull()
        }

    data class Delta(
        val text: String? = null,
        val reasoning: String? = null,
        val answer: String? = null,
        val finished: Boolean = false,
        val error: String? = null,
    )

    private fun collectText(node: Any?, out: MutableList<String>, prefer: Set<String>) {
        when (node) {
            is JSONObject -> {
                for (key in prefer) {
                    val v = node.opt(key)
                    if (v is String && v.isNotBlank()) out.add(v)
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k in prefer) continue
                    collectText(node.opt(k), out, prefer)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) collectText(node.opt(i), out, prefer)
        }
    }

    fun chatStream(
        session: Session,
        netTag: String?,
        sessionId: String,
        prompt: String,
        modelId: String,
        modelType: Int,
    ): Flow<Delta> = callbackFlow {
        val traceId = UUID.randomUUID().toString().replace("-", "")
        val body = JSONObject()
            .put("session_id", sessionId)
            .put("question", prompt)
            .put("question_type", 0)
            .put("robot_type", ROBOT_TYPE)
            .put("trace_id", traceId)
            .put("offset", 0)
            .put(
                "model_info",
                JSONObject().put("model_id", modelId).put("model_type", if (modelType == 0) 110000 else modelType),
            )
            .put("client_tools", JSONArray())
            .toString()
        val rb = Request.Builder()
            .url("$BASE/cgi-bin/assistant/qa")
            .post(body.toRequestBody(plain))
            .header("accept", "text/event-stream")
        headers(rb, session)
        val call = com.openminis.app.network.NetworkHttp.client(netTag, client).newCall(rb.build())
        val answer = StringBuilder()
        val emitted = StringBuilder()
        Thread {
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        trySend(Delta(error = "连接失败（HTTP ${resp.code}）"))
                        close()
                        return@use
                    }
                    val reader = BufferedReader(InputStreamReader(resp.body!!.byteStream(), Charsets.UTF_8))
                    var eventName = ""
                    var finished = false
                    reader.forEachLine { line ->
                        when {
                            line.startsWith("event:") -> eventName = line.removePrefix("event:").trim()
                            line.startsWith("data:") -> {
                                val data = line.removePrefix("data:").trim()
                                if (data.isNotEmpty() && data != "[DONE]") {
                                    val obj = payloadOf(data)
                                    if (obj != null) {
                                        val code = obj.optString("code")
                                        if (code.isNotBlank() && code != "0") {
                                            trySend(Delta(error = obj.optString("msg").ifBlank { "code $code" }))
                                        }
                                        val answers = mutableListOf<String>()
                                        collectText(obj.opt("ai_answer"), answers, setOf("content"))
                                        if (answers.isEmpty()) collectText(obj, answers, setOf("text"))
                                        for (piece in answers) {
                                            if (piece.length >= answer.length && piece.startsWith(answer.toString())) {
                                                val delta = piece.substring(answer.length)
                                                answer.setLength(0)
                                                answer.append(piece)
                                                if (delta.isNotBlank()) {
                                                    emitted.append(delta)
                                                    trySend(Delta(text = delta))
                                                }
                                            } else if (!emitted.contains(piece) && piece.length <= 4000) {
                                                answer.append(piece)
                                                emitted.append(piece)
                                                trySend(Delta(text = piece))
                                            }
                                        }
                                        if (eventName == "COMPLETED" || obj.optBoolean("is_finish")) finished = true
                                    }
                                }
                            }
                        }
                    }
                    trySend(Delta(finished = true))
                    close()
                }
            } catch (t: Throwable) {
                trySend(Delta(error = t.message ?: "网络中断"))
                close()
            }
        }.start()
        awaitClose { runCatching { call.cancel() } }
    }
}
