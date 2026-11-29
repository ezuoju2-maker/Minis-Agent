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
        val nickname = withContext(Dispatchers.IO) {
            runCatching { YuanbaoApi.nicknameOf(session, null) }.getOrNull().orEmpty()
        }
        return BuiltInAccount(
            platform = "yuanbao",
            accessToken = session.cookie,
            refreshToken = null,
            uid = session.userId,
            nickname = nickname,
            region = BuiltInRegion.DEFAULT,
        )
    }

    override suspend fun refresh(account: BuiltInAccount): BuiltInAccount? {
        val session = YuanbaoApi.sessionOf(account.accessToken) ?: return null
        val nickname = runCatching { YuanbaoApi.nicknameOf(session, null) }.getOrNull().orEmpty()
        return account.copy(nickname = nickname.ifBlank { account.nickname })
    }

    override suspend fun fetchModels(account: BuiltInAccount): BuiltInModels {
        val session = YuanbaoApi.sessionOf(account.accessToken)
            ?: return BuiltInModels(emptyList(), "登录态已失效，请重新登录元宝")
        val models = YuanbaoApi.fetchModels(session, null)
        if (models.isEmpty()) {
            return BuiltInModels(emptyList(), "没有取到该账号可用的模型，请稍后刷新或重新登录")
        }
        return BuiltInModels(
            models = models.map { m ->
                BuiltInModel(
                    id = m.id,
                    name = m.displayName,
                    vendor = "腾讯元宝",
                    tools = true,
                )
            },
        )
    }
}
