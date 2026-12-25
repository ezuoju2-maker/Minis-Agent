package com.openminis.app.ui.sandbox

import com.openminis.app.ui.settings.SettingsSwitch
import com.openminis.app.R

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.openminis.app.ui.settings.SettingsSection
import com.openminis.app.ui.settings.SettingsRow
import com.openminis.app.ui.settings.SettingsScaffold
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.outlined.Javascript
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit


enum class MirrorCategory(
    val key: String,
    val displayName: String,
    val configPath: String,
) {
    UBUNTU("ubuntu", "Ubuntu APT", "etc/apt/sources.list.d/ubuntu.sources"),
    PIP("pip", "Python pip", "etc/pip/pip.conf"),
    NPM("npm", "Node.js npm", "root/.npmrc");

    val icon: ImageVector
        get() = when (this) {
            UBUNTU -> Icons.Filled.Terrain
            PIP -> Icons.Filled.Inventory2
            NPM -> Icons.Outlined.Javascript
        }

    val iconColor: Color
        get() = when (this) {
            UBUNTU -> Color(0xFF007AFF)
            PIP -> Color(0xFF34C759)
            NPM -> Color(0xFFFF3B30)
        }
}

data class MirrorEntry(
    val id: String,
    val name: String,
    val baseURL: String,
    val testURL: String,
    val category: MirrorCategory,
    val region: String,
    val isOfficial: Boolean = false,
)

data class MirrorTestResult(
    val mirror: MirrorEntry,
    val latencyMs: Int?,
    val error: String? = null,
) {
    val isSuccess: Boolean get() = latencyMs != null
}


object MirrorCatalog {
    private const val UBUNTU_PROBE = "dists/noble/Release"

    private fun ubuntu(id: String, name: String, url: String, region: String, official: Boolean = false) =
        MirrorEntry("ubuntu.$id", name, url, url + UBUNTU_PROBE, MirrorCategory.UBUNTU, region, official)

    private fun pip(id: String, name: String, url: String, region: String, official: Boolean = false) =
        MirrorEntry("pip.$id", name, url, url, MirrorCategory.PIP, region, official)

    private fun npm(id: String, name: String, url: String, region: String, official: Boolean = false) =
        MirrorEntry("npm.$id", name, url, url, MirrorCategory.NPM, region, official)

    // APT 镜像一律用 http：镜像刚解压时 rootfs 里还没有 CA 证书包，https 源会陷入
    // "装 ca-certificates 需要 apt，apt 又需要证书" 的死循环。这些镜像都同时提供 http。
    val ubuntuMirrors = listOf(
        ubuntu("official", "Official ports", "http://ports.ubuntu.com/ubuntu-ports/", "Global", official = true),
        ubuntu("tuna", "Tsinghua TUNA", "http://mirrors.tuna.tsinghua.edu.cn/ubuntu-ports/", "China"),
        ubuntu("aliyun", "Alibaba", "http://mirrors.aliyun.com/ubuntu-ports/", "China"),
        ubuntu("ustc", "USTC", "http://mirrors.ustc.edu.cn/ubuntu-ports/", "China"),
        ubuntu("huawei", "Huawei", "http://repo.huaweicloud.com/ubuntu-ports/", "China"),
        ubuntu("tencent", "Tencent", "http://mirrors.cloud.tencent.com/ubuntu-ports/", "China"),
        ubuntu("jaist", "JAIST Japan", "http://ftp.jaist.ac.jp/pub/Linux/ubuntu-ports/", "Asia"),
    )
    val pipMirrors = listOf(
        pip("official", "Official PyPI", "https://pypi.org/simple/", "Global", official = true),
        pip("tuna", "Tsinghua TUNA", "https://pypi.tuna.tsinghua.edu.cn/simple/", "China"),
        pip("aliyun", "Alibaba", "https://mirrors.aliyun.com/pypi/simple/", "China"),
        pip("ustc", "USTC", "https://mirrors.ustc.edu.cn/pypi/web/simple/", "China"),
        pip("huawei", "Huawei", "https://repo.huaweicloud.com/repository/pypi/simple/", "China"),
        pip("tencent", "Tencent", "https://mirrors.cloud.tencent.com/pypi/simple/", "China"),
    )

    val npmMirrors = listOf(
        npm("official", "Official npm", "https://registry.npmjs.org/", "Global", official = true),
        npm("npmmirror", "npmmirror", "https://registry.npmmirror.com/", "China"),
        npm("huawei", "Huawei", "https://repo.huaweicloud.com/repository/npm/", "China"),
        npm("tencent", "Tencent", "https://mirrors.cloud.tencent.com/npm/", "China"),
    )

    val allMirrors: List<MirrorEntry> = ubuntuMirrors + pipMirrors + npmMirrors

    fun mirrors(category: MirrorCategory): List<MirrorEntry> = when (category) {
        MirrorCategory.UBUNTU -> ubuntuMirrors
        MirrorCategory.PIP -> pipMirrors
        MirrorCategory.NPM -> npmMirrors
    }

    fun findByBaseURL(baseURL: String): MirrorEntry? =
        allMirrors.firstOrNull { it.baseURL == baseURL }

    fun findById(id: String): MirrorEntry? =
        allMirrors.firstOrNull { it.id == id }

    fun categoryFromKey(key: String): MirrorCategory? =
        MirrorCategory.entries.firstOrNull { it.key == key }
}


object MirrorSpeedTestViewModel {
    const val CUSTOM_ID = "custom"
    private const val TAG = "MirrorSpeedTest"
    private const val PREFS = "mirror_settings"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var currentJob: Job? = null

    val results: SnapshotStateMap<MirrorCategory, List<MirrorTestResult>> = mutableStateMapOf()
    val selectedMirrorId: SnapshotStateMap<MirrorCategory, String> = mutableStateMapOf()
    val useCustomMirror: SnapshotStateMap<MirrorCategory, Boolean> = mutableStateMapOf()
    /** Self-provided base URL per category; id "custom". */
    val customUrls: SnapshotStateMap<MirrorCategory, String> = mutableStateMapOf()

    var isTesting by mutableStateOf(false)
        private set
    var testProgress by mutableStateOf(0f)
        private set

    @Volatile private var loaded = false

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = prefs(context)
            for (cat in MirrorCategory.entries) {
                val savedUrl = p.getString("mirror.selected.${cat.key}", null)
                if (savedUrl != null) {
                    val entry = MirrorCatalog.findByBaseURL(savedUrl)
                    if (entry != null) {
                        selectedMirrorId[cat] = entry.id
                    } else if (p.getString("mirror.custom.${cat.key}", null) == savedUrl) {
                        selectedMirrorId[cat] = CUSTOM_ID
                    }
                }
                useCustomMirror[cat] = p.getBoolean("mirror.useCustom.${cat.key}", false)
                p.getString("mirror.custom.${cat.key}", null)?.takeIf { it.isNotBlank() }?.let {
                    customUrls[cat] = it
                }
            }
            loaded = true
        }
    }

    private fun persist(context: Context, category: MirrorCategory) {
        val p = prefs(context)
        val editor = p.edit()
        val mirrorId = selectedMirrorId[category]
        val entry = mirrorId?.let { selectedMirror(category) }
        if (entry != null) {
            editor.putString("mirror.selected.${category.key}", entry.baseURL)
        }
        editor.putBoolean("mirror.useCustom.${category.key}", useCustomMirror[category] == true)
        editor.apply()
    }


    fun runAllTests(context: Context) {
        currentJob?.cancel()
        currentJob = scope.launch {
            withContext(Dispatchers.Main) {
                isTesting = true
                testProgress = 0f
                results.clear()
            }

            val all = MirrorCatalog.allMirrors
            val total = all.size
            var completed = 0
            val perCategory = mutableMapOf<MirrorCategory, MutableList<MirrorTestResult>>()

            val deferred = all.map { mirror ->
                async { testMirror(mirror) }
            }
            for (d in deferred) {
                val result = d.await()
                completed++
                perCategory.getOrPut(result.mirror.category) { mutableListOf() }.add(result)
                val progress = completed.toFloat() / total.toFloat()
                withContext(Dispatchers.Main) { testProgress = progress }
            }

            val sorted = perCategory.mapValues { (_, list) -> list.sortedWith(latencyComparator) }
            withContext(Dispatchers.Main) {
                results.clear()
                results.putAll(sorted)

                for (cat in MirrorCategory.entries) {
                    if (selectedMirrorId[cat] == null) {
                        val fastest = sorted[cat]?.firstOrNull { it.isSuccess }
                        if (fastest != null) {
                            selectedMirrorId[cat] = fastest.mirror.id
                            persist(context, cat)
                        }
                    }
                }

                isTesting = false
            }
            Log.i(TAG, "Mirror speed test complete: ${sorted.mapValues { it.value.size }}")
        }
    }

    fun runTest(context: Context, category: MirrorCategory) {
        currentJob?.cancel()
        currentJob = scope.launch {
            withContext(Dispatchers.Main) {
                isTesting = true
                testProgress = 0f
            }
            val mirrors = MirrorCatalog.mirrors(category)
            val total = mirrors.size
            var completed = 0
            val list = mutableListOf<MirrorTestResult>()

            val deferred = mirrors.map { mirror -> async { testMirror(mirror) } }
            val results = deferred.awaitAll()
            for (r in results) {
                completed++
                list.add(r)
                val p = completed.toFloat() / total.toFloat()
                withContext(Dispatchers.Main) { testProgress = p }
            }

            val sorted = list.sortedWith(latencyComparator)
            withContext(Dispatchers.Main) {
                this@MirrorSpeedTestViewModel.results[category] = sorted
                isTesting = false
            }
        }
    }

    private val latencyComparator = Comparator<MirrorTestResult> { a, b ->
        when {
            a.latencyMs != null && b.latencyMs != null -> a.latencyMs.compareTo(b.latencyMs)
            a.latencyMs != null && b.latencyMs == null -> -1
            a.latencyMs == null && b.latencyMs != null -> 1
            else -> 0
        }
    }

    private fun testMirror(mirror: MirrorEntry): MirrorTestResult {
        return try {
            val req = Request.Builder()
                .url(mirror.testURL)
                .head()
                .build()
            val start = System.nanoTime()
            httpClient.newCall(req).execute().use { resp ->
                val elapsedMs = ((System.nanoTime() - start) / 1_000_000L).toInt()
                if (resp.code >= 400) {
                    MirrorTestResult(mirror, null, "HTTP ${resp.code}")
                } else {
                    MirrorTestResult(mirror, elapsedMs, null)
                }
            }
        } catch (e: Exception) {
            MirrorTestResult(mirror, null, e.message ?: e.javaClass.simpleName)
        }
    }


    fun selectMirror(context: Context, mirror: MirrorEntry) {
        selectedMirrorId[mirror.category] = mirror.id
        persist(context, mirror.category)
        if (useCustomMirror[mirror.category] == true) {
            applyMirror(context, mirror.category)
        }
    }

    fun setUseCustom(context: Context, category: MirrorCategory, enabled: Boolean) {
        useCustomMirror[category] = enabled
        persist(context, category)
        if (enabled) {
            applyMirror(context, category)
        } else {
            restoreOfficial(context, category)
        }
    }

    fun applyAllActiveMirrors(context: Context) {
        ensureLoaded(context)
        for (category in MirrorCategory.entries) {
            if (useCustomMirror[category] == true && selectedMirrorId[category] != null) {
                applyMirror(context, category)
            }
        }
    }

    fun autoDetectOnceIfNeeded(context: Context) {
        ensureLoaded(context)
        val p = prefs(context)
        if (!p.getBoolean("rootfs.freshInstall", false)) return
        p.edit().remove("rootfs.freshInstall").apply()
        Log.i(TAG, "Fresh rootfs detected — running auto mirror detection")

        scope.launch {
            runAllTests(context)
            currentJob?.join()
            withContext(Dispatchers.Main) {
                for (cat in MirrorCategory.entries) {
                    val fastest = results[cat]?.firstOrNull { it.isSuccess } ?: continue
                    if (fastest.mirror.isOfficial) continue
                    selectedMirrorId[cat] = fastest.mirror.id
                    useCustomMirror[cat] = true
                    persist(context, cat)
                    applyMirror(context, cat)
                }
                Log.i(TAG, "Auto mirror detection applied")
            }
        }
    }

    fun selectedMirror(category: MirrorCategory): MirrorEntry? {
        val id = selectedMirrorId[category] ?: return null
        if (id == CUSTOM_ID) return customEntry(category, customUrls[category] ?: return null)
        return MirrorCatalog.findById(id)
    }

    private fun customEntry(category: MirrorCategory, url: String): MirrorEntry {
        val base = if (url.endsWith("/")) url else "$url/"
        return when (category) {
            MirrorCategory.UBUNTU -> MirrorEntry(
                id = CUSTOM_ID, name = "自定义", baseURL = base,
                testURL = base + "dists/noble/Release",
                category = category, region = "自定义",
            )
            MirrorCategory.PIP, MirrorCategory.NPM -> MirrorEntry(
                id = CUSTOM_ID, name = "自定义", baseURL = base, testURL = base,
                category = category, region = "自定义",
            )
        }
    }

    /** Saves a user-supplied base URL and makes it the active mirror. */
    fun setCustomUrl(context: Context, category: MirrorCategory, rawUrl: String): Boolean {
        val url = rawUrl.trim()
        if (url.isEmpty()) return false
        val scheme = url.substringBefore("://", "").lowercase()
        if (scheme != "http" && scheme != "https") return false
        if (url.substringAfter("://").isBlank()) return false
        customUrls[category] = url
        selectedMirrorId[category] = CUSTOM_ID
        useCustomMirror[category] = true
        val editor = prefs(context).edit()
            .putString("mirror.custom.${category.key}", url)
            .putString("mirror.selected.${category.key}", url)
            .putBoolean("mirror.useCustom.${category.key}", true)
        editor.apply()
        applyMirror(context, category)
        return true
    }

    fun clearCustomUrl(context: Context, category: MirrorCategory) {
        customUrls.remove(category)
        if (selectedMirrorId[category] == CUSTOM_ID) {
            selectedMirrorId.remove(category)
            useCustomMirror[category] = false
            restoreOfficial(context, category)
        }
        prefs(context).edit()
            .remove("mirror.custom.${category.key}")
            .remove("mirror.selected.${category.key}")
            .putBoolean("mirror.useCustom.${category.key}", false)
            .apply()
    }

    fun fastestResult(category: MirrorCategory): MirrorTestResult? =
        results[category]?.firstOrNull { it.isSuccess }

    fun isActive(category: MirrorCategory): Boolean =
        useCustomMirror[category] == true && selectedMirrorId[category] != null

    private fun rootfsDataDir(context: Context): File =
        File(context.applicationContext.filesDir, "ubuntu-rootfs")

    private fun applyMirror(context: Context, category: MirrorCategory) {
        val mirror = selectedMirror(category) ?: return
        val dataDir = rootfsDataDir(context)
        val configFile = File(dataDir, category.configPath)
        val bakFile = File(dataDir, category.configPath + ".bak")

        try {
            if (!bakFile.exists() && configFile.exists()) {
                configFile.copyTo(bakFile, overwrite = false)
                Log.i(TAG, "Backed up ${category.configPath} -> .bak")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to backup ${category.configPath}: ${e.message}")
        }

        val content = when (category) {
            MirrorCategory.UBUNTU ->
                """
                Types: deb
                URIs: ${mirror.baseURL}
                Suites: noble noble-updates noble-backports
                Components: main universe restricted multiverse
                Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg

                Types: deb
                URIs: ${mirror.baseURL}
                Suites: noble-security
                Components: main universe restricted multiverse
                Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg
                """.trimIndent() + "\n"
            MirrorCategory.PIP -> {
                val host = try { URI(mirror.baseURL).host ?: "" } catch (_: Exception) { "" }
                """
                [global]
                break-system-packages = true
                index-url = ${mirror.baseURL}
                trusted-host = $host

                """.trimIndent()
            }
            MirrorCategory.NPM -> "registry=${mirror.baseURL}\n"
        }

        try {
            configFile.parentFile?.mkdirs()
            configFile.writeText(content)
            Log.i(TAG, "Applied mirror ${mirror.name} to ${category.configPath}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write ${category.configPath}: ${e.message}")
        }
    }

    private fun restoreOfficial(context: Context, category: MirrorCategory) {
        val dataDir = rootfsDataDir(context)
        val configFile = File(dataDir, category.configPath)
        val bakFile = File(dataDir, category.configPath + ".bak")

        if (!bakFile.exists()) {
            Log.i(TAG, "No .bak for ${category.configPath}, skipping restore")
            return
        }
        try {
            if (configFile.exists()) configFile.delete()
            bakFile.copyTo(configFile, overwrite = true)
            Log.i(TAG, "Restored ${category.configPath} from .bak")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to restore ${category.configPath}: ${e.message}")
        }
    }
}


@Composable
fun MirrorsSectionView(onNavigate: (MirrorCategory) -> Unit) {
    val context = LocalContext.current
    MirrorSpeedTestViewModel.ensureLoaded(context)

    val vm = MirrorSpeedTestViewModel

    ListItem(
        headlineContent = { Text(if (vm.isTesting) stringResource(R.string.mirror_test_speed_testing) else stringResource(R.string.mirror_detect_fast_label)) },
        leadingContent = {
            CircleIconBadge(icon = Icons.Filled.Bolt, tint = Color(0xFFFF9500))
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !vm.isTesting) { vm.runAllTests(context) },
    )

    if (vm.isTesting) {
        LinearProgressIndicator(
            progress = { vm.testProgress },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }

    for (category in MirrorCategory.entries) {
        HorizontalDivider(modifier = Modifier.padding(start = 56.dp))
        MirrorCategoryRow(category = category, onClick = { onNavigate(category) })
    }
}

@Composable
private fun MirrorCategoryRow(category: MirrorCategory, onClick: () -> Unit) {
    val vm = MirrorSpeedTestViewModel
    val selected = vm.selectedMirror(category)
    val active = vm.isActive(category)
    val fastest = vm.fastestResult(category)

    ListItem(
        headlineContent = { Text(category.displayName) },
        leadingContent = {
            CircleIconBadge(icon = category.icon, tint = category.iconColor)
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (active && selected != null) {
                    Text(
                        text = selected.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIfShort(),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                if (fastest?.latencyMs != null) {
                    LatencyBadge(fastest.latencyMs)
                    Spacer(Modifier.width(4.dp))
                }
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
            }
        },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    )
}

private fun Modifier.widthIfShort(): Modifier = this

@Composable
private fun CircleIconBadge(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(tint),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun LatencyBadge(ms: Int) {
    val color = when {
        ms < 200 -> Color(0xFF34C759)
        ms < 500 -> Color(0xFFFF9500)
        else -> Color(0xFFFF3B30)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = "${ms}ms",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = color,
        )
    }
}

@Composable
fun MirrorCategoryDetailScreen(
    category: MirrorCategory,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    MirrorSpeedTestViewModel.ensureLoaded(context)
    val vm = MirrorSpeedTestViewModel

    var showCustomDialog by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(vm.customUrls[category].orEmpty()) }

    val selected = vm.selectedMirror(category)
    val active = vm.isActive(category)
    val results = vm.results[category]
    val mirrors = results?.map { it.mirror } ?: MirrorCatalog.mirrors(category)
    fun latencyOf(entry: MirrorEntry): Int? =
        results?.firstOrNull { it.mirror.id == entry.id }?.latencyMs

    SettingsScaffold(title = category.displayName, onBack = onBack) {
        SettingsSection(
            header = "当前",
            footer = if (active) "已写入容器配置，装包会走这个地址。" else "现在用官方默认地址。",
        ) {
            SettingsRow(
                title = selected?.name ?: "官方默认",
                subtitle = if (active) selected?.baseURL else "跟随系统默认源",
                trailing = {
                    SettingsSwitch(
                        checked = active,
                        enabled = selected != null,
                        onCheckedChange = { vm.setUseCustom(context, category, it) },
                    )
                },
                showChevron = false,
                showDivider = false,
            )
        }

        SettingsSection(
            header = "可用源",
            footer = if (results == null) "还没测过速，点下面的「测一遍」。" else "按延迟从低到高排好了。",
        ) {
            mirrors.forEachIndexed { index, mirror ->
                MirrorOptionRow(
                    mirror = mirror,
                    latencyMs = latencyOf(mirror),
                    selected = vm.selectedMirrorId[category] == mirror.id,
                    onClick = { vm.selectMirror(context, mirror) },
                    showDivider = index < mirrors.lastIndex,
                )
            }
        }

        SettingsSection(
            header = "自己填",
            footer = "填镜像站根地址就行，比如 https://mirrors.example.com/ubuntu-ports/。",
        ) {
            SettingsRow(
                title = "自定义地址",
                subtitle = vm.customUrls[category]?.takeIf { it.isNotBlank() } ?: "未设置",
                onClick = {
                    draft = vm.customUrls[category].orEmpty()
                    showCustomDialog = true
                },
                showDivider = vm.customUrls[category] != null,
            )
            if (vm.customUrls[category] != null) {
                SettingsRow(
                    title = "清除自定义",
                    titleColor = MaterialTheme.colorScheme.error,
                    onClick = { vm.clearCustomUrl(context, category) },
                    showChevron = false,
                    showDivider = false,
                )
            }
        }

        SettingsSection(header = "测速") {
            SettingsRow(
                title = if (vm.isTesting) "正在测…" else "测一遍",
                subtitle = "只发 HEAD 请求，不下东西",
                onClick = if (vm.isTesting) null else ({ vm.runTest(context, category) }),
                showChevron = false,
                showDivider = false,
            )
            if (vm.isTesting) {
                LinearProgressIndicator(
                    progress = { vm.testProgress },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).height(3.dp),
                )
            }
        }
    }

    if (showCustomDialog) {
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            shape = RoundedCornerShape(20.dp),
            title = { Text(stringResource(R.string.mirror_custom_address), fontSize = 16.sp) },
            text = {
                Column {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.mirror_root_address), fontSize = 12.sp) },
                        placeholder = { Text("https://", fontSize = 12.sp, fontFamily = FontFamily.Monospace) },
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "会立刻生效，原配置备份成 .bak，随时可以切回官方。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (vm.setCustomUrl(context, category, draft)) showCustomDialog = false
                    },
                    enabled = draft.startsWith("http"),
                ) { Text(stringResource(R.string.mirror_save_and_enable)) }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun MirrorOptionRow(
    mirror: MirrorEntry,
    latencyMs: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    showDivider: Boolean,
) {
    SettingsRow(
        title = mirror.name,
        subtitle = mirror.baseURL,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (latencyMs != null) LatencyBadge(latencyMs)
                Icon(
                    if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 8.dp).size(18.dp),
                    tint = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                )
            }
        },
        onClick = onClick,
        showChevron = false,
        showDivider = showDivider,
    )
}
