package com.openminis.app.ui.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as CColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.openminis.app.auth.YuanbaoApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class YuanbaoLoginActivity : ComponentActivity() {

    companion object {
        const val EXTRA_COOKIE = "cookie"
        const val CAPTCHA_AID = "2048700062"
        const val WEB_LOGIN_URL = "https://yuanbao.tencent.com/login"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                YuanbaoLoginScreen(
                    onFinish = { cookie ->
                        setResult(RESULT_OK, Intent().putExtra(EXTRA_COOKIE, cookie))
                        finish()
                    },
                )
            }
        }
    }
}

private sealed interface LoginMode {
    data object Phone : LoginMode
    data object Web : LoginMode
}

@Composable
private fun YuanbaoLoginScreen(onFinish: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf<LoginMode>(LoginMode.Phone) }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("输入手机号后点获取验证码，短信由元宝官方下发") }
    var codeSent by remember { mutableStateOf(false) }
    var captchaToken by remember { mutableStateOf(0) }

    fun requestCode(ticket: String, randstr: String) {
        busy = true
        message = "正在请求验证码…"
        scope.launch {
            val r = YuanbaoApi.requestSmsCode(phone.trim(), "86", ticket, randstr, null)
            busy = false
            r.fold(
                onSuccess = {
                    codeSent = true
                    message = "验证码已发送到 ${phone.trim()}，请查收短信"
                },
                onFailure = { message = "获取验证码失败：${it.message ?: "请稍后重试"}" },
            )
        }
    }

    fun doLogin() {
        if (phone.trim().length < 11 || code.isBlank()) {
            message = "请填写手机号和验证码"
            return
        }
        busy = true
        message = "正在登录…"
        scope.launch {
            val session = YuanbaoApi.loginByPhoneCode(phone.trim(), "86", code.trim(), null)
            if (session == null) {
                busy = false
                message = "登录失败：验证码不正确或已过期"
                return@launch
            }
            val info = YuanbaoApi.userInfo(session, null)
            if (info == null || info.anonymous) {
                busy = false
                message = "登录已通过但读取账号失败，请再试一次"
                return@launch
            }
            message = "登录成功：" + info.nickname.ifBlank { info.userId.take(8) }
            onFinish(session.cookie)
        }
    }

    Box(Modifier.fillMaxSize().background(CColor(0xFFF7F8FA))) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
        ) {
            Text("登录 元宝", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "账号由元宝官方校验，只读取模型列表，执行仍在本机",
                fontSize = 12.sp,
                color = CColor(0xFF6B7280),
            )
            Spacer(Modifier.height(24.dp))

            if (mode is LoginMode.Phone) {
                OutlinedTextField(
                    value = phone,
                    onValueChange = { v -> phone = v.filter { it.isDigit() }.take(11) },
                    label = { Text("手机号") },
                    placeholder = { Text("+86") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { v -> code = v.filter { it.isDigit() }.take(6) },
                        label = { Text("验证码") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = {
                            if (phone.trim().length < 11) {
                                message = "请先填写 11 位手机号"
                                return@Button
                            }
                            captchaToken += 1
                        },
                        enabled = !busy,
                    ) { Text(if (codeSent) "重新获取" else "获取验证码") }
                }
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { doLogin() },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.width(18.dp).height(18.dp),
                            strokeWidth = 2.dp,
                            color = CColor.White,
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(if (busy) "处理中…" else "登录")
                }
                Spacer(Modifier.height(14.dp))
                Text(message, fontSize = 12.sp, color = CColor(0xFF4C6FFF))
                Spacer(Modifier.height(18.dp))
                TextButton(onClick = { mode = LoginMode.Web }) {
                    Text("验证码打不开？改用官方网页登录", fontSize = 12.sp)
                }
            } else {
                Box(Modifier.fillMaxWidth().height(520.dp).background(CColor.White)) {
                    WebLoginView(
                        onCookie = { cookie -> onFinish(cookie) },
                        onFallback = { why -> message = "网页登录未完成：$why" },
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(message, fontSize = 12.sp, color = CColor(0xFF6B7280))
                TextButton(onClick = { mode = LoginMode.Phone }) { Text("返回验证码登录") }
            }
        }

        if (captchaToken > 0) {
            CaptchaOverlay(
                onTicket = { ticket, randstr ->
                    captchaToken = 0
                    requestCode(ticket, randstr)
                },
                onCancel = {
                    captchaToken = 0
                    message = "已取消安全校验，可重新获取验证码"
                },
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CaptchaOverlay(onTicket: (String, String) -> Unit, onCancel: () -> Unit) {
    val aid = YuanbaoLoginActivity.CAPTCHA_AID
    val html = """
        <!doctype html><html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
        <style>body{margin:0;font-family:-apple-system,sans-serif;background:#fff;color:#333;
        display:flex;align-items:center;justify-content:center;height:100vh;font-size:14px}</style>
        <script src="https://t.captcha.qq.com/TCaptcha.js"></script>
        </head><body><div>正在打开安全校验…</div>
        <script>
          window.onload = function(){
            try {
              var cap = new TencentCaptcha('$aid', function(res){
                if (res && res.ret === 0) { TCBridge.ticket(res.ticket, res.randstr); }
                else { TCBridge.fail(String(res && res.ret)); }
              }, { type: 'popup' });
              cap.show();
            } catch (e) { TCBridge.fail('js'); }
          };
        </script></body></html>
    """.trimIndent()

    Box(
        Modifier.fillMaxSize().background(CColor(0xCC000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .height(520.dp)
                .background(CColor.White),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("安全校验", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                TextButton(onClick = onCancel) { Text("取消", fontSize = 12.sp) }
            }
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setBackgroundColor(Color.WHITE)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.cacheMode = WebSettings.LOAD_NO_CACHE
                        settings.userAgentString = settings.userAgentString.replace("; wv)", ")")
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun ticket(t: String, r: String) {
                                    post { onTicket(t, r) }
                                }

                                @JavascriptInterface
                                fun fail(code: String) {
                                    post { onCancel() }
                                }
                            },
                            "TCBridge",
                        )
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean = false

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?,
                            ): Boolean = true
                        }
                        loadDataWithBaseURL(
                            "https://yuanbao.tencent.com/",
                            html,
                            "text/html",
                            "utf-8",
                            null,
                        )
                    }
                },
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebLoginView(onCookie: (String) -> Unit, onFallback: (String) -> Unit) {
    var webRef by remember { mutableStateOf<WebView?>(null) }
    LaunchedEffect(webRef) {
        val wv = webRef ?: return@LaunchedEffect
        while (true) {
            delay(1200)
            val raw = CookieManager.getInstance()
                .getCookie("https://yuanbao.tencent.com").orEmpty()
            if (raw.contains("hy_token=")) {
                val uid = Regex("hy_user=([^;\\s]+)").find(raw)
                    ?.groupValues?.getOrNull(1).orEmpty()
                if (uid.isNotBlank() && !uid.startsWith("a_did_")) {
                    onCookie(raw)
                    break
                }
            }
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(Color.WHITE)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                settings.userAgentString = settings.userAgentString.replace("; wv)", ")")
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = false

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: android.webkit.WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true) onFallback("加载失败")
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?,
                    ): Boolean {
                        onFallback("渲染进程崩溃")
                        return true
                    }
                }
                loadUrl(YuanbaoLoginActivity.WEB_LOGIN_URL)
                webRef = this
            }
        },
    )
}
