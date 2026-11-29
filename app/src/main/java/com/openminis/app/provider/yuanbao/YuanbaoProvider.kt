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
        sb.append("【可用工具】你可以在需要时调用下面的工具来完成实际操作，工具由宿主 App 执行。\n")
        for (t in tools) {
            val schema = runCatching { t.toOpenAIJson() }.getOrNull() ?: continue
            sb.append("- ").append(schema.toString()).append("\n")
        }
        sb.append(
            "【调用格式】需要调用工具时，只输出如下代码块（可多个），不要在代码块外解释参数：\n" +
                "```tool\n" +
                "{\"name\":\"工具名\",\"arguments\":{...参数...}}\n" +
                "```\n" +
                "调用后你会收到工具执行结果，再继续回答或继续调用。不需要工具时正常回答即可。\n\n",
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
        val recent = messages.takeLast(30)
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
        val useTools = tools.isNotEmpty()
        val prompt = buildPrompt(messages, systemPrompt, tools)
        val chatModelId = model.id.ifBlank { YuanbaoApi.DEFAULT_MODEL }
        var textLen = 0
        var stop: String? = null
        val buffered = StringBuilder()
        YuanbaoApi.chatStream(session, conv, prompt, chatModelId, netTag).collect { d ->
            d.text?.takeIf { it.isNotEmpty() }?.let {
                textLen += it.length
                if (useTools) buffered.append(it) else emit(LLMStreamChunk.Text(it))
            }
            d.reasoning?.takeIf { it.isNotEmpty() }?.let {
                emit(LLMStreamChunk.ThinkingDelta(it))
            }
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
        if (useTools) {
            val raw = buffered.toString()
            val calls = parseToolBlocks(raw)
            val clean = stripToolBlocks(raw).trim()
            if (clean.isNotEmpty()) emit(LLMStreamChunk.Text(clean))
            calls.forEach { (name, args) ->
                val id = "yb_" + java.util.UUID.randomUUID().toString().take(8)
                emit(LLMStreamChunk.ToolUseStart(id, name))
                emit(LLMStreamChunk.ToolInputDelta(id, args.toString()))
                emit(LLMStreamChunk.ToolCallComplete(id, name, args))
            }
            emit(LLMStreamChunk.Finished(if (calls.isEmpty()) "stop" else "tool_use"))
        } else {
            emit(LLMStreamChunk.Finished("stop"))
        }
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

    private fun parseToolBlocks(raw: String): List<Pair<String, org.json.JSONObject>> {
        val out = mutableListOf<Pair<String, org.json.JSONObject>>()
        val fence = Regex("""```(?:tool|json)?\s*([\s\S]*?)```""")
        for (m in fence.findAll(raw)) {
            val body = m.groupValues[1].trim()
            val obj = runCatching { org.json.JSONObject(body) }.getOrNull() ?: continue
            val name = obj.optString("name")
                .ifBlank { obj.optString("tool") }
            if (name.isBlank()) continue
            val args = obj.optJSONObject("arguments")
                ?: obj.optJSONObject("args")
                ?: org.json.JSONObject()
            out.add(name to args)
        }
        return out
    }

    private fun stripToolBlocks(raw: String): String =
        raw.replace(Regex("""```(?:tool|json)?\s*[\s\S]*?```"""), "")

    companion object {
        private val convCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    }
}
