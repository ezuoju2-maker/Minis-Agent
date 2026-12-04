package com.openminis.app.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.openminis.app.adb.AdbManager
import kotlinx.coroutines.launch

/**
 * ADB 通道设置：App 自带的 adb 客户端连本机无线调试，拿到 shell 权限。
 * 不依赖 Shizuku、不需要 root、不装第三方 App。
 */
@Composable
fun AdbPermissionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snap by AdbManager.state.collectAsState()

    var pairPort by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        AdbManager.ensureBinary()
        AdbManager.refresh()
    }

    SettingsScaffold(title = "ADB 通道", onBack = onBack) {
        SettingsSection(
            header = "状态",
            footer = "App 自带的 adb 客户端运行在内置 Linux 沙箱里，通过 127.0.0.1 连本机「无线调试」，拿到 shell（uid 2000）权限——和 Shizuku 拿到的权限级别相同，但不需要安装任何第三方软件。",
        ) {
            SettingsRow(
                title = when (snap.state) {
                    AdbManager.State.NO_BINARY -> "未安装 adb 客户端"
                    AdbManager.State.NEEDS_PAIR -> "未配对"
                    AdbManager.State.CONNECTED -> "已连接"
                    AdbManager.State.ERROR -> "通道异常"
                },
                subtitle = buildString {
                    if (snap.version.isNotEmpty()) append(snap.version)
                    if (snap.serial.isNotEmpty()) {
                        if (isNotEmpty()) append(" · ")
                        append(snap.serial)
                    }
                    if (snap.detail.isNotEmpty()) {
                        if (isNotEmpty()) append("\n")
                        append(snap.detail)
                    }
                    if (isEmpty()) append("先把 adb 客户端装进沙箱")
                },
                trailing = {
                    Text(
                        text = when (snap.state) {
                            AdbManager.State.CONNECTED -> "就绪"
                            AdbManager.State.NO_BINARY -> "缺组件"
                            else -> "待完成"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (snap.state == AdbManager.State.CONNECTED) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        },
                    )
                },
                showDivider = false,
            )
        }

        if (snap.state == AdbManager.State.NO_BINARY) {
            SettingsSection(header = "第一步", footer = "adb 客户端只在沙箱里装一次，随 rootfs 保存，之后不再需要联网。") {
                SettingsRow(
                    title = if (busy == "install") "正在安装…" else "安装 adb 客户端",
                    subtitle = "在沙箱内执行 apt install adb，不下载任何 APK",
                    onClick = {
                        if (busy.isNotEmpty()) return@SettingsRow
                        busy = "install"
                        note = ""
                        scope.launch {
                            val r = AdbManager.installBinary()
                            note = if (r.succeeded) "安装完成：${r.combined}" else "安装失败：${r.combined}"
                            busy = ""
                            AdbManager.refresh()
                        }
                    },
                    showDivider = false,
                )
            }
        }

        SettingsSection(
            header = "第二步 · 配对",
            footer = "打开「开发者选项 → 无线调试」，点「使用配对码配对设备」，把弹窗里的端口和六位码填到下面。配对只需一次；之后 adb 用沙箱里保存的密钥自动认证。手机重启后若无线调试端口变了，回到这里重新连接即可。",
        ) {
            SettingsRow(
                title = "打开开发者选项",
                subtitle = "无线调试开关在这个页面里",
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
            )
            OutlinedTextField(
                value = pairPort,
                onValueChange = { pairPort = it.filter(Char::isDigit).take(5) },
                label = { Text("配对端口") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            )
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.filter(Char::isDigit).take(6) },
                label = { Text("六位配对码") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            )
            Button(
                onClick = {
                    if (busy.isNotEmpty()) return@Button
                    busy = "pair"
                    note = ""
                    scope.launch {
                        val p = pairPort.toIntOrNull()
                        val r = if (p == null || code.length < 6) {
                            AdbManager.ProcessResult(2, "端口或配对码不完整")
                        } else {
                            AdbManager.pair(p, code)
                        }
                        note = if (r.succeeded) "配对成功：${r.combined}" else "配对失败：${r.combined}"
                        busy = ""
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(if (busy == "pair") "配对中…" else "配对")
            }
            OutlinedTextField(
                value = connectPort,
                onValueChange = { connectPort = it.filter(Char::isDigit).take(5) },
                label = { Text("连接端口（无线调试首页显示的端口）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            )
            Button(
                onClick = {
                    if (busy.isNotEmpty()) return@Button
                    busy = "connect"
                    note = ""
                    scope.launch {
                        val p = connectPort.toIntOrNull()
                        val r = if (p == null) AdbManager.ProcessResult(2, "端口不完整")
                        else AdbManager.connect(p)
                        note = if (r.succeeded) "已连接：${r.combined}" else "连接失败：${r.combined}"
                        busy = ""
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(if (busy == "connect") "连接中…" else "连接")
            }
            if (note.isNotEmpty()) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        SettingsSection(
            header = "第三步 · 授权",
            footer = "一次性把能给的权限全给到：运行时权限逐个 grant、特殊权限走 appops、通知监听与无障碍服务直接绑定。每一步独立成败，不会中断。",
        ) {
            SettingsRow(
                title = if (busy == "grant") "正在授权…" else "一键授予全部权限",
                subtitle = "对 Minis 自身执行 pm grant + appops allow + 绑定无障碍/通知监听",
                onClick = {
                    if (busy.isNotEmpty()) return@SettingsRow
                    busy = "grant"
                    note = ""
                    scope.launch {
                        val log = AdbManager.grantAll()
                        note = log.joinToString("\n")
                        busy = ""
                    }
                },
            )
            SettingsRow(
                title = "断开连接",
                subtitle = "断开后特权工具会返回 adb_not_paired，直到重新连上",
                onClick = {
                    scope.launch {
                        AdbManager.disconnect()
                        note = "已断开"
                    }
                },
                showDivider = false,
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}
