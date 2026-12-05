package com.openminis.app.cloudflare

import android.content.Context
import com.openminis.app.data.repository.EnvVarRepository

class CloudflareAccounts(context: Context) {

    data class Account(
        val slot: Int,
        val name: String,
        val accountId: String,
        val token: String,
    ) {
        val tokenKey: String get() = if (slot == 1) "CLOUDFLARE_API_TOKEN" else "CLOUDFLARE_API_TOKEN_$slot"
        val accountKey: String get() = if (slot == 1) "CLOUDFLARE_ACCOUNT_ID" else "CLOUDFLARE_ACCOUNT_ID_$slot"
    }

    private val appContext = context.applicationContext
    private val repo = EnvVarRepository(appContext)

    fun list(): List<Account> {
        val entries = repo.entries.value
        return entries.mapNotNull { e ->
            val m = TOKEN_KEY.matchEntire(e.key) ?: return@mapNotNull null
            if (!e.enabled) return@mapNotNull null
            val slot = m.groupValues[1].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 1
            val token = repo.getValue(e.key) ?: return@mapNotNull null
            if (token.isBlank()) return@mapNotNull null
            val note = e.note.removePrefix("Cloudflare").removePrefix(" · ").trim()
            val accountId = repo.getValue(idKey(slot)) ?: ""
            Account(
                slot = slot,
                name = note.ifEmpty { accountId.ifEmpty { "账号 $slot" } },
                accountId = accountId,
                token = token,
            )
        }.sortedBy { it.slot }
    }

    fun activeSlot(): Int = prefs().getInt(KEY_ACTIVE, 1)

    fun add(
        name: String,
        token: String,
        accountId: String,
        refreshToken: String = "",
        expiresAt: Long = 0L,
    ) {
        val used = list().map { it.slot }.toSet()
        var slot = 1
        while (slot in used) slot += 1
        val note = "Cloudflare · " + name.ifEmpty { "账号 $slot" }
        put(slotToken(slot), token, note)
        if (accountId.isNotEmpty()) put(idKey(slot), accountId, note)
        secrets(slot, refreshToken, expiresAt)
        clearDead(slot)
        if (slot == 1) markActive(1)
    }

    /** Refresh token and expiry live beside the accounts, never in the visible env vars. */
    fun secrets(slot: Int): Pair<String, Long> = prefs()
        .getString("rt_$slot", "").orEmpty() to prefs().getLong("exp_$slot", 0L)

    fun secrets(slot: Int, refreshToken: String, expiresAt: Long) {
        prefs().edit().putString("rt_$slot", refreshToken).putLong("exp_$slot", expiresAt).apply()
    }

    fun updateActiveToken(token: String, expiresAt: Long) = writeAccessToken(activeSlot(), token, expiresAt)

    /**
     * Write a renewed access token into the variable the sandbox reads. This used to be
     * active-slot only, so a second account kept an hour-old token in its env var and
     * failed with 401 while the connector still showed it as connected.
     */
    fun writeAccessToken(slot: Int, token: String, expiresAt: Long) {
        if (slot <= 0) return
        val account = list().firstOrNull { it.slot == slot }
        put(slotToken(slot), token, "Cloudflare · " + (account?.name ?: "账号 $slot"))
        if (account != null && account.accountId.isNotEmpty()) put(idKey(slot), account.accountId, "Cloudflare")
        prefs().edit().putLong("exp_$slot", expiresAt).apply()
    }

    /** A refresh that Cloudflare refused: the grant is gone, the user has to authorise again. */
    fun markDead(slot: Int, reason: String) {
        prefs().edit().putString("dead_$slot", reason.ifEmpty { "授权已失效" }).apply()
    }

    fun clearDead(slot: Int) {
        prefs().edit().remove("dead_$slot").apply()
    }

    fun deadReason(slot: Int): String = prefs().getString("dead_$slot", "").orEmpty()

    fun needsReauth(slot: Int): Boolean = deadReason(slot).isNotEmpty()

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun remove(slot: Int) {
        repo.entries.value.filter { e ->
            e.key.equals(slotToken(slot), ignoreCase = true) || e.key.equals(idKey(slot), ignoreCase = true)
        }.forEach { repo.delete(it.id) }
        prefs().edit().remove("rt_$slot").remove("exp_$slot").remove("dead_$slot").apply()
        if (activeSlot() == slot) {
            val next = list().firstOrNull()?.slot
            if (next != null) markActive(next) else markActive(0)
        }
    }

    fun setActive(slot: Int) {
        val target = list().firstOrNull { it.slot == slot } ?: return
        put("CLOUDFLARE_API_TOKEN", target.token, "Cloudflare · " + target.name)
        if (target.accountId.isNotEmpty()) put("CLOUDFLARE_ACCOUNT_ID", target.accountId, "Cloudflare")
        markActive(slot)
    }

    private fun put(key: String, value: String, note: String) {
        val existing = repo.entries.value.firstOrNull { it.key.equals(key, ignoreCase = true) }
        if (existing != null) {
            repo.update(existing.id, key, value, note)
        } else {
            repo.add(key, value, note)
        }
    }

    private fun markActive(slot: Int) {
        prefs().edit().putInt(KEY_ACTIVE, slot).apply()
    }

    private fun slotToken(slot: Int) = if (slot == 1) "CLOUDFLARE_API_TOKEN" else "CLOUDFLARE_API_TOKEN_$slot"

    private fun idKey(slot: Int) = if (slot == 1) "CLOUDFLARE_ACCOUNT_ID" else "CLOUDFLARE_ACCOUNT_ID_$slot"

    private companion object {
        val TOKEN_KEY = Regex("^CLOUDFLARE_API_TOKEN(?:_(\\d+))?$", RegexOption.IGNORE_CASE)
        const val PREFS = "cloudflare_accounts"
        const val KEY_ACTIVE = "active_slot"
    }
}
