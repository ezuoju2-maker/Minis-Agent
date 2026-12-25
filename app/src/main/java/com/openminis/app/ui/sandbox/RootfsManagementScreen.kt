package com.openminis.app.ui.sandbox

import com.openminis.app.R

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openminis.app.ui.components.MinisTextButton
import com.openminis.app.ui.settings.SettingsSection
import com.openminis.app.ui.settings.SettingsRow
import com.openminis.app.ui.settings.SettingsScaffold

@Composable
fun RootfsManagementScreen(
    onBack: () -> Unit,
    onBrowseFiles: () -> Unit,
    onMirrorCategoryClick: (MirrorCategory) -> Unit = {},
    viewModel: RootfsManagementViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    MirrorSpeedTestViewModel.ensureLoaded(context)

    var showResetDialog by remember { mutableStateOf(false) }
    var showResetBackupDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refresh(context) }

    SettingsScaffold(title = "Rootfs", onBack = onBack) {
        if (state.isProcessing) {
            SettingsSection(header = "进行中") {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(state.statusMessage, fontSize = 13.sp)
                    val progress = state.installProgress
                    if (progress != null) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp))
                    }
                }
            }
        }

        SettingsSection(header = "状态") {
            SettingsRow(
                title = if (state.isInstalled) "Ubuntu 24.04" else "未安装",
                subtitle = state.rootfsPath,
                trailing = {
                    Text(
                        if (state.isInstalled) {
                            if (state.rootfsSize > 0) Formatter.formatFileSize(context, state.rootfsSize) else "统计中"
                        } else {
                            "—"
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                showChevron = false,
                showDivider = false,
            )
        }

        if (state.isInstalled) {
            SettingsSection(header = "文件") {
                SettingsRow(
                    title = "浏览文件",
                    subtitle = "/root · /var/minis 都在这里",
                    icon = Icons.Filled.Folder,
                    iconColor = MaterialTheme.colorScheme.primary,
                    onClick = onBrowseFiles,
                    showDivider = false,
                )
            }

            SettingsSection(
                header = "镜像",
                footer = "装包慢的时候先测一遍，谁快用谁。也可以给某一类填自己的地址。",
            ) {
                SettingsRow(
                    title = if (MirrorSpeedTestViewModel.isTesting) "正在测速…" else "检测最快镜像",
                    icon = Icons.Filled.Download,
                    iconColor = androidx.compose.ui.graphics.Color(0xFFFF9500),
                    onClick = if (MirrorSpeedTestViewModel.isTesting) null else ({
                        MirrorSpeedTestViewModel.runAllTests(context)
                    }),
                )
                MirrorCategory.entries.forEachIndexed { index, category ->
                    val active = MirrorSpeedTestViewModel.isActive(category)
                    val label = MirrorSpeedTestViewModel.selectedMirror(category)?.name
                    SettingsRow(
                        title = category.displayName,
                        subtitle = if (active && label != null) label else "官方源",
                        icon = category.icon,
                        iconColor = category.iconColor,
                        onClick = { onMirrorCategoryClick(category) },
                        showDivider = index < MirrorCategory.entries.lastIndex,
                    )
                }
            }
        }

        SettingsSection(header = "操作", footer = state.resultMessage) {
            if (!state.isInstalled) {
                SettingsRow(
                    title = "安装 Rootfs",
                    icon = Icons.Filled.Download,
                    onClick = if (state.isProcessing) null else ({ viewModel.install(context) }),
                    showDivider = false,
                )
            } else {
                SettingsRow(
                    title = "重置",
                    subtitle = "删掉全部数据，回到装好时的状态",
                    icon = Icons.Filled.Refresh,
                    titleColor = MaterialTheme.colorScheme.error,
                    iconColor = MaterialTheme.colorScheme.error,
                    onClick = if (state.isProcessing) null else ({ showResetDialog = true }),
                )
                SettingsRow(
                    title = "重置并备份 /root",
                    subtitle = "先保存 /root，再重装",
                    icon = Icons.Filled.Archive,
                    onClick = if (state.isProcessing) null else ({ showResetBackupDialog = true }),
                    showDivider = state.hasBackup,
                )
                if (state.hasBackup) {
                    SettingsRow(
                        title = "恢复备份",
                        subtitle = "把上次保存的 /root 放回去",
                        icon = Icons.Filled.Restore,
                        onClick = if (state.isProcessing) null else ({ viewModel.restoreBackup(context) }),
                        showDivider = false,
                    )
                }
            }
        }

        Text(
            text = "这是容器用的文件系统，Agent 装依赖、跑脚本都在里面；换镜像只影响下载来源，不动里面的文件。",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }

    if (showResetDialog) {
        ConfirmDialog(
            title = "重置 Rootfs？",
            message = "/root、装过的依赖、生成的文件全部删除，回到刚装好的状态。聊天记录不受影响。",
            confirm = "重置",
            onDismiss = { showResetDialog = false },
            onConfirm = {
                showResetDialog = false
                viewModel.resetRootfs(context, keepUserData = false)
            },
        )
    }

    if (showResetBackupDialog) {
        ConfirmDialog(
            title = "重置并备份？",
            message = "先把 /root 打包保存，再清空重装。装完后可以在下面点「恢复备份」拿回来。",
            confirm = "备份并重置",
            onDismiss = { showResetBackupDialog = false },
            onConfirm = {
                showResetBackupDialog = false
                viewModel.resetRootfs(context, keepUserData = true)
            },
        )
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        title = { Text(title, fontSize = 17.sp) },
        text = { Text(message, fontSize = 13.sp) },
        confirmButton = {
            MinisTextButton(onClick = onConfirm) {
                Text(confirm, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            MinisTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
