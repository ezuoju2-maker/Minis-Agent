package com.openminis.app.diagnostics

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.webkit.WebView
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.openminis.app.sandbox.RootfsManager
import java.io.File

/** Collects one [Snapshot] for [EnvironmentCheck]. Cheap enough to call when the screen opens. */
object EnvironmentProbe {

    fun capture(context: Context): Snapshot {
        val app = context.applicationContext
        val stat = runCatching { StatFs(app.filesDir.absolutePath) }.getOrNull()
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val rootfs = RootfsManager.getInstance(app).rootfsDir
        val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager

        return Snapshot(
            sdkInt = Build.VERSION.SDK_INT,
            abis = Build.SUPPORTED_ABIS.toList(),
            freeBytes = stat?.availableBytes ?: 0L,
            totalBytes = stat?.totalBytes ?: 0L,
            notificationsEnabled = NotificationManagerCompat.from(app).areNotificationsEnabled(),
            postNotificationsGranted = Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED,
            ignoringBatteryOptimizations = pm?.isIgnoringBatteryOptimizations(app.packageName) ?: false,
            webViewPackage = runCatching {
                WebView.getCurrentWebViewPackage()?.let { "${it.packageName} ${it.versionName}" }
            }.getOrNull(),
            rootfsPresent = rootfs.isDirectory,
            rootfsHasShell = File(rootfs, "bin/bash").exists() || File(rootfs, "usr/bin/bash").exists(),
            isLowRamDevice = am?.isLowRamDevice ?: false,
            deviceRamMb = if (mi.totalMem > 0) mi.totalMem / (1024 * 1024) else 0L,
            accessibilityEnabled = runCatching {
                val a11y = app.getSystemService(Context.ACCESSIBILITY_SERVICE)
                    as? android.view.accessibility.AccessibilityManager
                a11y?.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                    ?.any { it.resolveInfo?.serviceInfo?.packageName == app.packageName } == true
            }.getOrDefault(false),
            overlayGranted = runCatching { android.provider.Settings.canDrawOverlays(app) }
                .getOrDefault(false),
        )
    }
}
