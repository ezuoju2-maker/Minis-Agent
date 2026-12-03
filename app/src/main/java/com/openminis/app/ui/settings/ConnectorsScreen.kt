package com.openminis.app.ui.settings

import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.openminis.app.R
import com.openminis.app.cloudflare.CloudflareDeviceFlow
import com.openminis.app.data.repository.EnvVarRepository
import com.openminis.app.github.GitHubAuth
import com.openminis.app.github.GitHubDeviceFlow
import com.openminis.app.ui.icons.GitHubMark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val CF_TOKEN_KEY = "CLOUDFLARE_API_TOKEN"
private const val CF_ACCOUNT_KEY = "CLOUDFLARE_ACCOUNT_ID"

private data class CardState(
    val connected: Boolean = false,
    val label: String = "",
    val code: String = "",
    val busy: Boolean = false,
    val hint: String = "",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectorsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val githubAuth = remember { GitHubAuth(context) }
    val envRepo = remember { EnvVarRepository(context) }

    var gh by remember {
        val s = githubAuth.session()
        mutableStateOf(
            CardState(
                connected = s != null,
                label = s?.login?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: "",
            )
        )
    }
    var cf by remember {
        val token = envRepo.getValue(CF_TOKEN_KEY)
        val account = envRepo.getValue(CF_ACCOUNT_KEY)
        mutableStateOf(
            CardState(
                connected = !token.isNullOrBlank(),
                label = account?.takeIf { it.isNotBlank() } ?: "",
            )
        )
    }
    var ghAuthState by remember { mutableStateOf<GitHubDeviceFlow.Authorization?>(null) }
    var cfAuthState by remember { mutableStateOf<CloudflareDeviceFlow.Authorization?>(null) }
    var ghJob by remember { mutableStateOf<Job?>(null) }
    var cfJob by remember { mutableStateOf<Job?>(null) }
    var ghExpiresAt by remember { mutableStateOf(0L) }
    var cfExpiresAt by remember { mutableStateOf(0L) }

    fun openBrowser(url: String) {
        runCatching {
            CustomTabsIntent.Builder().build().launchUrl(context, url.toUri())
        }.onFailure {
            runCatching {
                context.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_VIEW, url.toUri())
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun present(auth: CloudflareDeviceFlow.Authorization, copy: Boolean) {
        if (copy) {
            clipboard.setText(AnnotatedString(auth.openUrl))
            cf = cf.copy(hint = "链接已复制")
        } else {
            openBrowser(auth.openUrl)
            cf = cf.copy(hint = "")
        }
    }

    fun presentGithub(auth: GitHubDeviceFlow.Authorization, copy: Boolean) {
        if (copy) {
            clipboard.setText(AnnotatedString(auth.openUrl))
            gh = gh.copy(hint = "链接已复制")
        } else {
            openBrowser(auth.openUrl)
            gh = gh.copy(hint = "")
        }
    }

    fun startGithub(copy: Boolean) {
        val existing = ghAuthState
        if (existing != null && System.currentTimeMillis() < ghExpiresAt) {
            presentGithub(existing, copy)
            return
        }
        if (gh.busy) return
        gh = gh.copy(busy = true, hint = "")
        scope.launch {
            try {
                val auth = GitHubDeviceFlow.start(GitHubDeviceFlow.DEFAULT_CLIENT_ID, GitHubDeviceFlow.MAX_SCOPE)
                ghAuthState = auth
                ghExpiresAt = System.currentTimeMillis() + auth.expiresInSeconds * 1000L
                gh = gh.copy(busy = false, code = auth.userCode)
                presentGithub(auth, copy)
                if (ghJob?.isActive != true) {
                    ghJob = launch {
                        try {
                            val done = GitHubDeviceFlow.await(GitHubDeviceFlow.DEFAULT_CLIENT_ID, auth)
                            val profile = withContext(Dispatchers.IO) { fetchGithubProfile(done.token) }
                            githubAuth.save(
                                token = done.token,
                                login = profile.first,
                                name = profile.second,
                                scopes = done.scopes,
                                kind = "oauth",
                            )
                            gh = CardState(connected = true, label = "@" + profile.first, code = "")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            gh = gh.copy(busy = false, hint = e.message ?: "授权失败")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                gh = gh.copy(busy = false, hint = e.message ?: "授权失败")
            }
        }
    }

    fun startCloudflare(copy: Boolean) {
        val existing = cfAuthState
        if (existing != null && System.currentTimeMillis() < cfExpiresAt) {
            present(existing, copy)
            return
        }
        if (cf.busy) return
        cf = cf.copy(busy = true, hint = "")
        scope.launch {
            try {
                val auth = CloudflareDeviceFlow.start()
                cfAuthState = auth
                cfExpiresAt = System.currentTimeMillis() + auth.expiresInSeconds * 1000L
                cf = cf.copy(busy = false, code = auth.userCode)
                present(auth, copy)
                if (cfJob?.isActive != true) {
                    cfJob = launch {
                        try {
                            val done = CloudflareDeviceFlow.await(auth)
                            val accounts = CloudflareDeviceFlow.accounts(done.token.accessToken)
                            val saved = if (accounts.size == 1) accounts.first().name else ""
                            val accountId = if (accounts.size == 1) accounts.first().id else ""
                            withContext(Dispatchers.IO) {
                                val exists = envRepo.entries.value.firstOrNull {
                                    it.key.equals(CF_TOKEN_KEY, ignoreCase = true)
                                }
                                if (exists != null) {
                                    envRepo.update(exists.id, CF_TOKEN_KEY, done.token.accessToken, "Cloudflare")
                                } else {
                                    envRepo.add(CF_TOKEN_KEY, done.token.accessToken, "Cloudflare")
                                }
                                if (accountId.isNotEmpty()) {
                                    val accExists = envRepo.entries.value.firstOrNull {
                                        it.key.equals(CF_ACCOUNT_KEY, ignoreCase = true)
                                    }
                                    if (accExists != null) {
                                        envRepo.update(accExists.id, CF_ACCOUNT_KEY, accountId, "Cloudflare")
                                    } else {
                                        envRepo.add(CF_ACCOUNT_KEY, accountId, "Cloudflare")
                                    }
                                }
                            }
                            cf = CardState(connected = true, label = saved, code = "")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            cf = cf.copy(busy = false, hint = e.message ?: "授权失败")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cf = cf.copy(busy = false, hint = e.message ?: "授权失败")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("连接器", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ConnectorCard(
                name = "GitHub",
                status = if (gh.connected) listOf("已连接", gh.label).filter { it.isNotBlank() }.joinToString(" · ") else "未连接",
                connected = gh.connected,
                code = gh.code,
                hint = gh.hint,
                busy = gh.busy,
                logo = { size ->
                    Icon(
                        imageVector = GitHubMark.Filled,
                        contentDescription = null,
                        modifier = Modifier.size(size),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                },
                onBrowser = { startGithub(false) },
                onCopy = { startGithub(true) },
            )
            ConnectorCard(
                name = "Cloudflare",
                status = if (cf.connected) listOf("已连接", cf.label).filter { it.isNotBlank() }.joinToString(" · ") else "未连接",
                connected = cf.connected,
                code = cf.code,
                hint = cf.hint,
                busy = cf.busy,
                logo = { size ->
                    androidx.compose.foundation.Image(
                        painter = painterResource(R.drawable.mlogo_cloudflare),
                        contentDescription = null,
                        modifier = Modifier.size(width = size * 1.5f, height = size),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    )
                },
                onBrowser = { startCloudflare(false) },
                onCopy = { startCloudflare(true) },
            )
        }
    }
}

@Composable
private fun ConnectorCard(
    name: String,
    status: String,
    connected: Boolean,
    code: String,
    hint: String,
    busy: Boolean,
    logo: @Composable (androidx.compose.ui.unit.Dp) -> Unit,
    onBrowser: () -> Unit,
    onCopy: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    logo(22.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = status,
                        fontSize = 11.sp,
                        color = if (connected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = onBrowser,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).height(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) {
                    Text(if (busy) "连接中" else "浏览器授权", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onCopy,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).height(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("复制链接", fontSize = 12.sp)
                }
            }
            if (code.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "验证码 $code",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = hint,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun fetchGithubProfile(token: String): Pair<String, String> {
    return runCatching {
        val response = com.openminis.app.network.NetworkUrlRequest.open(
            tag = com.openminis.app.network.NetworkHttp.DEFAULT_TAG,
            url = "https://api.github.com/user",
            method = "GET",
            headers = mapOf(
                "Accept" to "application/vnd.github+json",
                "Authorization" to "Bearer $token",
                "User-Agent" to "Minis-Agent",
            ),
            connectTimeoutMs = 20000,
            readTimeoutMs = 20000,
        )
        val text = runCatching { response.text() }.getOrNull().orEmpty()
        runCatching { response.close() }
        val json = JSONObject(text)
        val login = json.optString("login", "")
        val name = json.optString("name", "").ifEmpty { login }
        login to name
    }.getOrDefault("" to "")
}
