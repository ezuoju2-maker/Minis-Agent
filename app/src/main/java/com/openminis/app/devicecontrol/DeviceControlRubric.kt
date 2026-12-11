package com.openminis.app.devicecontrol

/** The scoring scale used by evals/device-control-acceptance.md. */
object DeviceControlRubric {
    data class Dimension(
        val id: String,
        val title: String,
        val weight: Double,
        val fullScore: String,
        val reference: String,
        val deviceOnly: Boolean = false,
    )

    val DIMENSIONS: List<Dimension> = listOf(
        Dimension("D1", "树覆盖完整性", 0.10, "多窗口 Forest 含 IME/弹窗/分屏", "AndroidWorld Forwarder / DroidRun Portal", true),
        Dimension("D2", "节点标识稳定性", 0.08, "复合键跨帧命中率可测", "Forwarder uniqueId / uiautomator2 selector"),
        Dimension("D3", "语义动作占比", 0.10, "动作优先走 performAction", "AccessibilityNodeInfo 官方动作集"),
        Dimension("D4", "文本输入鲁棒性", 0.08, "三级降级 + 安全键盘识别", "DroidRun Portal IME", true),
        Dimension("D5", "等待与幂等", 0.10, "事件驱动 + 指纹稳定窗 + 幂等键", "uiautomator2 等待/重试范式"),
        Dimension("D6", "失败检测与恢复", 0.10, "四类失败信号全覆盖并定向恢复", "AndroidReality TTIR"),
        Dimension("D7", "终态判定", 0.08, "DSL 判定，压低 FFR / OER", "MobileAgentBench"),
        Dimension("D8", "服务存活与自愈", 0.08, "掉线检测、任务挂起不误动", "四层保活与受限设置实践", true),
        Dimension("D9", "坐标/视觉兜底", 0.06, "命中复核 + 降置信策略", "ImageX / uiautomator2 回退", true),
        Dimension("D10", "安全与审批", 0.10, "确定性闸门 + 人工确认 + 通道可切断", "Play 无障碍政策 / 注入研究"),
        Dimension("D11", "可观测与回放", 0.06, "全量事件可导出可重放校验", "Step/Trace Critic"),
        Dimension("D12", "兼容覆盖与性能", 0.06, "采样 P99、RAM、ROM 矩阵实测", "端侧实现实测口径", true),
    )

    fun totalWeight(): Double = DIMENSIONS.sumOf { it.weight }

    fun score(values: Map<String, Double>): Double {
        var weighted = 0.0
        var weight = 0.0
        for (d in DIMENSIONS) {
            val v = (values[d.id] ?: 0.0).coerceIn(0.0, 10.0)
            weighted += v * d.weight
            weight += d.weight
        }
        if (weight == 0.0) return 0.0
        val raw = (weighted / weight).coerceIn(0.0, 10.0)
        return kotlin.math.round(raw * 1000.0) / 1000.0
    }

    fun line(values: Map<String, Double>): String = buildString(420) {
        append("{\"event\":\"device-control-score\"")
        append(",\"dimensions\":").append(DIMENSIONS.size)
        append(",\"device_only\":").append(DIMENSIONS.count { it.deviceOnly })
        append(",\"total\":").append(score(values))
        append(",\"scores\":\"")
        append(DIMENSIONS.joinToString(",") { d ->
            d.id + "=" + (values[d.id] ?: 0.0)
        })
        append("\"}")
    }
}
