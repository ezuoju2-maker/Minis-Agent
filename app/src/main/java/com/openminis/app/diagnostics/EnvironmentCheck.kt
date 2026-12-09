package com.openminis.app.diagnostics

/**
 * Why the app might behave badly on a specific phone, in terms the user can act on.
 *
 * Every check is a pure function of a [Snapshot] so it can be tested without a device.
 * The snapshot is collected once per screen visit; nothing here runs at startup.
 */
enum class CheckState { OK, WARN, FAIL }

enum class CheckAction { NONE, NOTIFICATIONS, BATTERY_OPTIMIZATION, STORAGE, APP_INFO, ACCESSIBILITY, OVERLAY }

data class CheckItem(
    val id: String,
    val state: CheckState,
    val title: String,
    val detail: String,
    val action: CheckAction = CheckAction.NONE,
)

data class Snapshot(
    val sdkInt: Int,
    val abis: List<String>,
    val freeBytes: Long,
    val totalBytes: Long,
    val notificationsEnabled: Boolean,
    val postNotificationsGranted: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val webViewPackage: String?,
    val rootfsPresent: Boolean,
    val rootfsHasShell: Boolean,
    val isLowRamDevice: Boolean,
    val deviceRamMb: Long,
    /** The app's own accessibility service is in the system's enabled list. */
    val accessibilityEnabled: Boolean = true,
    /** SYSTEM_ALERT_WINDOW granted; the floating run status is the visible symptom. */
    val overlayGranted: Boolean = true,
)

object EnvironmentCheck {

    private const val GB = 1024L * 1024L * 1024L
    private const val MIN_SDK = 26

    fun evaluate(s: Snapshot): List<CheckItem> = buildList {
        add(
            if (s.sdkInt >= MIN_SDK) {
                ok("android", "Android 版本", "Android ${s.sdkInt}（要求 $MIN_SDK+）")
            } else {
                fail("android", "Android 版本", "Android ${s.sdkInt}，本应用要求 Android $MIN_SDK 及以上")
            },
        )

        val arm64 = s.abis.any { it.equals("arm64-v8a", ignoreCase = true) }
        add(
            if (arm64) {
                ok("abi", "CPU 架构", "arm64-v8a（${s.abis.joinToString(", ").ifEmpty { "未知" }}）")
            } else {
                fail(
                    "abi",
                    "CPU 架构不支持",
                    "当前 ABI：${s.abis.joinToString(", ").ifEmpty { "未知" }}。沙盒与 Linux 引擎只有 arm64-v8a 版本，32 位或 x86 设备无法运行。",
                )
            },
        )

        val freeGb = s.freeBytes.toDouble() / GB
        add(
            when {
                s.freeBytes < 2 * GB -> fail(
                    "storage",
                    "存储空间不足",
                    "剩余 %.1f GB。首次启动需要解压约 1.5 GB 的 Linux 根文件系统，建议至少留 3 GB。".format(freeGb),
                    CheckAction.STORAGE,
                )
                s.freeBytes < 3 * GB -> warn(
                    "storage",
                    "存储空间偏紧",
                    "剩余 %.1f GB。安装工具链后可能不足，建议清理后再安装。".format(freeGb),
                    CheckAction.STORAGE,
                )
                else -> ok("storage", "存储空间", "剩余 %.1f GB / 共 %.1f GB".format(freeGb, s.totalBytes.toDouble() / GB))
            },
        )

        if (s.sdkInt >= 33 && !s.postNotificationsGranted) {
            add(
                fail(
                    "notifications",
                    "通知权限未授予",
                    "Agent 在前台服务里运行，通知被关闭后系统更容易在后台清理它；长任务可能中断且没有提示。",
                    CheckAction.NOTIFICATIONS,
                ),
            )
        } else if (!s.notificationsEnabled) {
            add(
                warn(
                    "notifications",
                    "通知已关闭",
                    "系统级通知开关关闭，运行状态与审批提醒都看不到。",
                    CheckAction.NOTIFICATIONS,
                ),
            )
        } else {
            add(ok("notifications", "通知", "已开启"))
        }

        add(
            if (s.ignoringBatteryOptimizations) {
                ok("battery", "电池优化", "已加入不受限制名单")
            } else {
                warn(
                    "battery",
                    "电池优化可能中断长任务",
                    "系统可能在息屏后冻结后台。把本应用设为“不受限制”可以显著减少长任务被杀。",
                    CheckAction.BATTERY_OPTIMIZATION,
                )
            },
        )

        add(
            if (s.webViewPackage != null) {
                ok("webview", "WebView", s.webViewPackage)
            } else {
                fail("webview", "WebView 不可用", "系统没有可用的 WebView，内置浏览器的页面渲染与登录会失败。", CheckAction.APP_INFO)
            },
        )

        add(
            when {
                !s.rootfsPresent -> warn(
                    "rootfs",
                    "Linux 环境尚未安装",
                    "首次进入会话时会自动下载并解压；请在 Wi-Fi 下操作并保持前台。",
                    CheckAction.STORAGE,
                )
                !s.rootfsHasShell -> warn(
                    "rootfs",
                    "Linux 环境不完整",
                    "根文件系统里找不到 shell，可能解压中断；可在“存储”里重新安装。",
                    CheckAction.STORAGE,
                )
                else -> ok("rootfs", "Linux 环境", "已安装且 shell 可用")
            },
        )

        if (s.isLowRamDevice || s.deviceRamMb in 1..3071) {
            add(
                warn(
                    "memory",
                    "内存偏小",
                    "设备约 ${s.deviceRamMb} MB RAM。长时间会话或大文件预览可能被系统回收，建议一次只跑一个重任务。",
                ),
            )
        } else {
            add(ok("memory", "内存", "设备约 ${s.deviceRamMb} MB RAM"))
        }

        // Device control is the feature users most often report as "broken" and the actual
        // cause is one of these two switches, both of which live three menus deep in system
        // settings. Checking them here turns a silent no-op into a named blocker.
        add(
            if (s.accessibilityEnabled) {
                ok("accessibility", "无障碍服务", "已开启，可以操作其他应用")
            } else {
                warn(
                    "accessibility",
                    "无障碍服务未开启",
                    "跨应用点击、读取界面、自动操作都依赖它。未开启时这些工具会直接报错，其他功能不受影响。",
                    CheckAction.ACCESSIBILITY,
                )
            },
        )

        add(
            if (s.overlayGranted) {
                ok("overlay", "悬浮窗", "已允许，可在其他应用上显示运行状态")
            } else {
                warn(
                    "overlay",
                    "悬浮窗未授权",
                    "不授权也能正常使用，只是运行状态和停止按钮不会悬浮在其他应用之上。",
                    CheckAction.OVERLAY,
                )
            },
        )
    }

    fun summary(items: List<CheckItem>): String {
        val fail = items.count { it.state == CheckState.FAIL }
        val warn = items.count { it.state == CheckState.WARN }
        return when {
            fail > 0 -> "$fail 项不满足，应用在这些条件下无法正常工作"
            warn > 0 -> "$warn 项建议处理，处理后可减少中断"
            else -> "全部 ${items.size} 项通过"
        }
    }

    private fun ok(id: String, title: String, detail: String) =
        CheckItem(id, CheckState.OK, title, detail)

    private fun warn(id: String, title: String, detail: String, action: CheckAction = CheckAction.NONE) =
        CheckItem(id, CheckState.WARN, title, detail, action)

    private fun fail(id: String, title: String, detail: String, action: CheckAction = CheckAction.NONE) =
        CheckItem(id, CheckState.FAIL, title, detail, action)
}
