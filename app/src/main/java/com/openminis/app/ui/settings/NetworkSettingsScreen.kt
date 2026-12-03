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
    val context = LocalContext.current

    var routePicker by remember { mutableStateOf<RoutePickerTarget?>(null) }
    var editingProxy by remember { mutableStateOf<ProxyServer?>(null) }
    var addingProviderRoutes by remember { mutableStateOf(false) }

    val pollLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(pollLifecycle) {
        var polling = false
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> if (!polling) { polling = true; NetworkHub.startPolling() }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> if (polling) { polling = false; NetworkHub.stopPolling() }
                else -> {}
            }
        }
        pollLifecycle.lifecycle.addObserver(observer)
        onDispose {
            pollLifecycle.lifecycle.removeObserver(observer)
            if (polling) NetworkHub.stopPolling()
        }
    }

    val failing by com.openminis.app.network.NetworkAlertCenter.failing.collectAsState()
    val pendingProxy by NetworkHub.pendingProxyEditor.collectAsState()
    LaunchedEffect(page, pendingProxy) {
        val id = pendingProxy ?: return@LaunchedEffect
        if (page != NetworkPage.PROXIES) return@LaunchedEffect
        NetworkHub.pendingProxyEditor.value = null
        settings.proxies.firstOrNull { it.id == id }?.let { editingProxy = it }
    }

    val title = stringResource(
        when (page) {
            NetworkPage.ROUTING -> R.string.network_routing_title
            NetworkPage.PROXIES -> R.string.network_proxies
        },
    )
    SettingsScaffold(title = title, onBack = onBack) {
        if (settings.forceDirect) {
            SettingsSection(footer = stringResource(R.string.network_paused_message)) {
                SettingsRow(
                    title = stringResource(R.string.network_paused_title),
                    icon = Icons.Outlined.Restore,
                    iconColor = Color(0xFFFF9500),
                    trailing = {
                        MinisTextButton(onClick = { NetworkHub.resume() }) {
                            Text(stringResource(R.string.network_turn_back_on))
                        }
                    },
                    showDivider = false,
                )
            }
        }

        // Default route
        if (page == NetworkPage.ROUTING) SettingsSection(
            footer = stringResource(R.string.network_default_route_footer) + "\n\n" + stringResource(R.string.network_default_route_covers),
        ) {
            SettingsValueRow(
                title = stringResource(R.string.network_default_route),
                value = routeLabel(NetworkRoute.parse(settings.defaultRoute), settings),
                onClick = { routePicker = RoutePickerTarget.Default },
                showDivider = false,
            )
        }


        if (page == NetworkPage.PROXIES) SettingsSection(
            header = stringResource(R.string.network_proxies),
            footer = stringResource(R.string.network_proxies_footer),
        ) {
            for (p in settings.proxies) {
                val keepsFailing = failing.containsKey(com.openminis.app.network.NetworkAlertEvent.Subject.Proxy(p.id))
                SettingsRow(
                    title = p.displayName,
                    subtitle = "${ProxyServer.kindLabel(p.kind)} · ${p.host}:${p.port}",
                    onClick = { editingProxy = p },
                    trailing = if (keepsFailing) ({
                        Text(
                            stringResource(R.string.network_alert_keeps_failing),
                            color = Color(0xFFFF9500),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }) else null,
                )
            }
            SettingsRow(
                title = stringResource(R.string.network_add_proxy),
                icon = Icons.Outlined.Add,
                onClick = { editingProxy = ProxyServer() },
                showChevron = false,
                showDivider = false,
            )
        }

        if (page == NetworkPage.ROUTING) SettingsSection(
            header = stringResource(R.string.network_used_by),
            footer = stringResource(R.string.network_used_by_footer) + "\n" + stringResource(R.string.network_shell_limits) +
                (if (!WebViewNetworkProxy.isSupported()) "\n" + stringResource(R.string.network_browser_no_proxy) else ""),
        ) {
            NetworkScope.entries.forEachIndexed { i, scope ->
                SettingsValueRow(
                    title = scopeTitle(scope),
                    value = routeLabel(settings.route(scope), settings),
                    onClick = { routePicker = RoutePickerTarget.Scope(scope) },
                    showDivider = i < NetworkScope.entries.size - 1,
                )
            }
        }

        val routed = providers.filter { settings.providerRoutes.containsKey(it.id) }
        val unrouted = providers.filter { !settings.providerRoutes.containsKey(it.id) }
        if (page == NetworkPage.ROUTING && providers.isNotEmpty()) SettingsSection(
            header = stringResource(R.string.settings_section_llm_providers),
            footer = stringResource(R.string.network_providers_unlisted_footer),
        ) {
            routed.forEachIndexed { i, p ->
                SettingsValueRow(
                    title = p.label,
                    value = routeLabel(settings.providerRoute(p.id), settings),
                    onClick = { routePicker = RoutePickerTarget.Provider(p.id, p.label) },
                    showDivider = i < routed.size - 1 || unrouted.isNotEmpty(),
                )
            }
            if (unrouted.isNotEmpty()) SettingsRow(
                title = stringResource(R.string.network_add_providers),
                icon = Icons.Outlined.Add,
                onClick = { addingProviderRoutes = true },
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

        if (page == NetworkPage.ROUTING) DiagnosticsSection()

        if (page == NetworkPage.ROUTING) SettingsSection(footer = stringResource(R.string.network_restore_direct_footer) + "\n\n" + stringResource(R.string.network_entry_note)) {
            SettingsRow(
                title = stringResource(R.string.network_restore_direct),
                icon = Icons.Outlined.Restore,
                iconColor = MaterialTheme.colorScheme.error,
                titleColor = MaterialTheme.colorScheme.error,
                onClick = if (settings.forceDirect || settings.isUnconfigured) null else ({ NetworkHub.restoreDirect() }),
                showChevron = false,
                showDivider = false,
            )
        }
    }

    routePicker?.let { target ->
        val current = when (target) {
            RoutePickerTarget.Default -> NetworkRoute.parse(settings.defaultRoute)
            is RoutePickerTarget.Scope -> settings.route(target.scope)
            is RoutePickerTarget.Provider -> settings.providerRoute(target.id)
        }
        RoutePickerDialog(
            title = when (target) {
                RoutePickerTarget.Default -> stringResource(R.string.network_default_route)
                is RoutePickerTarget.Scope -> scopeTitle(target.scope)
                is RoutePickerTarget.Provider -> target.label
            },
            includeFollowDefault = target !is RoutePickerTarget.Default,
            current = current,
            proxies = settings.proxies,
            onPick = { r ->
                when (target) {
                    RoutePickerTarget.Default -> NetworkHub.update { it.copy(defaultRoute = r.raw) }
                    is RoutePickerTarget.Scope -> NetworkHub.update { it.copy(scopes = it.scopes + (target.scope.tag to r.raw)) }
                    is RoutePickerTarget.Provider -> NetworkHub.setProviderRoute(r, target.id)
                }
                routePicker = null
            },
            onDismiss = { routePicker = null },
        )
    }

    if (addingProviderRoutes) {
        AddProviderRoutesSheet(
            candidates = providers.filter { !settings.providerRoutes.containsKey(it.id) },
            proxies = settings.proxies,
            onAdd = { ids, r ->
                NetworkHub.update { s -> s.copy(providerRoutes = s.providerRoutes + ids.associateWith { r.raw }) }
                addingProviderRoutes = false
            },
            onDismiss = { addingProviderRoutes = false },
        )
    }

    editingProxy?.let { p ->
        ProxyEditorDialog(
            proxy = p,
            isNew = settings.proxies.none { it.id == p.id },
            onDismiss = { editingProxy = null },
        )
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
