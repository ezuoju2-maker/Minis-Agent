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
        YuanbaoApi.sessionOf(cookie)
            ?: throw LLMError.InvalidApiKey("元宝登录态无效，请重新网页登录")

    private fun buildPrompt(messages: List<LLMMessage>, systemPrompt: String?): String {
        val sb = StringBuilder()
        if (!systemPrompt.isNullOrBlank()) {
            sb.append("【系统指令】\n").append(systemPrompt.trim()).append("\n\n")
        }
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
        val prompt = buildPrompt(messages, systemPrompt)
        val chatModelId = model.id.ifBlank { YuanbaoApi.DEFAULT_MODEL }
        var textLen = 0
        var stop: String? = null
        YuanbaoApi.chatStream(session, conv, prompt, chatModelId, netTag).collect { d ->
            d.text?.takeIf { it.isNotEmpty() }?.let {
                textLen += it.length
                emit(LLMStreamChunk.Text(it))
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
        emit(LLMStreamChunk.Finished("stop"))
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
    }
}
