package com.openminis.app.provider

import android.content.Context
import com.openminis.app.auth.BuiltInAccountStore
import com.openminis.app.auth.QoderApi
import com.openminis.app.data.model.AgentToolDefinition
import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.LLMMessage
import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.model.LLMResponse
import com.openminis.app.data.model.LLMStreamChunk
import com.openminis.app.data.model.LLMUsage
import com.openminis.app.data.model.ThinkingLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

internal class QoderChatProvider(
    private val context: Context,
    override var model: LLMModel,
) : LLMProvider, com.openminis.app.network.NetworkTagged {

    override val name: String = "Qoder"
    override val defaultMaxOutputTokens: Int = 32_000
    override var netTag: String? = null

    // Board 12: board 11's CredentialInvalidated(ref) contract needs a stable
    // credential fingerprint on every provider. Qoder was the one built-in
    // adapter that never supplied one, so a 401 could not be attributed back
    // to this account/key by the model-access pool and degradation plan.
    @Volatile
    private var cachedCredentialRef: String? = null
    override val credentialRef: String? get() = cachedCredentialRef

    private fun toQoderMessages(
        messages: List<LLMMessage>,
        systemPrompt: String?,
        imageParts: List<LLMMessage.ImagePart>,
    ): List<QoderApi.QoderChatMessage> {
        val out = mutableListOf<QoderApi.QoderChatMessage>()
        if (!systemPrompt.isNullOrBlank()) {
            out.add(QoderApi.QoderChatMessage("system", systemPrompt))
        }
        for (m in messages) {
            val role = when (m.role) {
                LLMMessage.Role.USER -> "user"
                LLMMessage.Role.ASSISTANT -> "assistant"
            }
            val imgs = if (m.role == LLMMessage.Role.USER) {
                m.imageParts.mapNotNull { part ->
                    runCatching {
                        val b64 = android.util.Base64.encodeToString(part.data, android.util.Base64.NO_WRAP)
                        "data:${part.mimeType};base64,$b64"
                    }.getOrNull()
                }
            } else emptyList()
            out.add(QoderApi.QoderChatMessage(role, m.content, imgs))
        }
        if (imageParts.isNotEmpty()) {
            val extra = imageParts.mapNotNull { part ->
                runCatching {
                    val b64 = android.util.Base64.encodeToString(part.data, android.util.Base64.NO_WRAP)
                    "data:${part.mimeType};base64,$b64"
                }.getOrNull()
            }
            val idx = out.indexOfLast { it.role == "user" }
            if (idx >= 0 && extra.isNotEmpty()) {
                out[idx] = out[idx].copy(images = out[idx].images + extra)
            }
        }
        return out
    }

    private fun accountOrThrow(): com.openminis.app.auth.BuiltInAccount {
        val region = BuiltInAccountStore.activeRegion(context, "qoder")
        return BuiltInAccountStore.load(context, "qoder", region)
            ?: throw LLMError.InvalidApiKey("Qoder 账号未登录")
    }

    private fun upstreamId(): String = QoderApi.upstreamModelId(model.id)

    /** One tool call assembled across SSE deltas. */
    private class ToolAcc {
        var id: String = ""
        var name: String = ""
        val args = StringBuilder()
        var started: Boolean = false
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
        val account = accountOrThrow()
        cachedCredentialRef = com.openminis.app.account.contract.AccountCredentialBridge
            .credentialRef(account.accessToken.orEmpty())
        val qMessages = toQoderMessages(messages, null, imageParts)
        val toolsJson = if (tools.isEmpty()) null else org.json.JSONArray().apply {
            tools.forEach { put(it.toOpenAIJson()) }
        }
        try {            val calls = LinkedHashMap<Int, ToolAcc>()
            var stopReason = "stop"
            QoderApi.chatStream(
                account, upstreamId(), qMessages,
                tools = toolsJson,
                systemText = systemPrompt,
                enableThinking = thinkingLevel != ThinkingLevel.OFF,
                reasoningEffort = qoderEffort(thinkingLevel),
                maxTokens = maxTokens,
                temperature = temperature,
                displayName = model.displayName,
                vision = model.inputModalities?.contains("image") == true,
                reasoning = model.supportsReasoning == true,
                contextWindow = model.contextWindow,
            ).collect { d ->
                if (d.content.isNotEmpty()) emit(LLMStreamChunk.Text(d.content))
                if (d.reasoning.isNotEmpty()) emit(LLMStreamChunk.ReasoningContent(d.reasoning))
                if (d.finishReason.isNotBlank()) {
                    stopReason = when (d.finishReason) {
                        "tool_calls", "function_call" -> "tool_use"
                        "length", "max_tokens" -> "max_tokens"
                        else -> "stop"
                    }
                }
                d.toolCalls?.let { arr ->
                    // Qoder streams `arguments` as fragments (like OpenAI). Emitting every
                    // fragment as a finished call handed the executor unparsable JSON, so the
                    // tool ran with {} and the turn looked like "Qoder cannot use tools".
                    for (i in 0 until arr.length()) {
                        val tc = arr.optJSONObject(i) ?: continue
                        val idx = tc.optInt("index", i)
                        val acc = calls.getOrPut(idx) { ToolAcc() }
                        tc.optString("id", "").takeIf { it.isNotBlank() }?.let { acc.id = it }
                        val fn = tc.optJSONObject("function")
                        fn?.optString("name", "")?.takeIf { it.isNotBlank() }?.let { acc.name = it }
                        fn?.optString("arguments", "")?.takeIf { it.isNotEmpty() }?.let { acc.args.append(it) }
                        if (acc.id.isNotBlank() && acc.name.isNotBlank() && !acc.started) {
                            acc.started = true
                            emit(LLMStreamChunk.ToolUseStart(acc.id, acc.name))
                        }
                        if (acc.id.isNotBlank() && acc.args.isNotEmpty()) {
                            emit(LLMStreamChunk.ToolInputDelta(acc.id, acc.args.toString()))
                        }
                    }
                }
                if (d.inputTokens > 0 || d.outputTokens > 0) {
                    emit(LLMStreamChunk.Usage(LLMUsage(
                        inputTokens = d.inputTokens,
                        outputTokens = d.outputTokens,
                        cacheReadInputTokens = d.cachedTokens,
                    )))
                }
            }
            for (acc in calls.values) {
                if (acc.id.isBlank() || acc.name.isBlank()) continue
                val raw = acc.args.toString()
                val args = runCatching { org.json.JSONObject(raw) }.getOrNull() ?: org.json.JSONObject()
                val repairs = ToolJsonRepair.repair(acc.name, args, raw, tools)
                if (repairs.isNotEmpty()) {
                    com.openminis.app.logging.AppLogger.info(
                        "QoderProvider",
                        "tool args repaired for ${acc.name}: ${repairs.joinToString()} (len=${raw.length})",
                    )
                }
                emit(LLMStreamChunk.ToolCallComplete(acc.id, acc.name, args))
            }
            if (calls.isNotEmpty() && stopReason == "stop") stopReason = "tool_use"
            emit(LLMStreamChunk.Finished(stopReason))
        } catch (e: QoderApi.QoderChatException) {
            throw mapError(e)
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
        val reasoning = StringBuilder()
        var usage: LLMUsage? = null
        try {
            streamMessageClamped(messages, systemPrompt, maxTokens, temperature, imageParts, tools, thinkingLevel)
                .collect { chunk ->
                    when (chunk) {
                        is LLMStreamChunk.Text -> text.append(chunk.text)
                        is LLMStreamChunk.ReasoningContent -> reasoning.append(chunk.content)
                        is LLMStreamChunk.ThinkingDelta -> reasoning.append(chunk.text)
                        is LLMStreamChunk.Usage -> usage = chunk.usage
                        else -> Unit
                    }
                }
        } catch (e: LLMError) {
            throw e
        }
        return LLMResponse(text = text.toString(), stopReason = "stop", usage = usage)
    }

    private fun mapError(e: QoderApi.QoderChatException): LLMError {
        val code = e.businessCode
        val text = e.message.orEmpty()
        return when {
            code == "105" -> LLMError.InvalidApiKey(text.ifBlank { "登录态已过期" })
            code == "110" || code == "113" || code == "115" || code == "116" ||
                code == "117" || code == "118" || code == "119" || code == "122" ||
                code == "402" || code == "6004" -> LLMError.ProviderError(text.ifBlank { "额度不足" })
            code == "406" -> LLMError.ProviderError(text.ifBlank { "内容审核未通过" })
            code == "429" || text.contains("HTTP 429") -> LLMError.RateLimited()
            code == "500" || code == "10408" || code == "10500" || code == "10605" ||
                text.contains("HTTP 5") -> LLMError.TransientError(text.ifBlank { "上游临时错误" })
            text.contains("HTTP 401") ->
                LLMError.InvalidApiKey("Qoder 登录已过期或令牌与站点不匹配，请在 设置 → 内置平台 重新登录")
            text.contains("HTTP 403") ->
                LLMError.ProviderError(
                    "$text\n（多半是登录态失效、账号没有该模型权限，或上游把排队塞进了 403）",
                )
            else -> LLMError.ProviderError(text.ifBlank { "Qoder 请求失败" })
        }
    }

    private fun qoderEffort(level: ThinkingLevel): String? = when (level) {
        ThinkingLevel.OFF -> null
        ThinkingLevel.LOW -> "low"
        ThinkingLevel.MEDIUM -> "medium"
        ThinkingLevel.HIGH -> "high"
        ThinkingLevel.XHIGH -> "xhigh"
        ThinkingLevel.MAX, ThinkingLevel.ULTRA -> "max"
    }
}
