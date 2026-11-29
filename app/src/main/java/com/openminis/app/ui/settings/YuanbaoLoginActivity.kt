package com.openminis.app.ui.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope

class YuanbaoLoginActivity : ComponentActivity() {

    companion object {
        const val EXTRA_COOKIE = "cookie"
        private const val LOGIN_URL = "https://yuanbao.tencent.com/chat/naQivTmsDa"
    }

    private var web: WebView? = null
    private var hint: TextView? = null
    private var attempts = 0
    private var finishedOnce = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        val back = TextView(this).apply {
            text = "←"
            textSize = 22f
            setTextColor(Color.parseColor("#222222"))
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { finish() }
        }
        val addr = TextView(this).apply {
            text = "yuanbao.tencent.com"
            textSize = 12f
            setTextColor(Color.parseColor("#6B7280"))
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(Color.parseColor("#F2F3F5"))
        }
        val refresh = TextView(this).apply {
            text = "↻"
            textSize = 18f
            setTextColor(Color.parseColor("#6B7280"))
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { web?.reload() }
        }
        bar.addView(back, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        bar.addView(addr, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
            val m = dp(6)
            setMargins(m, 0, m, 0)
        })
        bar.addView(refresh, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

        val status = TextView(this).apply {
            text = "正在打开元宝…"
            textSize = 12f
            setTextColor(Color.parseColor("#2F6FED"))
            setPadding(dp(16), dp(6), dp(16), dp(6))
        }
        hint = status

        val wv = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadsImagesAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.userAgentString = settings.userAgentString.replace("; wv)", ")")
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
                        val i = Intent.parseUri(u, Intent.URI_INTENT_SCHEME)
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(i)
                    }.onFailure {
                        runCatching {
                            startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(u))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    status.text = "正在打开元宝…"
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (view == null) return
                    view.postDelayed({
                        view.evaluateJavascript(
                            "(function(){try{var b=document.body;if(!b){return 0;}" +
                                "return b.innerText.trim().length;}catch(e){return -1;}})()",
                        ) { value ->
                            val n = value?.trim('"')?.toIntOrNull() ?: 0
                            if (n > 20) {
                                status.text = "扫码或输入手机验证码，登录成功后自动返回"
                            } else if (attempts < 2) {
                                attempts += 1
                                status.text = "页面没有显示出来，正在第 $attempts 次重试"
                                view.postDelayed({ view.reload() }, 1200L)
                            } else {
                                status.text = "网页没有渲染出来，请把系统的 Android System WebView 更新到最新版后重试"
                            }
                        }
                    }, 1500L)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true) {
                        status.text = "网页加载失败：" + (error?.description ?: "网络错误") + "，点右上角刷新重试"
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    status.text = "网页渲染进程崩溃，请返回后重新进入"
                    return true
                }
            }
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (newProgress >= 60) {
                        status.text = "页面已加载 $newProgress%"
                    }
                }
            }
        }
        web = wv

        root.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(wv, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, b.top, 0, b.bottom)
            insets
        }

        wv.loadUrl(LOGIN_URL)
        watchCookie()
    }

    private fun watchCookie() {
        lifecycleScope.launch {
            while (!finishedOnce) {
                delay(1200)
                val raw = CookieManager.getInstance().getCookie("https://yuanbao.tencent.com").orEmpty()
                if (raw.contains("hy_token=")) {
                    val user = Regex("hy_user=([^;\\s]+)").find(raw)?.groupValues?.getOrNull(1).orEmpty()
                    if (user.isNotBlank() && !user.startsWith("a_did_")) {
                        finishedOnce = true
                        hint?.text = "登录成功，正在返回…"
                        delay(250)
                        setResult(RESULT_OK, Intent().putExtra(EXTRA_COOKIE, raw))
                        finish()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        runCatching {
            web?.let {
                it.loadUrl("about:blank")
                it.stopLoading()
                it.destroy()
            }
        }
        web = null
        super.onDestroy()
    }
}
