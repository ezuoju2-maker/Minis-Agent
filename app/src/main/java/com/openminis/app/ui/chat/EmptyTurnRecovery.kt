package com.openminis.app.ui.chat

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage

internal object EmptyTurnRecovery {

    const val REMINDER: String =
        "\n\n<system-reminder>The previous response was empty. You MUST continue: " +
            "if the last message was a completed sub-agent result or a notice, acknowledge it " +
            "and take the next step or give the user a final answer; if more work is needed, " +
            "respond with the next tool call(s). Do not return an empty response.</system-reminder>"

    /**
     * A truncation ("length"/"max_tokens") with no text and no tool call is still an
     * empty turn: the model burned its budget on reasoning. It used to fall through
     * every branch here and end the turn silently, leaving the user with an empty
     * bubble and no error.
     */
    fun shouldClassifyAsEmptyTurn(hasText: Boolean, hasToolCall: Boolean, stopReason: String?): Boolean {
        if (hasText || hasToolCall) return false
        val reason = stopReason?.trim()?.lowercase()
        if (com.openminis.app.provider.StopReasons.isMaxTokens(reason)) return true
        if (reason == null || reason == "stop" || reason == "end_turn") return true
        return reason == "tool_calls" || reason == "tool_use"
    }

    /** True when the empty turn was cut off by the output-token ceiling. */
    fun isEmptyFromTruncation(stopReason: String?): Boolean =
        com.openminis.app.provider.StopReasons.isMaxTokens(stopReason?.trim()?.lowercase())

    fun turnHasText(turnText: String, blocks: List<AssistantBlock>, turnStartBlockIndex: Int): Boolean =
        turnText.isNotBlank() ||
            blocks.drop(turnStartBlockIndex.coerceAtLeast(0)).any { it.kind == "text" && it.content.isNotBlank() }

    sealed class Plan {
        data class NudgeExistingPart(val tailIndex: Int, val partIndex: Int, val isToolResult: Boolean) : Plan()

        object AppendStandalone : Plan()

        object GiveUp : Plan()
    }

    fun plan(history: List<LLMMessage>, alreadyFired: Boolean): Plan {
        if (alreadyFired) return Plan.GiveUp
        if (history.size < 2) return Plan.GiveUp
        val tailIdx = history.size - 2
        val tail = history[tailIdx]
        if (tail.role != LLMMessage.Role.USER) return Plan.GiveUp

        val trPartIdx = tail.contentParts.indexOfLast { it is AgentContentPart.ToolResult }
        if (trPartIdx >= 0) return Plan.NudgeExistingPart(tailIdx, trPartIdx, isToolResult = true)
        val txtPartIdx = tail.contentParts.indexOfLast { it is AgentContentPart.Text }
        if (txtPartIdx >= 0) return Plan.NudgeExistingPart(tailIdx, txtPartIdx, isToolResult = false)

        return Plan.AppendStandalone
    }
}
