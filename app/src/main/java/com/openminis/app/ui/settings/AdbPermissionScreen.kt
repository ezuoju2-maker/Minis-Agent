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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.R
import com.openminis.app.adb.AdbManager
import com.openminis.app.adb.AdbPairNotifier
import kotlinx.coroutines.launch

@Composable
fun AdbPermissionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snap by AdbManager.state.collectAsState()

    var pairPort by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    var preparing by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf(listOf<String>()) }

    val notifyPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            AdbPairNotifier.requestInput(context, AdbManager.savedPairPort())
            note = context.getString(R.string.adb_pair_notify_sent)
        } else {
            note = context.getString(R.string.adb_pair_notify_denied)
        }
    }

    LaunchedEffect(Unit) {
        AdbManager.ensureBinary()
        preparing = false
        AdbManager.ensureReady()
        val ports = AdbManager.discoverPorts()
        ports.pairPort?.let { pairPort = it.toString() }
        (ports.connectPort ?: AdbManager.savedPort().takeIf { it > 0 })?.let {
            connectPort = it.toString()
        }
    }

    fun discover() {
        scope.launch {
            val ports = AdbManager.discoverPorts()
            ports.pairPort?.let { pairPort = it.toString() }
            ports.connectPort?.let { connectPort = it.toString() }
            note = if (ports.pairPort != null || ports.connectPort != null) {
                context.getString(
                    R.string.adb_discovered,
                    ports.pairPort?.toString() ?: "—",
                    ports.connectPort?.toString() ?: "—",
                )
            } else {
                context.getString(R.string.adb_discover_none)
            }
        }
    }

    SettingsScaffold(title = stringResource(R.string.adb_title), onBack = onBack) {
        StatusHero(
            state = snap.state,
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
            )
            SettingsRow(
                title = stringResource(R.string.adb_discover),
                subtitle = stringResource(R.string.adb_discover_sub),
                icon = Icons.Outlined.Search,
                onClick = { discover() },
                showDivider = false,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CompactField(
                    value = pairPort,
                    onValueChange = { pairPort = it.filter(Char::isDigit).take(5) },
                    label = stringResource(R.string.adb_pair_port),
                    modifier = Modifier.weight(1f),
                )
                CompactField(
                    value = connectPort,
                    onValueChange = { connectPort = it.filter(Char::isDigit).take(5) },
                    label = stringResource(R.string.adb_connect_port),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CompactField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(6) },
                    label = stringResource(R.string.adb_pair_code),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        if (busy.isNotEmpty()) return@Button
                        busy = "pair"
                        note = ""
                        scope.launch {
                            val p = pairPort.toIntOrNull()
                            val c = connectPort.toIntOrNull()
                            val result = if (p == null || code.length < 6) {
                                AdbManager.ProcessResult(2, context.getString(R.string.adb_need_input))
                            } else {
                                val paired = AdbManager.pair(p, code)
                                if (!paired.succeeded) paired
                                else if (c != null) AdbManager.connect(c) else paired
                            }
                            note = result.combined.ifBlank { "exit ${result.exitCode}" }
                            busy = ""
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp),
                ) {
                    Text(
                        if (busy == "pair") stringResource(R.string.adb_working)
                        else stringResource(R.string.adb_pair_go),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = {
                        AdbManager.savePairPort(pairPort.toIntOrNull() ?: 0)
                        if (Build.VERSION.SDK_INT >= 33 && !AdbPairNotifier.canPost(context)) {
                            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            AdbPairNotifier.requestInput(context, pairPort.toIntOrNull() ?: 0)
                            note = context.getString(R.string.adb_pair_notify_sent)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Outlined.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.adb_pair_notify))
                }
                FilledTonalButton(
                    onClick = {
                        val p = connectPort.toIntOrNull()
                        if (p == null) {
                            note = context.getString(R.string.adb_need_input)
                            return@FilledTonalButton
                        }
                        busy = "connect"
                        scope.launch {
                            note = AdbManager.connect(p).combined
                            busy = ""
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.adb_connect_only))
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
private fun StatusHero(
    state: AdbManager.State,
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
                    when (state) {
                        AdbManager.State.CONNECTED -> R.string.adb_state_connected
                        AdbManager.State.NO_BINARY -> R.string.adb_state_no_binary
                        AdbManager.State.ERROR -> R.string.adb_state_error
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
private fun CompactField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
    )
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
            .heightIn(max = 150.dp)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
    ) {
        Text(
            text = text.take(1200),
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
