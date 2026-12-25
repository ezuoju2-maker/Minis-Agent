package com.openminis.app.ui.settings

import android.content.Context
import android.view.Gravity
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.data.model.ProviderCredential
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType
import com.openminis.app.data.repository.ProviderRepository
import java.util.UUID

/**
 * 添加服务商 · 只要三件事：标签、接口地址、密钥。
 *
 * 标签会根据接口地址自动填（例如 https://api.deepseek.com → DeepSeek），
 * 用户改过之后就不再被覆盖；保存成功、校验失败都有提示。
 */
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
            saving = saving,
            error = error,
            onSavingChange = { saving = it },
            onErrorChange = { error = it },
            inset = 16.dp,
            onSaved = onSaved,
        )
    }
}

/** 嵌在服务商页「API key」标签页里的同一张表单（外层已带边距，故 inset 传 0）。 */
@Composable
fun QuickAddProviderForm(
    providerRepository: ProviderRepository,
    onSaved: () -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var baseURL by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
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
        saving = saving,
        error = error,
        onSavingChange = { saving = it },
        onErrorChange = { error = it },
        inset = 0.dp,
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
    saving: Boolean,
    error: String?,
    onSavingChange: (Boolean) -> Unit,
    onErrorChange: (String?) -> Unit,
    inset: Dp,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    var keyVisible by remember { mutableStateOf(false) }
    // 上一次自动填出来的标签，用来判断用户是否自己改过
    var autoLabel by remember { mutableStateOf<String?>(null) }

    val canSave = baseURL.isNotBlank() && apiKey.isNotBlank() && !saving

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = inset),
    ) {
        Spacer(Modifier.height(6.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            FieldBlock(
                label = "标签",
                value = label,
                onValueChange = {
                    autoLabel = null
                    onLabelChange(it)
                    onErrorChange(null)
                },
                placeholder = "填好接口地址会自动填",
                imeAction = ImeAction.Next,
            )
            FieldDivider()
            FieldBlock(
                label = "接口地址",
                value = baseURL,
                onValueChange = { text ->
                    onBaseURLChange(text)
                    onErrorChange(null)
                    val guess = labelFromUrl(text)
                    if (guess != null && (label.isBlank() || label == autoLabel)) {
                        autoLabel = guess
                        onLabelChange(guess)
                    }
                },
                placeholder = "https://api.example.com",
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            )
            FieldDivider()
            FieldBlock(
                label = "密钥",
                value = apiKey,
                onValueChange = {
                    onApiKeyChange(it)
                    onErrorChange(null)
                },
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
        }

        Spacer(Modifier.height(18.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    if (canSave) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                .clickable(enabled = canSave && !saving) {
                    val url = baseURL.trim()
                    val key = apiKey.trim()
                    val invalid = when {
                        url.isBlank() -> "请填写接口地址"
                        !url.startsWith("http://") && !url.startsWith("https://") ->
                            "接口地址要以 http:// 或 https:// 开头"
                        !url.substringAfter("://").contains(".") -> "接口地址看起来不对，检查一下域名"
                        key.isBlank() -> "请填写密钥"
                        else -> null
                    }
                    if (invalid != null) {
                        onErrorChange(invalid)
                        showToast(context, invalid)
                        return@clickable
                    }
                    onSavingChange(true)
                    onErrorChange(null)
                    val name = label.trim().ifBlank { labelFromUrl(url) ?: hostOf(url) }
                    val instance = ProviderInstance(
                        id = UUID.randomUUID().toString(),
                        label = name,
                        providerType = ProviderType.openAI,
                        credentialType = ProviderCredential.apiKey,
                        customBaseURL = url,
                        // 只填了域名时自动补 /v1；已经写了路径就按原样用
                        appendV1Suffix = pathOf(url).isBlank(),
                    )
                    val failure = runCatching {
                        providerRepository.addInstance(instance)
                        providerRepository.saveApiKey(instance.id, key)
                        providerRepository.triggerAsyncModelReconcile(instance.id, forceRefresh = true)
                    }.exceptionOrNull()
                    onSavingChange(false)
                    if (failure != null) {
                        val message = failure.message?.takeIf { it.isNotBlank() } ?: "保存失败，请稍后重试"
                        onErrorChange(message)
                        showToast(context, message, long = true)
                    } else {
                        showToast(context, "已保存「$name」")
                        onSaved()
                    }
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

// ---------------------------------------------------------------------------
// 地址 → 标签
// ---------------------------------------------------------------------------

private val hostAliases = listOf(
    "deepseek" to "DeepSeek",
    "dashscope" to "通义千问",
    "aliyuncs" to "通义千问",
    "moonshot" to "Kimi",
    "bigmodel" to "智谱 GLM",
    "minimax" to "MiniMax",
    "volces" to "豆包",
    "volcengine" to "火山引擎",
    "googleapis" to "Gemini",
    "generativelanguage" to "Gemini",
    "siliconflow" to "硅基流动",
    "openrouter" to "OpenRouter",
    "qianfan" to "百度千帆",
    "openai" to "OpenAI",
    "anthropic" to "Claude",
    "x.ai" to "Grok",
)

internal fun hostOf(url: String): String {
    return url.trim()
        .removePrefix("https://")
        .removePrefix("http://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore(':')
        .ifBlank { "自定义服务商" }
}

internal fun pathOf(url: String): String =
    url.trim().removePrefix("https://").removePrefix("http://").substringAfter('/', "")

/** 从接口地址猜一个标签：先用已知平台别名，再用域名主干，例如 api.foo.com → Foo。 */
internal fun labelFromUrl(url: String): String? {
    val host = hostOf(url).lowercase()
    if (host.isBlank() || !host.contains('.')) return null
    hostAliases.firstOrNull { host.contains(it.first) }?.let { return it.second }
    ModelBrands.providerBrand(host)?.let { return it.displayName }
    val core = host.substringBeforeLast('.')
        .split('.')
        .lastOrNull { it.isNotBlank() && it != "api" && it != "www" && it != "v1" }
        ?: return null
    return core.replace('-', ' ').replace('_', ' ')
        .split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
}

/** 居中的轻提示，保存成功或校验失败都会弹一下。 */
private fun showToast(context: Context, text: String, long: Boolean = false) {
    Toast.makeText(context, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).apply {
        setGravity(Gravity.CENTER, 0, 0)
    }.show()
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
