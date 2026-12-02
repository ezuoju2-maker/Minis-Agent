package com.openminis.app.auth

import android.content.Context
import com.openminis.app.data.repository.ProviderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object WorkBuddyPlatformApi : BuiltInPlatformApi {

    private var appContext: Context? = null

    override val displayName: String = "WorkBuddy"

    override val supportsCheckin: Boolean = true

    override val regions: List<BuiltInRegion> = listOf(
        BuiltInRegion("domestic", "国内版"),
        BuiltInRegion("international", "国际版"),
    )

    fun bind(context: Context) {
        appContext = context.applicationContext
    }

    private fun sessionOf(state: BuiltInAccount): WorkBuddyApi.LoginSession = WorkBuddyApi.LoginSession(
        region = state.region,
        backend = state.extra["backend"] ?: WorkBuddyApi.DOMESTIC_BACKEND,
        domain = state.extra["domain"] ?: WorkBuddyApi.DOMESTIC_DOMAIN,
        state = state.extra["login_state"].orEmpty(),
        authUrl = state.extra["auth_url"].orEmpty(),
    )

    private fun accountOf(state: BuiltInAccount): WorkBuddyApi.Account = WorkBuddyApi.Account(
        accessToken = state.accessToken,
        refreshToken = state.refreshToken,
        uid = state.uid,
        domain = state.extra["domain"] ?: WorkBuddyApi.DOMESTIC_DOMAIN,
        enterpriseId = state.extra["enterprise_id"].orEmpty(),
        region = state.region,
        backend = state.extra["backend"] ?: WorkBuddyApi.DOMESTIC_BACKEND,
        conversationId = state.extra["conversation_id"].orEmpty(),
        nickname = state.nickname,
    )

    override suspend fun beginLogin(region: String): BuiltInLoginStart {
        val session = WorkBuddyApi.beginLogin(region)
        return BuiltInLoginStart(
            authUrl = session.authUrl,
            userCode = null,
            session = BuiltInAccount(
                platform = "workbuddy",
                accessToken = "",
                refreshToken = null,
                uid = "",
                region = session.region,
                extra = mapOf(
                    "backend" to session.backend,
                    "domain" to session.domain,
                    "login_state" to session.state,
                    "auth_url" to session.authUrl,
                ),
            ),
        )
    }

    override suspend fun pollLogin(state: BuiltInAccount): BuiltInAccount? =
        withContext(Dispatchers.IO) {
            val account = WorkBuddyApi.pollToken(sessionOf(state)) ?: return@withContext null
            val ctx = appContext
            if (ctx != null) {
                runCatching {
                    WorkBuddyOAuthManager.saveAccount(
                        ctx,
                        "workbuddy-builtin",
                        account,
                        ProviderRepository(ctx),
                    )
                }
            }
            BuiltInAccount(
                platform = "workbuddy",
                accessToken = account.accessToken,
                refreshToken = account.refreshToken,
                uid = account.uid,
                nickname = account.nickname,
                region = account.region,
                extra = mapOf(
                    "backend" to account.backend,
                    "domain" to account.domain,
                    "enterprise_id" to account.enterpriseId,
                    "conversation_id" to account.conversationId,
                ),
            )
        }

    override suspend fun refresh(account: BuiltInAccount): BuiltInAccount? = null

    override suspend fun fetchModels(account: BuiltInAccount): BuiltInModels =
        withContext(Dispatchers.IO) {
            val result = WorkBuddyApi.fetchModelsDetailed(accountOf(account))
            BuiltInModels(
                models = result.models.map { m ->
                    BuiltInModel(
                        id = m.id,
                        name = m.displayName,
                        vendor = m.vendor?.takeIf { it.isNotBlank() } ?: "WorkBuddy",
                        contextWindow = m.contextWindow,
                        maxOutputTokens = m.maxOutputTokens,
                        vision = m.supportsVision,
                        reasoning = m.supportsReasoning,
                        free = m.creditsPerCall == 0.0,
                        priceFactor = m.creditsPerCall?.takeIf { it > 0 },
                        recommended = m.recommended,
                        tools = m.supportsTools,
                        onlyReasoning = m.onlyReasoning,
                    )
                },
                error = result.error,
            )
        }

    override suspend fun fetchQuota(account: BuiltInAccount): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val acc = accountOf(account)
            val rows = mutableListOf<Pair<String, String>>()
            rows += "站点" to acc.domain
            val credits = runCatching { WorkBuddyApi.fetchCredits(acc) }.getOrNull()
            val remain = credits?.remaining
            val total = credits?.total
            remain?.let { rows += "剩余额度" to num(it) }
            total?.let { rows += "总额度" to num(it) }
            if (remain != null && total != null && total > 0) {
                rows += "已用占比" to num(((total - remain) / total * 100).coerceIn(0.0, 100.0))
            }
            credits?.packages?.firstOrNull { it.name.isNotBlank() }?.let { rows += "套餐" to it.name }
            credits?.expireAt?.takeIf { it > 0 }?.let { rows += "到期" to date(it) }
            rows
        }

    override suspend fun fetchCheckin(account: BuiltInAccount): BuiltInCheckin =
        withContext(Dispatchers.IO) {
            val acc = accountOf(account)
            val streak = runCatching { WorkBuddyApi.fetchStreak(acc) }.getOrNull()
            val heat = runCatching { WorkBuddyApi.fetchHeatmap(acc) }.getOrNull()
            if (streak == null && heat == null) {
                return@withContext BuiltInCheckin(error = "签到信息暂不可用")
            }
            val claimedDates = heat.orEmpty().filter { it.score > 0 }.map { it.date }.toSet()
            val points = heat.orEmpty().filter { it.score > 0 }.associate { it.date to it.score }
            val today = CheckinWeek.isoOf()
            val claimedToday = claimedDates.contains(today)
            val days = streak?.current ?: 0
            BuiltInCheckin(
                streak = days,
                canClaim = !claimedToday,
                claimedToday = claimedToday,
                week = CheckinWeek.build(claimedDates, today, !claimedToday, points),
                pointsToday = points[today] ?: 0,
                message = when {
                    claimedToday -> "今日已签到"
                    days > 0 -> "连续 $days 天"
                    else -> null
                },
            )
        }

    override suspend fun claimCheckin(account: BuiltInAccount): BuiltInCheckin =
        withContext(Dispatchers.IO) {
            val acc = accountOf(account)
            val before = runCatching { WorkBuddyApi.fetchCredits(acc) }.getOrNull()?.remaining
            val result = try {
                WorkBuddyApi.checkin(acc, before)
            } catch (e: Exception) {
                return@withContext BuiltInCheckin(error = e.message ?: "签到失败")
            }
            val gained = result.gained
            val fresh = fetchCheckin(account)
            fresh.copy(
                message = when {
                    result.alreadyChecked -> "今日已签到"
                    gained != null && gained > 0 -> "签到成功 +${num(gained)}"
                    else -> "签到成功"
                },
                pointsToday = gained?.toInt() ?: fresh.pointsToday,
            )
        }

    private fun num(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString()
        else String.format("%.2f", v).trimEnd('0').trimEnd('.')

    private fun date(sec: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(sec * 1000))
}
