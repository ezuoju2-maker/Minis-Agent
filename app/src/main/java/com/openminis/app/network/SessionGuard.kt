package com.openminis.app.network

import com.openminis.app.data.model.LLMError
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * 登录态账号的「稳用」闸门：不是绕过风控，而是让请求节奏像正常用户。
 *
 * - 同账号串行：一个平台同时只允许一个在途请求
 * - 间隔 + 抖动：默认 1.5s，±15% 抖动，避免机械等距
 * - 自适应降速：被 429 后间隔放大，连续成功再逐步回落
 * - 日上限：单账号 600 次/天，跨天重置
 * - 429 指数退避：30s 起翻倍，上限 15 分钟
 * - 连续失败熔断：连续 5 次非 2xx（非 429）暂停 5 分钟，防止死循环刷接口
 * - 风控/验证信号：403、418 或响应含 captcha/verify/risk/频率/验证码 等，暂停 15 分钟并提示本人去官方页面验证
 */
object SessionGuard {

    private const val TAG = "SessionGuard"
    private const val BASE_GAP_MS = 1_500L
    private const val MAX_GAP_MS = 6_000L
    private const val DAILY_CAP = 600

    /** 每个平台单独的节奏：对话越重、额度越紧，间隔越大、日上限越低。 */
    private data class Profile(val gapMs: Long, val dailyCap: Int)

    private fun profileOf(host: String): Profile = when (host) {
        "qoder" -> Profile(1_500L, 600)
        "workbuddy" -> Profile(1_200L, 800)
        "minimax" -> Profile(800L, 1_500)
        "kimi" -> Profile(1_500L, 600)
        "deepseek" -> Profile(1_500L, 600)
        "doubao" -> Profile(2_000L, 500)
        "glm" -> Profile(1_800L, 500)
        "qwen" -> Profile(1_800L, 500)
        "mimo" -> Profile(2_000L, 400)
        else -> Profile(BASE_GAP_MS, DAILY_CAP)
    }
    private const val MAX_COOLDOWN_MS = 15 * 60_000L
    private const val BREAKER_FAILS = 5
    private const val BREAKER_MS = 5 * 60_000L

    private val locks = ConcurrentHashMap<String, Mutex>()
    private val syncLocks = ConcurrentHashMap<String, Any>()
    private val lastAt = ConcurrentHashMap<String, Long>()
    private val gapMs = ConcurrentHashMap<String, Long>()
    private val cooldownUntil = ConcurrentHashMap<String, Long>()
    private val cooldownStep = ConcurrentHashMap<String, Int>()
    private val failStreak = ConcurrentHashMap<String, Int>()
    private val dailyKey = ConcurrentHashMap<String, String>()
    private val dailyCount = ConcurrentHashMap<String, Int>()
    private val needsVerify = ConcurrentHashMap<String, Long>()

    private fun lockOf(host: String) = locks.getOrPut(host) { Mutex() }

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun rollDay(host: String) {
        val d = today()
        if (dailyKey[host] != d) {
            dailyKey[host] = d
            dailyCount[host] = 0
        }
    }

    /** 当前该账号应等待的间隔：基础值 + 自适应放大 + 随机抖动。 */
    private fun nextGap(host: String): Long {
        val g = gapMs[host] ?: profileOf(host).gapMs
        val jitter = (g * 0.15).toLong()
        return (g + Random.nextLong(-jitter, jitter + 1)).coerceIn(600L, MAX_GAP_MS)
    }

    private fun precheck(host: String) {
        val cap = profileOf(host).dailyCap
        needsVerify[host]?.let { until ->
            val left = until - System.currentTimeMillis()
            if (left > 0) {
                throw LLMError.ProviderError(
                    "该账号需要完成一次人机验证，已暂停 ${left / 1000}s。请打开对应平台网页验证后再试。",
                )
            }
            needsVerify.remove(host)
        }
        cooldownUntil[host]?.let { until ->
            val left = until - System.currentTimeMillis()
            if (left > 0) {
                throw LLMError.ProviderError(
                    "请求过于频繁，已自动暂停 ${left / 1000}s 以保护账号，请稍后重试。",
                )
            }
            cooldownUntil.remove(host)
        }
        rollDay(host)
        if ((dailyCount[host] ?: 0) >= cap) {
            throw LLMError.ProviderError("该账号今日请求已达 $cap 次上限，明日自动恢复。")
        }
    }

    private fun markUsed(host: String) {
        dailyCount[host] = (dailyCount[host] ?: 0) + 1
        lastAt[host] = System.currentTimeMillis()
    }

    /** 请求前调用（挂起版）：串行 + 间隔 + 冷却 + 日上限。 */
    suspend fun acquire(host: String, gapMs: Long? = null) {
        lockOf(host).withLock {
            precheck(host)
            val target = gapMs ?: nextGap(host)
            val since = System.currentTimeMillis() - (lastAt[host] ?: 0L)
            if (since in 0 until target) delay(target - since)
            markUsed(host)
        }
    }

    /** 请求前调用（阻塞版）：给 OkHttp 同步调用点用。 */
    fun acquireBlocking(host: String, gapMs: Long? = null) {
        synchronized(syncLocks.getOrPut(host) { Any() }) {
            precheck(host)
            val target = gapMs ?: nextGap(host)
            val since = System.currentTimeMillis() - (lastAt[host] ?: 0L)
            if (since in 0 until target) runCatching { Thread.sleep(target - since) }
            markUsed(host)
        }
    }

    /** 请求后调用：429 退避、风控即停、连续失败熔断、成功则降速回落。 */
    fun observe(host: String, statusCode: Int, body: String) {
        val text = body.lowercase()
        if (statusCode == 429) {
            val step = (cooldownStep[host] ?: 0) + 1
            cooldownStep[host] = step
            val wait = minOf(MAX_COOLDOWN_MS, 30_000L * (1L shl minOf(step - 1, 4)))
            cooldownUntil[host] = System.currentTimeMillis() + wait
            // 被限速说明节奏仍偏快：放大后续基础间隔
            val base = profileOf(host).gapMs
            gapMs[host] = minOf(MAX_GAP_MS, ((gapMs[host] ?: base) * 1.5).toLong())
            AppLogger.warning(TAG, "[$host] 429 -> pause ${wait / 1000}s, gap=${gapMs[host]}ms")
            return
        }
        val risky = statusCode == 403 || statusCode == 418 ||
            listOf(
                "captcha", "verify", "verification", "risk", "frequen", "too many",
                "人机验证", "验证码", "操作频繁", "请求过于频繁", "异常",
            ).any { text.contains(it) }
        if (risky) {
            needsVerify[host] = System.currentTimeMillis() + 15 * 60_000L
            AppLogger.warning(TAG, "[$host] risk signal (HTTP $statusCode) -> pause 15min")
            return
        }
        if (statusCode in 200..299) {
            cooldownStep[host] = 0
            failStreak[host] = 0
            // 连续成功后逐步恢复速度，但不低于基础间隔
            val base = profileOf(host).gapMs
            val g = gapMs[host] ?: base
            if (g > base) gapMs[host] = maxOf(base, (g * 0.8).toLong())
            return
        }
        val fails = (failStreak[host] ?: 0) + 1
        failStreak[host] = fails
        if (fails >= BREAKER_FAILS) {
            cooldownUntil[host] = System.currentTimeMillis() + BREAKER_MS
            failStreak[host] = 0
            AppLogger.warning(TAG, "[$host] $fails consecutive failures -> breaker ${BREAKER_MS / 1000}s")
        }
    }

    fun reset(host: String) {
        cooldownUntil.remove(host)
        cooldownStep.remove(host)
        needsVerify.remove(host)
        failStreak.remove(host)
        gapMs.remove(host)
    }

    /** 给 UI 用的一行状态：正常 12/600 · 间隔 1.6s / 冷却 42s / 需验证 12m。 */
    fun status(host: String): String {
        val now = System.currentTimeMillis()
        needsVerify[host]?.let { if (it > now) return "需验证 ${(it - now) / 1000}s" }
        cooldownUntil[host]?.let { if (it > now) return "已暂停 ${(it - now) / 1000}s" }
        rollDay(host)
        val p = profileOf(host)
        val g = (gapMs[host] ?: p.gapMs) / 1000.0
        return "正常 ${dailyCount[host] ?: 0}/${p.dailyCap} · ${String.format(Locale.US, "%.1f", g)}s"
    }
}
