package com.openminis.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.R
import com.openminis.app.network.NetworkHub
import com.openminis.app.sandbox.ContainerDns

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkHubScreen(
    onBack: () -> Unit,
    onRouting: () -> Unit,
    onProxies: () -> Unit,
    onDns: () -> Unit,
) {
    val settings by NetworkHub.settings.collectAsState()
    val context = LocalContext.current
    val dns = remember { ContainerDns.mode(context) }

    val routeLabel = when {
        settings.forceDirect -> "已暂停"
        else -> routeSummary(settings.defaultRoute, settings)
    }
    val proxyLabel = when (settings.proxies.size) {
        0 -> "未配置"
        1 -> settings.proxies.first().displayName
        else -> "${settings.proxies.size} 个代理"
    }
    val dnsLabel = if (dns == ContainerDns.DnsMode.CUSTOM) "固定解析" else "跟随系统"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_network), fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EntryCard(
                title = "路由",
                value = routeLabel,
                icon = Icons.Outlined.Lan,
                tint = Color(0xFF007AFF),
                onClick = onRouting,
            )
            EntryCard(
                title = "代理",
                value = proxyLabel,
                icon = Icons.Outlined.Router,
                tint = Color(0xFFFF9500),
                onClick = onProxies,
            )
            EntryCard(
                title = "容器 DNS",
                value = dnsLabel,
                icon = Icons.Outlined.Dns,
                tint = Color(0xFF8E8E93),
                onClick = onDns,
            )
        }
    }
}

@Composable
private fun EntryCard(
    title: String,
    value: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(21.dp), tint = tint)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = value,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
        }
    }
}

private fun routeSummary(raw: String, settings: com.openminis.app.network.NetworkSettings): String {
    val route = com.openminis.app.network.NetworkRoute.parse(raw)
    return when (route) {
        com.openminis.app.network.NetworkRoute.Direct -> "直连"
        com.openminis.app.network.NetworkRoute.FollowDefault -> "跟随默认"
        com.openminis.app.network.NetworkRoute.Tailscale -> "直连"
        is com.openminis.app.network.NetworkRoute.Proxy ->
            settings.proxies.firstOrNull { it.id == route.id }?.displayName ?: "直连"
    }
}
