package com.openminis.app.ui.settings

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.openminis.app.R
import com.openminis.app.privilege.PrivilegedShell
import kotlinx.coroutines.launch

private val GREEN = Color(0xFF34C759)
private val AMBER = Color(0xFFFF9500)

@Composable
fun PrivilegeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snap by PrivilegedShell.state.collectAsState()

    var busy by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf(listOf<String>()) }
    var perms by remember { mutableStateOf(permissionState(context)) }
    var showSteps by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                PrivilegedShell.publishNow()
                perms = permissionState(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun grantAll() {
        if (busy) return
        busy = true
        scope.launch {
            lines = PrivilegedShell.grantAll()
            perms = permissionState(context)
            busy = false
        }
    }

    SettingsScaffold(title = stringResource(R.string.priv_title), onBack = onBack) {
        ChannelCard(
            state = snap.state,
            version = snap.version,
            detail = snap.detail,
            busy = busy,
            onRequest = { PrivilegedShell.request() },
            onOpenShizuku = { openShizuku(context) },
            onGrant = { grantAll() },
            onRecheck = {
                PrivilegedShell.publishNow()
                perms = permissionState(context)
            },
            onToggleSteps = { showSteps = !showSteps },
            stepsShown = showSteps,
        )

        if (showSteps && snap.state != PrivilegedShell.State.CONNECTED) {
            StepsCard()
        }

        if (lines.isNotEmpty()) {
            ResultCard(lines)
        }

        SettingsSection(
            header = stringResource(R.string.priv_perm_header),
            footer = stringResource(R.string.priv_perm_footer),
        ) {
            perms.forEachIndexed { index, item ->
                SettingsRow(
                    title = stringResource(item.label),
                    icon = if (item.granted) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    iconColor = if (item.granted) GREEN else MaterialTheme.colorScheme.outline,
                    onClick = item.open,
                    showChevron = false,
                    showDivider = index != perms.lastIndex,
                    minHeight = 48.dp,
                    trailing = {
                        Text(
                            text = stringResource(
                                if (item.granted) R.string.priv_on else R.string.priv_off,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (item.granted) GREEN else MaterialTheme.colorScheme.outline,
                        )
                    },
                )
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}

// ---- channel card ----

@Composable
private fun ChannelCard(
    state: PrivilegedShell.State,
    version: String,
    detail: String,
    busy: Boolean,
    onRequest: () -> Unit,
    onOpenShizuku: () -> Unit,
    onGrant: () -> Unit,
    onRecheck: () -> Unit,
    onToggleSteps: () -> Unit,
    stepsShown: Boolean,
) {
    val ready = state == PrivilegedShell.State.CONNECTED
    val accent = when (state) {
        PrivilegedShell.State.CONNECTED -> GREEN
        PrivilegedShell.State.NO_SHIZUKU -> MaterialTheme.colorScheme.error
        else -> AMBER
    }
    val title = stringResource(
        when (state) {
            PrivilegedShell.State.CONNECTED -> R.string.priv_state_ready
            PrivilegedShell.State.NEEDS_GRANT -> R.string.priv_state_grant
            PrivilegedShell.State.NEEDS_START -> R.string.priv_state_start
            PrivilegedShell.State.NO_SHIZUKU -> R.string.priv_state_missing
            PrivilegedShell.State.ERROR -> R.string.priv_state_error
        },
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(9.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(9.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (version.isNotBlank()) "Shizuku $version" else "Shizuku —",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(
                when (state) {
                    PrivilegedShell.State.CONNECTED -> R.string.priv_sub_ready
                    PrivilegedShell.State.NEEDS_GRANT -> R.string.priv_sub_grant
                    PrivilegedShell.State.NEEDS_START -> R.string.priv_sub_start
                    PrivilegedShell.State.NO_SHIZUKU -> R.string.priv_sub_missing
                    PrivilegedShell.State.ERROR -> R.string.priv_sub_error
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (ready && detail.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = detail.take(120),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (state) {
                PrivilegedShell.State.CONNECTED -> {
                    Button(onClick = onGrant, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text(
                            if (busy) stringResource(R.string.priv_granting)
                            else stringResource(R.string.priv_grant_all),
                        )
                    }
                    TextButton(onClick = onRecheck) { Text(stringResource(R.string.priv_recheck)) }
                }
                PrivilegedShell.State.NEEDS_GRANT -> {
                    Button(onClick = onRequest, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.priv_allow))
                    }
                    TextButton(onClick = onOpenShizuku) { Text(stringResource(R.string.priv_open)) }
                }
                PrivilegedShell.State.NEEDS_START -> {
                    Button(onClick = onOpenShizuku, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.priv_start))
                    }
                    TextButton(onClick = onRecheck) { Text(stringResource(R.string.priv_recheck)) }
                }
                else -> {
                    Button(onClick = onToggleSteps, modifier = Modifier.weight(1f)) {
                        Text(stringResource(if (stepsShown) R.string.priv_hide_steps else R.string.priv_how))
                    }
                    TextButton(onClick = onRecheck) { Text(stringResource(R.string.priv_recheck)) }
                }
            }
        }
    }
}

@Composable
private fun StepsCard() {
    SettingsSection(header = stringResource(R.string.priv_steps_header)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StepLine("1", stringResource(R.string.priv_step_1))
            StepLine("2", stringResource(R.string.priv_step_2))
            StepLine("3", stringResource(R.string.priv_step_3))
        }
    }
}

@Composable
private fun StepLine(number: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = number,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(18.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ResultCard(lines: List<String>) {
    SettingsSection(header = stringResource(R.string.priv_result_header)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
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

// ---- local capability check ----

private class PermItem(
    val label: Int,
    val granted: Boolean,
    val open: (() -> Unit)?,
)

private fun permissionState(context: Context): List<PermItem> {
    val pkg = context.packageName
    val enabledA11y = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ).orEmpty()
    val a11yOn = Settings.Secure.getInt(
        context.contentResolver,
        Settings.Secure.ACCESSIBILITY_ENABLED,
        0,
    ) == 1 && enabledA11y.contains("$pkg/com.openminis.app.accessibility.MinisAccessibilityService")
    val listenerOn = NotificationManagerCompat.getEnabledListenerPackages(context).contains(pkg)
    val usage = runCatching {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return@runCatching false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                pkg,
            )
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                pkg,
            )
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)
    val battery = context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(pkg) == true
    val overlay = Settings.canDrawOverlays(context)
    val writeSettings = Settings.System.canWrite(context)
    val allFiles = Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
        Environment.isExternalStorageManager()
    val notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

    return listOf(
        PermItem(R.string.priv_perm_notify, notifications, null),
        PermItem(R.string.priv_perm_a11y, a11yOn, { open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }),
        PermItem(R.string.priv_perm_listener, listenerOn, {
            open(context, Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        }),
        PermItem(R.string.priv_perm_overlay, overlay, {
            open(
                context,
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg")),
            )
        }),
        PermItem(R.string.priv_perm_usage, usage, { open(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }),
        PermItem(R.string.priv_perm_write_settings, writeSettings, {
            open(context, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$pkg")))
        }),
        PermItem(R.string.priv_perm_all_files, allFiles, {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                open(
                    context,
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$pkg"),
                    ),
                )
            }
        }),
        PermItem(R.string.priv_perm_battery, battery, {
            open(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }),
    )
}

private fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun openShizuku(context: Context) {
    val launch = context.packageManager
        .getLaunchIntentForPackage(PrivilegedShell.SHIZUKU_PKG)
    if (launch != null) {
        open(context, launch)
    }
}
