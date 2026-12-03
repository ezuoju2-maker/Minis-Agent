package com.openminis.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.openminis.app.data.repository.EnvVarRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val CF_KEY = "CLOUDFLARE_API_TOKEN"
private const val CF_API = "https://api.cloudflare.com/client/v4"

/**
 * Cloudflare 连接器：粘贴一次 API Token 即可。
 * Token 存在加密的 EnvVarRepository 里，作为 CLOUDFLARE_API_TOKEN 注入沙盒，
 * `minis-cf` 和 curl 都能直接用；Token 的权限就是它自己的权限，不做裁剪。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudflareConnectScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = remember { EnvVarRepository(context) }
    val entries by repo.entries.collectAsState()
    val existing = entries.firstOrNull { it.key.equals(CF_KEY, ignoreCase = true) }
    var token by remember { mutableStateOf(repo.getValue(CF_KEY) ?: "") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun verifyAndSave() {
        val t = token.trim()
        if (t.isEmpty()) {
            status = "先填 Token"
            return
        }
        busy = true
        status = "验证中…"
        detail = ""
        scope.launch {
            val res = withContext(Dispatchers.IO) { verify(t) }
            busy = false
            if (res.first) {
                val saved = if (existing != null) {
                    repo.update(existing.id, CF_KEY, t, "Cloudflare")
                } else {
                    repo.add(CF_KEY, t, "Cloudflare")
                }
                status = if (saved) "已连接" else "保存失败（同名变量已存在）"
                detail = res.second
            } else {
                status = "验证失败"
                detail = res.second
            }
        }
    }

    val clipboard = LocalClipboardManager.current
    val authUrl = remember {
        val perms = "[{\"key\":\"dns\",\"type\":\"edit\"}," +
            "{\"key\":\"workers_scripts\",\"type\":\"edit\"}," +
            "{\"key\":\"workers_kv\",\"type\":\"edit\"}," +
            "{\"key\":\"account_settings\",\"type\":\"read\"}]"
        "https://dash.cloudflare.com/profile/api-tokens?permissionGroupKeys=" +
            java.net.URLEncoder.encode(perms, "UTF-8") + "&name=Minis-Agent"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cloudflare") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "粘贴 API Token。Token 的权限就是它自己的权限：DNS、Workers、KV、R2、Pages 想给多少给多少。",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "控制台 → 我的个人资料 → API 令牌 → 创建令牌。建议模板：编辑区域 DNS + Workers 脚本。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
                        }
                    },
                ) { Text("在浏览器里授权") }
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(authUrl)) }) {
                    Text("复制授权链接")
                }
            }
            Text(
                "复制这条链接，用任意一台手机的浏览器打开 → 登录 Cloudflare → 页面已预选权限，点「创建令牌」→ 复制生成的 Token → 回到这里粘贴。Token 只显示一次。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text("API Token") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { verifyAndSave() }, enabled = !busy) {
                    Text(if (existing == null) "验证并保存" else "更新")
                }
                if (existing != null) {
                    OutlinedButton(
                        onClick = {
                            repo.delete(existing.id)
                            token = ""
                            status = "已断开"
                            detail = ""
                        },
                        enabled = !busy,
                    ) { Text("断开") }
                }
                if (busy) {
                    Spacer(Modifier.height(4.dp))
                    CircularProgressIndicator(Modifier.height(20.dp))
                }
            }
            if (status.isNotEmpty()) {
                Text(status, style = MaterialTheme.typography.bodyMedium)
            }
            if (detail.isNotEmpty()) {
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(6.dp))
            Text("沙盒里怎么用：", style = MaterialTheme.typography.titleSmall)
            Text(
                "minis-cf whoami          看账号和域名\n" +
                    "minis-cf zones          列域名\n" +
                    "minis-cf dns ls 域名    看解析\n" +
                    "minis-cf workers ls     看 Worker\n" +
                    "minis-cf api GET /zones 任意接口",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Token 只存在本机加密存储，随环境变量注入沙盒；不会上传到任何第三方。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun verify(token: String): Pair<Boolean, String> {
    fun get(path: String): JSONObject {
        val conn = URL(CF_API + path).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        return try {
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(body)
        } catch (e: Exception) {
            val body = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            try {
                JSONObject(body)
            } catch (_: Exception) {
                JSONObject().put("success", false).put("errors", body.take(200))
            }
        } finally {
            conn.disconnect()
        }
    }

    return try {
        val v = get("/user/tokens/verify")
        if (!v.optBoolean("success")) {
            return false to "Token 无效或已过期：" + v.optString("errors").take(160)
        }
        val accounts = get("/accounts?per_page=50")
        val zones = get("/zones?per_page=50")
        val accNames = mutableListOf<String>()
        accounts.optJSONArray("result")?.let { arr ->
            for (i in 0 until arr.length()) {
                accNames.add(arr.getJSONObject(i).optString("name"))
            }
        }
        val zoneCount = zones.optJSONArray("result")?.length() ?: 0
        true to ("账号：${accNames.joinToString("、").ifEmpty { "无" }}　域名：$zoneCount 个")
    } catch (e: Exception) {
        false to ("网络错误：" + (e.message ?: e.javaClass.simpleName))
    }
}
