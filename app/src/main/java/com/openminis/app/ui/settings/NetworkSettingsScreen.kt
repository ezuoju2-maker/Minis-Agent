package com.openminis.app.ui.settings

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Troubleshoot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.network.NetworkDiagnostics
import com.openminis.app.network.NetworkAlertCenter
import com.openminis.app.network.NetworkAlertEvent
import com.openminis.app.network.NetworkHub
import com.openminis.app.network.NetworkRoute
import com.openminis.app.network.NetworkScope
import com.openminis.app.network.NetworkSettings
import com.openminis.app.network.ProxyServer
import com.openminis.app.network.WebViewNetworkProxy
import com.openminis.app.ui.components.DialogTextField
import com.openminis.app.ui.components.MinisTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class NetworkPage { ROUTING, PROXIES }

data class NetworkProviderRow(val id: String, val label: String)

@Composable
fun NetworkSettingsScreen(
    onBack: () -> Unit,
    page: NetworkPage = NetworkPage.ROUTING,
    providers: List<NetworkProviderRow> = emptyList(),
) {
    val settings by NetworkHub.settings.collectAsState()
    val lastError by NetworkHub.lastError.collectAsState()
    val failing by com.openminis.app.network.NetworkAlertCenter.failing.collectAsState()

    val title = when (page) {
        NetworkPage.ROUTING -> "路由"
        NetworkPage.PROXIES -> "代理"
    }

    SettingsScaffold(title = title, onBack = onBack) {
        if (page == NetworkPage.ROUTING) {
            if (settings.forceDirect) {
                SettingsSection(footer = "当前所有连接都直连。恢复后由 Agent 自动接管出口。") {
                    SettingsRow(
                        title = "网络已暂停",
                        icon = Icons.Outlined.Restore,
                        iconColor = Color(0xFFFF9500),
                        trailing = {
                            MinisTextButton(onClick = { NetworkHub.resume() }) { Text(stringResource(R.string.network_restore)) }
                        },
                        showDivider = false,
                    )
                }
            }
            SettingsSection(footer = "出口由 Agent 按当前任务自己挑：能直连就直连，遇到限速、地区限制或被拦时才换代理池里的出口，不需要你选。") {
                SettingsRow(
                    title = "出口策略",
                    subtitle = "自动",
                    showChevron = false,
                    showDivider = false,
                )
            }
            lastError?.let { err ->
                SettingsSection {
                    Text(
                        err,
                        color = Color(0xFFFF9500),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            DiagnosticsSection()
            SettingsSection(footer = "清掉所有代理与路由，回到最原始的直连状态。") {
                SettingsRow(
                    title = "恢复直连",
                    icon = Icons.Outlined.Restore,
                    titleColor = MaterialTheme.colorScheme.error,
                    iconColor = MaterialTheme.colorScheme.error,
                    onClick = if (settings.forceDirect || settings.isUnconfigured) null else ({ NetworkHub.restoreDirect() }),
                    showChevron = false,
                    showDivider = false,
                )
            }
        }

        if (page == NetworkPage.PROXIES) {
            SettingsSection(footer = "代理池由 Agent 自己维护：自动抓公开源、校验、按健康度排序，用的时候直接取最快的那个。你不需要填地址、端口或订阅链接。") {
                SettingsRow(
                    title = "代理池",
                    subtitle = if (settings.proxies.isEmpty()) "暂无可用出口，Agent 会先直连" else "${settings.proxies.size} 个出口",
                    showChevron = false,
                    showDivider = false,
                )
            }
            val failingProxies = settings.proxies.filter {
                failing.containsKey(com.openminis.app.network.NetworkAlertEvent.Subject.Proxy(it.id))
            }
            if (failingProxies.isNotEmpty()) {
                SettingsSection(footer = "这些出口最近连续失败，Agent 会先跳过它们，恢复后自动回到候选。") {
                    failingProxies.forEachIndexed { index, proxy ->
                        SettingsRow(
                            title = proxy.displayName,
                            subtitle = "${proxy.host}:${proxy.port}",
                            trailing = {
                                Text(
                                    "不稳定",
                                    color = Color(0xFFFF9500),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            showChevron = false,
                            showDivider = index < failingProxies.size - 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProviderNetworkRouteSection(instanceId: String) {
    val settings by NetworkHub.settings.collectAsState()
    var picking by remember { mutableStateOf(false) }
    val title = stringResource(R.string.network_provider_route)
    SettingsSection(footer = stringResource(R.string.network_provider_route_footer)) {
        SettingsValueRow(
            title = title,
            value = routeLabel(settings.providerRoute(instanceId), settings),
            onClick = { picking = true },
            showDivider = false,
        )
    }
    if (picking) {
        RoutePickerDialog(
            title = title,
            includeFollowDefault = true,
            current = settings.providerRoute(instanceId),
            proxies = settings.proxies,
            onPick = { r ->
                NetworkHub.setProviderRoute(r, instanceId)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

private sealed class RoutePickerTarget {
    object Default : RoutePickerTarget()
    data class Scope(val scope: NetworkScope) : RoutePickerTarget()
    data class Provider(val id: String, val label: String) : RoutePickerTarget()
}

@Composable
private fun scopeTitle(scope: NetworkScope): String = stringResource(
    when (scope) {
        NetworkScope.SHELL -> R.string.network_scope_shell
        NetworkScope.BROWSER -> R.string.network_scope_browser
        NetworkScope.MCP -> R.string.network_scope_mcp
        NetworkScope.BACKUP -> R.string.network_scope_backup
    },
)

@Composable
internal fun routeLabel(route: NetworkRoute, settings: NetworkSettings): String = when (route) {
    NetworkRoute.FollowDefault -> stringResource(R.string.network_route_follow_default)
    NetworkRoute.Direct -> stringResource(R.string.network_route_direct)
    NetworkRoute.Tailscale -> stringResource(R.string.network_route_direct)
    is NetworkRoute.Proxy -> settings.proxies.firstOrNull { it.id == route.id }?.displayName
        ?: stringResource(R.string.network_route_direct)
}

@Composable
internal fun RoutePickerDialog(
    title: String,
    includeFollowDefault: Boolean,
    current: NetworkRoute,
    proxies: List<ProxyServer>,
    onPick: (NetworkRoute) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = buildList {
        if (includeFollowDefault) add(NetworkRoute.FollowDefault)
        add(NetworkRoute.Direct)
        proxies.forEach { add(NetworkRoute.Proxy(it.id)) }
    }
    val s = NetworkSettings(proxies = proxies)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEachIndexed { i, r ->
                    SettingsChoiceRow(
                        title = routeLabel(r, s),
                        selected = r == current,
                        onSelect = { onPick(r) },
                        showDivider = i < options.size - 1,
                    )
                }
            }
        },
        confirmButton = {
            MinisTextButton(onClick = onDismiss) { Text(stringResource(R.string.network_cancel)) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddProviderRoutesSheet(
    candidates: List<NetworkProviderRow>,
    proxies: List<ProxyServer>,
    onAdd: (Set<String>, NetworkRoute) -> Unit,
    onDismiss: () -> Unit,
) {
    var route by remember { mutableStateOf<NetworkRoute>(NetworkRoute.Direct) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    val routes = buildList {
        add(NetworkRoute.Direct)
        proxies.forEach { add(NetworkRoute.Proxy(it.id)) }
    }
    val s = NetworkSettings(proxies = proxies)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), contentAlignment = Alignment.TopCenter) {
                Box(
                    Modifier.width(32.dp).height(4.dp).background(
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        RoundedCornerShape(2.dp),
                    ),
                )
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    MinisTextButton(
                        onClick = onDismiss,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    ) { Text(stringResource(R.string.network_cancel)) }
                }
                Text(
                    stringResource(R.string.network_add_providers),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    MinisTextButton(onClick = { onAdd(selected, route) }, enabled = selected.isNotEmpty()) {
                        Text(
                            if (selected.isEmpty()) stringResource(R.string.network_add)
                            else stringResource(R.string.network_add) + " (${selected.size})",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                SettingsSection(header = stringResource(R.string.network_route)) {
                    routes.forEachIndexed { i, r ->
                        SettingsChoiceRow(
                            title = routeLabel(r, s),
                            selected = r == route,
                            onSelect = { route = r },
                            showDivider = i < routes.size - 1,
                        )
                    }
                }
                SettingsSection(header = stringResource(R.string.settings_section_llm_providers)) {
                    candidates.forEachIndexed { i, p ->
                        val on = p.id in selected
                        SettingsRow(
                            title = p.label,
                            onClick = { selected = if (on) selected - p.id else selected + p.id },
                            showChevron = false,
                            showDivider = i < candidates.size - 1,
                            trailing = {
                                Checkbox(
                                    checked = on,
                                    onCheckedChange = { selected = if (it) selected + p.id else selected - p.id },
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<NetworkDiagnostics.Report?>(null) }
    var copied by remember { mutableStateOf(false) }
    SettingsSection(footer = stringResource(R.string.network_diagnostics_footer)) {
        SettingsRow(
            title = stringResource(if (running) R.string.network_diagnostics_running else R.string.network_diagnostics),
            icon = Icons.Outlined.Troubleshoot,
            onClick = if (running) null else ({
                running = true
                copied = false
                scope.launch {
                    report = withContext(Dispatchers.IO) { NetworkDiagnostics.run(context) }
                    running = false
                }
            }),
            trailing = if (running) ({ CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }) else null,
            showChevron = false,
            showDivider = report != null,
        )
        report?.let { r ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                for (c in r.checks) {
                    val color = when (c.result) {
                        NetworkDiagnostics.Result.PASS -> Color(0xFF34C759)
                        NetworkDiagnostics.Result.FAIL -> MaterialTheme.colorScheme.error
                        NetworkDiagnostics.Result.WARN -> Color(0xFFFF9500)
                        NetworkDiagnostics.Result.SKIP -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(c.result.name, color = color, style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace, modifier = Modifier.heightIn(min = 16.dp).padding(end = 8.dp))
                        Column {
                            Text(c.name, style = MaterialTheme.typography.bodySmall)
                            Text(c.detail, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            SettingsRow(
                title = stringResource(if (copied) R.string.network_copied else R.string.network_diagnostics_copy),
                icon = Icons.Outlined.ContentCopy,
                onClick = { clipboard.setText(AnnotatedString(r.toText())); copied = true },
                showChevron = false,
                showDivider = false,
            )
        }
    }
}

@Composable
private fun ProxyEditorDialog(proxy: ProxyServer, isNew: Boolean, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(proxy.name) }
    var kind by remember { mutableStateOf(proxy.kind) }
    var host by remember { mutableStateOf(proxy.host) }
    var portText by remember { mutableStateOf(proxy.port.toString()) }
    var username by remember { mutableStateOf(proxy.username) }
    var password by remember { mutableStateOf(if (isNew) "" else NetworkHub.proxyPassword(proxy.id)) }
    var bypassText by remember { mutableStateOf(proxy.bypass.joinToString(", ")) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val okFormat = stringResource(R.string.network_proxy_test_ok)
    val valid = host.isNotBlank() && (portText.toIntOrNull() ?: 0) in 1..65535

    fun edited() = proxy.copy(
        name = name.trim(),
        kind = kind,
        host = host.trim(),
        port = portText.toIntOrNull() ?: proxy.port,
        username = username,
        bypass = bypassText.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() },
    )

    LaunchedEffect(kind) {
        if (portText in listOf("", "1080", "8080", "443")) portText = ProxyServer.defaultPort(kind).toString()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isNew) R.string.network_add_proxy else R.string.network_edit_proxy)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DialogTextField(value = name, onValueChange = { name = it }, placeholder = stringResource(R.string.network_proxy_name))
                Text(stringResource(R.string.network_proxy_type), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (k in ProxyServer.KINDS) {
                        MinisTextButton(onClick = { kind = k }) {
                            Text(
                                ProxyServer.kindLabel(k),
                                color = if (k == kind) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                DialogTextField(value = host, onValueChange = { host = it }, placeholder = stringResource(R.string.network_proxy_server),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                DialogTextField(value = portText, onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                    placeholder = stringResource(R.string.network_proxy_port),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(stringResource(R.string.network_proxy_authentication), style = MaterialTheme.typography.labelMedium)
                DialogTextField(value = username, onValueChange = { username = it }, placeholder = stringResource(R.string.network_proxy_username))
                DialogTextField(value = password, onValueChange = { password = it }, placeholder = stringResource(R.string.network_proxy_password),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                Text(stringResource(R.string.network_proxy_bypass), style = MaterialTheme.typography.labelMedium)
                DialogTextField(value = bypassText, onValueChange = { bypassText = it }, placeholder = "example.com, *.lan, 10.0.0.0/8",
                    singleLine = false, maxLines = 4)
                Text(stringResource(R.string.network_proxy_bypass_footer), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MinisTextButton(enabled = valid && !testing, onClick = {
                        testing = true
                        testResult = null
                        val p = edited()
                        val pw = password
                        scope.launch {
                            testResult = withContext(Dispatchers.IO) {
                                runCatching { NetworkHub.testProxy(p, pw) }.fold(
                                    { true to okFormat.format(it.toInt()) },
                                    { false to NetworkDiagnostics.classifyText(it.message.orEmpty()) },
                                )
                            }
                            testing = false
                        }
                    }) { Text(stringResource(R.string.network_proxy_test)) }
                    if (testing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                }
                testResult?.let { (ok, msg) ->
                    Text(msg, style = MaterialTheme.typography.bodySmall,
                        color = if (ok) Color(0xFF34C759) else MaterialTheme.colorScheme.error)
                }
                val failure = NetworkAlertCenter.failing.collectAsState().value[NetworkAlertEvent.Subject.Proxy(proxy.id)]
                if (!isNew && failure != null) {
                    val inUse = NetworkHub.proxyInUse(proxy.id, NetworkHub.settings.collectAsState().value)
                    NetworkFailureNote(failure)
                    if (inUse) {
                        MinisTextButton(onClick = { NetworkHub.stopUsingProxy(proxy.id); onDismiss() }) {
                            Text(stringResource(R.string.network_stop_using_proxy), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Text(
                        stringResource(if (inUse) R.string.network_stop_using_proxy_footer else R.string.network_proxy_not_in_use),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!isNew) {
                    MinisTextButton(onClick = { NetworkHub.deleteProxy(proxy.id); onDismiss() }) {
                        Text(stringResource(R.string.network_proxy_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            MinisTextButton(enabled = valid, onClick = { NetworkHub.saveProxy(edited(), password); onDismiss() }) {
                Text(stringResource(R.string.network_save))
            }
        },
        dismissButton = {
            MinisTextButton(onClick = onDismiss) { Text(stringResource(R.string.network_cancel)) }
        },
    )
}
