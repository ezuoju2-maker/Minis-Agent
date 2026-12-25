package com.openminis.app.auth

data class BuiltInAccount(
    val platform: String,
    val accessToken: String,
    val refreshToken: String?,
    val uid: String,
    val nickname: String = "",
    val expiresAt: Long = 0L,
    val region: String = BuiltInRegion.DEFAULT,
    val extra: Map<String, String> = emptyMap(),
)

data class BuiltInRegion(val id: String, val label: String) {
    companion object {
        val CN = BuiltInRegion("cn", "国内版")
        val INTL = BuiltInRegion("intl", "国际版")
        const val DEFAULT = "cn"

        val SINGLE = BuiltInRegion(DEFAULT, "")
    }
}

data class BuiltInLoginStart(
    val authUrl: String,
    val userCode: String? = null,
    val session: BuiltInAccount = BuiltInAccount("", "", null, ""),
)

data class BuiltInModel(
    val id: String,
    val name: String,
    val vendor: String? = null,
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null,
    val vision: Boolean = false,
    val reasoning: Boolean = false,
    val free: Boolean = false,
    val priceFactor: Double? = null,
    val recommended: Boolean = false,
    val tools: Boolean = false,
    val onlyReasoning: Boolean = false,
    /** 官方支持的思考强度档位（low/medium/high/xhigh/max），空表示只有开/关。 */
    val reasoningLevels: List<String> = emptyList(),
    /** 可选的计费标签（如 DeepAI 的 "10 Theos"），空表示不显示。 */
    val tag: String? = null,
)

data class BuiltInModels(val models: List<BuiltInModel>, val error: String? = null)

data class CheckinDay(
    val dayNo: Int,
    val points: Int,
    val bonusPoints: Int = 0,
    val isToday: Boolean = false,
    val state: String,
)

data class CheckinWeekDay(
    val date: String,
    val weekday: Int,
    val state: String,
    val points: Int = 0,
)

data class BuiltInCheckin(
    val days: List<CheckinDay> = emptyList(),
    val streak: Int = 0,
    val canClaim: Boolean = false,
    val claimedToday: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val week: List<CheckinWeekDay> = emptyList(),
    val pointsToday: Int = 0,
)

interface BuiltInPlatformApi {
    val supportsCheckin: Boolean get() = false
    val displayName: String

    val regions: List<BuiltInRegion> get() = listOf(BuiltInRegion.SINGLE)

    val webLoginUrl: String? get() = null

    suspend fun loginWithCookie(cookie: String): BuiltInAccount? = null

    suspend fun beginLogin(region: String = BuiltInRegion.DEFAULT): BuiltInLoginStart

    val pollNote: String? get() = null

    suspend fun pollLogin(state: BuiltInAccount): BuiltInAccount?

    suspend fun refresh(account: BuiltInAccount): BuiltInAccount?

    suspend fun fetchModels(account: BuiltInAccount): BuiltInModels

    suspend fun fetchQuota(account: BuiltInAccount): List<Pair<String, String>> = emptyList()

    suspend fun fetchCheckin(account: BuiltInAccount): BuiltInCheckin = BuiltInCheckin()

    suspend fun claimCheckin(account: BuiltInAccount): BuiltInCheckin = BuiltInCheckin()
}
