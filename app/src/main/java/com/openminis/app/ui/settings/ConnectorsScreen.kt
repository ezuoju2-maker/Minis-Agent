package com.openminis.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.openminis.app.R
import com.openminis.app.cloudflare.CloudflareAccounts
import com.openminis.app.cloudflare.CloudflareDeviceFlow
import com.openminis.app.github.GitHubAccounts
import com.openminis.app.github.GitHubDeviceFlow
import com.openminis.app.ui.icons.GitHubMark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private enum class Platform { GITHUB, CLOUDFLARE }

private data class FlowState(
    val code: String = "",
    val hint: String = "",
    val busy: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectorsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val ghStore = remember { GitHubAccounts(context) }
    val cfStore = remember { CloudflareAccounts(context) }

    var open by remember { mutableStateOf<Platform?>(null) }
    var ghList by remember { mutableStateOf(ghStore.list()) }
    var cfList by remember { mutableStateOf(cfStore.list()) }
    var ghActive by remember { mutableStateOf(ghStore.activeLogin()) }
    var cfActive by remember { mutableStateOf(cfStore.activeSlot()) }
    var ghFlow by remember { mutableStateOf(FlowState()) }
    var cfFlow by remember { mutableStateOf(FlowState()) }
    var ghAuth by remember { mutableStateOf<GitHubDeviceFlow.Authorization?>(null) }
    var cfAuth by remember { mutableStateOf<CloudflareDeviceFlow.Authorization?>(null) }
    var ghJob by remember { mutableStateOf<Job?>(null) }
    var cfJob by remember { mutableStateOf<Job?>(null) }
    var ghExpires by remember { mutableStateOf(0L) }
    var cfExpires by remember { mutableStateOf(0L) }
    var cfState by remember { mutableStateOf<CloudflareDeviceFlow.State?>(null) }

    // Silent renewal: an access token that expired an hour after connecting would
    // look like a broken account, so renew before the user can ever hit that.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching { com.openminis.app.cloudflare.CloudflareTokenKeeper.refreshExpiring(context) }
        }
        cfList = cfStore.list()
        cfActive = cfStore.activeSlot()
        // "connected" has to mean the token still works, not that a row exists in prefs.
        val active = cfList.firstOrNull { it.slot == cfActive } ?: cfList.firstOrNull()
        cfState = if (active == null) null else withContext(Dispatchers.IO) {
            CloudflareDeviceFlow.probe(active.token)
        }
    }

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

    fun startGithub(copy: Boolean) {
        val cached = ghAuth
        if (cached != null && System.currentTimeMillis() < ghExpires) {
            if (copy) {
                clipboard.setText(AnnotatedString(cached.openUrl))
                ghFlow = ghFlow.copy(hint = "链接已复制")
            } else {
                openBrowser(cached.openUrl)
                ghFlow = ghFlow.copy(hint = "")
            }
            return
        }
        if (ghFlow.busy) return
        ghFlow = FlowState(busy = true)
        scope.launch {
            try {
                val auth = GitHubDeviceFlow.start(GitHubDeviceFlow.DEFAULT_CLIENT_ID, GitHubDeviceFlow.MAX_SCOPE)
                ghAuth = auth
                ghExpires = System.currentTimeMillis() + auth.expiresInSeconds * 1000L
                ghFlow = FlowState(code = auth.userCode)
                if (copy) {
                    clipboard.setText(AnnotatedString(auth.openUrl))
                    ghFlow = ghFlow.copy(hint = "链接已复制")
                } else {
                    openBrowser(auth.openUrl)
                }
                if (ghJob?.isActive != true) {
                    ghJob = launch {
                        try {
                            val done = GitHubDeviceFlow.await(GitHubDeviceFlow.DEFAULT_CLIENT_ID, auth)
                            val profile = withContext(Dispatchers.IO) { fetchGithubProfile(done.token) }
                            ghStore.add(profile.first, profile.second, done.token, done.scopes)
                            ghList = ghStore.list()
                            ghActive = ghStore.activeLogin()
                            ghFlow = FlowState()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            ghFlow = ghFlow.copy(busy = false, hint = e.message ?: "授权失败")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ghFlow = FlowState(hint = e.message ?: "授权失败")
            }
        }
    }

    fun startCloudflare(copy: Boolean) {
        val cached = cfAuth
        if (cached != null && System.currentTimeMillis() < cfExpires) {
            if (copy) {
                clipboard.setText(AnnotatedString(cached.openUrl))
                cfFlow = cfFlow.copy(hint = "链接已复制")
            } else {
                openBrowser(cached.openUrl)
                cfFlow = cfFlow.copy(hint = "")
            }
            return
        }
        if (cfFlow.busy) return
        cfFlow = FlowState(busy = true)
        scope.launch {
            try {
                val auth = CloudflareDeviceFlow.start()
                cfAuth = auth
                cfExpires = System.currentTimeMillis() + auth.expiresInSeconds * 1000L
                cfFlow = FlowState(code = auth.userCode)
                if (copy) {
                    clipboard.setText(AnnotatedString(auth.openUrl))
                    cfFlow = cfFlow.copy(hint = "链接已复制")
                } else {
                    openBrowser(auth.openUrl)
                }
                if (cfJob?.isActive != true) {
                    cfJob = launch {
                        try {
                            var hinted = false
                            val done = CloudflareDeviceFlow.await(auth) { poll ->
                                if (!hinted && poll is CloudflareDeviceFlow.PollResult.Pending &&
                                    cfFlow.code.isNotBlank()
                                ) {
                                    hinted = true
                                    scope.launch { cfFlow = cfFlow.copy(hint = "等待浏览器里点确认…") }
                                }
                            }
                            val token = done.token
                            val accounts = CloudflareDeviceFlow.accounts(token.accessToken)
                            val first = accounts.firstOrNull()
                            val name = first?.name
                                ?: CloudflareDeviceFlow.email(token.accessToken).ifEmpty { "Cloudflare" }
                            val accountId = first?.id ?: ""
                            withContext(Dispatchers.IO) {
                                cfStore.add(
                                    name = name,
                                    token = token.accessToken,
                                    accountId = accountId,
                                    refreshToken = token.refreshToken,
                                    expiresAt = token.expiresAt,
                                )
                            }
                            cfList = cfStore.list()
                            cfActive = cfStore.activeSlot()
                            cfState = withContext(Dispatchers.IO) { CloudflareDeviceFlow.probe(token.accessToken) }
                            cfFlow = if (accountId.isEmpty()) {
                                FlowState(hint = "已授权，但没读到任何账户（该账号可能还没开通 Workers）")
                            } else {
                                FlowState()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            cfFlow = cfFlow.copy(busy = false, hint = e.message ?: "授权失败")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cfFlow = FlowState(hint = e.message ?: "授权失败")
            }
        }
    }

    val cfStatus: String = when (val st = cfState) {
        null -> ""
        is CloudflareDeviceFlow.State.Ok -> {
            val who = st.email.ifEmpty { st.accounts.firstOrNull()?.name.orEmpty() }
            "已连接 · 凭据有效" + (if (who.isNotEmpty()) " · $who" else "") +
                " · ${st.accounts.size} 个账户"
        }
        is CloudflareDeviceFlow.State.NoAccount ->
            "已连接，但该授权看不到任何 Cloudflare 账户（可能还没开通 Workers）"
        is CloudflareDeviceFlow.State.Rejected -> "凭据不可用：${st.detail}"
        is CloudflareDeviceFlow.State.Unreachable -> "网络不可达：${st.detail}"
    }
    val cfOk = cfState?.usable == true
    val cfReauth = cfList.firstOrNull { cfStore.needsReauth(it.slot) }

    BackHandler(enabled = open != null) { open = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (open) {
                            Platform.GITHUB -> "GitHub"
                            Platform.CLOUDFLARE -> "Cloudflare"
                            null -> "连接器"
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { if (open != null) open = null else onBack() }) {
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
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (open) {
                null -> {
                    PlatformCard(
                        name = "GitHub",
                        summary = if (ghList.isEmpty()) "未连接"
                        else "${ghList.size} 个账号 · ${ghActive.ifEmpty { ghList.first().login }}",
                        count = ghList.size,
                        logo = { size ->
                            Icon(
                                imageVector = GitHubMark.Filled,
                                contentDescription = null,
                                modifier = Modifier.size(size),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        onClick = { open = Platform.GITHUB },
                    )
                    PlatformCard(
                        name = "Cloudflare",
                        summary = if (cfList.isEmpty()) "未连接"
                        else if (cfState is CloudflareDeviceFlow.State.Rejected) "需重新授权"
                        else if (cfReauth != null) "需重新授权 · ${cfReauth.name}"
                        else "${cfList.size} 个账号 · ${cfList.firstOrNull { it.slot == cfActive }?.name ?: cfList.first().name}",
                        count = cfList.size,
                        logo = { size ->
                            androidx.compose.foundation.Image(
                                painter = painterResource(R.drawable.mlogo_cloudflare),
                                contentDescription = null,
                                modifier = Modifier.size(width = size * 1.5f, height = size),
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            )
                        },
                        onClick = { open = Platform.CLOUDFLARE },
                    )
                }
                Platform.GITHUB -> {
                    DetailHeader(
                        name = "GitHub",
                        count = ghList.size,
                        logo = { size ->
                            Icon(
                                imageVector = GitHubMark.Filled,
                                contentDescription = null,
                                modifier = Modifier.size(size),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        },
                    )
                    AccountSection(
                        empty = "还没有账号",
                        rows = ghList.map { a ->
                            AccountRow(
                                title = a.login,
                                subtitle = if (a.name.isNotBlank() && a.name != a.login) a.name else "",
                                active = a.login == ghActive,
                            )
                        },
                        onActivate = { index ->
                            ghStore.setActive(ghList[index].login)
                            ghList = ghStore.list()
                            ghActive = ghStore.activeLogin()
                        },
                        onDelete = { index ->
                            ghStore.remove(ghList[index].login)
                            ghList = ghStore.list()
                            ghActive = ghStore.activeLogin()
                        },
                    )
                    AddAccountBlock(
                        flow = ghFlow,
                        onBrowser = { startGithub(false) },
                        onCopy = { startGithub(true) },
                    )
                }
                Platform.CLOUDFLARE -> {
                    DetailHeader(
                        name = "Cloudflare",
                        count = cfList.size,
                        logo = { size ->
                            androidx.compose.foundation.Image(
                                painter = painterResource(R.drawable.mlogo_cloudflare),
                                contentDescription = null,
                                modifier = Modifier.size(width = size * 1.5f, height = size),
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            )
                        },
                    )
                    if (cfStatus.isNotEmpty()) {
                        Text(
                            text = cfStatus + if (cfReauth != null) " · 请重新授权：${cfReauth.name}" else "",
                            fontSize = 11.sp,
                            color = if (cfOk && cfReauth == null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error,
                        )
                    }
                    AccountSection(
                        empty = "还没有账号",
                        rows = cfList.map { a ->
                            AccountRow(
                                title = a.name,
                                subtitle = a.accountId,
                                active = a.slot == cfActive,
                            )
                        },
                        onActivate = { index ->
                            cfStore.setActive(cfList[index].slot)
                            cfList = cfStore.list()
                            cfActive = cfStore.activeSlot()
                            scope.launch {
                                cfState = withContext(Dispatchers.IO) {
                                    CloudflareDeviceFlow.probe(cfStore.list().firstOrNull { it.slot == cfActive }?.token.orEmpty())
                                }
                            }
                        },
                        onDelete = { index ->
                            cfStore.remove(cfList[index].slot)
                            cfList = cfStore.list()
                            cfActive = cfStore.activeSlot()
                        },
                    )
                    AddAccountBlock(
                        flow = cfFlow,
                        onBrowser = { startCloudflare(false) },
                        onCopy = { startCloudflare(true) },
                    )
                }
            }
        }
    }
}

private data class AccountRow(val title: String, val subtitle: String, val active: Boolean)

@Composable
private fun PlatformCard(
    name: String,
    summary: String,
    count: Int,
    logo: @Composable (Dp) -> Unit,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                logo(22.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = summary,
                    fontSize = 11.sp,
                    color = if (count > 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
        }
    }
}

@Composable
private fun DetailHeader(name: String, count: Int, logo: @Composable (Dp) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) {
            logo(24.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = if (count == 0) "未连接" else "$count 个账号",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AccountSection(
    empty: String,
    rows: List<AccountRow>,
    onActivate: (Int) -> Unit,
    onDelete: (Int) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        if (rows.isEmpty()) {
            Text(
                text = empty,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 18.dp),
            )
        } else {
            Column {
                rows.forEachIndexed { index, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onActivate(index) }
                            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = row.title,
                                fontSize = 14.sp,
                                fontWeight = if (row.active) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (row.subtitle.isNotBlank()) {
                                Text(
                                    text = row.subtitle,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (row.active) {
                            Text(
                                text = "当前",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                        }
                        IconButton(onClick = { onDelete(index) }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = "删除",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (index < rows.size - 1) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp)
                                .height(0.5.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddAccountBlock(
    flow: FlowState,
    onBrowser: () -> Unit,
    onCopy: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        FilledTonalButton(
            onClick = onBrowser,
            enabled = !flow.busy,
            modifier = Modifier.weight(1f).height(40.dp),
            shape = RoundedCornerShape(11.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        ) {
            Text(if (flow.busy) "连接中" else "浏览器授权", fontSize = 13.sp)
        }
        OutlinedButton(
            onClick = onCopy,
            enabled = !flow.busy,
            modifier = Modifier.weight(1f).height(40.dp),
            shape = RoundedCornerShape(11.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        ) {
            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.common_copy_link), fontSize = 13.sp)
        }
    }
    if (flow.code.isNotBlank()) {
        Text(
            text = "验证码 ${flow.code}",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (flow.hint.isNotBlank()) {
        Text(
            text = flow.hint,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.error,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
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
