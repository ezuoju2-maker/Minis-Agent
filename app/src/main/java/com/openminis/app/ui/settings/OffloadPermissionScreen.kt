package com.openminis.app.ui.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Accessibility
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.accessibility.MinisAccessibilityService
import com.openminis.app.privilege.PrivilegedShell
import com.openminis.app.config.MinisConfigPermissionStore
import com.openminis.app.logging.AppLogger
import com.openminis.app.offload.OffloadPermissionManager
import com.openminis.app.ui.components.MinisMenu
import com.openminis.app.ui.components.MinisTextButton
import kotlinx.coroutines.delay

private val GREEN = Color(0xFF34C759)
private val PURPLE = Color(0xFFAF52DE)
private val ORANGE = Color(0xFFFF9500)

@Composable
fun OffloadPermissionScreen(
    onBack: () -> Unit,
    onOpenPrivilegedBackend: () -> Unit = {},
) {
    val context = LocalContext.current
    var confirmReset by remember { mutableStateOf(false) }

    var a11yOn by remember { mutableStateOf(isA11yEnabled(context)) }
    var notifOn by remember { mutableStateOf(hasNotifAccess(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            a11yOn = isA11yEnabled(context) || MinisAccessibilityService.getInstance() != null
            notifOn = hasNotifAccess(context)
            delay(1500)
        }
    }
    val configEnabled by MinisConfigPermissionStore.enabled.collectAsState()
    val adb by PrivilegedShell.state.collectAsState()

    SettingsScaffold(
        title = stringResource(R.string.perm_title),
        onBack = onBack,
        actions = {
            MinisTextButton(onClick = { confirmReset = true }) {
                Text(stringResource(R.string.perm_reset_all))
            }
        },
    ) {
        CapabilityCard(
            a11yOn = a11yOn,
            adbOn = adb.state == PrivilegedShell.State.CONNECTED,
            notifOn = notifOn,
            onA11y = { openA11y(context) },
            onAdb = onOpenPrivilegedBackend,
            onNotif = { openNotifAccess(context) },
        )

        SettingsSection(header = stringResource(R.string.perm_section_capabilities)) {
            SettingsRow(
                icon = Icons.Outlined.Accessibility,
                iconColor = GREEN,
                title = stringResource(R.string.perm_tool_a11y_cli),
                subtitle = stringResource(R.string.perm_a11y_cli_description),
                onClick = { openA11y(context) },
                trailing = { StatusChip(a11yOn) },
            )
            SettingsRow(
                icon = Icons.Outlined.Shield,
                iconColor = PURPLE,
                title = stringResource(R.string.perm_tool_adb_cli),
                subtitle = stringResource(R.string.perm_privileged_cli_description),
                onClick = onOpenPrivilegedBackend,
                trailing = { StatusChip(adb.state == PrivilegedShell.State.CONNECTED) },
            )
            SettingsRow(
                icon = Icons.Outlined.Notifications,
                iconColor = ORANGE,
                title = stringResource(R.string.system_permissions_notif_row),
                subtitle = stringResource(
                    if (notifOn) R.string.system_permissions_notif_on
                    else R.string.system_permissions_notif_off,
                ),
                onClick = { openNotifAccess(context) },
                trailing = { StatusChip(notifOn) },
                showDivider = false,
            )
        }

        SettingsSection(header = stringResource(R.string.perm_section_config_tool)) {
            SettingsSwitchRow(
                title = stringResource(R.string.perm_allow_minis_config),
                checked = configEnabled,
                onCheckedChange = { MinisConfigPermissionStore.setEnabled(it) },
                showDivider = false,
            )
        }

        OffloadPermissionManager.toolRegistry
            .filter {
                it.showInSettings &&
                    it.category != OffloadPermissionManager.PermissionCategory.INTEGRATIONS
            }
            .groupBy { it.category }
            .forEach { (category, tools) ->
                SettingsSection(header = stringResource(categoryHeaderRes(category))) {
                    tools.forEachIndexed { idx, tool ->
                        ToolPolicyRow(tool, showDivider = idx < tools.lastIndex)
                    }
                }
            }

        Spacer(Modifier.height(24.dp))
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.perm_reset_confirm_title)) },
            text = { Text(stringResource(R.string.perm_reset_confirm_text)) },
            confirmButton = {
                MinisTextButton(onClick = {
                    OffloadPermissionManager.resetAll()
                    MinisConfigPermissionStore.setEnabled(true)
                    AppLogger.info("PermissionsScreen", "reset all tool permissions")
                    confirmReset = false
                }) {
                    Text(stringResource(R.string.perm_reset_confirm))
                }
            },
            dismissButton = {
                MinisTextButton(onClick = { confirmReset = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun CapabilityCard(
    a11yOn: Boolean,
    adbOn: Boolean,
    notifOn: Boolean,
    onA11y: () -> Unit,
    onAdb: () -> Unit,
    onNotif: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CapabilityPill(stringResource(R.string.perm_pill_a11y), a11yOn, onA11y, Modifier.weight(1f))
        CapabilityPill(stringResource(R.string.perm_pill_adb), adbOn, onAdb, Modifier.weight(1f))
        CapabilityPill(stringResource(R.string.perm_pill_notif), notifOn, onNotif, Modifier.weight(1f))
    }
}

@Composable
private fun CapabilityPill(label: String, on: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (on) GREEN else MaterialTheme.colorScheme.outline),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatusChip(on: Boolean) {
    Text(
        text = stringResource(if (on) R.string.perm_status_on else R.string.perm_status_off),
        style = MaterialTheme.typography.labelMedium,
        color = if (on) GREEN else MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun ToolPolicyRow(tool: OffloadPermissionManager.ToolPermissionInfo, showDivider: Boolean) {
    var level by remember { mutableStateOf(OffloadPermissionManager.getLevel(tool.toolName)) }
    var expanded by remember { mutableStateOf(false) }
    Box {
        SettingsRow(
            title = toolTitle(tool),
            subtitle = tool.toolName,
            onClick = { expanded = true },
            showChevron = false,
            showDivider = showDivider,
            trailing = {
                Text(
                    text = levelName(level),
                    style = MaterialTheme.typography.labelLarge,
                    color = levelColor(level),
                )
            },
        )
        MinisMenu(expanded = expanded, onDismissRequest = { expanded = false }, alignEnd = true) {
            for (option in OffloadPermissionManager.PermissionLevel.entries) {
                DropdownMenuItem(
                    text = { Text(levelName(option), color = levelColor(option)) },
                    onClick = {
                        level = option
                        OffloadPermissionManager.setLevel(tool.toolName, option)
                        expanded = false
                    },
                )
            }
        }
    }
}

private fun categoryHeaderRes(category: OffloadPermissionManager.PermissionCategory): Int = when (category) {
    OffloadPermissionManager.PermissionCategory.PRIVACY -> R.string.perm_section_privacy
    OffloadPermissionManager.PermissionCategory.MEDIA -> R.string.perm_section_media
    OffloadPermissionManager.PermissionCategory.SYSTEM -> R.string.perm_section_system
    OffloadPermissionManager.PermissionCategory.INTEGRATIONS -> R.string.perm_section_capabilities
}

@Composable
private fun toolTitle(tool: OffloadPermissionManager.ToolPermissionInfo): String {
    val res = toolTitleRes(tool.toolName)
    return if (res == 0) tool.displayName else stringResource(res)
}

private fun toolTitleRes(toolName: String): Int = when (toolName) {
    "calendar" -> R.string.perm_tool_calendar
    "location" -> R.string.perm_tool_location
    "clipboard" -> R.string.perm_tool_clipboard
    "contacts" -> R.string.perm_tool_contacts
    "photos" -> R.string.perm_tool_photos
    "a11y_cli" -> R.string.perm_tool_a11y_cli
    "adb_cli" -> R.string.perm_tool_adb_cli
    else -> 0
}

@Composable
private fun levelName(level: OffloadPermissionManager.PermissionLevel): String = stringResource(
    when (level) {
        OffloadPermissionManager.PermissionLevel.BYPASS -> R.string.perm_level_bypass
        OffloadPermissionManager.PermissionLevel.ASK_ONCE -> R.string.perm_level_ask_once
        OffloadPermissionManager.PermissionLevel.NOT_ALLOWED -> R.string.perm_level_not_allowed
    },
)

@Composable
private fun levelColor(level: OffloadPermissionManager.PermissionLevel): Color = when (level) {
    OffloadPermissionManager.PermissionLevel.BYPASS -> MaterialTheme.colorScheme.primary
    OffloadPermissionManager.PermissionLevel.ASK_ONCE -> MaterialTheme.colorScheme.tertiary
    OffloadPermissionManager.PermissionLevel.NOT_ALLOWED -> MaterialTheme.colorScheme.error
}

private fun isA11yEnabled(context: Context): Boolean {
    val expected = "${context.packageName}/${MinisAccessibilityService::class.java.name}"
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ) ?: return false
    return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
}

private fun hasNotifAccess(context: Context): Boolean {
    val flat = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners",
    ) ?: return false
    return flat.split(':').any { it.startsWith(context.packageName) }
}

private fun openA11y(context: Context) {
    safeStart(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
}

private fun openNotifAccess(context: Context) {
    safeStart(context, Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
}

private fun safeStart(context: Context, intent: Intent) {
    runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
