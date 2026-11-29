package com.openminis.app.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object YuanbaoPlatformApi : BuiltInPlatformApi {
    override val displayName: String = "元宝"

    override val regions: List<BuiltInRegion> = listOf(BuiltInRegion.SINGLE)

    override val webLoginUrl: String = "https://yuanbao.tencent.com/chat/naQivTmsDa"

    override suspend fun beginLogin(region: String): BuiltInLoginStart =
        BuiltInLoginStart(authUrl = webLoginUrl)

    override suspend fun pollLogin(state: BuiltInAccount): BuiltInAccount? = null

    override suspend fun loginWithCookie(cookie: String): BuiltInAccount? {
        val session = YuanbaoApi.sessionOf(cookie) ?: return null
        if (session.anonymous) return null
        val info = withContext(Dispatchers.IO) {
            runCatching { YuanbaoApi.userInfo(session, null) }.getOrNull()
        } ?: return null
        if (info.anonymous) return null
        return BuiltInAccount(
            platform = "yuanbao",
            accessToken = session.cookie,
            refreshToken = null,
            uid = info.userId.ifBlank { session.userId },
            nickname = info.nickname,
            region = BuiltInRegion.DEFAULT,
        )
    }

    suspend fun isSignedIn(account: BuiltInAccount): Boolean? {
        val session = YuanbaoApi.sessionOf(account.accessToken) ?: return false
        if (session.anonymous) return false
        val info = runCatching { YuanbaoApi.userInfo(session, null) }.getOrNull() ?: return null
        return !info.anonymous
    }

    override suspend fun refresh(account: BuiltInAccount): BuiltInAccount? {
        val session = YuanbaoApi.sessionOf(account.accessToken) ?: return null
        val info = runCatching { YuanbaoApi.userInfo(session, null) }.getOrNull() ?: return null
        if (info.anonymous) return null
        return account.copy(
            uid = info.userId.ifBlank { account.uid },
            nickname = info.nickname.ifBlank { account.nickname },
        )
    }

    override suspend fun fetchModels(account: BuiltInAccount): BuiltInModels {
        val session = YuanbaoApi.sessionOf(account.accessToken)
            ?: return BuiltInModels(emptyList(), "登录态已失效，请重新登录")
        if (session.anonymous) {
            return BuiltInModels(emptyList(), "当前是未登录的匿名状态，请重新登录并完成扫码或验证码登录")
        }
        val info = runCatching { YuanbaoApi.userInfo(session, null) }.getOrNull()
        if (info != null && info.anonymous) {
            return BuiltInModels(emptyList(), "当前是未登录的匿名状态，请重新登录并完成扫码或验证码登录")
        }
        val models = YuanbaoApi.fetchModels(session, null)
        if (models.isEmpty()) {
            return BuiltInModels(emptyList(), "登录态可能已过期，没有取到该账号的模型目录，请重新登录后再刷新")
        }
        return BuiltInModels(
            models = models.map { m ->
                BuiltInModel(
                    id = m.id,
                    name = m.displayName,
                    vendor = "元宝",
                    tools = true,
                    reasoning = m.supportsReasoning == true,
                )
            },
        )
    }
}
