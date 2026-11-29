package com.openminis.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

private const val YUANBAO_LOGIN_URL = "https://yuanbao.tencent.com/chat/naQivTmsDa"

private fun hyUser(raw: String): String =
    Regex("hy_user=([^;\\s]+)").find(raw)?.groupValues?.getOrNull(1).orEmpty()

private fun looksSignedIn(raw: String): Boolean =
    raw.contains("hy_token=") && hyUser(raw).let { it.isNotBlank() && !it.startsWith("a_did_") }

@Composable
fun YuanbaoWebLoginPage(
    title: String = "登录元宝",
    validate: (suspend (String) -> Boolean)? = null,
    onCancel: () -> Unit,
    onLoggedIn: (cookie: String) -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        YuanbaoWebLoginContent(title, validate, onCancel, onLoggedIn)
    }
}

@Composable
fun YuanbaoLoginDialog(
    title: String = "登录元宝",
    validate: (suspend (String) -> Boolean)? = null,
    onCancel: () -> Unit,
    onLoggedIn: (cookie: String) -> Unit,
) {
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            YuanbaoWebLoginContent(title, validate, onCancel, onLoggedIn)
        }
    }
}

@Composable
private fun YuanbaoWebLoginContent(
    title: String,
    validate: (suspend (String) -> Boolean)?,
    onCancel: () -> Unit,
    onLoggedIn: (cookie: String) -> Unit,
) {
    val context = LocalContext.current
    var progress by remember { mutableStateOf(0.08f) }
    var hint by remember { mutableStateOf("扫码或输入手机验证码，登录成功后自动返回") }
    var saved by remember { mutableStateOf(false) }
    var retries by remember { mutableStateOf(0) }
    var crashed by remember { mutableStateOf(false) }
    var pageKey by remember { mutableStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(Unit) {
        while (!saved) {
            delay(1200)
            val raw = CookieManager.getInstance().getCookie("https://yuanbao.tencent.com").orEmpty()
            if (!looksSignedIn(raw)) continue
            val accepted = validate?.invoke(raw) ?: true
            if (!accepted) {
                hint = "登录没有完成，请在页面里真正完成扫码或验证码"
                continue
            }
            saved = true
            progress = 1f
            hint = "登录成功，正在保存…"
            delay(300)
            onLoggedIn(raw)
            break
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "yuanbao.tencent.com",
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { webView?.reload() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "刷新",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (progress < 1f) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.Transparent,
            )
        } else {
            Spacer(Modifier.height(2.dp))
        }
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
        key(pageKey) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.WHITE)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.loadsImagesAutomatically = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
                    settings.userAgentString = settings.userAgentString.replace("; wv)", ")")
                    clearCache(true)
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val u = request?.url?.toString().orEmpty()
                            val external = listOf(
                                "weixin://", "weixinsdk://", "wxopensdk://",
                                "mqq://", "intent://",
                            ).any { u.startsWith(it) }
                            if (!external) return false
                            runCatching {
                                val intent = Intent.parseUri(u, Intent.URI_INTENT_SCHEME)
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                ctx.startActivity(intent)
                            }.onFailure {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(u))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }
                            return true
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                            progress = 0.3f
                            crashed = false
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            progress = 0.95f
                            if (view == null) return
                            view.postDelayed({
                                view.evaluateJavascript(
                                    "(function(){try{var b=document.body;if(!b){return 0;}" +
                                        "return b.innerText.trim().length;}catch(e){return -1;}})()",
                                ) { value ->
                                    val n = value?.trim('"')?.toIntOrNull() ?: 0
                                    if (n > 20) {
                                        hint = "扫码或输入手机验证码，登录成功后自动返回"
                                    } else if (retries < 2) {
                                        retries += 1
                                        hint = "页面没有显示出来，正在第 " + retries + " 次重试"
                                        view.postDelayed({ view.reload() }, 1200L)
                                    } else {
                                        hint = "网页脚本没有运行，请把系统的 Android System WebView 更新到最新版后重试"
                                    }
                                }
                            }, 1500L)
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: android.webkit.WebResourceError?,
                        ) {
                            if (request?.isForMainFrame == true) {
                                hint = "网页加载失败：${error?.description ?: "网络错误"}，点右上角刷新重试"
                            }
                        }

                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: android.webkit.RenderProcessGoneDetail?,
                        ): Boolean {
                            hint = "网页渲染进程崩溃，正在重新加载"
                            crashed = true
                            webView = null
                            pageKey += 1
                            return true
                        }
                    }
                    webChromeClient = object : android.webkit.WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            if (newProgress > 0) {
                                progress = (newProgress / 100f).coerceIn(0.08f, 1f)
                            }
                        }
                    }
                    webView = this
                    post { loadUrl(YUANBAO_LOGIN_URL) }
                }
            },
        )
        }
            if (progress < 0.9f || crashed) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "正在打开元宝…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
