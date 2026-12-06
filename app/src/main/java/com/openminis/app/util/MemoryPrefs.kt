package com.openminis.app.util

import android.content.SharedPreferences

/**
 * Last-resort store used when the Keystore-backed file cannot be opened.
 *
 * Credentials are never written to disk in cleartext: a plain SharedPreferences
 * fallback turns "Keystore hiccup" into "all API keys readable by any backup tool
 * or rooted process". Losing the session at process death is recoverable (the user
 * signs in again); leaking the keys is not.
 *
 * Semantics match SharedPreferences closely enough for the credential stores:
 * commit()/apply() succeed in memory, listeners fire, and values survive for the
 * lifetime of the process only.
 */
internal class MemoryPrefs : SharedPreferences {
    private val values = HashMap<String, Any?>()
    private val listeners = LinkedHashSet<SharedPreferences.OnSharedPreferenceChangeListener>()
    private val lock = Any()

    override fun getAll(): MutableMap<String, *> = synchronized(lock) { HashMap(values) }

    override fun getString(key: String, defValue: String?): String? =
        synchronized(lock) { values[key] as? String ?: defValue }

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        synchronized(lock) { (values[key] as? Set<String>)?.toMutableSet() ?: defValues }

    override fun getInt(key: String, defValue: Int): Int =
        synchronized(lock) { values[key] as? Int ?: defValue }

    override fun getLong(key: String, defValue: Long): Long =
        synchronized(lock) { values[key] as? Long ?: defValue }

    override fun getFloat(key: String, defValue: Float): Float =
        synchronized(lock) { values[key] as? Float ?: defValue }

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        synchronized(lock) { values[key] as? Boolean ?: defValue }

    override fun contains(key: String): Boolean = synchronized(lock) { values.containsKey(key) }

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) {
        if (listener != null) synchronized(lock) { listeners += listener }
    }

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) {
        if (listener != null) synchronized(lock) { listeners -= listener }
    }

    private inner class Editor : SharedPreferences.Editor {
        private val pending = HashMap<String, Any?>()
        private val removals = HashSet<String>()
        private var clear = false

        override fun putString(key: String, value: String?) = apply { pending[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) =
            apply { pending[key] = values?.toSet() }
        override fun putInt(key: String, value: Int) = apply { pending[key] = value }
        override fun putLong(key: String, value: Long) = apply { pending[key] = value }
        override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
        override fun remove(key: String) = apply { removals += key }
        override fun clear() = apply { clear = true }

        override fun commit(): Boolean {
            val changed = ArrayList<String>()
            synchronized(lock) {
                if (clear) {
                    changed += values.keys
                    values.clear()
                }
                for (k in removals) {
                    if (values.remove(k) != null) changed += k
                }
                for ((k, v) in pending) {
                    if (v == null) {
                        if (values.remove(k) != null) changed += k
                    } else {
                        values[k] = v
                        changed += k
                    }
                }
            }
            notifyListeners(changed)
            return true
        }

        override fun apply() {
            commit()
        }
    }

    private fun notifyListeners(keys: Collection<String>) {
        if (keys.isEmpty()) return
        val snapshot = synchronized(lock) { listeners.toList() }
        for (listener in snapshot) for (key in keys) {
            runCatching { listener.onSharedPreferenceChanged(this, key) }
        }
    }
}
