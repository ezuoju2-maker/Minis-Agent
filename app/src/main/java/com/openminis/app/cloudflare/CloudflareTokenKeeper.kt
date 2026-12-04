package com.openminis.app.cloudflare

import android.content.Context
import android.util.Log

/**
 * Cloudflare OAuth access tokens live about an hour. Without this the agent would
 * work after connecting and then fail with 401 an hour later, blaming the user's
 * config. This renews every stored account that is about to expire.
 */
object CloudflareTokenKeeper {

    private const val TAG = "CloudflareTokens"
    private const val REFRESH_WINDOW_MS = 10 * 60 * 1000L

    suspend fun refreshExpiring(context: Context) {
        val store = CloudflareAccounts(context)
        val now = System.currentTimeMillis()
        for (account in store.list()) {
            val (refreshToken, expiresAt) = store.secrets(account.slot)
            if (refreshToken.isBlank()) continue
            if (expiresAt > 0 && expiresAt - now > REFRESH_WINDOW_MS) continue
            val renewed = runCatching { CloudflareDeviceFlow.refresh(refreshToken) }.getOrNull() ?: continue
            store.secrets(account.slot, renewed.refreshToken, renewed.expiresAt)
            if (account.slot == store.activeSlot()) {
                store.updateActiveToken(renewed.accessToken, renewed.expiresAt)
            }
            Log.i(TAG, "renewed Cloudflare token for slot ${account.slot}")
        }
    }
}
