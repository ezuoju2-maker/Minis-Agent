package com.openminis.app.auth

import android.content.Context
import com.openminis.app.data.repository.ProviderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object WorkBuddyPlatformApi : BuiltInPlatformApi {

    private var appContext: Context? = null

    override val displayName: String = "WorkBuddy"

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
                        "builtin-workbuddy",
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
                        vendor = "WorkBuddy",
                        contextWindow = m.contextWindow,
                        maxOutputTokens = m.maxOutputTokens,
                        vision = m.supportsVision,
                        reasoning = m.supportsReasoning,
                    )
                },
                error = result.error,
            )
        }
}
