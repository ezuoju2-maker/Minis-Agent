package com.openminis.app.agent.loop

/**
 * 计划守卫：模型自己写下的 todo 清单，是"任务有没有做完"唯一机器可读的证据。
 *
 * 模型很容易在清单还剩 pending / in_progress 时直接给出收尾回答——它感觉自己讲完了，
 * 但计划里明明还有没动的步骤。这里不做语义判断，只读 `todo_write` 的状态：
 * 只要还有未完成项，收尾前就值得一次验证回合（和"宣称成功但工具失败"共用同一条闸门，
 * 每次运行最多一次，不会把收尾拖成死循环）。
 *
 * 为什么放在 loop 而不是 tools：这里只依赖两个计数，Host 侧读文件的部分留在 `TodoTools`，
 * 规则因此可以在纯 JVM 测试里被钉住。
 */
object PlanGuard {

    /** 与 `TodoTools.Counts` 同形，去掉 finished 部分：守卫只关心没做完的。 */
    data class Counts(val pending: Int, val inProgress: Int) {
        val unfinished: Int get() = pending + inProgress
        val isEmpty: Boolean get() = unfinished == 0
    }

    /** 只在确实有未完成项时返回提示；全完成或没有清单时返回 null。 */
    fun nudge(counts: Counts): String? {
        if (counts.isEmpty) return null
        val detail = buildList {
            if (counts.inProgress > 0) add("${counts.inProgress} in progress")
            if (counts.pending > 0) add("${counts.pending} pending")
        }.joinToString(", ")
        return "Your task plan still has ${counts.unfinished} unfinished item(s) ($detail). " +
            "Do not present the work as finished while the plan says otherwise. Either finish the " +
            "remaining steps now, or update the list with todo_write (mark what is done, cancel what " +
            "you are dropping and say why) and state plainly what is left. One verification step, " +
            "then answer."
    }
}
