package com.openminis.app.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Accessibility
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.accessibility.AccessibilityRecoveryManager
import com.openminis.app.accessibility.MinisAccessibilityService
import com.openminis.app.accessibility.RestrictedSettingsManager
import com.openminis.app.privilege.PrivilegedShell
import com.openminis.app.power.PowerOptimizationManager
import com.openminis.app.speech.correction.VoiceCorrection
import com.openminis.app.speech.correction.VoiceCorrectionConsent
import com.openminis.app.ui.components.MinisTextButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val GREEN = Color(0xFF34C759)
private val ORANGE = Color(0xFFFF9500)
private val RED = Color(0xFFFF3B30)
private val PURPLE = Color(0xFFAF52DE)

@Composable
fun SystemPermissionsScreen(onBack: () -> Unit, onOpenPrivileged: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var a11yOn by remember { mutableStateOf(isAccessibilityEnabled(context)) }
    var a11yDead by remember { mutableStateOf(false) }
    var a11yLost by remember { mutableStateOf(false) }
    var restricted by remember { mutableStateOf(false) }
    var notifAccess by remember { mutableStateOf(hasNotificationAccess(context)) }
    var adbReady by remember { mutableStateOf(PrivilegedShell.isConnected()) }
    var channelState by remember { mutableStateOf(PrivilegedShell.snapshot().state) }
    var repairing by remember { mutableStateOf(false) }
    var repairFailed by remember { mutableStateOf(false) }
    var unrestricting by remember { mutableStateOf(false) }
    var unrestrictFailed by remember { mutableStateOf(false) }
    var correction by remember { mutableStateOf(VoiceCorrectionConsent.isEnabled(context)) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            val inSettings = isAccessibilityEnabled(context)
            val bound = MinisAccessibilityService.getInstance() != null
            a11yOn = inSettings || bound
            a11yDead = inSettings && !bound
            a11yLost = !inSettings && !bound && AccessibilityRecoveryManager.hasEverBeenGranted(context)
            restricted = !a11yOn && RestrictedSettingsManager.isRestricted(context)
            notifAccess = hasNotificationAccess(context)
            adbReady = PrivilegedShell.isConnected()
            channelState = PrivilegedShell.snapshot().state
            delay(1000)
        }
    }

    SettingsScaffold(title = stringResource(R.string.system_permissions_title), onBack = onBack) {
        SettingsSection(
            header = stringResource(R.string.system_permissions_section_a11y),
            footer = if (Build.VERSION.SDK_INT >= 36 && a11yDead) {
                stringResource(R.string.a11y_advanced_protection_hint)
            } else {
                null
            },
        ) {
            SettingsRow(
                icon = Icons.Outlined.Accessibility,
                iconColor = GREEN,
                title = stringResource(R.string.system_permissions_a11y_row),
                subtitle = stringResource(
                    if (a11yOn) R.string.system_permissions_a11y_enabled
                    else R.string.system_permissions_a11y_disabled,
                ),
                onClick = { launchSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            )
            SettingsRow(
                icon = Icons.Outlined.Shield,
                iconColor = PURPLE,
                title = stringResource(R.string.priv_title),
                subtitle = if (adbReady) {
                    PrivilegedShell.serial()
                } else {
                    stringResource(
                        when (channelState) {
                            PrivilegedShell.State.NO_SHIZUKU -> R.string.priv_state_missing
                            PrivilegedShell.State.NEEDS_START -> R.string.priv_state_start
                            PrivilegedShell.State.NEEDS_GRANT -> R.string.priv_state_grant
                            else -> R.string.priv_sub_error
                        },
                    )
                },
                onClick = onOpenPrivileged,
            )
            SettingsRow(
                icon = Icons.Outlined.Notifications,
                iconColor = ORANGE,
                title = stringResource(R.string.system_permissions_notif_row),
                subtitle = stringResource(
                    if (notifAccess) R.string.system_permissions_notif_on
                    else R.string.system_permissions_notif_off,
                ),
                onClick = {
                    launchSettings(
                        context,
                        Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"),
                    )
                },
                showDivider = false,
            )
        }

        if (a11yLost) {
            SettingsSection(header = stringResource(R.string.a11y_repair_section_header)) {
                SettingsRow(
                    icon = Icons.Outlined.Build,
                    iconColor = RED,
                    title = stringResource(
                        if (adbReady) R.string.a11y_repair_row_adb
                        else R.string.a11y_repair_row_manual,
                    ),
                    subtitle = when {
                        repairing -> stringResource(R.string.a11y_repair_in_progress)
                        repairFailed -> stringResource(R.string.a11y_repair_failed)
                        else -> stringResource(R.string.a11y_repair_row_sub)
                    },
                    onClick = {
                        if (repairing) return@SettingsRow
                        if (!adbReady) {
                            launchSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            return@SettingsRow
                        }
                        repairing = true
                        repairFailed = false
                        scope.launch {
                            val ok = AccessibilityRecoveryManager.repairWithAdb(context)
                            repairing = false
                            repairFailed = !ok
                        }
                    },
                    showDivider = false,
                )
            }
        }

        if (restricted) {
            SettingsSection(header = stringResource(R.string.system_permissions_a11y_restricted_header)) {
                if (adbReady) {
                    SettingsRow(
                        icon = Icons.Outlined.LockOpen,
                        iconColor = GREEN,
                        title = stringResource(R.string.system_permissions_a11y_restricted_adb),
                        subtitle = when {
                            unrestricting -> stringResource(R.string.system_permissions_a11y_restricted_working)
                            unrestrictFailed -> stringResource(R.string.system_permissions_a11y_restricted_failed)
                            else -> stringResource(R.string.system_permissions_a11y_restricted_adb_sub)
                        },
                        onClick = {
                            if (unrestricting) return@SettingsRow
                            unrestricting = true
                            unrestrictFailed = false
                            scope.launch {
                                val ok = RestrictedSettingsManager.clearWithAdb(context)
                                unrestricting = false
                                unrestrictFailed = !ok
                            }
                        },
                    )
                }
                SettingsRow(
                    icon = Icons.Outlined.Accessibility,
                    iconColor = ORANGE,
                    title = stringResource(R.string.system_permissions_a11y_restricted_manual),
                    subtitle = stringResource(R.string.system_permissions_a11y_restricted_manual_sub),
                    onClick = {
                        (context as? Activity)?.let(PowerOptimizationManager::openAppDetailsSettings)
                    },
                    showDivider = false,
                )
            }
        }

        val activity = context as? Activity
        if (a11yDead && activity != null && PowerOptimizationManager.needsOemAutostartGuidance()) {
            val vendor = PowerOptimizationManager.Vendor.current().displayName
            SettingsSection(
                header = stringResource(R.string.system_permissions_a11y_oem_header),
                footer = stringResource(R.string.system_permissions_a11y_oem_footer, vendor),
            ) {
                SettingsRow(
                    icon = Icons.Outlined.RestartAlt,
                    iconColor = ORANGE,
                    title = stringResource(R.string.system_permissions_a11y_oem_autostart),
                    subtitle = stringResource(R.string.system_permissions_a11y_oem_autostart_sub),
                    onClick = {
                        if (!PowerOptimizationManager.openOemAutostartSettings(activity)) {
                            PowerOptimizationManager.openAppDetailsSettings(activity)
                        }
                    },
                )
                SettingsRow(
                    icon = Icons.Outlined.BatteryAlert,
                    iconColor = ORANGE,
                    title = stringResource(R.string.system_permissions_a11y_oem_battery),
                    subtitle = stringResource(R.string.system_permissions_a11y_oem_battery_sub),
                    onClick = {
                        if (!PowerOptimizationManager.requestBatteryOptimizationExemption(activity)) {
                            PowerOptimizationManager.openAppDetailsSettings(activity)
                        }
                    },
                    showDivider = false,
                )
            }
        }

        SettingsSection(
            header = stringResource(R.string.voice_correction_section),
            footer = stringResource(R.string.voice_correction_footer),
        ) {
            SettingsSwitchRow(
                icon = Icons.Outlined.RecordVoiceOver,
                title = stringResource(R.string.voice_correction_toggle),
                checked = correction,
                onCheckedChange = { on ->
                    correction = on
                    VoiceCorrectionConsent.setEnabled(context, on)
                    VoiceCorrectionConsent.setPrompted(context, true)
                },
            )
            SettingsRow(
                icon = Icons.Outlined.DeleteSweep,
                iconColor = MaterialTheme.colorScheme.error,
                title = stringResource(R.string.voice_correction_clear),
                titleColor = MaterialTheme.colorScheme.error,
                onClick = { confirmClear = true },
                showDivider = false,
            )
        }

        Spacer(Modifier.height(24.dp))
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.voice_correction_clear_title)) },
            confirmButton = {
                MinisTextButton(onClick = {
                    confirmClear = false
                    VoiceCorrection.clearAllData(context)
                    Toast.makeText(
                        context,
                        context.getString(R.string.voice_correction_cleared),
                        Toast.LENGTH_SHORT,
                    ).show()
                }) {
                    Text(
                        stringResource(R.string.voice_correction_clear),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                MinisTextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.voice_correction_consent_not_now))
                }
            },
        )
    }
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val expected = "${context.packageName}/${MinisAccessibilityService::class.java.name}"
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ) ?: return false
    return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
}

private fun hasNotificationAccess(context: Context): Boolean {
    val flat = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners",
    ) ?: return false
    return flat.split(':').any { it.startsWith(context.packageName) }
}

private fun launchSettings(context: Context, intent: Intent) {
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
