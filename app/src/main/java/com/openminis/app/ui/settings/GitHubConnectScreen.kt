package com.openminis.app.ui.settings

import androidx.browser.customtabs.CustomTabsIntent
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.openminis.app.github.GitHubApi
import com.openminis.app.github.GitHubAuth
import com.openminis.app.github.GitHubDeviceFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun GitHubConnectScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = remember { GitHubAuth(context) }

    var session by remember { mutableStateOf(auth.session()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var profileNote by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<GitHubDeviceFlow.Authorization?>(null) }
    var loginJob by remember { mutableStateOf<Job?>(null) }
    var fullScope by remember { mutableStateOf(false) }
    var showToken by remember { mutableStateOf(false) }
    var showClient by remember { mutableStateOf(false) }
    var manualToken by remember { mutableStateOf("") }
    var clientIdInput by remember {
        mutableStateOf(if (auth.usesDefaultClientId()) "" else auth.clientId())
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) session = auth.session()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun loadProfile(token: String, fallbackScopes: List<String>) {
        scope.launch {
            val reply = withContext(Dispatchers.IO) { GitHubApi(token).request("GET", "/user") }
            val json = runCatching { org.json.JSONObject(reply.body) }.getOrNull()
            val login = json?.optString("login", "").orEmpty()
            val name = json?.optString("name", "").orEmpty()
            if (reply.ok && login.isNotEmpty()) {
                auth.save(token, login, name, fallbackScopes, "oauth")
                session = auth.session()
                profileNote = null
            } else {
                profileNote = "已连上，但账号资料没取到（HTTP ${reply.code}），不影响使用"
            }
        }
    }

    fun acceptGrant(token: String, scopes: List<String>) {
        auth.save(token = token, login = "", name = "", scopes = scopes, kind = "oauth")
        session = auth.session()
        error = null
        loadProfile(token, scopes)
    }

    SettingsScaffold(title = "GitHub", onBack = onBack) {
        AccountCard(session = session, note = profileNote)

        error?.let {
            Spacer(Modifier.height(10.dp))
            ErrorStrip(it)
        }

        val current = pending
        if (current != null) {
            Spacer(Modifier.height(10.dp))
            DeviceCodeCard(
                authorization = current,
                onOpen = {
                    runCatching {
                        CustomTabsIntent.Builder().setShowTitle(true).build()
                            .launchUrl(context, current.openUrl.toUri())
                    }
                },
                onCancel = {
                    loginJob?.cancel()
                    loginJob = null
                    pending = null
                    busy = false
                },
            )
        }

        Spacer(Modifier.height(18.dp))
        ScopeRow(full = fullScope, onChange = { fullScope = it })
        Spacer(Modifier.height(10.dp))
        PrimaryButton(
            text = if (busy && current == null) "正在申请验证码…" else "用浏览器授权",
            enabled = !busy,
            busy = busy && current == null,
            onClick = {
                error = null
                profileNote = null
                busy = true
                loginJob = scope.launch {
                    try {
                        val requested = if (fullScope) GitHubDeviceFlow.MAX_SCOPE else GitHubDeviceFlow.STANDARD_SCOPE
                        val start = GitHubDeviceFlow.start(auth.clientId(), requested)
                        pending = start
                        val done = GitHubDeviceFlow.await(auth.clientId(), start)
                        pending = null
                        acceptGrant(done.token, done.scopes)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        pending = null
                        error = e.message ?: e.javaClass.simpleName
                    } finally {
                        busy = false
                    }
                }
            },
        )

        Spacer(Modifier.height(20.dp))
        DisclosureRow(text = "改用个人访问令牌", open = showToken) { showToken = !showToken }
        if (showToken) {
            Spacer(Modifier.height(8.dp))
            Panel {
                OutlinedTextField(
                    value = manualToken,
                    onValueChange = { manualToken = it },
                    label = { Text("令牌") },
                    placeholder = { Text("ghp_… / github_pat_…", fontSize = 12.sp) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    text = "验证并保存",
                    enabled = !busy && manualToken.isNotBlank(),
                    onClick = {
                        val token = manualToken.trim()
                        scope.launch {
                            busy = true
                            error = null
                            val reply = withContext(Dispatchers.IO) { GitHubApi(token).request("GET", "/user") }
                            if (!reply.ok) {
                                error = "GitHub 没有接受这个令牌（HTTP ${reply.code}）"
                            } else {
                                val json = runCatching { org.json.JSONObject(reply.body) }.getOrNull()
                                val login = json?.optString("login", "").orEmpty()
                                val name = json?.optString("name", "").orEmpty()
                                val scopes = reply.scopes.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                                val kind = if (token.startsWith("github_pat_")) "fine-grained" else "classic"
                                auth.save(token, login, name, scopes, kind)
                                session = auth.session()
                                manualToken = ""
                                showToken = false
                                profileNote = null
                            }
                            busy = false
                        }
                    },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "经典令牌勾选 repo 与 workflow 就够用",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        DisclosureRow(text = "OAuth 客户端 ID", open = showClient) { showClient = !showClient }
        if (showClient) {
            Spacer(Modifier.height(8.dp))
            Panel {
                OutlinedTextField(
                    value = clientIdInput,
                    onValueChange = {
                        clientIdInput = it
                        auth.saveClientId(it)
                    },
                    label = { Text("客户端 ID") },
                    placeholder = { Text("留空用内置公开 ID", fontSize = 12.sp) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (session != null) {
            Spacer(Modifier.height(24.dp))
            Text(
                "断开连接",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        loginJob?.cancel()
                        auth.disconnect()
                        session = null
                        pending = null
                        profileNote = null
                        error = null
                    }
                    .padding(vertical = 12.dp),
            )
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun Panel(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(14.dp),
        content = content,
    )
}

@Composable
private fun AccountCard(session: GitHubAuth.Session?, note: String?) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
    ) {
        val tint = if (session != null) Color(0xFF34C759) else MaterialTheme.colorScheme.onSurfaceVariant
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = session?.login?.trim()?.take(1)?.uppercase()?.ifEmpty { "GH" } ?: "GH",
                    fontSize = if (session != null) 16.sp else 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tint,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (session != null) "@${session.login.ifBlank { "github" }}" else "未连接",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        session == null -> "授权一次，能力由令牌权限决定"
                        session.name.isNotBlank() -> session.name
                        else -> "已连接 GitHub"
                    },
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (session != null) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = Color(0xFF34C759),
                )
            }
        }

        if (session != null) {
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InfoChip(
                    when (session.kind) {
                        "fine-grained" -> "细粒度令牌"
                        "classic" -> "经典令牌"
                        else -> "OAuth"
                    },
                )
                InfoChip(
                    when {
                        session.scopes.isEmpty() -> "未报告权限"
                        session.scopes.size <= 2 -> session.scopes.joinToString(" · ")
                        else -> session.scopes.take(2).joinToString(" · ") + " +${session.scopes.size - 2}"
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "连接于 " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(session.savedAt)),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            )
        }

        note?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, fontSize = 11.sp, color = Color(0xFFF59E0B))
        }
    }
}

@Composable
private fun InfoChip(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(text, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun ScopeRow(full: Boolean, onChange: (Boolean) -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable { onChange(!full) }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (full) "全部权限" else "常用权限",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (full) "含 admin:org、delete_repo、packages 等" else "repo · workflow · user · gist · 通知",
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(if (full) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text(
                if (full) "全部" else "常用",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (full) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PrimaryButton(
    text: String,
    enabled: Boolean,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(50))
            .background(if (enabled) accent else accent.copy(alpha = 0.35f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
private fun DisclosureRow(text: String, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 18.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Text(if (open) "收起" else "展开", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ErrorStrip(message: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.08f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(message, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun DeviceCodeCard(
    authorization: GitHubDeviceFlow.Authorization,
    onOpen: () -> Unit,
    onCancel: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copiedCode by remember { mutableStateOf(false) }
    var copiedLink by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
    ) {
        Text("在浏览器里输入这个验证码", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable {
                    clipboard.setText(AnnotatedString(authorization.userCode))
                    copiedCode = true
                }
                .padding(vertical = 13.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                authorization.userCode,
                fontSize = 23.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(10.dp))
            Icon(
                if (copiedCode) Icons.Default.CheckCircle else Icons.Default.ContentCopy,
                contentDescription = "复制验证码",
                modifier = Modifier.size(15.dp),
                tint = if (copiedCode) Color(0xFF34C759) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallAction(
                icon = Icons.Default.OpenInBrowser,
                text = "打开 GitHub",
                filled = true,
                onClick = onOpen,
                modifier = Modifier.weight(1f),
            )
            SmallAction(
                icon = if (copiedLink) Icons.Default.CheckCircle else Icons.Default.ContentCopy,
                text = "复制链接",
                filled = false,
                onClick = {
                    clipboard.setText(AnnotatedString(authorization.openUrl))
                    copiedLink = true
                },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                "已授权？等 GitHub 回执…",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                "取消",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun SmallAction(
    icon: ImageVector,
    text: String,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) accent.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = if (filled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (filled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
