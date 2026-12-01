package com.openminis.app.ui.settings

import androidx.compose.ui.graphics.Color
import com.openminis.app.R
import com.openminis.app.data.model.ProviderType

/**
 * OAuth 账号登录的三个内置平台。logo 直接用 App 内置的官方图标。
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
)

val builtInPlatforms: List<BuiltInPlatform> = listOf(
    BuiltInPlatform(
        id = "workbuddy",
        name = "WorkBuddy",
        subtitle = "账号登录 · 国内 / 国际双站点",
        logoRes = R.drawable.ic_workbuddy,
        accent = Color(0xFF0EC8A9),
        platformId = "workbuddy",
        regions = listOf("国内版", "国际版"),
    ),
    BuiltInPlatform(
        id = "qoder",
        name = "Qoder",
        subtitle = "阿里 Qoder · 账号登录",
        logoRes = R.drawable.ic_qoder,
        accent = Color(0xFF111111),
        platformId = "qoder",
        regions = listOf("国内版", "国际版"),
    ),
    BuiltInPlatform(
        id = "minimax",
        name = "MiniMax Code",
        subtitle = "MiniMax Code · 账号登录",
        logoRes = R.drawable.ic_minimax,
        accent = Color(0xFFE73562),
        platformId = "minimax",
        regions = listOf("国内版", "国际版"),
    ),
)
