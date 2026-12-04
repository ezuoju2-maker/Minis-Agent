package com.openminis.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.R
import com.openminis.app.data.model.ProviderType
import com.openminis.app.data.repository.ProviderRepository

/**
 * 登录接入：只用各平台官方账号登录，登录后直接调用，不需要 API Key。
 * 列表刻意做小：一行一个平台，右侧只留状态，不写说明段落。
 */
@Composable
fun LoginAccessScreen(
    providerRepository: ProviderRepository,
    onBack: () -> Unit,
    onOpenPlatform: (String) -> Unit,
    onOpenKimi: () -> Unit,
) {
    val instances = providerRepository.instances

    SettingsScaffold(title = "登录接入", onBack = onBack) {
        Text(
            text = "用账号登录，免 API Key；凭证只存本机。",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 10.dp),
        )

        SettingsSection(header = "国内平台") {
            builtInPlatforms.forEachIndexed { index, platform ->
                val instanceId =
                    if (platform.id == "workbuddy") "workbuddy-builtin" else "builtin-${platform.id}"
                val loggedIn = instances.firstOrNull { it.id == instanceId }
                    ?.let { providerRepository.hasAnyCredential(it) } == true
                val guard = com.openminis.app.network.SessionGuard.status(platform.id)
                SettingsRow(
                    title = platform.name,
                    subtitle = if (loggedIn) "${platform.subtitle} · $guard" else platform.subtitle,
                    logoRes = platform.logoRes,
                    showDivider = true,
                    trailing = { StatusPill(loggedIn) },
                    onClick = { onOpenPlatform(platform.id) },
                )
            }
            val kimiLogged = instances.any {
                it.providerType == ProviderType.kimiCode && providerRepository.hasAnyCredential(it)
            }
            SettingsRow(
                title = "Kimi Code",
                subtitle = "Moonshot · 账号登录",
                logoRes = R.drawable.ic_kimi,
                showDivider = false,
                trailing = { StatusPill(kimiLogged) },
                onClick = onOpenKimi,
            )
        }

        Text(
            text = "同一账号串行、间隔 1.5 秒、429 自动退避、每日上限 600 次，触发验证即暂停。",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp),
        )
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun StatusPill(connected: Boolean) {
    val color = if (connected) Color(0xFF2E9E5B) else Color(0xFF9AA0A6)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = if (connected) "已连接" else "未登录",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = color,
        )
    }
}
