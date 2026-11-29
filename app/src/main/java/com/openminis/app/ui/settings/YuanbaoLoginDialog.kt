package com.openminis.app.ui.settings

import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.weight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

@Composable
fun YuanbaoLoginDialog(
    onCancel: () -> Unit,
    onLoggedIn: (cookie: String) -> Unit,
) {
    var hints by remember { mutableStateOf("在下面的页面里用微信扫码或手机号登录元宝，登录完成后会自动保存并关闭。") }
    var cookieText by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }

    fun refreshCookie(): String? {
        val raw = CookieManager.getInstance().getCookie("https://yuanbao.tencent.com").orEmpty()
        cookieText = raw
        return raw.takeIf { it.contains("hy_token=") && it.contains("hy_user=") }
    }

    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (!saved) {
            delay(1000)
            val raw = CookieManager.getInstance().getCookie("https://yuanbao.tencent.com").orEmpty()
            if (raw.contains("hy_token=") && raw.contains("hy_user=")) {
                hints = "已检测到登录态，正在保存…"
                delay(600)
                saved = true
                onLoggedIn(CookieManager.getInstance().getCookie("https://yuanbao.tencent.com").orEmpty())
                break
            }
        }
    }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            Column {
                Text(
                    "登录元宝",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp),
                )
                Text(
                    hints,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString =
                                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                                    "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    refreshCookie()
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: android.webkit.RenderProcessGoneDetail?,
                                ): Boolean {
                                    hints = "登录页渲染进程已退出，请关掉重试。"
                                    return true
                                }
                            }
                            loadUrl("https://yuanbao.tencent.com/chat/naQivTmsDa")
                            webView = this
                        }
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                        Text("取消")
                    }
                    Button(
                        onClick = {
                            val ok = refreshCookie()
                            if (ok != null) {
                                onLoggedIn(ok)
                            } else {
                                hints = "还没有读到登录态。请确认页面里已经登录成功（能看到对话输入框），再点一次。"
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("完成")
                    }
                }
            }
        }
    }
}
