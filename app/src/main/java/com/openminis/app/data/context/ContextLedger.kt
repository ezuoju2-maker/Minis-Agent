package com.openminis.app.data.context

import com.openminis.app.data.ContextSizeMeter
import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage

/**
 * Where the context actually goes.
 *
 * The meter already answers "how full is it"; this answers "full of what". On a
 * phone agent the answer is almost always tool results, and knowing that is what
 * tells you whether to trim arguments, offload outputs, or compact.
 *
 * Pure and allocation-light: it walks the message list once and returns segments.
 */
object ContextLedger {

    data class Segment(val name: String, val tokens: Int)

    data class Report(
        val segments: List<Segment>,
        val total: Int,
        val window: Int,
    ) {
        val largest: Segment? = segments.filter { it.tokens > 0 }.maxByOrNull { it.tokens }
        val fillRatio: Double = if (window > 0) total.toDouble() / window.toDouble() else 0.0

        fun line(): String = buildString(120) {
            append("fixed=").append(k(segments.valueOf("fixed")))
            append(" prompt=").append(k(segments.valueOf("prompt")))
            append(" reply=").append(k(segments.valueOf("reply")))
            append(" reasoning=").append(k(segments.valueOf("reasoning")))
            append(" args=").append(k(segments.valueOf("args")))
            append(" results=").append(k(segments.valueOf("results")))
            append(" images=").append(k(segments.valueOf("images")))
            append(" audio=").append(k(segments.valueOf("audio")))
            append(" | total=").append(k(total))
            append('/').append(k(window))
            append(" (").append((fillRatio * 100).toInt()).append("%)")
            largest?.let { append(" largest=").append(it.name) }
        }

        private fun List<Segment>.valueOf(name: String): Int =
            firstOrNull { it.name == name }?.tokens ?: 0

        private fun k(tokens: Int): String {
            if (tokens < 1000) return tokens.toString()
            return String.format(java.util.Locale.US, "%.1fk", tokens / 1000.0)
        }
    }

    fun of(messages: List<LLMMessage>, fixedTokens: Int, window: Int): Report {
        var prompt = 0
        var reply = 0
        var reasoning = 0
        var args = 0
        var results = 0
        var images = 0
        var audio = 0
        for (m in messages) {
            if (!m.reasoningContent.isNullOrEmpty() && m.role == LLMMessage.Role.ASSISTANT) {
                reasoning += ContextSizeMeter.estimateWireTokens(m.reasoningContent)
            }
            for (p in m.contentParts) {
                when (p) {
                    is AgentContentPart.Text ->
                        if (m.role == LLMMessage.Role.USER) prompt += ContextSizeMeter.estimateTokens(p)
                        else reply += ContextSizeMeter.estimateTokens(p)

                    is AgentContentPart.ToolUse -> args += ContextSizeMeter.estimateTokens(p)

                    is AgentContentPart.ToolResult -> {
                        val image = p.imageData?.let { ContextSizeMeter.imageTokens(it) } ?: 0
                        images += image
                        results += (ContextSizeMeter.estimateTokens(p) - image).coerceAtLeast(0)
                    }

                    is AgentContentPart.ImageData -> images += ContextSizeMeter.estimateTokens(p)
                }
            }
            if (m.contentParts.isEmpty()) {
                val flat = ContextSizeMeter.estimateWireTokens(m.content)
                if (m.role == LLMMessage.Role.USER) prompt += flat else reply += flat
            }
            images += m.imageParts.sumOf { ContextSizeMeter.imageTokens(it.data) }
            audio += m.audioParts.sumOf { ContextSizeMeter.audioTokens(it) }
        }
        val segments = listOf(
            Segment("fixed", fixedTokens),
            Segment("prompt", prompt),
            Segment("reply", reply),
            Segment("reasoning", reasoning),
            Segment("args", args),
            Segment("results", results),
            Segment("images", images),
            Segment("audio", audio),
        )
        return Report(segments = segments, total = segments.sumOf { it.tokens }, window = window)
    }
}
