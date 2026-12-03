package com.openminis.app.ui.sandbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.sandbox.ContainerDns
import com.openminis.app.sandbox.RootfsManager
import com.openminis.app.ui.settings.SettingsScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ContainerDnsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(ContainerDns.mode(context)) }
    var saved by remember { mutableStateOf(ContainerDns.rawServers(context)) }
    var draft by remember { mutableStateOf(saved) }
    var effective by remember { mutableStateOf(ContainerDns.plan(context)) }

    val parsed = ContainerDns.parse(draft)

    fun persist(newMode: ContainerDns.DnsMode, servers: String) {
        ContainerDns.save(context, newMode, servers)
        mode = newMode
        saved = ContainerDns.rawServers(context)
        draft = saved
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { RootfsManager.getInstance(context).refreshDns() } }
            effective = ContainerDns.plan(context)
        }
    }

    SettingsScaffold(title = "容器 DNS", onBack = onBack) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                ModeRow(
                    title = "跟随系统",
                    subtitle = "用设备当前的 DNS，切换 Wi-Fi 自动变化",
                    selected = mode == ContainerDns.DnsMode.AUTO,
                    onClick = { if (mode != ContainerDns.DnsMode.AUTO) persist(ContainerDns.DnsMode.AUTO, saved) },
                )
                Spacer(Modifier.height(8.dp))
                ModeRow(
                    title = "自定义",
                    subtitle = "固定一组解析服务器，适合容器内解析异常",
                    selected = mode == ContainerDns.DnsMode.CUSTOM,
                    onClick = { if (mode != ContainerDns.DnsMode.CUSTOM) persist(ContainerDns.DnsMode.CUSTOM, saved) },
                )
            }
        }

        if (mode == ContainerDns.DnsMode.CUSTOM) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("服务器", fontSize = 12.sp) },
                        placeholder = {
                            Text("223.5.5.5\n2400:3200::1", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        minLines = 3,
                        isError = !parsed.isValid,
                        supportingText = {
                            val msg = when {
                                !parsed.isValid -> "格式不对：" + parsed.invalid.joinToString(", ")
                                parsed.servers.isEmpty() -> "至少填一个"
                                parsed.servers.size > ContainerDns.RESOLVER_MAX_SERVERS ->
                                    "最多 ${ContainerDns.RESOLVER_MAX_SERVERS} 个"
                                else -> "一行一个，支持 IPv4 / IPv6"
                            }
                            Text(msg, fontSize = 11.sp)
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        val normalized = parsed.servers.joinToString("\n")
                        TextButton(
                            onClick = { persist(ContainerDns.DnsMode.CUSTOM, draft) },
                            enabled = parsed.isValid && normalized.isNotEmpty() && normalized != saved,
                        ) {
                            Text("保存", fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        Text(
            text = when (val p = effective) {
                is ContainerDns.Plan.Custom -> "当前生效：${p.servers.joinToString(", ")}"
                ContainerDns.Plan.System -> "当前生效：跟随系统"
            },
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun ModeRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .size(18.dp)
                .background(
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(MaterialTheme.colorScheme.onPrimary, CircleShape),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
