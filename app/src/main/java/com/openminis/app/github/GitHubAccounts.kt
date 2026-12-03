package com.openminis.app.github

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class GitHubAccounts(context: Context) {

    data class Account(
        val login: String,
        val name: String,
        val token: String,
        val scopes: List<String>,
        val addedAt: Long,
    )

    private val appContext = context.applicationContext

    private fun prefs() = com.openminis.app.util.EncryptedPrefsFactory
        .safeCreate(appContext, PREFS)

    fun list(): List<Account> {
        val raw = prefs().getString(KEY_LIST, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val login = o.optString("login", "")
            val token = o.optString("token", "")
            if (login.isEmpty() || token.isEmpty()) return@mapNotNull null
            Account(
                login = login,
                name = o.optString("name", login),
                token = token,
                scopes = o.optString("scopes", "").split(',').filter { it.isNotBlank() },
                addedAt = o.optLong("addedAt", 0L),
            )
        }
    }

    fun activeLogin(): String = prefs().getString(KEY_ACTIVE, "") ?: ""

    fun active(): Account? {
        val all = list()
        val login = activeLogin()
        return all.firstOrNull { it.login == login } ?: all.firstOrNull()
    }

    fun add(login: String, name: String, token: String, scopes: List<String>) {
        val kept = list().filterNot { it.login == login }
        val next = listOf(
            Account(login, name.ifEmpty { login }, token, scopes, System.currentTimeMillis())
        ) + kept
        write(next)
        setActive(login)
    }

    fun remove(login: String) {
        val left = list().filterNot { it.login == login }
        write(left)
        val next = left.firstOrNull()
        if (next == null) {
            prefs().edit().remove(KEY_ACTIVE).apply()
            GitHubAuth(appContext).disconnect()
        } else {
            setActive(next.login)
        }
    }

    fun setActive(login: String) {
        val target = list().firstOrNull { it.login == login } ?: return
        prefs().edit().putString(KEY_ACTIVE, login).apply()
        GitHubAuth(appContext).save(target.token, target.login, target.name, target.scopes, "oauth")
    }

    fun syncActive() {
        active()?.let { setActive(it.login) }
    }

    private fun write(items: List<Account>) {
        val arr = JSONArray()
        items.forEach { a ->
            arr.put(
                JSONObject()
                    .put("login", a.login)
                    .put("name", a.name)
                    .put("token", a.token)
                    .put("scopes", a.scopes.joinToString(","))
                    .put("addedAt", a.addedAt)
            )
        }
        prefs().edit().putString(KEY_LIST, arr.toString()).apply()
    }

    private companion object {
        const val PREFS = "github_accounts"
        const val KEY_LIST = "accounts"
        const val KEY_ACTIVE = "active"
    }
}
