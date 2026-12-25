package com.openminis.app.ui.settings

import com.openminis.app.R

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.auth.BuiltInAccount
import com.openminis.app.auth.BuiltInAccountStore
import com.openminis.app.auth.BuiltInCheckin
import com.openminis.app.auth.BuiltInModel
import com.openminis.app.auth.BuiltInRegion
import com.openminis.app.auth.CheckinWeek
import com.openminis.app.auth.CheckinWeekDay
import com.openminis.app.data.model.ProviderCredential
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType
import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.repository.ProviderRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val AccentGreen = Color(0xFF2E9E5B)
private val AccentAmber = Color(0xFFE8A33D)
private val AccentRed = Color(0xFFD2453C)

@Composable
fun BuiltInAccountScreen(
    platform: String,
    providerRepository: ProviderRepository,
    onBack: () -> Unit,
) {
    val spec = builtInPlatforms.firstOrNull { it.id == platform }
    val platformName = spec?.name ?: platform
    val api = remember(platform) { BuiltInAccountStore.api(platform) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val instanceId = if (platform == "workbuddy") "workbuddy-builtin" else "builtin-$platform"
    val providerType: ProviderType = when (platform) {
        "qoder" -> ProviderType.qoder
        "minimax" -> ProviderType.minimaxCode
        "workbuddy" -> ProviderType.workBuddy
        "deepai" -> ProviderType.deepAi
        else -> spec?.providerType ?: ProviderType.unsupported
    }
    if (platform == "workbuddy") {
        com.openminis.app.auth.WorkBuddyPlatformApi.bind(context)
    }
    if (platform == "deepai") {
        com.openminis.app.auth.DeepAiCodeApi.bind(context)
    }
    val regions = remember(platform) { BuiltInAccountStore.regions(platform) }

    var region by remember(platform) { mutableStateOf(BuiltInAccountStore.activeRegion(context, platform)) }
    var account by remember(platform) { mutableStateOf(BuiltInAccountStore.load(context, platform, region)) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var models by remember { mutableStateOf<List<BuiltInModel>>(emptyList()) }
    var modelsError by remember { mutableStateOf<String?>(null) }
    var quotaRows by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var loadedOnce by remember { mutableStateOf(false) }
    var loadedAt by remember { mutableStateOf<Long?>(null) }
    var userCode by remember { mutableStateOf<String?>(null) }
    var checkin by remember { mutableStateOf<BuiltInCheckin?>(null) }
    var checkinBusy by remember { mutableStateOf(false) }

    val supportsCheckin = api?.supportsCheckin == true

    suspend fun reload() {
        val acc = account ?: return
        val a = api ?: return
        busy = true
        error = null
        try {
            val result = a.fetchModels(acc)
            models = result.models
            modelsError = result.error
            // 拉到官方目录就顺手把服务商实例的模型条目换成同一份，
            // 避免「账号页是新列表、选模型时还是旧缓存」这种不一致。
            if (result.models.isNotEmpty() && providerType != ProviderType.unsupported) {
                runCatching {
                    providerRepository.replaceEntries(
                        instanceId,
                        result.models.map { m ->
                            LLMModel(
                                id = m.id,
                                displayName = m.name,
                                provider = platformName,
                                contextWindow = m.contextWindow,
                                maxOutputTokens = m.maxOutputTokens,
                                limitsReportedByEndpoint = m.contextWindow != null,
                                supportsReasoning = m.reasoning,
                                inputModalities = if (m.vision) listOf("text", "image") else listOf("text"),
                                outputModalities = listOf("text"),
                                priceFactor = m.priceFactor,
                                reasoningEffortValues = m.reasoningLevels.ifEmpty { null },
                            )
                        },
                        autoExposeWhenUnset = true,
                    )
                }
            }
            quotaRows = runCatching { a.fetchQuota(acc) }.getOrDefault(emptyList())
            if (supportsCheckin) checkin = runCatching { a.fetchCheckin(acc) }.getOrNull()
            runCatching {
                com.openminis.app.auth.BuiltInSnapshotStore.save(
                    context, platform, result.models.size, quotaRows, checkin,
                )
            }
            loadedAt = System.currentTimeMillis()
            loadedOnce = true
        } catch (e: Exception) {
            error = e.message ?: "同步失败"
        } finally {
            busy = false
        }
    }

    fun ensureProviderInstance(accessToken: String): Boolean {
        if (providerType == ProviderType.unsupported) return false
        val existing = providerRepository.instance(instanceId)
        val changed: Boolean
        if (existing == null) {
            providerRepository.addInstance(
                ProviderInstance(
                    id = instanceId,
                    label = platformName,
                    providerType = providerType,
                    credentialType = ProviderCredential.oauth,
                )
            )
            changed = true
        } else if (existing.providerType != providerType || !existing.isEnabled) {
            providerRepository.updateInstance(existing.copy(providerType = providerType, isEnabled = true))
            changed = true
        } else {
            changed = false
        }
        providerRepository.saveApiKey(instanceId, accessToken)
        return changed
    }

    fun importLegacyWorkBuddy() {
        if (platform != "workbuddy") return
        if (BuiltInAccountStore.load(context, platform, region) != null) return
        val legacy = runCatching {
            com.openminis.app.auth.WorkBuddyOAuthManager.loadAccount(context, "workbuddy-builtin")
        }.getOrNull() ?: return
        BuiltInAccountStore.save(
            context,
            BuiltInAccount(
                platform = "workbuddy",
                accessToken = legacy.accessToken,
                refreshToken = legacy.refreshToken,
                uid = legacy.uid,
                nickname = legacy.nickname,
                region = if (legacy.region == "international") "international" else "domestic",
                extra = mapOf(
                    "backend" to legacy.backend,
                    "domain" to legacy.domain,
                    "enterprise_id" to legacy.enterpriseId,
                    "conversation_id" to legacy.conversationId,
                ),
            ),
        )
    }

    LaunchedEffect(platform, region) {
        importLegacyWorkBuddy()
        val acc0 = BuiltInAccountStore.load(context, platform, region)
        account = acc0
        models = emptyList()
        quotaRows = emptyList()
        modelsError = null
        checkin = null
        loadedOnce = false
        loadedAt = null
        error = null
        status = null
        userCode = null
        if (acc0 != null) {
            val repaired = ensureProviderInstance(acc0.accessToken)
            reload()
            if (repaired) providerRepository.triggerAsyncModelReconcile(instanceId, forceRefresh = true)
        }
    }

    fun switchRegion(next: String) {
        if (next == region || busy) return
        BuiltInAccountStore.setActiveRegion(context, platform, next)
        region = next
    }

    fun startLogin() {
        val a = api ?: return
        if (busy) return
        busy = true
        error = null
        status = null
        userCode = null
        scope.launch {
            try {
                val start = a.beginLogin(region)
                userCode = start.userCode
                status = if (start.userCode != null) "请在浏览器里输入下方验证码" else "请在浏览器里完成授权"
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(start.authUrl))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }

                val deadline = System.currentTimeMillis() + 5 * 60 * 1000L
                var intervalMs = 3000L
                var acc: BuiltInAccount? = null
                var pollError: String? = null
                while (System.currentTimeMillis() < deadline) {
                    delay(intervalMs)
                    acc = try {
                        a.pollLogin(start.session)
                    } catch (e: Exception) {
                        pollError = e.message ?: "轮询异常"
                        null
                    }
                    if (acc != null) break
                    if (pollError != null) break
                    intervalMs = (intervalMs + 1000L).coerceAtMost(6000L)
                }
                if (pollError != null) {
                    error = "授权没有完成：$pollError"
                    status = null
                    return@launch
                }
                if (acc == null) {
                    error = "等了 5 分钟仍未收到授权结果，请重新登录"
                    status = null
                    return@launch
                }
                BuiltInAccountStore.save(context, acc)
                account = acc
                ensureProviderInstance(acc.accessToken)
                providerRepository.triggerAsyncModelReconcile(instanceId, forceRefresh = true)
                status = "登录成功，正在读取数据"
                userCode = null
                reload()
                status = null
            } catch (e: Exception) {
                error = e.message ?: "登录失败"
                status = null
            } finally {
                busy = false
            }
        }
    }

    fun refresh() {
        if (busy) return
        scope.launch { runCatching { reload() }.onFailure { error = it.message } }
    }

    fun doCheckin() {
        val a = api ?: return
        val acc = account ?: return
        if (busy || checkinBusy) return
        scope.launch {
            checkinBusy = true
            runCatching { a.claimCheckin(acc) }
                .onSuccess { r ->
                    checkin = r
                    quotaRows = runCatching { a.fetchQuota(acc) }.getOrDefault(quotaRows)
                    loadedAt = System.currentTimeMillis()
                    runCatching {
                        com.openminis.app.auth.BuiltInSnapshotStore.save(
                            context, platform, models.size, quotaRows, r,
                        )
                    }
                    if (r.error != null) error = r.error else status = r.message
                }
                .onFailure { error = it.message ?: "签到失败" }
            checkinBusy = false
        }
    }

    fun signOut() {
        BuiltInAccountStore.clear(context, platform, region)
        runCatching { com.openminis.app.auth.BuiltInSnapshotStore.clear(context, platform) }
        // WorkBuddy 的令牌还存在 WorkBuddyOAuthManager 里，不清掉下次进列表会被自动补回「已登录」
        if (platform == "workbuddy") {
            runCatching {
                com.openminis.app.auth.WorkBuddyOAuthManager(context, instanceId).logout()
            }
            runCatching {
                context.getSharedPreferences("wb_checkin", Context.MODE_PRIVATE).edit().clear().apply()
            }
        }
        runCatching { providerRepository.removeInstance(instanceId) }
        account = null
        models = emptyList()
        quotaRows = emptyList()
        checkin = null
        modelsError = null
        loadedOnce = false
        loadedAt = null
        status = null
        error = null
        userCode = null
    }

    fun copy(text: String, tip: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("minis", text))
        status = tip
    }

    fun q(label: String): Double? = quotaRows.firstOrNull { it.first == label }?.second
        ?.replace(",", "")?.replace("%", "")?.toDoubleOrNull()

    val remainValue = q("剩余额度")
    val totalValue = q("总额度")
    val usedPctRow = q("已用占比")
    val remainPctRow = q("剩余占比")
    val usedRow = q("已用额度")
    val usedValue = usedRow
        ?: if (remainValue != null && totalValue != null) (totalValue - remainValue).coerceAtLeast(0.0) else null
    val usedPct: Double? = usedPctRow
        ?: (if (usedValue != null && totalValue != null && totalValue > 0) usedValue / totalValue * 100 else null)
        ?: remainPctRow?.let { 100.0 - it }
    val remainPct: Double? = remainPctRow ?: usedPct?.let { 100.0 - it }
    val periodValue = quotaRows.firstOrNull { it.first == "周期" }?.second
    val siteValue = quotaRows.firstOrNull { it.first == "站点" }?.second
    val planValue = quotaRows.firstOrNull { it.first == "套餐" }?.second
    val expireValue = quotaRows.firstOrNull { it.first == "到期" }?.second

    SettingsScaffold(title = platformName, onBack = onBack) {
        if (regions.size > 1) {
            RegionSwitch(
                labels = regions.map { it.label.ifBlank { "默认" } },
                selected = regions.indexOfFirst { it.id == region },
                enabled = !busy,
                onSelect = { idx -> regions.getOrNull(idx)?.let { switchRegion(it.id) } },
            )
        }

        PaperCard {
            IdentityHeader(
                spec = spec,
                platformName = platformName,
                regionText = regionLabel(regions, region),
                loggedIn = account != null,
                busy = busy,
            )
            CardDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatCell("可用模型", if (loadedOnce) "${models.size}" else "…", Modifier.weight(1f))
                StatCell(
                    "剩余额度",
                    remainValue?.let { fmt(it) } ?: remainPct?.let { "${it.toInt()}%" }
                        ?: if (loadedOnce) "—" else "…",
                    Modifier.weight(1f),
                )
                StatCell(
                    "已使用",
                    usedValue?.let { fmt(it) } ?: usedPct?.let { "${it.toInt()}%" }
                        ?: if (loadedOnce) "—" else "…",
                    Modifier.weight(1f),
                )
            }
            if (usedPct != null && account != null) {
                UsageBar(usedPct)
            } else {
                Spacer(Modifier.height(14.dp))
            }
        }

        if (account == null) {
            Spacer(Modifier.height(14.dp))
            PrimaryAction(
                text = if (regions.size > 1) "登录 ${regionLabel(regions, region)}" else "登录账号",
                enabled = !busy,
                onClick = { startLogin() },
            )
            Text(
                "将在系统浏览器打开 ${platformName} 官方授权页",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }

        userCode?.let { code ->
            Spacer(Modifier.height(12.dp))
            PaperCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { copy(code, "验证码已复制") }
                        .padding(vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.builtin_account_browser_code), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        code,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(stringResource(R.string.builtin_account_tap_to_copy), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        error?.let { msg ->
            Spacer(Modifier.height(12.dp))
            ErrorStrip(msg) { copy(msg, "错误详情已复制") }
        }
        status?.takeIf { account != null }?.let {
            Text(
                it,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
            )
        }

        spec?.let { s ->
            Spacer(Modifier.height(16.dp))
            SectionHeader(title = "平台信息")
            Spacer(Modifier.height(8.dp))
            PlatformInfoCard(s)
        }

        if (account == null) {
            Spacer(Modifier.height(28.dp))
            return@SettingsScaffold
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ActionPill(
                text = if (busy) "刷新中…" else "刷新数据",
                enabled = !busy,
                modifier = Modifier.weight(1f),
            ) { refresh() }
            if (supportsCheckin) {
                ActionPill(
                    text = when {
                        checkinBusy -> "签到中…"
                        checkin?.claimedToday == true -> "今日已签到"
                        else -> "每日签到"
                    },
                    enabled = !busy && !checkinBusy && checkin?.claimedToday != true,
                    emphasized = checkin?.canClaim == true,
                    modifier = Modifier.weight(1f),
                ) { doCheckin() }
            }
        }

        val ci = checkin
        if (supportsCheckin && ci != null) {
            Spacer(Modifier.height(12.dp))
            CheckinCard(ci, periodValue)
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader(
            title = "可用模型",
            trailing = when {
                models.isNotEmpty() -> "${models.size} 个"
                error != null && !loadedOnce -> "—"
                loadedOnce -> "—"
                else -> "读取中"
            },
        )
        Spacer(Modifier.height(8.dp))
        ModelSection(models, modelsError, loadedOnce, platformName)

        Spacer(Modifier.height(18.dp))
        SectionHeader(title = "账号")
        Spacer(Modifier.height(8.dp))
        PaperCard {
            val uid = account?.uid.orEmpty()
            InfoRow(
                "账号",
                uid.ifBlank { account?.nickname.orEmpty() },
                onClick = if (uid.isNotBlank()) {
                    { copy(uid, "账号已复制") }
                } else null,
            )
            siteValue?.takeIf { it.isNotBlank() }?.let { InfoRow("站点", it) }
            planValue?.takeIf { it.isNotBlank() }?.let { InfoRow("套餐", it) }
            expireValue?.takeIf { it.isNotBlank() }?.let { InfoRow("到期", it) }
            loadedAt?.let {
                InfoRow("同步于", SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it)))
            }
        }

        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ActionPill(text = "重新登录", enabled = !busy, modifier = Modifier.weight(1f)) { startLogin() }
            ActionPill(
                text = "退出登录",
                enabled = !busy,
                danger = true,
                modifier = Modifier.weight(1f),
            ) { signOut() }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun RegionSwitch(
    labels: List<String>,
    selected: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val active = i == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (active) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun IdentityHeader(
    spec: BuiltInPlatform?,
    platformName: String,
    regionText: String,
    loggedIn: Boolean,
    busy: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (spec != null) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(spec.accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(spec.logoRes),
                    contentDescription = platformName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)),
                )
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                platformName,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            spec?.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                Spacer(Modifier.height(2.dp))
                Text(
                    sub,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tag(
                    text = if (loggedIn) "已登录" else "未登录",
                    color = if (loggedIn) AccentGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (regionText.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Tag(text = regionText, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun PlatformInfoCard(spec: BuiltInPlatform) {
    val context = LocalContext.current
    val rows = listOf(
        "登录方式" to spec.loginNote,
        "免费额度" to spec.freeNote,
        "签到" to spec.checkinNote,
        "模型" to spec.modelNote,
        "提示" to spec.notice,
    ).filter { it.second.isNotBlank() }
    if (rows.isEmpty() && spec.homeUrl.isBlank()) return
    PaperCard {
        var first = true
        rows.forEach { (label, value) ->
            if (!first) CardDivider()
            first = false
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    label,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(60.dp),
                    maxLines = 1,
                )
                Text(
                    value,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (spec.homeUrl.isNotBlank()) {
            if (!first) CardDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(spec.homeUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "官网",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(60.dp),
                    maxLines = 1,
                )
                Text(
                    spec.homeUrl.removePrefix("https://").removePrefix("http://"),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                )
            }
        }
    }
}

@Composable
private fun UsageBar(usedPct: Double) {
    val ratio = (usedPct / 100.0).coerceIn(0.0, 1.0).toFloat()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (usedPct >= 80) AccentAmber else AccentGreen),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            "${usedPct.toInt()}%",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun CheckinCard(checkin: BuiltInCheckin, periodLabel: String?) {
    PaperCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "每日签到",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                when {
                    checkin.error != null -> "不可用"
                    checkin.claimedToday -> "今日已签到"
                    checkin.canClaim -> "可领取"
                    checkin.streak > 0 -> "连续 ${checkin.streak} 天"
                    else -> "未签到"
                },
                fontSize = 11.sp,
                color = when {
                    checkin.error != null -> AccentRed
                    checkin.claimedToday -> AccentGreen
                    checkin.canClaim -> AccentAmber
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }

        if (checkin.error != null) {
            Text(
                checkin.error,
                fontSize = 11.sp,
                color = AccentRed,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 12.dp),
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                checkin.week.forEach { day -> WeekCell(day, Modifier.weight(1f)) }
            }
            checkin.message?.takeIf { it.isNotBlank() }?.let { msg ->
                Text(
                    msg,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    buildString {
                        if (checkin.streak > 0) append("连续 ${checkin.streak} 天 · ")
                        if (checkin.pointsToday > 0) append("今日 +${checkin.pointsToday}") else append("本周记录")
                        periodLabel?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                    },
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun WeekCell(day: CheckinWeekDay, modifier: Modifier) {
    val claimed = day.state == CheckinWeek.CLAIMED
    val claimable = day.state == CheckinWeek.CLAIMABLE
    val today = day.state == CheckinWeek.TODAY
    val future = day.state == CheckinWeek.FUTURE
    val bg = when {
        claimed -> AccentGreen.copy(alpha = 0.16f)
        claimable -> AccentAmber.copy(alpha = 0.18f)
        future -> Color.Transparent
        else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)
    }
    val fg = when {
        claimed -> AccentGreen
        claimable -> AccentAmber
        future -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            weekdayLabel(day.weekday),
            fontSize = 9.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                day.date.takeLast(2).trimStart('0'),
                fontSize = 11.sp,
                fontWeight = if (today || claimed || claimable) FontWeight.SemiBold else FontWeight.Normal,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ModelSection(
    models: List<BuiltInModel>,
    error: String?,
    loadedOnce: Boolean,
    platformName: String,
) {
    var expanded by remember(models) { mutableStateOf(emptySet<String>()) }

    if (models.isEmpty()) {
        PaperCard {
            Text(
                when {
                    error != null -> error
                    loadedOnce -> "账号下没有可用模型"
                    else -> "正在读取模型目录…"
                },
                fontSize = 12.sp,
                color = if (error != null) AccentRed else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            )
        }
        return
    }

    val modeModels = models.filter { ModelBrands.modeLabel(it.name) != null }
    val groups = models
        .filter { ModelBrands.modeLabel(it.name) == null }
        .groupBy { ModelBrands.of(it.id, it.name, it.vendor ?: platformName) }
        .toList()
        .sortedWith(
            compareByDescending<Pair<ModelBrand, List<BuiltInModel>>> { it.second.size }
                .thenBy { it.first.displayName }
        )

    PaperCard {
        var first = true
        groups.forEach { (brand, list) ->
            if (!first) CardDivider()
            first = false
            if (list.size == 1) {
                ModelLeaf(brand, list.first())
            } else {
                val open = brand.key in expanded
                BrandHeader(brand, list.size, open, "个模型") {
                    expanded = if (open) expanded - brand.key else expanded + brand.key
                }
                if (open) list.forEach { ModelLeaf(brand, it) }
            }
        }
        if (modeModels.isNotEmpty()) {
            if (!first) CardDivider()
            val brand = ModelBrands.modeBrand()
            val open = brand.key in expanded
            BrandHeader(brand, modeModels.size, open, "个模式") {
                expanded = if (open) expanded - brand.key else expanded + brand.key
            }
            if (open) modeModels.forEach { ModelLeaf(brand, it) }
        }
    }
}

@Composable
private fun BrandHeader(
    brand: ModelBrand,
    count: Int,
    expanded: Boolean,
    unit: String,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModelLogo(brand, size = 22.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            brand.displayName,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            "$count $unit",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            maxLines = 1,
        )
        Spacer(Modifier.width(2.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(15.dp).rotate(if (expanded) 90f else 0f),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
        )
    }
}

@Composable
private fun ModelLeaf(brand: ModelBrand, model: BuiltInModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModelLogo(brand, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            model.name,
            fontSize = 13.5.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        costLabel(model.priceFactor)?.let {
            Spacer(Modifier.width(6.dp))
            MiniBadge(it, Color(0xFF8B5CF6))
        }
        model.tag?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.width(6.dp))
            MiniBadge(it, Color(0xFF8B5CF6))
        }
        when {
            model.free -> {
                Spacer(Modifier.width(6.dp))
                MiniBadge("免费", AccentGreen)
            }
            model.vision -> {
                Spacer(Modifier.width(6.dp))
                MiniBadge("视觉", Color(0xFF3B82F6))
            }
        }
        model.contextWindow?.let {
            Spacer(Modifier.width(6.dp))
            Text(
                "${it / 1000}K",
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, onClick: (() -> Unit)? = null) {
    if (value.isBlank()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = 12.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
            maxLines = 1,
        )
        Text(
            value,
            fontSize = 12.5.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onClick != null) {
            Text(stringResource(R.string.common_copy), fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            fontSize = 10.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun Tag(text: String, color: Color) {
    Text(
        text = text,
        fontSize = 10.sp,
        color = color,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun MiniBadge(text: String, color: Color) {
    Text(
        text = text,
        fontSize = 9.5.sp,
        color = color,
        maxLines = 1,
        modifier = Modifier
            .padding(start = 6.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

@Composable
private fun ActionPill(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = when {
        danger -> MaterialTheme.colorScheme.errorContainer
        emphasized -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val fg = when {
        danger -> MaterialTheme.colorScheme.onErrorContainer
        emphasized -> MaterialTheme.colorScheme.onPrimary
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1)
    }
}

@Composable
private fun PrimaryAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(46.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(
                if (enabled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerHigh
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorStrip(message: String, onCopy: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f))
            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            message,
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f),
        )
        Text(
            "复制",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onCopy)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun SectionHeader(title: String, trailing: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        trailing?.let {
            Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun PaperCard(padding: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(padding),
        content = content,
    )
}

@Composable
private fun CardDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(0.6.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    )
}

private fun weekdayLabel(weekday: Int): String = when (weekday) {
    1 -> "一"
    2 -> "二"
    3 -> "三"
    4 -> "四"
    5 -> "五"
    6 -> "六"
    else -> "日"
}

private fun fmt(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString()
    else String.format("%.2f", v).trimEnd('0').trimEnd('.')

private fun regionLabel(regions: List<BuiltInRegion>, id: String): String =
    regions.firstOrNull { it.id == id }?.label?.takeIf { it.isNotBlank() } ?: "默认站点"
