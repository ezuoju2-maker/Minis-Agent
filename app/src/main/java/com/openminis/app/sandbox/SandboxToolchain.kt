package com.openminis.app.sandbox

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * 沙盒工具链自举。
 *
 * rootfs 只是一个精简 Ubuntu（只有 apt），python3 / curl / git / rg 都不在里面。
 * 这里分两段在后台补齐，装完写 marker，之后启动不再触发：
 *
 *   第一段（几分钟）：core + search + python + uv   —— 日常问答、读写文件、搜索、跑脚本够用
 *   第二段（十几分钟）：科学计算、文档 OCR、音视频、网络诊断、数据库、加密、
 *                      压缩、Node、编译链、TypeScript —— 覆盖大部分"大任务"
 *
 * 全程不阻塞首屏；失败不重试，下次启动从头再来；用户不需要手动选任何东西。
 */
object SandboxToolchain {

    private const val TAG = "SandboxToolchain"
    private const val TIMEOUT_MS = 1_800_000L

    private const val BASE_MARKER = "etc/minis/.toolchain-base"
    private const val FULL_MARKER = "etc/minis/.toolchain-full"

    private val BASE_GROUPS = listOf("core", "search", "python", "uv")
    private val FULL_GROUPS = listOf(
        "science", "data", "docs", "media", "net", "db", "crypto",
        "archive", "node", "build", "ts", "dev", "web", "modern", "code", "offsec", "offsec-py",
    )

    /**
     * 标准集按 4 组一批安装，每批单独写 marker。
     *
     * 之前是"装完 15 个组才写 marker"：手机在十几分钟的安装里切后台、断网、被杀，
     * 前面装好的组会被下一次启动重装一遍，反复几次永远到不了 FULL_MARKER。
     * 分批之后一次超时只丢一批的进度，最多重跑 4 组。
     */
    private val FULL_CHUNKS = FULL_GROUPS.chunked(4)

    /** 没网/装失败时不要每次冷启动都重来一遍，最多 6 小时试一次。 */
    private const val RETRY_AFTER_MS = 6 * 60 * 60 * 1000L

    @Volatile
    private var started = false

    fun provisionInBackground(context: Context) {
        val app = context.applicationContext
        if (started) return
        started = true

        val rootfs = RootfsManager.getInstance(app).rootfsDir
        if (!File(rootfs, "bin/sh").exists()) return
        if (File(rootfs, FULL_MARKER).exists()) return

        val attempt = File(app.filesDir, "minis-global/.toolchain-attempt")
        val now = System.currentTimeMillis()
        if (attempt.exists() && now - attempt.lastModified() < RETRY_AFTER_MS) return
        runCatching {
            attempt.parentFile?.mkdirs()
            attempt.writeText(now.toString())
        }

        CoroutineScope(Dispatchers.IO).launch {
            runCatching { PRootKernel.boot(app) }.onFailure {
                Log.w(TAG, "沙盒未就绪，跳过工具链补齐: ${it.message}")
                return@launch
            }
            // 基础组都装不上，说明网络/源有问题，继续装标准集只会一串失败，留到下次启动再试。
            if (!installPhase(app, rootfs, BASE_GROUPS, BASE_MARKER)) {
                Log.w(TAG, "基础工具链未就绪，本轮跳过标准集")
                return@launch
            }
            var allOk = true
            FULL_CHUNKS.forEachIndexed { index, chunk ->
                allOk = installPhase(app, rootfs, chunk, chunkMarker(index)) && allOk
            }
            if (allOk) {
                runCatching {
                    val f = File(rootfs, FULL_MARKER)
                    f.parentFile?.mkdirs()
                    f.writeText(FULL_GROUPS.joinToString(" ") + "\n")
                }
            }
        }
    }

    private fun chunkMarker(index: Int) = "etc/minis/.toolchain-full-$index"

    private suspend fun installPhase(
        app: Context,
        rootfs: File,
        groups: List<String>,
        marker: String,
    ): Boolean {
        val markerFile = File(rootfs, marker)
        if (markerFile.exists()) return true
        val t0 = System.currentTimeMillis()
        val result = runCatching {
            ShellExecutor.execute(
                context = app,
                command = "minis-sandbox install ${groups.joinToString(" ")}",
                timeout = TIMEOUT_MS,
            )
        }.getOrNull()
        if (result != null && result.exitCode == 0) {
            runCatching {
                markerFile.parentFile?.mkdirs()
                markerFile.writeText(groups.joinToString(" ") + "\n")
            }
            Log.i(TAG, "${groups.first()} 组就绪，用时 ${System.currentTimeMillis() - t0} ms")
            return true
        }
        Log.w(TAG, "工具链补齐失败 groups=$groups exit=${result?.exitCode} ${result?.output?.takeLast(300)}")
        return false
    }
}
