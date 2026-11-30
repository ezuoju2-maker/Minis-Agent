package com.openminis.app.provider.ima

import com.openminis.app.auth.ImaApi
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
import java.util.concurrent.ConcurrentHashMap

class ImaProvider(
    cookie: String,
    private val instanceId: String,
    override var model: LLMModel,
) : LLMProvider, com.openminis.app.network.NetworkTagged {

    override var netTag: String? = null

    override val name: String = "IMA"
    override val defaultMaxOutputTokens: Int = 8_192

    private val session: ImaApi.Session =
        ImaApi.sessionOf(cookie)
            ?: throw LLMError.InvalidApiKey("IMA 登录态无效，请到设置里重新登录")

    private fun toolProtocol(tools: List<AgentToolDefinition>): String {
        if (tools.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("【可用工具】下面的工具由宿主 App 执行，调用后你会收到结果。\n")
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
            "【调用格式】需要调用工具时，单独输出一个 ```tool 代码块，里面是一行 JSON：\n" +
                "{\"name\":\"工具名\",\"arguments\":{参数}}\n" +
                "可以连续输出多个代码块。输出后立刻停止，等待工具结果，不要编造结果。\n\n",
        )
        return sb.toString()
    }

    private fun buildPrompt(
        messages: List<LLMMessage>,
        systemPrompt: String?,
        tools: List<AgentToolDefinition>,
    ): String {
        val sb = StringBuilder()
        if (!systemPrompt.isNullOrBlank()) sb.append("【系统指令】\n").append(systemPrompt.trim()).append("\n\n")
        sb.append(toolProtocol(tools))
        for (m in messages.takeLast(12)) {
            if (m.content.isBlank()) continue
            val who = if (m.role == LLMMessage.Role.USER) "用户" else "助手"
            sb.append("【").append(who).append("】\n").append(m.content.trim()).append("\n\n")
        }
        if (sb.isBlank()) sb.append("你好")
        return sb.toString()
    }

    private suspend fun sessionId(prompt: String): String {
        convCache[instanceId]?.let { if (it.isNotBlank()) return it }
        val created = ImaApi.initSession(session, netTag, prompt.replace("\n", " ").take(20))
            ?: throw LLMError.ProviderError("无法创建 IMA 会话，请稍后重试")
        convCache[instanceId] = created
        return created
    }

    private fun splitModelId(id: String): Pair<String, Int> {
        val parts = id.split('#')
        val mid = parts.getOrNull(0).orEmpty().ifBlank { "official_paid_hy4" }
        val type = parts.getOrNull(1)?.toIntOrNull() ?: 110000
        return mid to type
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
        val prompt = buildPrompt(messages, systemPrompt, tools)
        val sid = sessionId(prompt)
        val (modelId, modelType) = splitModelId(model.id)
        var toolCalls = 0
        val pending = StringBuilder()
        val fence = StringBuilder()
        var inFence = false

        suspend fun emitFence(block: String) {
            var body = block.removePrefix("```").removeSuffix("```").trim()
            val nl = body.indexOf('\n')
            if (nl > 0) {
                val first = body.substring(0, nl).trim()
                if (!first.startsWith("{") && !first.startsWith("[")) body = body.substring(nl + 1).trim()
            }
            var obj = runCatching { JSONObject(body) }.getOrNull()
            if (obj == null) {
                Regex("""\{[\s\S]*\}""").find(body)?.let { obj = runCatching { JSONObject(it.value) }.getOrNull() }
            }
            val tool = obj
            val toolName = tool?.optString("name").orEmpty().ifBlank { tool?.optString("tool").orEmpty() }
            if (tool != null && toolName.isNotBlank()) {
                val rawArgs = tool.opt("arguments") ?: tool.opt("args")
                val args = when (rawArgs) {
                    is JSONObject -> rawArgs
                    is String -> runCatching { JSONObject(rawArgs) }.getOrNull() ?: JSONObject()
                    else -> JSONObject()
                }
                val id = "ima_" + UUID.randomUUID().toString().take(8)
                emit(LLMStreamChunk.ToolUseStart(id, toolName))
                emit(LLMStreamChunk.ToolInputDelta(id, args.toString()))
                emit(LLMStreamChunk.ToolCallComplete(id, toolName, args))
                toolCalls += 1
            } else {
                emit(LLMStreamChunk.Text(block))
            }
        }

        suspend fun drain(force: Boolean) {
            while (true) {
                val s = pending.toString()
                if (s.isEmpty()) return
                if (inFence) {
                    val close = s.indexOf("```", 3)
                    if (close < 0) return
                    fence.append(s.substring(0, close + 3))
                    val block = fence.toString()
                    fence.setLength(0)
                    inFence = false
                    pending.delete(0, close + 3)
                    emitFence(block)
                    continue
                }
                val idx = s.indexOf("```")
                if (idx >= 0) {
                    if (idx > 0) emit(LLMStreamChunk.Text(s.substring(0, idx)))
                    pending.delete(0, idx + 3)
                    fence.append("```")
                    inFence = true
                    continue
                }
                val keep = if (!force && (s.endsWith("`") || s.endsWith("``"))) 2 else 0
                val cut = s.length - keep
                if (cut <= 0) return
                emit(LLMStreamChunk.Text(s.substring(0, cut)))
                pending.delete(0, cut)
                if (!force) return
            }
        }

        var failure: String? = null
        ImaApi.chatStream(session, netTag, sid, prompt, modelId, modelType).collect { d ->
            d.text?.takeIf { it.isNotEmpty() }?.let {
                pending.append(it)
                drain(false)
            }
            d.error?.let { failure = it }
        }
        drain(true)

        failure?.let { msg ->
            convCache.remove(instanceId)
            throw when {
                msg.contains("登录") || msg.contains("401") ->
                    LLMError.InvalidApiKey("IMA 登录态已失效，请重新登录")
                msg.contains("429") -> LLMError.RateLimited()
                else -> LLMError.ProviderError(msg)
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
                is LLMStreamChunk.Usage -> usage = chunk.usage
                else -> Unit
            }
        }
        return LLMResponse(text = text.toString(), stopReason = null, usage = usage)
    }

    companion object {
        private val convCache = ConcurrentHashMap<String, String>()
    }
}
