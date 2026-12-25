package com.openminis.app.github

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 设备授权流程的进程级会话。
 *
 * 之前轮询跑在页面的 rememberCoroutineScope 里：用户跳去浏览器输验证码，
 * 页面一旦被销毁（切后台、开新 Activity、返回重进）协程就没了，GitHub 那边
 * 已授权但本地永远收不到 token —— 表现就是"授权成功仍显示未连接"。
 *
 * 现在改成：device_code 落盘 + 轮询挂在进程级 scope，页面只做观察者，
 * 重进页面或回前台会自动接上还没结束的轮询。
 */
object GitHubDeviceSession {

    private const val TAG = "GitHubDeviceSession"
    private const val PREFS = "github_device_pending"

    data class State(
        val pending: GitHubDeviceFlow.Authorization? = null,
        val busy: Boolean = false,
        val error: String? = null,
        val done: GitHubAuth.Session? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null

    fun start(context: Context, clientId: String, scopes: String) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        _state.value = State(busy = true)
        job = scope.launch {
            try {
                val auth = GitHubDeviceFlow.start(clientId, scopes)
                persistPending(app, auth, scopes)
                _state.value = State(pending = auth, busy = true)
                finishWithToken(app, GitHubDeviceFlow.await(clientId, auth))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "device flow failed: ${e.message}")
                clearPending(app)
                _state.value = State(error = e.message ?: "授权失败，请重试")
            }
        }
    }

    /** 回到页面/回前台时调用：有未过期的 device_code 就接着轮询。 */
    fun resumeIfPending(context: Context) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        val saved = readPending(app) ?: return
        _state.value = State(pending = saved.auth, busy = true)
        job = scope.launch {
            try {
                finishWithToken(app, GitHubDeviceFlow.await(saved.clientId, saved.auth))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "resume poll failed: ${e.message}")
                clearPending(app)
                _state.value = State(error = e.message ?: "授权已失效，请重新发起")
            }
        }
    }

    fun cancel(context: Context) {
        job?.cancel()
        job = null
        clearPending(context.applicationContext)
        _state.value = State()
    }

    private suspend fun finishWithToken(app: Context, done: GitHubDeviceFlow.PollResult.Done) {
        val auth = GitHubAuth(app)
        // 先落盘：令牌一旦拿到就必须留下，资料取不到不影响连通性。
        auth.save(token = done.token, login = "", name = "", scopes = done.scopes, kind = "oauth")
        clearPending(app)
        _state.value = State(done = auth.session())

        val reply = runCatching { GitHubApi(done.token).request("GET", "/user") }.getOrNull()
        val json = reply?.let { runCatching { JSONObject(it.body) }.getOrNull() }
        val login = json?.optString("login", "").orEmpty()
        val name = json?.optString("name", "").orEmpty()
        if (login.isNotEmpty()) {
            auth.save(done.token, login, name, done.scopes, "oauth")
            _state.value = State(done = auth.session())
        }
        Log.i(TAG, "授权完成 login=${login.ifEmpty { "(资料未取到)" }}")
    }

    private data class Saved(val auth: GitHubDeviceFlow.Authorization, val clientId: String)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun persistPending(context: Context, auth: GitHubDeviceFlow.Authorization, clientId: String) {
        prefs(context).edit()
            .putString("device_code", auth.deviceCode)
            .putString("user_code", auth.userCode)
            .putString("verification_uri", auth.verificationUri)
            .putString("verification_uri_complete", auth.verificationUriComplete)
            .putLong("expires_in", auth.expiresInSeconds)
            .putLong("interval", auth.intervalSeconds)
            .putLong("started_at", System.currentTimeMillis())
            .putString("client_id", clientId)
            .apply()
    }

    private fun readPending(context: Context): Saved? {
        val p = prefs(context)
        val code = p.getString("device_code", null) ?: return null
        val startedAt = p.getLong("started_at", 0L)
        val expiresIn = p.getLong("expires_in", 900L)
        if (System.currentTimeMillis() > startedAt + expiresIn * 1000L) {
            clearPending(context)
            return null
        }
        return Saved(
            auth = GitHubDeviceFlow.Authorization(
                deviceCode = code,
                userCode = p.getString("user_code", "").orEmpty(),
                verificationUri = p.getString("verification_uri", GitHubDeviceFlow.OPEN_URL)
                    ?: GitHubDeviceFlow.OPEN_URL,
                verificationUriComplete = p.getString("verification_uri_complete", null),
                expiresInSeconds = expiresIn,
                intervalSeconds = p.getLong("interval", 5L),
            ),
            clientId = p.getString("client_id", "").orEmpty(),
        )
    }

    private fun clearPending(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
