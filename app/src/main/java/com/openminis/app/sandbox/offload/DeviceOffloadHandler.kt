package com.openminis.app.sandbox.offload

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.openminis.app.sandbox.NativeOffloadHandler
import com.openminis.app.sandbox.NativeOffloadRequest
import com.openminis.app.sandbox.NativeOffloadResult
import org.json.JSONObject
import java.io.File

class DeviceOffloadHandler(private val context: Context) : NativeOffloadHandler {
    override fun handle(request: NativeOffloadRequest): NativeOffloadResult {
        val args = OffloadArgs(request.argv.drop(1))
        if (args.hasFlag("h", "help")) return NativeOffloadResult(0, HELP)

        val sub = args.positional.firstOrNull() ?: "all"
        return try {
            val out = when (sub) {
                "info" -> deviceInfo().toString(2)
                "battery" -> batteryInfo().toString(2)
                "storage" -> storageInfo().toString(2)
                "all" -> JSONObject()
                    .put("device", deviceInfo())
                    .put("battery", batteryInfo())
                    .put("storage", storageInfo())
                    .toString(2)
                else -> return NativeOffloadResult(2, "android-device: unknown subcommand '$sub'\n$HELP")
            }
            NativeOffloadResult(0, OffloadOutput.formatBody(out, args) + "\n")
        } catch (e: Throwable) {
            val body = JSONObject().put("error", "internal")
                .put("message", e.message ?: "unknown").toString()
            NativeOffloadResult(1, OffloadOutput.formatBody(body, args) + "\n")
        }
    }

    private fun String?.orFallback(alt: String): String =
        this?.takeIf { it.isNotBlank() && it != "unknown" } ?: alt

    private fun deviceInfo(): JSONObject {
        val runtime = Runtime.getRuntime()
        val manufacturer = Build.MANUFACTURER.orFallback(Build.BRAND.orFallback("unknown"))
        val model = Build.MODEL.orFallback(Build.DEVICE.orFallback(Build.PRODUCT.orFallback("unknown")))
        return JSONObject()
            .put("manufacturer", manufacturer)
            .put("model", model)
            .put("brand", Build.BRAND.orFallback("unknown"))
            .put("device", Build.DEVICE.orFallback("unknown"))
            .put("product", Build.PRODUCT.orFallback("unknown"))
            .put("android_version", Build.VERSION.RELEASE.orFallback("unknown"))
            .put("sdk_level", Build.VERSION.SDK_INT)
            .put("security_patch", Build.VERSION.SECURITY_PATCH.orFallback("unknown"))
            .put("board", Build.BOARD.orFallback("unknown"))
            .put("hardware", Build.HARDWARE.orFallback("unknown"))
            .put("supported_abis", runCatching { Build.SUPPORTED_ABIS.joinToString(", ") }.getOrDefault(""))
            .put("available_processors", runtime.availableProcessors())
            // total_memory_mb used to be the JVM heap size (44 MB on a 12 GB phone), which made
            // capacity decisions nonsense. Report device RAM, and name the heap fields as heap.
            .put("total_memory_mb", deviceRamMb())
            .put("available_memory_mb", availableRamMb())
            .put("app_heap_max_mb", runtime.maxMemory() / (1024 * 1024))
            .put("app_heap_used_mb", (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024))
            .put("low_ram_device", am().isLowRamDevice)
            .put("memory_class_mb", am().memoryClass)
    }

    private fun am(): android.app.ActivityManager =
        context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager

    private fun deviceRamMb(): Long = runCatching {
        val info = android.app.ActivityManager.MemoryInfo()
        am().getMemoryInfo(info)
        info.totalMem / (1024 * 1024)
    }.getOrDefault(-1L)

    private fun availableRamMb(): Long = runCatching {
        val info = android.app.ActivityManager.MemoryInfo()
        am().getMemoryInfo(info)
        info.availMem / (1024 * 1024)
    }.getOrDefault(-1L)

    private fun batteryInfo(): JSONObject {
        val json = JSONObject()
        val bi = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return json.put("error", "Battery info unavailable")

        val level = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        json.put("level_percent", pct)

        val status = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        json.put("charging", status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
        json.put("status", when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not_charging"
            else -> "unknown"
        })
        json.put("power_source", when (bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)) {
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            else -> "none"
        })
        val temp = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
        if (temp > 0) {
            val c = temp / 10.0
            if (c in -20.0..80.0) json.put("temperature_celsius", c)
            else json.put("temperature_celsius_raw", temp)
        }
        json.put("health", when (bi.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over_voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "cold"
            else -> "unknown"
        })
        return json
    }

    private fun storageInfo(): JSONObject {
        val json = JSONObject()
        try {
            val s = StatFs(Environment.getDataDirectory().path)
            val total = s.totalBytes
            val free = s.availableBytes
            json.put("internal_total_gb", String.format(java.util.Locale.US, "%.1f", total / 1e9))
                .put("internal_free_gb", String.format(java.util.Locale.US, "%.1f", free / 1e9))
                .put("internal_used_gb", String.format(java.util.Locale.US, "%.1f", (total - free) / 1e9))
                .put("note", "Active partition only; Huawei PrivateSpace / Xiaomi Second Space figures reflect the currently unlocked container.")
        } catch (e: Throwable) {
            json.put("error", e.message ?: "StatFs unavailable")
        }
        json.put("app_data_mb", String.format(java.util.Locale.US, "%.1f", dirSize(context.filesDir) / 1e6))
            .put("app_cache_mb", String.format(java.util.Locale.US, "%.1f", dirSize(context.cacheDir) / 1e6))
        return json
    }

    private fun dirSize(dir: File): Long =
        com.openminis.app.data.session.SessionStorage.directorySize(dir)

    companion object {
        private const val HELP = """android-device — device model, OS, battery, storage (JSON)

Usage:
  android-device [all]       Everything (default)
  android-device info        Model, OS, memory
  android-device battery     Battery level, charging state, temperature
  android-device storage     Internal storage, app data/cache size
"""
    }
}
