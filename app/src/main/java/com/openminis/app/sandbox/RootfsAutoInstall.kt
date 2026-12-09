package com.openminis.app.sandbox

import android.content.Context
import android.util.Log
import com.openminis.app.BuildConfig

/**
 * The container image ships inside the APK, so "install" is extraction, not download.
 *
 * Do it once in the background on the first launch of a version instead of waiting for the
 * user to find a button. The attempt is recorded so a device that cannot extract (no space,
 * broken image) is not re-extracting on every cold start; a success clears the record and
 * `isInstalled` takes over.
 */
object RootfsAutoInstall {

    private const val TAG = "RootfsAutoInstall"
    private const val PREFS = "rootfs_auto_install"
    private const val KEY_VERSION = "attempted_version"

    suspend fun maybeInstall(context: Context) {
        val manager = RootfsManager.getInstance(context)
        if (manager.isInstalled) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_VERSION, -1) == BuildConfig.VERSION_CODE) {
            Log.d(TAG, "extraction already attempted on version ${BuildConfig.VERSION_CODE}")
            return
        }
        prefs.edit().putInt(KEY_VERSION, BuildConfig.VERSION_CODE).apply()

        runCatching { manager.installIfNeeded() }
            .onSuccess {
                prefs.edit().remove(KEY_VERSION).apply()
                Log.i(TAG, "rootfs extracted on first launch")
            }
            .onFailure { Log.w(TAG, "rootfs extraction failed: ${it.message}") }
    }
}
