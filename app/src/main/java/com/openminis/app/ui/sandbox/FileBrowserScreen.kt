package com.openminis.app.ui.sandbox

import com.openminis.app.R

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AppShortcut
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.ui.components.MinisMenu
import com.openminis.app.ui.settings.SettingsScaffold

private val TILE = 32.dp
private val ROW_H_PAD = 14.dp

/**
 * File list used both by Settings → Rootfs → Browse and by a chat's file sheet.
 * Deliberately flat: one breadcrumb strip, one column of rows, every action one
 * long-press away instead of a trail of buttons on each row.
 */
@Composable
fun FileBrowserScreen(
    viewModel: FileBrowserViewModel,
    onBack: () -> Unit,
    onPreviewFile: (FileItem) -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    var deleteTarget by remember { mutableStateOf<FileItem?>(null) }
    var webAppSheetSource by remember { mutableStateOf<com.openminis.app.webapp.WebAppSource.HostFile?>(null) }

    val handleBack = { if (!state.canGoBack || !viewModel.goBack()) onBack() }
    BackHandler(enabled = true, onBack = handleBack)

    val title = state.pathComponents.lastOrNull()?.takeIf { it.isNotBlank() } ?: "文件"

    SettingsScaffold(
        title = title,
        onBack = handleBack,
        scrollable = false,
        actions = {
            SortMenu(
                sortKey = state.sortKey,
                ascending = state.sortAscending,
                foldersFirst = state.foldersFirst,
                showHidden = state.showHidden,
                onSelectKey = { viewModel.setSort(key = it) },
                onToggleDirection = { viewModel.setSort(ascending = !state.sortAscending) },
                onToggleFoldersFirst = { viewModel.setSort(foldersFirst = !state.foldersFirst) },
                onToggleShowHidden = { viewModel.setShowHidden(!state.showHidden) },
            )
        },
    ) {
        PathStrip(
            components = state.pathComponents,
            onNavigate = { viewModel.navigateToPathComponent(it) },
        )

        when {
            state.isLoading -> Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            }

            state.isEmpty -> Column(
                modifier = Modifier.fillMaxWidth().padding(top = 72.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Filled.Folder,
                    contentDescription = null,
                    modifier = Modifier.size(34.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                )
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.filebrowser_empty_folder), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(state.items, key = { it.file.absolutePath }) { item ->
                    FileRow(
                        item = item,
                        currentLinuxPath = state.currentLinuxPath,
                        onOpen = {
                            if (item.isDirectory) viewModel.navigateTo(item) else onPreviewFile(item)
                        },
                        onDelete = { deleteTarget = item },
                        onAddToHome = { webAppSheetSource = it },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = ROW_H_PAD + TILE + 12.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                }
            }
        }
    }

    deleteTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            shape = RoundedCornerShape(20.dp),
            title = { Text(stringResource(R.string.filebrowser_delete_title, item.name), fontSize = 16.sp) },
            text = { Text(stringResource(R.string.filebrowser_delete_message), fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteItem(item)
                    deleteTarget = null
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    webAppSheetSource?.let { src ->
        com.openminis.app.webapp.AddToHomeSheet(source = src, onDismiss = { webAppSheetSource = null })
    }

    val mountRefused = state.refusedMountPointName
        ?.let { stringResource(R.string.filebrowser_delete_mount_point_refused, it) }
    (state.errorMessage ?: mountRefused)?.let { msg ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissError() },
            shape = RoundedCornerShape(20.dp),
            title = { Text(stringResource(R.string.filebrowser_error_title), fontSize = 16.sp) },
            text = { Text(msg, fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissError() }) { Text(stringResource(R.string.ok)) }
            },
        )
    }
}

@Composable
private fun PathStrip(components: List<String>, onNavigate: (Int) -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(components) {
        withFrameNanos { }
        scroll.animateScrollTo(scroll.maxValue)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(horizontal = ROW_H_PAD, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (components.isEmpty()) {
            Text("/", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Row
        }
        val start = maxOf(0, components.size - 4)
        if (start > 0) {
            Text(
                "… / ",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onNavigate(0) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        for (index in start until components.size) {
            val isLast = index == components.lastIndex
            Text(
                text = components[index],
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isLast) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = !isLast) { onNavigate(index) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            if (!isLast) {
                Text(
                    "/",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    item: FileItem,
    currentLinuxPath: String?,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onAddToHome: (com.openminis.app.webapp.WebAppSource.HostFile) -> Unit,
) {
    var menuOpen by remember(item.file.absolutePath) { mutableStateOf(false) }
    val kind = FileIconKind.of(item.file.extension.lowercase(), item.isDirectory)
    val absolutePath = currentLinuxPath?.let { "${it.trimEnd('/')}/${item.name}" } ?: item.file.absolutePath
    val meta = buildList {
        if (!item.isDirectory) add(item.formattedSize)
        item.formattedDate.takeIf { it.isNotEmpty() }?.let { add(it) }
    }.joinToString(" · ")

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onOpen, onLongClick = { menuOpen = true })
                .padding(horizontal = ROW_H_PAD, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(kind = kind, isSymlink = item.isSymlink)

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        meta,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }

            if (item.isDirectory) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                )
            } else {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "更多",
                        modifier = Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    )
                }
            }
        }

        FileMenu(
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            item = item,
            absolutePath = absolutePath,
            onDelete = onDelete,
            onAddToHome = onAddToHome,
        )
    }
}

@Composable
private fun IconTile(kind: FileIconKind, isSymlink: Boolean) {
    val tint = kind.tint()
    Box(modifier = Modifier.size(TILE)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(9.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(kind.icon(), contentDescription = null, modifier = Modifier.size(18.dp), tint = tint)
        }
        if (isSymlink) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFF9800)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(8.dp), tint = Color.White)
            }
        }
    }
}

@Composable
private fun FileMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    item: FileItem,
    absolutePath: String,
    onDelete: () -> Unit,
    onAddToHome: (com.openminis.app.webapp.WebAppSource.HostFile) -> Unit,
) {
    val context = LocalContext.current
    MinisMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.filebrowser_copy_abs_path)) },
            leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
            onClick = {
                onDismiss()
                val clip = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as android.content.ClipboardManager
                clip.setPrimaryClip(android.content.ClipData.newPlainText("path", absolutePath))
                android.widget.Toast.makeText(context, "路径已复制", android.widget.Toast.LENGTH_SHORT).show()
            },
        )
        if (!item.isDirectory) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.webapp_action_share)) },
                leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                onClick = {
                    onDismiss()
                    shareFile(context, item)
                },
            )
        }
        val ext = item.file.extension.lowercase()
        if (!item.isDirectory && (ext == "html" || ext == "htm")) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.webapp_add_to_home)) },
                leadingIcon = { Icon(Icons.Filled.AppShortcut, contentDescription = null) },
                onClick = {
                    onDismiss()
                    val triple = com.openminis.app.webapp.WebAppPathResolver.inferScope(item.file)
                    if (triple != null) {
                        val (scope, ctx, linuxPath) = triple
                        onAddToHome(
                            com.openminis.app.webapp.WebAppSource.HostFile(
                                file = item.file,
                                fileName = item.name,
                                pathScope = scope,
                                scopeContext = ctx,
                                linuxPath = linuxPath,
                            ),
                        )
                    }
                },
            )
        }
        if (!item.isDirectory) {
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                onClick = {
                    onDismiss()
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun SortMenu(
    sortKey: FileSortKey,
    ascending: Boolean,
    foldersFirst: Boolean,
    showHidden: Boolean,
    onSelectKey: (FileSortKey) -> Unit,
    onToggleDirection: () -> Unit,
    onToggleFoldersFirst: () -> Unit,
    onToggleShowHidden: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "排序", modifier = Modifier.size(19.dp))
        }
        MinisMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            FileSortKey.entries.forEach { key ->
                DropdownMenuItem(
                    text = {
                        Text(
                            when (key) {
                                FileSortKey.NAME -> "名称"
                                FileSortKey.MODIFIED -> "修改时间"
                                FileSortKey.SIZE -> "大小"
                                FileSortKey.KIND -> "类型"
                            },
                        )
                    },
                    leadingIcon = {
                        if (key == sortKey) Icon(Icons.Filled.Check, contentDescription = null)
                        else Spacer(Modifier.size(24.dp))
                    },
                    onClick = {
                        onSelectKey(key)
                        expanded = false
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(if (ascending) "正序" else "倒序") },
                leadingIcon = {
                    Icon(if (ascending) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward, contentDescription = null)
                },
                onClick = {
                    onToggleDirection()
                    expanded = false
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.filebrowser_sort_folders_first)) },
                leadingIcon = {
                    if (foldersFirst) Icon(Icons.Filled.Check, contentDescription = null)
                    else Spacer(Modifier.size(24.dp))
                },
                onClick = {
                    onToggleFoldersFirst()
                    expanded = false
                },
            )
            DropdownMenuItem(
                text = { Text(if (showHidden) "不显示隐藏文件" else "显示隐藏文件") },
                leadingIcon = {
                    Icon(
                        if (showHidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = null,
                    )
                },
                onClick = {
                    onToggleShowHidden()
                    expanded = false
                },
            )
        }
    }
}

internal enum class FileIconKind {
    FOLDER, CODE, SHELL, IMAGE, AUDIO, VIDEO, TEXT, PDF, ARCHIVE, OTHER;

    companion object {
        fun of(extension: String, isDirectory: Boolean): FileIconKind {
            if (isDirectory) return FOLDER
            return when (extension.lowercase()) {
                "swift", "py", "js", "mjs", "ts", "tsx", "jsx", "c", "cc", "cpp", "h", "hpp", "m", "mm",
                "go", "rs", "java", "kt", "rb", "php", "lua", "html", "htm", "css",
                "json", "xml", "yaml", "yml", "toml" -> CODE
                "sh", "bash", "zsh", "fish" -> SHELL
                "png", "jpg", "jpeg", "gif", "bmp", "svg", "webp", "heic", "tiff", "ico" -> IMAGE
                "mp3", "wav", "aac", "flac", "m4a", "ogg", "opus" -> AUDIO
                "mp4", "mov", "avi", "mkv", "webm", "m4v" -> VIDEO
                "txt", "md", "markdown", "log", "csv", "rtf", "doc", "docx" -> TEXT
                "pdf" -> PDF
                "zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar", "zst" -> ARCHIVE
                else -> OTHER
            }
        }
    }
}

private fun FileIconKind.icon(): ImageVector = when (this) {
    FileIconKind.FOLDER -> Icons.Filled.Folder
    FileIconKind.CODE -> Icons.Filled.Code
    FileIconKind.SHELL -> Icons.Filled.Terminal
    FileIconKind.IMAGE -> Icons.Filled.Image
    FileIconKind.AUDIO -> Icons.Filled.MusicNote
    FileIconKind.VIDEO -> Icons.Filled.Movie
    FileIconKind.TEXT -> Icons.Filled.Description
    FileIconKind.PDF -> Icons.Filled.PictureAsPdf
    FileIconKind.ARCHIVE -> Icons.Filled.FolderZip
    FileIconKind.OTHER -> Icons.AutoMirrored.Filled.InsertDriveFile
}

@Composable
private fun FileIconKind.tint(): Color = when (this) {
    FileIconKind.FOLDER -> Color(0xFF007AFF)
    FileIconKind.CODE -> Color(0xFFAF52DE)
    FileIconKind.SHELL -> Color(0xFF34C759)
    FileIconKind.IMAGE -> Color(0xFFFF9500)
    FileIconKind.AUDIO -> Color(0xFFFF2D55)
    FileIconKind.VIDEO -> Color(0xFFFF3B30)
    FileIconKind.TEXT, FileIconKind.PDF -> Color(0xFF5AC8FA)
    FileIconKind.ARCHIVE -> Color(0xFF8E8E93)
    FileIconKind.OTHER -> Color(0xFF8E8E93)
}
