package com.openminis.app.devicecontrol

/**
 * Deterministic action-level gate. `DeviceActionPolicy` classifies the 21
 * offload commands; this one classifies the UI action inside the a11y CLI.
 */
object UiActionRisk {
    enum class Tier { SAFE, WRITE, DANGEROUS }
    enum class Decision { ALLOW, CONFIRM, DENY }

    data class Verdict(val tier: Tier, val decision: Decision, val rule: String) {
        val allowed: Boolean get() = decision == Decision.ALLOW
    }

    private val DANGEROUS = listOf(
        "支付", "付款", "转账", "汇款", "发送", "删除", "卸载", "安装", "拨号", "呼叫", "验证码",
        "pay", "transfer", "send", "delete", "uninstall", "install", "call", "otp",
        "confirm payment", "submit order",
    )
    private val WRITE = setOf(
        "input", "settext", "paste", "clear", "toggle", "setprogress", "select", "swipe", "path", "pinch",
    )
    private val SAFE = setOf(
        "ui", "dump", "screen", "info", "find", "node", "wait", "event", "notify", "extract",
        "screenshot", "back", "home", "recents", "scroll", "service", "goal", "journal",
    )

    fun classify(action: String, label: String): Tier {
        val a = action.trim().lowercase()
        val l = label.lowercase()
        if (DANGEROUS.any { l.contains(it) }) return Tier.DANGEROUS
        if (a in SAFE) return Tier.SAFE
        return Tier.WRITE
    }

    @Suppress("UNUSED_PARAMETER")
    fun decide(
        action: String,
        label: String,
        packageName: String,
        tainted: Boolean,
        userConfirmed: Boolean,
    ): Verdict {
        val tier = classify(action, label)
        return when {
            tier == Tier.DANGEROUS && tainted && !userConfirmed ->
                Verdict(tier, Decision.DENY, "tainted-dangerous-action")
            tier == Tier.DANGEROUS && !userConfirmed ->
                Verdict(tier, Decision.CONFIRM, "dangerous-action-needs-confirmation")
            tier == Tier.DANGEROUS && userConfirmed ->
                Verdict(tier, Decision.ALLOW, "user-confirmed-dangerous")
            tier == Tier.WRITE && tainted && !userConfirmed ->
                Verdict(tier, Decision.CONFIRM, "tainted-write-needs-confirmation")
            else -> Verdict(tier, Decision.ALLOW, "allow")
        }
    }

    fun line(v: Verdict): String = buildString(180) {
        append("{\"event\":\"ui-action-risk\"")
        append(",\"tier\":\"").append(v.tier.name.lowercase()).append('"')
        append(",\"decision\":\"").append(v.decision.name.lowercase()).append('"')
        append(",\"rule\":\"").append(ActionOutcome.esc(v.rule)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }
}
