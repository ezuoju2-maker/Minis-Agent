package com.openminis.app.provider.yuanbao

import com.openminis.app.auth.YuanbaoApi
import com.openminis.app.data.model.AgentToolDefinition
import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.LLMMessage
import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.model.LLMResponse
import com.openminis.app.data.model.LLMStreamChunk
import com.openminis.app.data.model.LLMUsage
import com.openminis.app.data.model.ThinkingLevel
import com.openminis.app.provider.LLMProvider
import com.openminis.app.provider.failOnSilentEmptyCompletion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.util.UUID

class YuanbaoProvider(
    cookie: String,
    private val instanceId: String,
    override var model: LLMModel,
) : LLMProvider, com.openminis.app.network.NetworkTagged {

    override var netTag: String? = null

    override val name: String = "元宝"
    override val defaultMaxOutputTokens: Int = 8_192

    private val session: YuanbaoApi.Session =
        (YuanbaoApi.sessionOf(cookie)
            ?: throw LLMError.InvalidApiKey("元宝登录态无效，请到设置里重新登录"))
            .also {
                if (!it.isSignedIn) {
                    throw LLMError.InvalidApiKey("元宝还没有完成登录（现在是匿名状态），请到设置 · 内置模型 · 元宝 里扫码或验证码登录")
                }
            }

    private fun toolProtocol(tools: List<AgentToolDefinition>): String {
        if (tools.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("【可用工具】调用下面的工具可以完成实际操作，工具由宿主 App 执行。\n")
        for (t in tools) {
            val desc = t.description.replace("\n", " ").trim().take(90)
            val params = t.parameters.entries.joinToString(", ") { (k, v) ->
                val type = runCatching { v.toJson().optString("type") }.getOrNull().orEmpty()
                if (type.isBlank() || type == "string") k else "$k:$type"
            }.ifBlank { "无" }
            val need = if (t.required.isEmpty()) "" else "（必填：${t.required.joinToString(",")}）"
            sb.append("- ").append(t.name).append("：").append(desc)
                .append(" 参数：").append(params).append(need).append("\n")
        }
        sb.append(
            "【调用格式】需要调用工具时，单独输出一个代码块，格式为 ```tool 加一行 JSON：\n" +
                "{\"name\":\"工具名\",\"arguments\":{参数}}\n" +
                "一次可以输出多个这样的代码块。输出工具代码块后立即停止，等待工具结果返回，" +
                "不要自行编造结果。不需要工具时用正常文字回答。\n\n",
        )
        return sb.toString()
    }

    private fun buildPrompt(
        messages: List<LLMMessage>,
        systemPrompt: String?,
        tools: List<AgentToolDefinition> = emptyList(),
    ): String {
        val sb = StringBuilder()
        if (!systemPrompt.isNullOrBlank()) {
            sb.append("【系统指令】\n").append(systemPrompt.trim()).append("\n\n")
        }
        sb.append(toolProtocol(tools))
        val recent = messages.takeLast(12)
        for (m in recent) {
            val who = if (m.role == LLMMessage.Role.USER) "用户" else "助手"
            if (m.content.isBlank()) continue
            sb.append("【").append(who).append("】\n").append(m.content.trim()).append("\n\n")
        }
        if (sb.isBlank()) sb.append("你好")
        return sb.toString()
    }

    private suspend fun conversationId(): String {
        val cached = convCache[instanceId]
        if (!cached.isNullOrBlank()) return cached
        val created = YuanbaoApi.retryConversation(session, netTag, null)
            ?: throw LLMError.ProviderError("无法创建元宝会话，请稍后重试")
        convCache[instanceId] = created
        return created
    }

    override fun streamMessageClamped(
        messages: List<LLMMessage>,
        systemPrompt: String?,
        maxTokens: Int,
        temperature: Double?,
        imageParts: List<LLMMessage.ImagePart>,
        tools: List<AgentToolDefinition>,
        thinkingLevel: ThinkingLevel,
    ): Flow<LLMStreamChunk> = flow {
        emit(LLMStreamChunk.Started)
        val conv = conversationId()
        val prompt = buildPrompt(messages, systemPrompt, tools)
        val chatModelId = model.id.ifBlank { YuanbaoApi.DEFAULT_MODEL }
        var stop: String? = null
        var reasoningSeen = false

        val pending = StringBuilder()
        val fenceBuf = StringBuilder()
        val tickBuf = StringBuilder()
        var inThink = false
        var inFence = false
        var toolCalls = 0

        suspend fun handleFence(raw: String) {
            var body = raw.removePrefix("```").removeSuffix("```").trim()
            val nl = body.indexOf('\n')
            if (nl > 0) {
                val first = body.substring(0, nl).trim()
                if (!first.startsWith("{") && !first.startsWith("[")) body = body.substring(nl + 1).trim()
            }
            var obj = runCatching { JSONObject(body) }.getOrNull()
            if (obj == null) {
                val m = Regex("""\{[\s\S]*\}""").find(body)
                if (m != null) obj = runCatching { JSONObject(m.value) }.getOrNull()
            }
            val name = obj?.optString("name").orEmpty().ifBlank { obj?.optString("tool").orEmpty() }
            if (obj != null && name.isNotBlank()) {
                val rawArgs = obj.opt("arguments") ?: obj.opt("args")
                val args = when (rawArgs) {
                    is JSONObject -> rawArgs
                    is String -> runCatching { JSONObject(rawArgs) }.getOrNull() ?: JSONObject()
                    else -> JSONObject()
                }
                val id = "yb_" + UUID.randomUUID().toString().take(8)
                emit(LLMStreamChunk.ToolUseStart(id, name))
                emit(LLMStreamChunk.ToolInputDelta(id, args.toString()))
                emit(LLMStreamChunk.ToolCallComplete(id, name, args))
                toolCalls += 1
            } else {
                emit(LLMStreamChunk.Text(raw))
            }
        }

        suspend fun pushText(rawIn: String) {
            if (rawIn.isEmpty() && tickBuf.isEmpty()) return
            val merged = StringBuilder()
            if (tickBuf.isNotEmpty()) {
                merged.append(tickBuf)
                tickBuf.setLength(0)
            }
            merged.append(rawIn)
            val raw = merged.toString()
            if (raw.isEmpty()) return
            if (inFence) {
                fenceBuf.append(raw)
                val s = fenceBuf.toString()
                val close = s.indexOf("```", 3)
                if (close >= 0) {
                    val block = s.substring(0, close + 3)
                    fenceBuf.setLength(0)
                    inFence = false
                    handleFence(block)
                    pushText(s.substring(close + 3))
                }
                return
            }
            val clean = stripDirectives(raw)
            if (clean.isEmpty()) return
            val idx = clean.indexOf("```")
            if (idx >= 0) {
                val head = clean.substring(0, idx)
                if (head.isNotEmpty()) emit(LLMStreamChunk.Text(head))
                inFence = true
                fenceBuf.append("```")
                pushText(clean.substring(idx + 3))
                return
            }
            val tail = trailingBackticks(clean)
            if (tail > 0) {
                val body = clean.substring(0, clean.length - tail)
                if (body.isNotEmpty()) emit(LLMStreamChunk.Text(body))
                tickBuf.append(clean.substring(clean.length - tail))
            } else {
                emit(LLMStreamChunk.Text(clean))
            }
        }

        suspend fun feed(raw: String, force: Boolean) {
            if (raw.isNotEmpty()) pending.append(raw)
            var guard = 0
            while (guard < 128) {
                guard += 1
                val s = pending.toString()
                if (s.isEmpty()) return
                if (inThink) {
                    val e = s.indexOf("</thinking>")
                    if (e >= 0) {
                        val body = stripDirectives(s.substring(0, e))
                        if (body.isNotEmpty()) emit(LLMStreamChunk.Text(body))
                        pending.delete(0, e + "</thinking>".length)
                        inThink = false
                        continue
                    }
                    val cut = if (force) s.length else partialTagCut(s, "</thinking>")
                    if (cut <= 0) return
                    val body = stripDirectives(s.substring(0, cut))
                    if (body.isNotEmpty()) emit(LLMStreamChunk.Text(body))
                    pending.delete(0, cut)
                    if (!force) return
                    continue
                }
                val b = s.indexOf("<thinking>")
                if (b >= 0) {
                    val head = s.substring(0, b)
                    if (head.isNotEmpty()) pushText(head)
                    pending.delete(0, b + "<thinking>".length)
                    inThink = true
                    continue
                }
                val cut = if (force) s.length else partialTagCut(s, "<thinking>")
                if (cut <= 0) return
                pushText(s.substring(0, cut))
                pending.delete(0, cut)
                if (!force) return
            }
        }

        YuanbaoApi.chatStream(session, conv, prompt, chatModelId, netTag).collect { d ->
            d.text?.takeIf { it.isNotEmpty() }?.let { feed(it, false) }
            d.reasoning?.let { reasoningSeen = true }
            if (d.promptTokens > 0 || d.completionTokens > 0) {
                emit(
                    LLMStreamChunk.Usage(
                        LLMUsage(
                            inputTokens = d.promptTokens,
                            outputTokens = d.completionTokens,
                        ),
                    ),
                )
            }
            d.stopReason?.let { stop = it }
        }

        feed("", true)
        if (inFence && fenceBuf.isNotEmpty()) {
            val block = fenceBuf.toString()
            fenceBuf.setLength(0)
            inFence = false
            handleFence(block)
        }
        if (pending.isNotEmpty()) {
            val rest = pending.toString()
            pending.setLength(0)
            if (rest.isNotEmpty()) emit(LLMStreamChunk.Text(stripDirectives(rest)))
        }
        if (tickBuf.isNotEmpty()) {
            val rest = tickBuf.toString()
            tickBuf.setLength(0)
            emit(LLMStreamChunk.Text(rest))
        }

        val finish = stop.orEmpty()
        if (finish.contains("error:") || finish.startsWith("http_")) {
            convCache.remove(instanceId)
            throw when {
                finish.contains("登录") || finish.startsWith("http_401") ->
                    LLMError.InvalidApiKey("元宝登录态已失效，请重新登录")
                finish.startsWith("http_429") -> LLMError.RateLimited()
                else -> LLMError.ProviderError(finish.removePrefix("error:").ifBlank { "元宝请求失败" })
            }
        }
        emit(LLMStreamChunk.Finished(if (toolCalls > 0) "tool_use" else "stop"))
    }.map { chunk ->
        if (chunk is LLMStreamChunk.Text) chunk.copy(text = com.openminis.app.provider.ReplySanitizer.clean(chunk.text)) else chunk
    }.failOnSilentEmptyCompletion(name)

    override suspend fun sendMessageClamped(
        messages: List<LLMMessage>,
        systemPrompt: String?,
        maxTokens: Int,
        temperature: Double?,
        imageParts: List<LLMMessage.ImagePart>,
        tools: List<AgentToolDefinition>,
        thinkingLevel: ThinkingLevel,
    ): LLMResponse {
        val text = StringBuilder()
        var usage: LLMUsage? = null
        streamMessageClamped(
            messages, systemPrompt, maxTokens, temperature, imageParts, tools, thinkingLevel,
        ).collect { chunk ->
            when (chunk) {
                is LLMStreamChunk.Text -> text.append(chunk.text)
                is LLMStreamChunk.ThinkingDelta -> Unit
                is LLMStreamChunk.Usage -> usage = chunk.usage
                else -> Unit
            }
        }
        return LLMResponse(text = text.toString(), stopReason = "stop", usage = usage)
    }

    companion object {
        private val convCache = java.util.concurrent.ConcurrentHashMap<String, String>()

        private val DIRECTIVE = Regex("""\(\s*@[A-Za-z0-9_]+\s*=\s*[^)]*\)""")

        private fun stripDirectives(raw: String): String =
            DIRECTIVE.replace(raw, "")
                .replace("<thinking>", "")
                .replace("</thinking>", "")

        private fun trailingBackticks(s: String): Int {
            var i = s.length - 1
            var n = 0
            while (i >= 0 && s[i] == '`' && n < 3) {
                i -= 1
                n += 1
            }
            return n
        }

        private fun partialTagCut(s: String, tag: String): Int {
            var i = s.length - 1
            while (i >= 0 && s.length - i < tag.length) {
                if (s[i] == '<' && tag.startsWith(s.substring(i))) return i
                i -= 1
            }
            return s.length
        }
    }
}
