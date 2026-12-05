package com.openminis.app.cloudflare

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Cloudflare OAuth access tokens live about an hour. Without this the agent would
 * work right after connecting and then fail with 401 an hour later, blaming the
 * user's config. Two things keep that from happening:
 *
 *  - a background tick every 15 minutes, so a long task never outlives its token;
 *  - a refresh at app start and whenever the connectors screen opens.
 *
 * A grant Cloudflare refuses is marked dead instead of being retried forever, so the
 * UI can say "needs authorising again" rather than pretending the account is fine.
 */
object CloudflareTokenKeeper {

    private const val TAG = "CloudflareTokens"
    private const val REFRESH_WINDOW_MS = 10 * 60 * 1000L
    private const val TICK_MS = 15 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var ticking = false

    fun startPeriodic(context: Context) {
        val app = context.applicationContext
        if (ticking) return
        ticking = true
        scope.launch {
            while (true) {
                runCatching { refreshExpiring(app) }
                    .onFailure { Log.w(TAG, "scheduled refresh failed: ${it.message}") }
                delay(TICK_MS)
            }
        }
    }

    suspend fun refreshExpiring(context: Context) {
        val store = CloudflareAccounts(context)
        val now = System.currentTimeMillis()
        for (account in store.list()) {
            val (refreshToken, expiresAt) = store.secrets(account.slot)
            if (refreshToken.isBlank()) continue
            if (expiresAt > 0 && expiresAt - now > REFRESH_WINDOW_MS) continue
            when (val renewed = CloudflareDeviceFlow.refreshDetailed(refreshToken)) {
                is CloudflareDeviceFlow.Refresh.Ok -> {
                    // Refresh tokens rotate: persist the new one or the next renewal fails.
                    store.secrets(account.slot, renewed.token.refreshToken, renewed.token.expiresAt)
                    store.writeAccessToken(account.slot, renewed.token.accessToken, renewed.token.expiresAt)
                    store.clearDead(account.slot)
                    Log.i(TAG, "renewed Cloudflare token for slot ${account.slot}")
                }
                is CloudflareDeviceFlow.Refresh.Rejected -> {
                    store.markDead(account.slot, renewed.detail)
                    Log.w(TAG, "slot ${account.slot} needs re-authorisation: ${renewed.detail}")
                }
                is CloudflareDeviceFlow.Refresh.Transient -> {
                    // Network wobble: keep the old token, the next tick retries.
                    Log.w(TAG, "slot ${account.slot} refresh postponed: ${renewed.detail}")
                }
            }
        }
    }
}
