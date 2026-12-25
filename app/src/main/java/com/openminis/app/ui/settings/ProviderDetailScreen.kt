package com.openminis.app.ui.settings

import com.openminis.app.R

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.data.model.ProviderCredential
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.logging.AppLogger
import com.openminis.app.ui.components.MinisAlertDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "ProviderDetail"

/**
 * 服务商详情。两种形态：
 *  - API Key：标签 / API KEY / API 地址 / 响应空闲超时 / 状态 / 额度 / 模型 / 添加自定义模型 / 删除
 *  - OAuth  ：标签 / 凭证 / 状态 / 模型 / 退出登录
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ProviderDetailScreen(
    instanceId: String,
    providerRepository: ProviderRepository,
    onBack: () -> Unit,
    onModelEntryClick: (String) -> Unit = {},
    onAddCustomModel: () -> Unit = {},
    onVoiceServiceClick: (String) -> Unit = {},
) {
    val config by providerRepository.config.collectAsState()
    val instance = config.instances.find { it.id == instanceId }
    var deleted by remember { mutableStateOf(false) }

    // 实例被删掉时用副作用回退，直接在组合里调用导航会被丢弃。
    if (instance == null && !deleted) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onBack() }
        return
    }
    if (instance == null) return

    val context = LocalContext.current
    val isOAuth = instance.credentialType == ProviderCredential.oauth

    var labelDraft by remember(instance.id) { mutableStateOf(instance.label) }
    var urlDraft by remember(instance.id) { mutableStateOf(instance.customBaseURL.orEmpty()) }
    var storedKey by remember(instance.id) {
        mutableStateOf(providerRepository.loadApiKey(instance.id).orEmpty())
    }
    var keyVisible by remember(instance.id) { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var signOutOpen by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshNote by remember { mutableStateOf<String?>(null) }
    var menuEntryId by remember { mutableStateOf<String?>(null) }
    var entryToDelete by remember { mutableStateOf<com.openminis.app.data.model.ModelEntry?>(null) }
    val scope = rememberCoroutineScope()

    // 内置平台（WorkBuddy / Qoder / MiniMax Code / Copilot）进来就对齐一次官方目录，
    // 否则列表永远停在旧缓存里，官方早就改了这边还是老样子。
    val builtInTypes = setOf(
        ProviderType.workBuddy,
        ProviderType.qoder,
        ProviderType.minimaxCode,
        ProviderType.deepAi,
        ProviderType.githubCopilot,
    )
    LaunchedEffect(instance.id) {
        if (instance.providerType in builtInTypes) {
            providerRepository.triggerAsyncModelReconcile(instance.id, forceRefresh = true)
        }
    }

    // 标签：停手 500ms 落库
    LaunchedEffect(labelDraft) {
        val next = labelDraft.trim()
        if (next.isNotEmpty() && next != instance.label) {
            delay(500)
            providerRepository.updateInstance(instance.copy(label = next))
            AppLogger.info(TAG, "Renamed ${instance.id} to $next")
        }
    }
    // API 地址：停手 700ms 落库；填了 …/v1 就不再自动追加
    LaunchedEffect(urlDraft) {
        val next = urlDraft.trim()
        if (next != instance.customBaseURL.orEmpty()) {
            delay(700)
            providerRepository.updateInstance(
                instance.copy(
                    customBaseURL = next.ifEmpty { null },
                    appendV1Suffix = if (next.trimEnd('/').endsWith("/v1")) false else instance.appendV1Suffix,
                )
            )
            AppLogger.info(TAG, "Base URL of ${instance.id} changed")
        }
    }

    val entries = providerRepository.entriesFor(instance.id)
    // 品牌分组默认全部收起，只显示「品牌 + 模型数量」
    var expandedBrands by remember(instance.id) { mutableStateOf(emptySet<String>()) }

    SettingsScaffold(title = instance.label, onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(6.dp))

            // ── 标签 ─────────────────────────────────────────────
            DetailLabel("标签")
            DetailCard {
                DetailTextField(
                    value = labelDraft,
                    onValueChange = { labelDraft = it },
                    placeholder = "给这个服务商起个名字",
                    keyboardType = KeyboardType.Text,
                )
            }

            if (isOAuth) {
                // ── 凭证 ─────────────────────────────────────────
                DetailLabel("凭证")
                DetailCard {
                    CredentialRow(
                        raw = storedKey,
                        visible = keyVisible,
                        onToggleVisible = { keyVisible = !keyVisible },
                        onCopy = {
                            copyToClipboard(context, storedKey)
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            } else {
                // ── API KEY ──────────────────────────────────────
                DetailLabel("API KEY")
                DetailCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = when {
                                storedKey.isBlank() -> "未填写"
                                keyVisible -> storedKey
                                else -> maskedSecret(storedKey)
                            },
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (storedKey.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { keyVisible = !keyVisible }) {
                            Icon(
                                imageVector = if (keyVisible) Icons.Default.VisibilityOff
                                else Icons.Default.Visibility,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        }
                        Text(
                            text = "编辑",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { editingKey = true }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }

                // ── API 地址 ─────────────────────────────────────
                DetailLabel("API 地址")
                DetailCard {
                    DetailTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        placeholder = "https://api.example.com/v1",
                        keyboardType = KeyboardType.Uri,
                    )
                }

                // ── 响应空闲超时 ─────────────────────────────────
                DetailLabel("响应空闲超时")
                DetailCard { IdleTimeoutRow(instance.id) }
            }

            // ── 状态 ─────────────────────────────────────────────
            DetailLabel("状态")
            DetailCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (instance.isEnabled) "已启用" else "已停用",
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = instance.isEnabled,
                        onCheckedChange = {
                            providerRepository.updateInstance(instance.copy(isEnabled = it))
                            AppLogger.info(TAG, "Set enabled=$it for ${instance.id}")
                        },
                        modifier = Modifier.scale(0.85f),
                    )
                }
            }

            // ── 额度（仅 API Key）────────────────────────────────
            if (!isOAuth) {
                com.openminis.app.ui.quota.ProviderQuotaSection(instance = instance, inset = 0.dp)
            }

            // ── 模型 ─────────────────────────────────────────────
            DetailLabel("模型 (${entries.size})")
            DetailCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !refreshing) {
                            refreshing = true
                            refreshNote = null
                            scope.launch {
                                refreshNote = try {
                                    val outcome = providerRepository.refreshModels(instance, forceRefresh = true)
                                    AppLogger.info(TAG, "Refreshed ${instance.id}")
                                    if (outcome.total == 0) "没有取到模型" else "已更新 ${outcome.total} 个"
                                } catch (e: Exception) {
                                    AppLogger.warning(TAG, "Refresh failed: ${e.message}")
                                    e.message ?: "刷新失败"
                                } finally {
                                    refreshing = false
                                }
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (refreshing) "正在刷新…" else (refreshNote ?: "刷新模型列表"),
                        fontSize = 14.sp,
                        color = if (refreshNote != null && !refreshing) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }

                // 快速/均衡/极致这类是模式档位，单独成组放在模型后面
                val modeEntries = entries.filter { ModelBrands.modeLabel(it.model.displayName) != null }
                val modelEntries = entries.filter { ModelBrands.modeLabel(it.model.displayName) == null }
                val brandGroups = modelEntries.groupBy { entry ->
                    ModelBrands.of(entry.model.id, entry.model.displayName, instance.label)
                }
                // 模型多的品牌排在前面（稳定排序，同数量时按出现顺序）
                val orderedGroups = brandGroups.entries
                    .map { it.key to it.value }
                    .sortedByDescending { it.second.size } +
                    if (modeEntries.isEmpty()) {
                        emptyList()
                    } else {
                        listOf(ModelBrands.modeBrand() to modeEntries)
                    }
                orderedGroups.forEach { (brand, groupEntries) ->
                    key(brand.key) {
                        DetailDivider()
                        // 只有一个模型的品牌没必要折叠：直接一行显示
                        val collapsible = groupEntries.size > 1
                        val expanded = !collapsible || expandedBrands.contains(brand.key)
                        if (collapsible) {
                            BrandGroupRow(
                                brand = brand,
                                count = groupEntries.size,
                                expanded = expanded,
                                onToggle = {
                                    expandedBrands = if (expanded) {
                                        expandedBrands - brand.key
                                    } else {
                                        expandedBrands + brand.key
                                    }
                                },
                            )
                        }
                        if (expanded) {
                            val duplicateNames = groupEntries
                                .groupingBy { it.model.displayName.trim().lowercase() }
                                .eachCount()
                                .filterValues { it > 1 }
                                .keys
                            groupEntries.forEach { entry ->
                                key(entry.id) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .alpha(if (entry.isHidden) 0.45f else 1f)
                                            .combinedClickable(
                                                onClick = { onModelEntryClick(entry.id) },
                                                onLongClick = { menuEntryId = entry.id },
                                            ),
                                    ) {
                                        ModelLeafRow(
                                            brand = brand,
                                            title = ModelBrands.modeLabel(entry.model.displayName)
                                                ?: entry.model.displayName,
                                            cost = costLabel(entry.model.priceFactor),
                                            badge = if (brand.key == ModelBrands.MODE_KEY) {
                                                null
                                            } else {
                                                modelBadge(
                                                    id = entry.model.id,
                                                    displayName = entry.model.displayName,
                                                    duplicateNames = duplicateNames,
                                                )
                                            },
                                        )
                                        DropdownMenu(
                                            expanded = menuEntryId == entry.id,
                                            onDismissRequest = { menuEntryId = null },
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(if (entry.isHidden) "显示此模型" else "隐藏此模型")
                                                },
                                                onClick = {
                                                    menuEntryId = null
                                                    providerRepository.updateEntry(
                                                        entry.copy(isHidden = !entry.isHidden),
                                                    )
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Default.Delete,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                },
                                                onClick = {
                                                    menuEntryId = null
                                                    entryToDelete = entry
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            if (!isOAuth) {
                OutlinedActionButton(text = "添加自定义模型", onClick = onAddCustomModel)
                Spacer(Modifier.height(10.dp))
                FilledActionButton(
                    text = "删除 AI 服务商",
                    container = MaterialTheme.colorScheme.error,
                    content = MaterialTheme.colorScheme.onError,
                    onClick = { deleteOpen = true },
                )
            } else {
                FilledActionButton(
                    text = "退出登录",
                    container = MaterialTheme.colorScheme.errorContainer,
                    content = MaterialTheme.colorScheme.onErrorContainer,
                    onClick = { signOutOpen = true },
                )
            }

            Spacer(Modifier.height(32.dp))
        }
    }

    if (editingKey) {
        var draft by remember { mutableStateOf(storedKey) }
        AlertDialog(
            onDismissRequest = { editingKey = false },
            title = { Text("API KEY") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    placeholder = { Text("sk-...") },
                    visualTransformation = PasswordVisualTransformation(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val next = draft.trim()
                    if (next.isEmpty()) {
                        providerRepository.deleteApiKey(instance.id)
                    } else {
                        providerRepository.saveApiKey(instance.id, next)
                    }
                    storedKey = next
                    editingKey = false
                    providerRepository.triggerAsyncModelReconcile(instance.id, forceRefresh = true)
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { editingKey = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (deleteOpen) {
        MinisAlertDialog(
            onDismissRequest = { deleteOpen = false },
            title = "删除 AI 服务商",
            text = "将删除「${instance.label}」及其全部模型配置，此操作不可撤销。",
            confirmText = "删除",
            isDestructive = true,
            onConfirm = {
                deleted = true
                providerRepository.removeInstance(instance.id)
                AppLogger.info(TAG, "Deleted provider ${instance.id} (${instance.label})")
                deleteOpen = false
                onBack()
            },
        )
    }

    if (signOutOpen) {
        MinisAlertDialog(
            onDismissRequest = { signOutOpen = false },
            title = "退出登录",
            text = "退出后该服务商的登录凭据会被清除，需要重新登录才能使用。",
            confirmText = "退出登录",
            isDestructive = true,
            onConfirm = {
                signOutOpen = false
                signOutBuiltIn(context, providerRepository, instance)
                storedKey = ""
                val builtInPlatform = instance.providerType == ProviderType.qoder ||
                    instance.providerType == ProviderType.minimaxCode ||
                    instance.providerType == ProviderType.workBuddy ||
                    instance.providerType == ProviderType.deepAi
                if (builtInPlatform) {
                    providerRepository.removeInstance(instance.id)
                    deleted = true
                    onBack()
                }
            },
        )
    }

    entryToDelete?.let { e ->
        MinisAlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = "删除模型",
            text = "确定要删除「${e.model.displayName}」吗？",
            confirmText = "删除",
            isDestructive = true,
            onConfirm = {
                providerRepository.removeEntry(e.id)
                entryToDelete = null
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 小组件
// ---------------------------------------------------------------------------

@Composable
private fun DetailLabel(text: String) {
    Spacer(Modifier.height(16.dp))
    Text(
        text = text,
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
    )
}

@Composable
private fun DetailCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        content()
    }
}

@Composable
private fun DetailDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp)
            .height(0.6.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    )
}

@Composable
private fun DetailTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurface,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f),
                    )
                }
                inner()
            }
        },
    )
}

@Composable
private fun CredentialRow(
    raw: String,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    onCopy: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (raw.isBlank()) "未登录" else if (visible) raw else maskedSecret(raw),
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (raw.isBlank()) {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onToggleVisible, enabled = raw.isNotBlank()) {
            Icon(
                imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
        }
        Text(
            text = "复制",
            fontSize = 14.sp,
            color = if (raw.isBlank()) {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.primary
            },
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = raw.isNotBlank(), onClick = onCopy)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun BrandGroupRow(
    brand: ModelBrand,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModelLogo(brand, size = 22.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            text = brand.displayName,
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = if (brand.key == ModelBrands.MODE_KEY) "$count 个模式" else "$count 个模型",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier
                .size(15.dp)
                .rotate(if (expanded) 90f else 0f),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
        )
    }
}

@Composable
private fun ModelLeafRow(brand: ModelBrand, title: String, badge: String?, cost: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModelLogo(brand, size = 22.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!cost.isNullOrBlank()) {
            Spacer(Modifier.width(6.dp))
            ModelBadge(cost)
        }
        if (!badge.isNullOrBlank()) {
            Spacer(Modifier.width(6.dp))
            ModelBadge(badge)
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
        )
    }
}

@Composable
private fun ModelBadge(text: String) {
    val free = text == "免费"
    val tone = if (free) Color(0xFF2E9E5B) else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(tone.copy(alpha = 0.12f))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(text = text, fontSize = 10.sp, color = tone, maxLines = 1)
    }
}

/**
 * 同名模型需要区分时给出标识：活动免费的直接标「免费」，
 * 其余用模型 id 的尾段（如 -flash / -pro / preview）。
 */
private fun modelBadge(id: String, displayName: String, duplicateNames: Set<String>): String? {
    val hay = "$id $displayName".lowercase()
    if (ModelBrands.modeLabel(displayName) != null) return "模式"
    if (listOf("free", "免费", "trial", "promo", "bonus").any { hay.contains(it) }) return "免费"
    if (displayName.trim().lowercase() !in duplicateNames) return null
    val tail = id.substringAfterLast('/')
        .substringAfterLast(':')
        .substringAfterLast('-')
        .trim()
    return tail.ifBlank { "重名" }.take(14)
}

@Composable
private fun OutlinedActionButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun FilledActionButton(
    text: String,
    container: Color,
    content: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(container)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = content)
    }
}

@Composable
private fun IdleTimeoutRow(instanceId: String) {
    val context = LocalContext.current
    val setting = com.openminis.app.provider.ResponseIdleTimeoutSetting
    var seconds by remember(instanceId) { mutableStateOf(setting.seconds(context, instanceId)) }
    var menuOpen by remember { mutableStateOf(false) }
    var customOpen by remember { mutableStateOf(false) }

    fun label(s: Int): String = when (s) {
        120 -> "2 分钟（默认）"
        300 -> "5 分钟"
        600 -> "10 分钟"
        1800 -> "30 分钟"
        3600 -> "60 分钟"
        else -> "$s 秒"
    }

    fun apply(s: Int) {
        setting.set(context, instanceId, s)
        seconds = setting.seconds(context, instanceId)
        AppLogger.info(TAG, "Set responseIdleTimeout=${seconds}s for $instanceId")
    }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { menuOpen = true }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "响应空闲超时",
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = label(seconds),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            for (preset in setting.PRESETS) {
                DropdownMenuItem(
                    text = { Text(label(preset)) },
                    onClick = {
                        menuOpen = false
                        apply(preset)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.response_idle_timeout_custom)) },
                onClick = {
                    menuOpen = false
                    customOpen = true
                },
            )
        }
    }

    if (customOpen) {
        var text by remember { mutableStateOf(seconds.toString()) }
        val parsed = text.trim().toIntOrNull()
        val valid = parsed != null && parsed in setting.MIN_SECONDS..setting.MAX_SECONDS
        AlertDialog(
            onDismissRequest = { customOpen = false },
            title = { Text(stringResource(R.string.provider_detail_response_idle_timeout)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(4) },
                    singleLine = true,
                    isError = !valid,
                    label = { Text(stringResource(R.string.common_seconds)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = valid,
                    onClick = {
                        customOpen = false
                        parsed?.let { apply(it) }
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { customOpen = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private fun maskedSecret(raw: String): String {
    if (raw.isBlank()) return ""
    if (raw.length <= 10) return "•".repeat(raw.length.coerceAtMost(8))
    return raw.take(6) + "..." + raw.takeLast(4)
}

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText("credential", text))
}

private fun signOutBuiltIn(context: Context, providerRepository: ProviderRepository, instance: ProviderInstance) {
    when (instance.providerType) {
        ProviderType.qoder, ProviderType.minimaxCode, ProviderType.deepAi -> {
            val platform = when (instance.providerType) {
                ProviderType.qoder -> "qoder"
                ProviderType.deepAi -> "deepai"
                else -> "minimax"
            }
            runCatching {
                com.openminis.app.auth.BuiltInAccountStore.clear(
                    context,
                    platform,
                    com.openminis.app.auth.BuiltInAccountStore.activeRegion(context, platform),
                )
            }
        }
        ProviderType.workBuddy -> runCatching {
            com.openminis.app.auth.WorkBuddyOAuthManager(context, instance.id).logout()
        }
        else -> runCatching {
            com.openminis.app.auth.OAuthManager.forInstance(context, instance)?.logout()
        }
    }
    providerRepository.deleteApiKey(instance.id)
}
