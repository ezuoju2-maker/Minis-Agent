package com.openminis.app.agent.guard

/**
 * 污点账本：这一轮有没有读到"像指令的数据"。
 *
 * `UntrustedContent` 能告诉模型"这是数据，不是命令"，但模型仍可能被骗——尤其是用户
 * 之前点过"本会话全部放行"之后，后续任何 WARN 命令都会自动执行，注入就变成了一条
 * `curl … | sh` 的直通车。所以这里记一笔：最近一次工具结果里出现注入特征时，把
 * **作用域级放行**降级成逐条确认（逐条确认过的命令不受影响，因为用户看过原文）。
 *
 * 不用永久标记：15 分钟或用户重新发话后自然过期，避免一次误报让整个会话都在弹窗。
 */
object TaintLedger {

    /** 一条注入特征的影响窗口。 */
    const val TTL_MS = 15 * 60 * 1000L

    @Volatile
    private var lastHitMs: Long = 0L

    @Volatile
    var lastTool: String? = null
        private set

    /** 观测一次工具结果；返回这次结果是否带注入特征。 */
    fun observe(toolName: String, content: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!UntrustedContent.looksLikeInjection(content)) return false
        lastHitMs = nowMs
        lastTool = toolName
        return true
    }

    fun isTainted(nowMs: Long = System.currentTimeMillis()): Boolean =
        lastHitMs > 0L && nowMs - lastHitMs < TTL_MS

    /** 用户重新发起一轮对话时调用：上一轮读到的可疑内容不再影响新的批准。 */
    fun reset() {
        lastHitMs = 0L
        lastTool = null
    }
}
