package com.openminis.app.ui.settings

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.auth.BuiltInAccountStore
import com.openminis.app.auth.BuiltInCheckin
import com.openminis.app.auth.BuiltInSnapshotStore
import com.openminis.app.auth.DeepAiCodeApi
import com.openminis.app.auth.WorkBuddyPlatformApi
import kotlinx.coroutines.launch

private val FreeGreen = Color(0xFF2E9E5B)
private val FreeAmber = Color(0xFFE8A33D)
private const val SNAPSHOT_FRESH_MS = 15 * 60 * 1000L

/**
 * 「免费模型」页：三个内置平台（WorkBuddy / MiniMax Code / DeepAI Code）。
 * 登录后模型目录会自动写入模型列表；这里只做入口 + 账号状态 / 剩余额度 / 今日签到的轻量概览。
 */
@Composable
fun FreeModelsScreen(
    onBack: () -> Unit,
    onOpenPlatform: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun readSignedIn(): Map<String, Boolean> = builtInPlatforms.associate { p ->
        p.id to (p.platformId?.let { BuiltInAccountStore.hasAnyAccount(context, it) } ?: false)
    }

    fun readSnapshots(): Map<String, BuiltInSnapshotStore.Snapshot?> = builtInPlatforms.associate { p ->
        p.id to BuiltInSnapshotStore.load(context, p.id)
    }

    var signedIn by remember { mutableStateOf(readSignedIn()) }
    var snapshots by remember { mutableStateOf(readSnapshots()) }
    var refreshing by remember { mutableStateOf<Set<String>>(emptySet()) }

    suspend fun refreshPlatform(pid: String) {
        val api = BuiltInAccountStore.api(pid) ?: return
        val ctx = context.applicationContext
        if (pid == "workbuddy") WorkBuddyPlatformApi.bind(ctx)
        if (pid == "deepai") DeepAiCodeApi.bind(ctx)
        val regions = api.regions
        val active = BuiltInAccountStore.activeRegion(ctx, pid)
        val region = if (BuiltInAccountStore.load(ctx, pid, active) != null) active
        else regions.firstOrNull { BuiltInAccountStore.load(ctx, pid, it.id) != null }?.id ?: return
        val stored = BuiltInAccountStore.load(ctx, pid, region) ?: return
        val freshToken = runCatching { BuiltInAccountStore.validToken(ctx, pid) }.getOrNull()
        val acc = if (!freshToken.isNullOrBlank()) stored.copy(accessToken = freshToken) else stored
        var modelCount = 0
        var quota: List<Pair<String, String>> = emptyList()
        var checkin: BuiltInCheckin? = null
        runCatching { api.fetchModels(acc) }.getOrNull()?.let { modelCount = it.models.size }
        runCatching { api.fetchQuota(acc) }.getOrNull()?.let { quota = it }
        if (api.supportsCheckin) {
            checkin = runCatching { api.fetchCheckin(acc) }.getOrNull()
        }
        BuiltInSnapshotStore.save(ctx, pid, modelCount, quota, checkin)
        snapshots = snapshots + (pid to BuiltInSnapshotStore.load(ctx, pid))
    }

    LaunchedEffect(Unit) {
        signedIn = readSignedIn()
        snapshots = readSnapshots()
        val now = System.currentTimeMillis()
        for (p in builtInPlatforms) {
            val pid = p.id
            if (signedIn[pid] != true) continue
            val snap = snapshots[pid]
            if (snap != null && now - snap.at < SNAPSHOT_FRESH_MS) continue
            refreshing = refreshing + pid
            scope.launch {
                runCatching { refreshPlatform(pid) }
                refreshing = refreshing - pid
            }
        }
    }

    SettingsScaffold(title = "免费模型", onBack = onBack) {
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "浏览器登录授权，模型自动同步到模型列表",
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (p in builtInPlatforms) {
                PlatformCard(
                    platform = p,
                    loggedIn = signedIn[p.id] == true,
                    snapshot = snapshots[p.id],
                    refreshing = refreshing.contains(p.id),
                    onClick = { onOpenPlatform(p.id) },
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            "使用步骤",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            FreeCard {
                StepRow(1, "点击平台，进入后用手机浏览器打开官方页面授权登录")
                FreeDivider()
                StepRow(2, "返回 App 自动同步模型目录，并在模型选择器「BuiltIn」分组里可选")
                FreeDivider()
                StepRow(3, "每日签到领取免费额度；凭据仅加密保存在本机，只用于调用对应平台")
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PlatformCard(
    platform: BuiltInPlatform,
    loggedIn: Boolean,
    snapshot: BuiltInSnapshotStore.Snapshot?,
    refreshing: Boolean,
    onClick: () -> Unit,
) {
    FreeCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(platform.accent.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(platform.logoRes),
                        contentDescription = platform.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            platform.name,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(6.dp))
                        FreeTag(
                            text = if (loggedIn) "已登录" else "未登录",
                            color = if (loggedIn) FreeGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        platform.subtitle,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(6.dp))
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 1.8.dp,
                        color = platform.accent,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
            }
            FreeDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FreeChip(
                    text = if (snapshot != null && snapshot.modelCount > 0) "模型 ${snapshot.modelCount}" else "模型 —",
                    tint = platform.accent,
                )
                FreeChip(
                    text = snapshot?.remaining?.takeIf { it.isNotBlank() }?.let { "额度 $it" } ?: "额度 —",
                    tint = platform.accent,
                )
                val checkin = snapshot
                when {
                    checkin?.claimedToday == true -> FreeChip("今日已签", FreeGreen)
                    checkin?.canClaim == true -> FreeChip("可签到", FreeAmber)
                    checkin != null && checkin.streak > 0 -> FreeChip("连续 ${checkin.streak} 天", platform.accent)
                    else -> FreeChip("签到 —", MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if ((checkin?.streak ?: 0) > 0 && checkin?.claimedToday == true) {
                    FreeChip("连续 ${checkin.streak} 天", platform.accent)
                }
            }
            Text(
                platform.freeNote,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            )
        }
    }
}

@Composable
private fun StepRow(no: Int, text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                no.toString(),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.width(9.dp))
        Text(
            text,
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun FreeTag(text: String, color: Color) {
    Text(
        text,
        fontSize = 9.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.Medium,
        color = color,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    )
}

@Composable
private fun FreeChip(text: String, tint: Color) {
    Text(
        text,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Medium,
        color = tint,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(tint.copy(alpha = 0.09f))
            .padding(horizontal = 6.dp, vertical = 2.5.dp),
    )
}

@Composable
private fun FreeCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        content = content,
    )
}

@Composable
private fun FreeDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(0.6.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    )
}
