package com.openminis.app.provider

import com.openminis.app.data.model.AgentToolDefinition
import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.LLMMessage
import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.model.LLMResponse
import com.openminis.app.data.model.LLMStreamChunk
import com.openminis.app.data.model.LLMUsage
import com.openminis.app.data.model.ThinkingLevel
import com.openminis.app.provider.contract.ProviderSloMonitor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeoutOrNull

interface LLMProvider {
    val name: String
    var model: LLMModel

    /**
     * SHA-256 prefix (see `ApiKeyPool.ref`) of the credential this adapter was
     * built with, when the wire uses an API key. The key-rotation path blames
     * exactly this key instead of whichever key the pool selected last.
     */
    val credentialRef: String? get() = null

    fun effectiveMaxOutputTokens(model: LLMModel): Int =
        model.maxOutputTokens ?: defaultMaxOutputTokens

    val defaultMaxOutputTokens: Int get() = 16_384

    val streamTextIsMonolithic: Boolean get() = false

    suspend fun sendMessage(
        messages: List<LLMMessage>,
        systemPrompt: String?,
        maxTokens: Int,
        temperature: Double? = null,
        imageParts: List<LLMMessage.ImagePart> = emptyList(),
        tools: List<AgentToolDefinition> = emptyList(),
        thinkingLevel: ThinkingLevel = ThinkingLevel.OFF,
    ): LLMResponse = sendMessageClamped(
        messages, systemPrompt, maxTokens, temperature, imageParts, tools,
        clampThinkingLevel(thinkingLevel),
    )

    fun streamMessage(
        messages: List<LLMMessage>,
        systemPrompt: String?,
        maxTokens: Int,
        temperature: Double? = null,
        imageParts: List<LLMMessage.ImagePart> = emptyList(),
        tools: List<AgentToolDefinition> = emptyList(),
        thinkingLevel: ThinkingLevel = ThinkingLevel.OFF,
    ): Flow<LLMStreamChunk> = streamMessageClamped(
        messages, systemPrompt, maxTokens, temperature, imageParts, tools,
        clampThinkingLevel(thinkingLevel),
    ).trackProviderSlo(name, model.id)

    suspend fun sendMessageClamped(
        messages: List<LLMMessage>,
        systemPrompt: String?,
        maxTokens: Int,
        temperature: Double?,
        imageParts: List<LLMMessage.ImagePart>,
        tools: List<AgentToolDefinition>,
        thinkingLevel: ThinkingLevel,
    ): LLMResponse

    fun streamMessageClamped(
        messages: List<LLMMessage>,
        systemPrompt: String?,
        maxTokens: Int,
        temperature: Double?,
        imageParts: List<LLMMessage.ImagePart>,
        tools: List<AgentToolDefinition>,
        thinkingLevel: ThinkingLevel,
    ): Flow<LLMStreamChunk>

    fun echoesReasoningContent(thinkingLevel: ThinkingLevel): Boolean = false

    fun clampThinkingLevel(level: ThinkingLevel): ThinkingLevel {
        val ceiling = model.catalogMaxThinkingLevel
        return if (level.rank > ceiling.rank) ceiling else level
    }
}

fun Flow<LLMStreamChunk>.failOnSilentEmptyCompletion(providerName: String): Flow<LLMStreamChunk> = flow {
    var sawContent = false
    var sawFinishReason = false
    collect { chunk ->
        when (chunk) {
            is LLMStreamChunk.Text -> if (chunk.text.isNotEmpty()) sawContent = true
            is LLMStreamChunk.ThinkingDelta -> if (chunk.text.isNotEmpty()) sawContent = true
            is LLMStreamChunk.ReasoningContent -> if (chunk.content.isNotEmpty()) sawContent = true
            is LLMStreamChunk.ToolUseStart,
            is LLMStreamChunk.ToolInputDelta,
            is LLMStreamChunk.ToolCallComplete,
            is LLMStreamChunk.MediaAttachment -> sawContent = true
            is LLMStreamChunk.Finished -> if (chunk.stopReason != null) sawFinishReason = true
            else -> {}
        }
        emit(chunk)
    }
    if (!sawContent && !sawFinishReason) {
        android.util.Log.w(
            "LLMProvider",
            "$providerName: stream completed with no content and no finish reason — treating as transient upstream failure",
        )
        throw LLMError.TransientError("Server returned an empty response (connection dropped or upstream error)")
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
fun <T> Flow<T>.withIdleTimeout(    idleMs: Long,
    onTimeout: (Long) -> Unit,
): Flow<T> = flow {
    coroutineScope {
        val channel = produceIn(this)
        while (true) {
            val result = withTimeoutOrNull(idleMs) { channel.receiveCatching() }
            if (result == null) {
                onTimeout(idleMs)
                throw LLMError.TransientError(
                    "Stream idle for ${idleMs}ms with no new data"
                )
            }
            if (result.isClosed) {
                result.exceptionOrNull()?.let { throw it }
                return@coroutineScope
            }
            emit(result.getOrThrow())
        }
    }
}

/**
 * Every provider stream funnels through here, so the SLO window sees all
 * adapters without each adapter knowing about it. TTFT is the first
 * content-bearing chunk, not the first SSE byte: keep-alive frames are not
 * tokens and must not make a hung endpoint look fast.
 */
private fun Flow<LLMStreamChunk>.trackProviderSlo(
    providerId: String,
    modelId: String,
): Flow<LLMStreamChunk> = flow {
    val startNs = System.nanoTime()
    var firstContentNs = 0L
    var usage: LLMUsage? = null
    var sawFinish = false
    try {
        collect { chunk ->
            if (firstContentNs == 0L && chunk.isContentBearing()) {
                firstContentNs = System.nanoTime()
            }
            when (chunk) {
                is LLMStreamChunk.Usage -> usage = chunk.usage
                is LLMStreamChunk.Finished -> sawFinish = true
                else -> {}
            }
            emit(chunk)
        }
        val endNs = System.nanoTime()
        ProviderSloMonitor.record(
            providerId = "$providerId/$modelId",
            ttftMs = ((if (firstContentNs == 0L) endNs else firstContentNs) - startNs) / 1_000_000,
            totalMs = (endNs - startNs) / 1_000_000,
            success = sawFinish,
            inputTokens = usage?.inputTokens ?: 0,
            outputTokens = usage?.outputTokens ?: 0,
            cachedInputTokens = usage?.cacheReadInputTokens ?: 0,
        )
    } catch (t: Throwable) {
        val endNs = System.nanoTime()
        ProviderSloMonitor.record(
            providerId = "$providerId/$modelId",
            ttftMs = ((if (firstContentNs == 0L) endNs else firstContentNs) - startNs) / 1_000_000,
            totalMs = (endNs - startNs) / 1_000_000,
            success = false,
            inputTokens = usage?.inputTokens ?: 0,
            outputTokens = usage?.outputTokens ?: 0,
            cachedInputTokens = usage?.cacheReadInputTokens ?: 0,
            errorClass = t.javaClass.simpleName,
        )
        throw t
    }
}

private fun LLMStreamChunk.isContentBearing(): Boolean = when (this) {
    is LLMStreamChunk.Text -> text.isNotEmpty()
    is LLMStreamChunk.ThinkingDelta -> text.isNotEmpty()
    is LLMStreamChunk.ReasoningContent -> content.isNotEmpty()
    is LLMStreamChunk.ToolUseStart,
    is LLMStreamChunk.ToolInputDelta,
    is LLMStreamChunk.ToolCallComplete,
    is LLMStreamChunk.MediaAttachment -> true
    else -> false
}
