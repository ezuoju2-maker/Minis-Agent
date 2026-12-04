package com.openminis.app.network

import com.openminis.app.logging.AppLogger
import com.openminis.app.data.model.LLMError
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 登录态账号的「稳用」闸门：同一账号串行、请求间隔、日上限、429/风控退避。
 *
 * 目的不是绕过平台风控，而是让 App 的行为接近正常用户：不并发轰接口、不刷新过快、
 * 被限速就退避、碰到验证就停下来让本人处理。这样账号才不容易被判定异常。
 */
object SessionGuard {

    private const val TAG = "SessionGuard"
    private const val MIN_GAP_MS = 1_500L
    private const val DAILY_CAP = 600
    private const val MAX_COOLDOWN_MS = 15 * 60_000L

    private val locks = ConcurrentHashMap<String, Mutex>()
    private val lastAt = ConcurrentHashMap<String, Long>()
    private val cooldownUntil = ConcurrentHashMap<String, Long>()
    private val cooldownStep = ConcurrentHashMap<String, Int>()
    private val dailyKey = ConcurrentHashMap<String, String>()
    private val dailyCount = ConcurrentHashMap<String, Int>()
    private val needsVerify = ConcurrentHashMap<String, Long>()

    private fun lockOf(host: String) = locks.getOrPut(host) { Mutex() }

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun rollDay(host: String) {
        val d = today()
        if (dailyKey[host] != d) {
            dailyKey[host] = d
            dailyCount[host] = 0
        }
    }

    /** 请求前调用：串行 + 间隔 + 冷却 + 日上限，触发时抛可读错误而不是硬打。 */
    suspend fun acquire(host: String, gapMs: Long = MIN_GAP_MS) {
        lockOf(host).withLock {
            needsVerify[host]?.let { until ->
                val left = until - System.currentTimeMillis()
                if (left > 0) {
                    throw LLMError.ProviderError(
                        "该账号需要在官方页面完成一次人机验证，已暂停 ${left / 1000}s。请打开对应平台网页完成验证后再试。",
                    )
                } else {
                    needsVerify.remove(host)
                }
            }
            cooldownUntil[host]?.let { until ->
                val left = until - System.currentTimeMillis()
                if (left > 0) {
                    throw LLMError.RateLimited()
                } else {
                    cooldownUntil.remove(host)
                }
            }
            rollDay(host)
            val used = dailyCount[host] ?: 0
            if (used >= DAILY_CAP) {
                throw LLMError.RateLimited()
            }
            val since = System.currentTimeMillis() - (lastAt[host] ?: 0L)
            if (since in 0 until gapMs) delay(gapMs - since)
            lastAt[host] = System.currentTimeMillis()
            dailyCount[host] = used + 1
        }
    }

    private val syncLocks = ConcurrentHashMap<String, Any>()

    /** 同步版：给阻塞式调用点用（内部实现与 acquire 一致）。 */
    fun acquireBlocking(host: String, gapMs: Long = MIN_GAP_MS) {
        synchronized(syncLocks.getOrPut(host) { Any() }) {
            needsVerify[host]?.let { until ->
                val left = until - System.currentTimeMillis()
                if (left > 0) throw LLMError.ProviderError(
                    "该账号需要在官方页面完成一次人机验证，已暂停 ${left / 1000}s。",
                )
                needsVerify.remove(host)
            }
            cooldownUntil[host]?.let { until ->
                val left = until - System.currentTimeMillis()
                if (left > 0) throw LLMError.RateLimited()
                cooldownUntil.remove(host)
            }
            rollDay(host)
            val used = dailyCount[host] ?: 0
            if (used >= DAILY_CAP) throw LLMError.RateLimited()
            val since = System.currentTimeMillis() - (lastAt[host] ?: 0L)
            if (since in 0 until gapMs) {
                runCatching { Thread.sleep(gapMs - since) }
            }
            lastAt[host] = System.currentTimeMillis()
            dailyCount[host] = used + 1
        }
    }

    /** 请求后调用：429 指数退避，风控/验证类响应直接停。 */
    fun observe(host: String, statusCode: Int, body: String) {
        val text = body.lowercase()
        if (statusCode == 429) {
            val step = (cooldownStep[host] ?: 0) + 1
            cooldownStep[host] = step
            val wait = minOf(MAX_COOLDOWN_MS, 30_000L * (1L shl minOf(step - 1, 4)))
            cooldownUntil[host] = System.currentTimeMillis() + wait
            AppLogger.warning(TAG, "[$host] 429 -> cooldown ${wait / 1000}s (step $step)")
            return
        }
        val risky = statusCode == 403 || statusCode == 418 ||
            listOf("captcha", "verify", "verification", "risk", "frequen", "too many",
                "人机验证", "验证码", "操作频繁", "请求过于频繁", "异常").any { text.contains(it) }
        if (risky) {
            needsVerify[host] = System.currentTimeMillis() + 15 * 60_000L
            AppLogger.warning(TAG, "[$host] risk-control signal (HTTP $statusCode) -> pause 15min, ask user to verify")
            return
        }
        if (statusCode in 200..299) {
            cooldownStep[host] = 0
        }
    }

    fun reset(host: String) {
        cooldownUntil.remove(host)
        cooldownStep.remove(host)
        needsVerify.remove(host)
    }

    fun status(host: String): String {
        val now = System.currentTimeMillis()
        needsVerify[host]?.let { if (it > now) return "需验证 ${(it - now) / 1000}s" }
        cooldownUntil[host]?.let { if (it > now) return "冷却 ${(it - now) / 1000}s" }
        rollDay(host)
        return "正常 ${dailyCount[host] ?: 0}/$DAILY_CAP"
    }
}
