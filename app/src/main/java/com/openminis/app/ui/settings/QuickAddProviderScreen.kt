package com.openminis.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.data.model.ProviderCredential
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType
import com.openminis.app.data.repository.ProviderRepository
import java.util.UUID

/**
 * 添加服务商 · 精简版
 *
 * 只有一个表单：标签 / 接口地址 / 密钥。服务商类型统一按 OpenAI 兼容接口处理，
 * 不再让用户在十几个品牌里挑。国内常用端点做成一排胶囊，点一下就填好地址。
 */
private data class QuickPreset(
    val name: String,
    val baseURL: String,
    val appendV1: Boolean,
)

private val quickPresets = listOf(
    QuickPreset("DeepSeek", "https://api.deepseek.com", true),
    QuickPreset("通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", false),
    QuickPreset("Kimi", "https://api.moonshot.cn/v1", false),
    QuickPreset("智谱", "https://open.bigmodel.cn/api/paas/v4", false),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAddProviderScreen(
    providerRepository: ProviderRepository,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var baseURL by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var appendV1 by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    SettingsScaffold(title = "添加服务商", onBack = onBack) {
        QuickAddProviderFormCore(
            providerRepository = providerRepository,
            label = label,
            onLabelChange = { label = it },
            baseURL = baseURL,
            onBaseURLChange = { baseURL = it },
            apiKey = apiKey,
            onApiKeyChange = { apiKey = it },
            appendV1 = appendV1,
            onAppendV1Change = { appendV1 = it },
            saving = saving,
            error = error,
            onSavingChange = { saving = it },
            onErrorChange = { error = it },
            onSaved = onSaved,
        )
    }
}

/**
 * 添加服务商表单，可独立嵌在页面里（服务商页的 API key 标签页直接用它）。
 * 保存成功后清空输入，方便连续添加多个。
 */
@Composable
fun QuickAddProviderForm(
    providerRepository: ProviderRepository,
    onSaved: () -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var baseURL by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var appendV1 by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    QuickAddProviderFormCore(
        providerRepository = providerRepository,
        label = label,
        onLabelChange = { label = it },
        baseURL = baseURL,
        onBaseURLChange = { baseURL = it },
        apiKey = apiKey,
        onApiKeyChange = { apiKey = it },
        appendV1 = appendV1,
        onAppendV1Change = { appendV1 = it },
        saving = saving,
        error = error,
        onSavingChange = { saving = it },
        onErrorChange = { error = it },
        onSaved = {
            label = ""
            baseURL = ""
            apiKey = ""
            onSaved()
        },
    )
}

@Composable
private fun QuickAddProviderFormCore(
    providerRepository: ProviderRepository,
    label: String,
    onLabelChange: (String) -> Unit,
    baseURL: String,
    onBaseURLChange: (String) -> Unit,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    appendV1: Boolean,
    onAppendV1Change: (Boolean) -> Unit,
    saving: Boolean,
    error: String?,
    onSavingChange: (Boolean) -> Unit,
    onErrorChange: (String?) -> Unit,
    onSaved: () -> Unit,
) {
    var keyVisible by remember { mutableStateOf(false) }
    val canSave = baseURL.isNotBlank() && !saving

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                quickPresets.forEach { preset ->
                    PresetChip(
                        name = preset.name,
                        selected = baseURL == preset.baseURL,
                        onClick = {
                            onBaseURLChange(preset.baseURL)
                            onAppendV1Change(preset.appendV1)
                            if (label.isBlank()) onLabelChange(preset.name)
                            onErrorChange(null)
                        },
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                FieldBlock(
                    label = "标签",
                    value = label,
                    onValueChange = { onLabelChange(it) },
                    placeholder = "例如：我的 DeepSeek",
                    imeAction = ImeAction.Next,
                )
                FieldDivider()
                FieldBlock(
                    label = "接口地址",
                    value = baseURL,
                    onValueChange = {
                        onBaseURLChange(it)
                        onErrorChange(null)
                    },
                    placeholder = "https://api.example.com/v1",
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                )
                FieldDivider()
                FieldBlock(
                    label = "密钥",
                    value = apiKey,
                    onValueChange = { onApiKeyChange(it) },
                    placeholder = "sk-...",
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                    visualTransformation = if (keyVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailing = {
                        IconButton(onClick = { keyVisible = !keyVisible }) {
                            Icon(
                                imageVector = if (keyVisible) {
                                    Icons.Default.VisibilityOff
                                } else {
                                    Icons.Default.Visibility
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                )
                FieldDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "自动补 /v1",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    SettingsSwitch(
                        checked = appendV1,
                        onCheckedChange = { onAppendV1Change(it) },
                        modifier = Modifier.scale(0.85f),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (canSave) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                    .clickable(enabled = canSave) {
                        if (saving) return@clickable
                        var failed = false
                        onSavingChange(true)
                        onErrorChange(null)
                        val instance = ProviderInstance(
                            id = UUID.randomUUID().toString(),
                            label = label.trim().ifBlank {
                                baseURL.trim()
                                    .removePrefix("https://")
                                    .removePrefix("http://")
                                    .substringBefore("/")
                                    .ifBlank { "自定义服务商" }
                            },
                            providerType = ProviderType.openAI,
                            credentialType = ProviderCredential.apiKey,
                            customBaseURL = baseURL.trim(),
                            appendV1Suffix = appendV1,
                        )
                        runCatching {
                            providerRepository.addInstance(instance)
                            if (apiKey.isNotBlank()) {
                                providerRepository.saveApiKey(instance.id, apiKey.trim())
                            }
                            providerRepository.triggerAsyncModelReconcile(instance.id, forceRefresh = true)
                        }.onFailure {
                            failed = true
                            onErrorChange(it.message ?: "保存失败")
                        }
                        onSavingChange(false)
                        if (!failed) onSaved()
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = "保存",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (canSave) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    )
                }
            }

            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = it,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            Spacer(Modifier.height(28.dp))
        }
}

@Composable
private fun PresetChip(name: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val fg = if (selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
    ) {
        Text(text = name, fontSize = 13.sp, color = fg, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun FieldDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp)
            .height(0.6.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    )
}

@Composable
private fun FieldBlock(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 9.dp, bottom = 9.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                visualTransformation = visualTransformation,
                keyboardOptions = KeyboardOptions(
                    keyboardType = keyboardType,
                    imeAction = imeAction,
                ),
                modifier = Modifier.weight(1f),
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
            if (trailing != null) {
                Spacer(Modifier.width(4.dp))
                trailing()
            }
        }
        Spacer(Modifier.height(3.dp))
    }
}
