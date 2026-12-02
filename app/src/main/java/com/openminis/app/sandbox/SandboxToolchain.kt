package com.openminis.app.sandbox

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * 首次启动时把常用工具链补齐一次。
 *
 * rootfs 是精简 Ubuntu（只有 apt），python3 / curl / git / rg 都不在里面。
 * 与其等 Agent 每遇到一次缺命令就现装一次，这里在后台跑一遍
 * `minis-sandbox install core search python`，装完写 marker，后续启动不再触发。
 *
 * 只做一次、只在 rootfs 已存在时做、失败不重试（下次启动自然重来），
 * 因此不会拖慢首屏，也不会在没有沙盒的设备上白跑。
 */
object SandboxToolchain {

    private const val TAG = "SandboxToolchain"
    private const val MARKER = "etc/minis/.toolchain-v1"
    private const val TIMEOUT_MS = 900_000L
    private const val BOOTSTRAP_GROUPS = "core search python"

    @Volatile
    private var started = false

    fun provisionInBackground(context: Context) {
        val app = context.applicationContext
        if (started) return
        started = true

        val rootfs = RootfsManager.getInstance(app).rootfsDir
        if (!File(rootfs, "bin/bash").exists()) return
        if (File(rootfs, MARKER).exists()) return

        CoroutineScope(Dispatchers.IO).launch {
            val t0 = System.currentTimeMillis()
            try {
                PRootKernel.boot(app)
                val result = ShellExecutor.execute(
                    context = app,
                    command = "sh /usr/local/bin/minis-sandbox install $BOOTSTRAP_GROUPS",
                    timeout = TIMEOUT_MS,
                )
                if (result.exitCode == 0) {
                    File(rootfs, MARKER).apply {
                        parentFile?.mkdirs()
                        writeText("$BOOTSTRAP_GROUPS\n")
                    }
                    Log.i(TAG, "工具链就绪，用时 ${System.currentTimeMillis() - t0} ms")
                } else {
                    Log.w(TAG, "工具链补齐失败 exit=${result.exitCode}: ${result.output.takeLast(400)}")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "工具链补齐异常: ${t.message}")
            }
        }
    }
}
