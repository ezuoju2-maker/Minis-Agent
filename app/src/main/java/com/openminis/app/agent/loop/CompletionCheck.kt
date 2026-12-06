package com.openminis.app.agent.loop

/**
 * 收尾前的一道确定性检查：模型说"做完了"，但刚刚的工具调用是失败的。
 *
 * 这是 harness 里最容易被跳过的一步——"完成"被当成模型的断言，而不是一个要验证的状态。
 * 这里不做语义评审（那要多花一次模型调用），只做一次免费的交叉核对：**答案在宣称成功，
 * 而最近几次工具结果以失败收场**，就把证据摆回去让它自己确认。每次运行最多触发一次，
 * 不会把收尾拖成死循环。
 */
object CompletionCheck {

    data class ToolOutcome(val name: String, val failed: Boolean)

    private val SUCCESS_CLAIMS = listOf(
        "done", "completed", "finished", "fixed", "resolved", "success", "all set",
        "完成", "已完成", "搞定了", "修好了", "修复了", "成功", "已解决", "已经完成",
    )

    /** 答案里已经承认失败时不要拦——那是诚实的收尾，不是过度自信。 */
    private val FAILURE_ACK = listOf(
        "failed", "could not", "couldn't", "unable to", "not able to", "error", "did not work",
        "失败", "未能", "无法", "没有成功", "报错", "未完成", "没做成",
    )

    fun needsVerification(answer: String, recent: List<ToolOutcome>): Boolean {
        val text = answer.trim()
        if (text.length < 8) return false
        if (recent.isEmpty()) return false
        val lower = text.lowercase()
        if (FAILURE_ACK.any { lower.contains(it) }) return false
        if (SUCCESS_CLAIMS.none { lower.contains(it) }) return false

        // 最近一次必须失败；再看最近三次里是否至少两次失败——单次偶发失败不足以推翻结论。
        val tail = recent.takeLast(3)
        if (!tail.last().failed) return false
        return tail.count { it.failed } >= 2
    }

    fun nudge(recent: List<ToolOutcome>): String {
        val failed = recent.takeLast(3).filter { it.failed }.map { it.name }.distinct()
        val names = if (failed.isEmpty()) "the last tool calls" else failed.joinToString(", ")
        return "Before you finish: your answer says the work is done, but the most recent tool results " +
            "($names) came back as failures. Do not claim success on top of a failed result. " +
            "Either fix the cause and re-run the check, or state plainly what still fails and what " +
            "you tried. One verification step, then answer."
    }
}
