package com.openminis.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.R
import com.openminis.app.diagnostics.CheckAction
import com.openminis.app.diagnostics.CheckItem
import com.openminis.app.diagnostics.CheckState
import com.openminis.app.diagnostics.EnvironmentCheck
import com.openminis.app.diagnostics.EnvironmentProbe

/**
 * One screen that answers "why doesn't it work on my phone?".
 *
 * Everything is read locally and displayed as OK / suggestion / blocker, with a direct
 * shortcut to the relevant system page. No automatic "fix" that changes settings behind
 * the user's back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompatibilityScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf(EnvironmentCheck.evaluate(EnvironmentProbe.capture(context))) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("兼容性自检") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                EnvironmentCheck.summary(items),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "只读取系统状态，不上传任何信息。红色项不解决，对应功能无法正常工作。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))

            items.forEach { item -> CheckCard(item, context) }

            OutlinedButton(
                onClick = { items = EnvironmentCheck.evaluate(EnvironmentProbe.capture(context)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("重新检测") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CheckCard(item: CheckItem, context: Context) {
    val color = when (item.state) {
        CheckState.OK -> Color(0xFF34C759)
        CheckState.WARN -> Color(0xFFFF9500)
        CheckState.FAIL -> Color(0xFFFF3B30)
    }
    val icon = when (item.state) {
        CheckState.OK -> Icons.Filled.CheckCircle
        CheckState.WARN -> Icons.Filled.Warning
        CheckState.FAIL -> Icons.Filled.Error
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(10.dp))
                Text(item.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                item.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp,
            )
            val label = actionLabel(item.action)
            if (label != null) {
                TextButton(
                    onClick = { openAction(context, item.action) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                ) { Text(label) }
            }
        }
    }
}

private fun actionLabel(action: CheckAction): String? = when (action) {
    CheckAction.NONE -> null
    CheckAction.NOTIFICATIONS -> "去开启通知"
    CheckAction.BATTERY_OPTIMIZATION -> "去关闭电池优化"
    CheckAction.STORAGE -> "去清理存储"
    CheckAction.APP_INFO -> "打开应用信息"
    CheckAction.ACCESSIBILITY -> "去开启无障碍"
    CheckAction.OVERLAY -> "去允许悬浮窗"
}

private fun openAction(context: Context, action: CheckAction) {
    val intent = when (action) {
        CheckAction.NONE -> return
        CheckAction.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        CheckAction.BATTERY_OPTIMIZATION -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        CheckAction.STORAGE -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${context.packageName}"))
        CheckAction.APP_INFO -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${context.packageName}"))
        CheckAction.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        CheckAction.OVERLAY -> Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
    }
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
