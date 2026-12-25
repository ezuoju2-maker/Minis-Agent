package com.openminis.app.ui.settings

import androidx.compose.ui.graphics.Color
import com.openminis.app.R
import com.openminis.app.data.model.ProviderType

/**
 * 「免费模型」的三个内置平台（WorkBuddy / MiniMax Code / DeepAI Code）。
 * 都走浏览器账号授权登录，logo 直接用 App 内置的官方图标。
 * 平台档案里的说明来自各平台的开源接入实现与官方口径，供详情页完整展示。
 */
data class BuiltInPlatform(
    val id: String,
    val name: String,
    val subtitle: String,
    val logoRes: Int,
    val accent: Color,
    val platformId: String? = null,
    val providerType: ProviderType? = null,
    val regions: List<String> = emptyList(),
    /** 官方入口（详情页可点击打开）。 */
    val homeUrl: String = "",
    /** 登录方式说明。 */
    val loginNote: String = "",
    /** 免费额度 / 积分说明。 */
    val freeNote: String = "",
    /** 签到说明。 */
    val checkinNote: String = "",
    /** 模型目录说明。 */
    val modelNote: String = "",
    /** 使用提示（限流、重置时间等）。 */
    val notice: String = "",
)

val builtInPlatforms: List<BuiltInPlatform> = listOf(
    BuiltInPlatform(
        id = "workbuddy",
        name = "WorkBuddy",
        subtitle = "腾讯 WorkBuddy · 国内 / 国际双站点",
        logoRes = R.drawable.ic_workbuddy,
        accent = Color(0xFF0EC8A9),
        platformId = "workbuddy",
        providerType = ProviderType.workBuddy,
        regions = listOf("国内版", "国际版"),
        homeUrl = "https://www.codebuddy.cn",
        loginNote = "腾讯账号 · 浏览器授权",
        freeNote = "每日登录 100 积分 · 每日签到最高 100 魔粒",
        checkinNote = "每日签到，连续 7 天奖励递增",
        modelNote = "GLM-5.3 / DeepSeek-V4.1 / Kimi-K3 / MiniMax-M3 / Hunyuan 等",
        notice = "国内站 copilot.tencent.com · 国际站 workbuddy.ai，同一账号体系、按站点分别计量",
    ),
    BuiltInPlatform(
        id = "minimax",
        name = "MiniMax Code",
        subtitle = "MiniMax Code · 设备码浏览器授权",
        logoRes = R.drawable.ic_minimax,
        accent = Color(0xFFE73562),
        platformId = "minimax",
        providerType = ProviderType.minimaxCode,
        regions = listOf("国内版", "国际版"),
        homeUrl = "https://www.minimaxi.com",
        loginNote = "设备码 · 浏览器确认授权",
        freeNote = "新账号首次 1000 积分 · 每日签到 100 积分（连续 7 天 300 → 500）",
        checkinNote = "每日签到 100 积分",
        modelNote = "MiniMax-M2.7 / MiniMax-M2.7-highspeed（200K 上下文 · 始终思考）",
        notice = "国内站 agent.minimax.cn · 国际站 agent.minimax.io，按站点分别登录",
    ),
    BuiltInPlatform(
        id = "deepai",
        name = "DeepAI Code",
        subtitle = "DeepAI Code · 浏览器授权 · 每日 Theos 额度",
        logoRes = R.drawable.ic_deepai,
        accent = Color(0xFF1B1F4B),
        platformId = "deepai",
        providerType = ProviderType.deepAi,
        regions = emptyList(),
        homeUrl = "https://deepai.org/deepai_code",
        loginNote = "浏览器授权（Google / Apple 登录的账号）",
        freeNote = "每日约 200 Theos 免费额度 · 0 Theos 模型不扣额度",
        checkinNote = "每日签到：访问 /theos 领取当日 Theos",
        modelNote = "GLM-5.3-Flash / DeepSeek-V4.1-Flash / GPT-6 Luna / Claude Opus 5.5 等 27 个模型",
        notice = "每天 UTC 04:03（北京时间 12:03）重置；免费额度按设备指纹分配，同一设备每天仅首个账号可领",
    ),
)