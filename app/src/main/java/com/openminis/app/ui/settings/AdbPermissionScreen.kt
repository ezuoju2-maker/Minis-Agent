package com.openminis.app.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.openminis.app.R
import com.openminis.app.adb.AdbManager
import com.openminis.app.adb.AdbPairNotifier
import com.openminis.app.adb.ShizukuShell
import kotlinx.coroutines.launch

@Composable
fun AdbPermissionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snap by AdbManager.state.collectAsState()

    var code by remember { mutableStateOf("") }
    var portTarget by remember { mutableStateOf("") }
    var fixedTarget by remember { mutableStateOf(AdbManager.fixedTarget()) }
    var showPort by remember { mutableStateOf(false) }
    var showFixed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    var preparing by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf(listOf<String>()) }
    var shizukuInstalled by remember { mutableStateOf(ShizukuShell.installed(context)) }
    var shizukuRunning by remember { mutableStateOf(ShizukuShell.running()) }
    var shizukuGranted by remember { mutableStateOf(ShizukuShell.authorized()) }

    val notifyPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            scope.launch {
                val port = AdbManager.savedPairPort().takeIf { it > 0 }
                    ?: com.openminis.app.adb.AdbNsdDiscovery
                        .portOf(context, com.openminis.app.adb.AdbNsdDiscovery.PAIRING, 4_000)
                    ?: 0
                AdbPairNotifier.requestInput(context, port)
                note = context.getString(R.string.adb_pair_notify_sent)
            }
        } else {
            note = context.getString(R.string.adb_pair_notify_denied)
        }
    }

    LaunchedEffect(Unit) {
        AdbManager.ensureBinary()
        preparing = false
        AdbManager.ensureReady()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { AdbManager.ensureReady() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // adbd only advertises the pairing service while that dialog is open, so we
    // keep a listener warm here and remember the port the moment it appears.
    LaunchedEffect(Unit) {
        while (true) {
            // Shizuku can come and go while this screen is open; the hero follows it.
            val running = ShizukuShell.running()
            val granted = ShizukuShell.authorized()
            if (running != shizukuRunning || granted != shizukuGranted) {
                shizukuRunning = running
                shizukuGranted = granted
                AdbManager.publishNow()
            }
            if (!shizukuInstalled) shizukuInstalled = ShizukuShell.installed(context)
            if (granted) {
                val port = com.openminis.app.adb.AdbNsdDiscovery
                    .portOf(context, com.openminis.app.adb.AdbNsdDiscovery.PAIRING, 3_000)
                if (port != null) AdbManager.savePairPort(port)
            }
            kotlinx.coroutines.delay(1_200)
        }
    }

    fun pairNow() {
        if (busy.isNotEmpty()) return
        val digits = code.filter(Char::isDigit)
        if (digits.length < 6) {
            note = context.getString(R.string.adb_code_needs_six)
            return
        }
        busy = "pair"
        note = ""
        scope.launch {
            val manual = portTarget.trim()
            val result = if (manual.isEmpty()) {
                AdbManager.pairWithCode(digits)
            } else {
                val host = manual.substringBeforeLast(':', AdbManager.DEFAULT_HOST)
                val port = manual.substringAfterLast(':').toIntOrNull()
                if (port == null) {
                    AdbManager.ProcessResult(2, context.getString(R.string.adb_need_input))
                } else {
                    AdbManager.pair(port, digits, host)
                }
            }
            note = result.combined.ifBlank { "exit ${result.exitCode}" }
            if (AdbManager.isConnected()) code = ""
            busy = ""
        }
    }

    SettingsScaffold(title = stringResource(R.string.adb_title), onBack = onBack) {
        ShizukuSection(
            installed = shizukuInstalled,
            running = shizukuRunning,
            granted = shizukuGranted,
            onRequest = {
                if (!ShizukuShell.running()) {
                    note = context.getString(R.string.adb_shizuku_start_hint)
                    val launch = context.packageManager
                        .getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    if (launch != null) {
                        runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                } else {
                    ShizukuShell.request()
                    note = context.getString(R.string.adb_shizuku_ask_sent)
                }
            },
            onGrant = {
                if (busy.isNotEmpty()) return@ShizukuSection
                busy = "grant"
                scope.launch {
                    lines = AdbManager.grantAll()
                    busy = ""
                }
            },
        )

        StatusHero(
            state = snap.state,
            paired = snap.paired,
            serial = snap.serial,
            version = snap.version,
            busy = busy,
            preparing = preparing,
            onGrant = {
                if (busy.isNotEmpty()) return@StatusHero
                busy = "grant"
                scope.launch {
                    lines = AdbManager.grantAll()
                    busy = ""
                }
            },
            onDisconnect = {
                scope.launch {
                    AdbManager.disconnect()
                    lines = emptyList()
                }
            },
        )

        SettingsSection(header = stringResource(R.string.adb_step_pair)) {
            SettingsRow(
                title = stringResource(R.string.adb_open_dev_options),
                subtitle = stringResource(R.string.adb_open_dev_options_sub),
                icon = Icons.Outlined.Link,
                onClick = { openDevOptions(context) },
                showDivider = false,
            )
            Text(
                text = stringResource(R.string.adb_pair_steps),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp),
            )
            Column(modifier = Modifier.padding(horizontal = 14.dp).padding(top = 4.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(6) },
                    label = { Text(stringResource(R.string.adb_pair_code)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 6.sp,
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(top = 10.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { pairNow() },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                ) {
                    Text(
                        if (busy == "pair") stringResource(R.string.adb_working)
                        else stringResource(R.string.adb_pair_go),
                    )
                }
                FilledTonalButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 33 && !AdbPairNotifier.canPost(context)) {
                            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            scope.launch {
                                val port = AdbManager.savedPairPort().takeIf { it > 0 }
                                    ?: com.openminis.app.adb.AdbNsdDiscovery
                                        .portOf(context, com.openminis.app.adb.AdbNsdDiscovery.PAIRING, 4_000)
                                    ?: 0
                                AdbPairNotifier.requestInput(context, port)
                                note = context.getString(R.string.adb_pair_notify_sent)
                            }
                        }
                    },
                    modifier = Modifier.height(50.dp),
                ) {
                    Icon(
                        Icons.Outlined.NotificationsActive,
                        contentDescription = stringResource(R.string.adb_pair_notify),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = stringResource(R.string.adb_code_only_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp),
            )
            SettingsRow(
                title = stringResource(R.string.adb_port_fallback),
                subtitle = if (showPort) null else stringResource(R.string.adb_port_fallback_sub),
                showChevron = !showPort,
                onClick = { showPort = !showPort },
                showDivider = showPort,
            )
            if (showPort) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = portTarget,
                        onValueChange = { portTarget = it.filter { c -> c.isDigit() || c == '.' || c == ':' }.take(24) },
                        label = { Text(stringResource(R.string.adb_target_label)) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = { pairNow() }, modifier = Modifier.height(52.dp)) {
                        Text(stringResource(R.string.adb_pair_go))
                    }
                }
            }
            SettingsRow(
                title = stringResource(R.string.adb_fixed_title),
                subtitle = if (showFixed) null else stringResource(R.string.adb_fixed_sub),
                showChevron = !showFixed,
                onClick = { showFixed = !showFixed },
                showDivider = false,
            )
            if (showFixed) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = fixedTarget,
                        onValueChange = { fixedTarget = it.filter { c -> c.isDigit() || c == '.' || c == ':' }.take(48) },
                        label = { Text(stringResource(R.string.adb_target_label)) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = {
                            if (busy.isNotEmpty()) return@FilledTonalButton
                            busy = "fixed"
                            scope.launch {
                                val r = if (fixedTarget.isBlank()) {
                                    AdbManager.saveFixedTarget("")
                                    AdbManager.disconnect()
                                    AdbManager.ProcessResult(0, context.getString(R.string.adb_fixed_cleared))
                                } else {
                                    AdbManager.connectFixed(fixedTarget)
                                }
                                note = r.combined.ifBlank { "exit ${r.exitCode}" }
                                busy = ""
                            }
                        },
                        modifier = Modifier.height(52.dp),
                    ) {
                        Text(
                            if (busy == "fixed") stringResource(R.string.adb_working)
                            else stringResource(R.string.adb_fixed_save),
                        )
                    }
                }
            }
            if (note.isNotEmpty()) {
                ConsoleBlock(text = note)
            }
        }

        SettingsSection(
            header = stringResource(R.string.adb_step_grant),
            footer = stringResource(R.string.adb_grant_footer),
        ) {
            SettingsRow(
                title = if (busy == "grant") {
                    stringResource(R.string.adb_granting)
                } else {
                    stringResource(R.string.adb_grant_all)
                },
                subtitle = stringResource(R.string.adb_grant_all_sub),
                icon = Icons.Outlined.Bolt,
                onClick = {
                    if (busy.isNotEmpty()) return@SettingsRow
                    busy = "grant"
                    scope.launch {
                        lines = AdbManager.grantAll()
                        busy = ""
                    }
                },
                showDivider = false,
            )
        }

        if (lines.isNotEmpty()) {
            SettingsSection(header = stringResource(R.string.adb_grant_result)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    lines.forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun ShizukuSection(
    installed: Boolean,
    running: Boolean,
    granted: Boolean,
    onRequest: () -> Unit,
    onGrant: () -> Unit,
) {
    val active = installed && running && granted
    SettingsSection(
        header = stringResource(R.string.adb_shizuku_header),
        footer = stringResource(R.string.adb_shizuku_footer),
    ) {
        SettingsRow(
            title = when {
                !installed -> stringResource(R.string.adb_shizuku_missing)
                active -> stringResource(R.string.adb_shizuku_ready)
                running -> stringResource(R.string.adb_shizuku_wait_grant)
                else -> stringResource(R.string.adb_shizuku_not_running)
            },
            subtitle = when {
                active -> stringResource(R.string.adb_shizuku_ready_sub)
                installed -> stringResource(R.string.adb_shizuku_tap_sub)
                else -> stringResource(R.string.adb_shizuku_missing_sub)
            },
            icon = Icons.Outlined.Link,
            onClick = onRequest,
            showDivider = false,
        )
        if (active) {
            SettingsRow(
                title = stringResource(R.string.adb_grant_all),
                subtitle = stringResource(R.string.adb_shizuku_grant_sub),
                icon = Icons.Outlined.Bolt,
                onClick = onGrant,
                showDivider = false,
            )
        }
    }
}

@Composable
private fun StatusHero(
    state: AdbManager.State,
    paired: Boolean,
    serial: String,
    version: String,
    busy: String,
    preparing: Boolean,
    onGrant: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val ready = state == AdbManager.State.CONNECTED
    val accent = when (state) {
        AdbManager.State.CONNECTED -> Color(0xFF34C759)
        AdbManager.State.NO_BINARY -> MaterialTheme.colorScheme.error
        else -> Color(0xFFFF9500)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = stringResource(
                    when {
                        state == AdbManager.State.CONNECTED -> R.string.adb_state_connected
                        state == AdbManager.State.NO_BINARY -> R.string.adb_state_no_binary
                        state == AdbManager.State.ERROR -> R.string.adb_state_error
                        paired -> R.string.adb_state_paired_idle
                        else -> R.string.adb_state_needs_pair
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = when {
                    preparing -> stringResource(R.string.adb_preparing)
                    version.isNotEmpty() -> version
                    else -> "adb —"
                },
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (serial.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = serial,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onGrant,
                enabled = ready && busy.isEmpty(),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    if (busy == "grant") stringResource(R.string.adb_granting)
                    else stringResource(R.string.adb_grant_all),
                )
            }
            TextButton(onClick = onDisconnect, enabled = ready) {
                Text(stringResource(R.string.adb_disconnect))
            }
        }
    }
}

@Composable
private fun ConsoleBlock(text: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(bottom = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .heightIn(max = 190.dp)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        Text(
            text = text.take(1800),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun openDevOptions(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
