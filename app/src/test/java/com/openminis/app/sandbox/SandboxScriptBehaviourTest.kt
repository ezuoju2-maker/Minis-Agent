package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 真跑一遍 `minis-sandbox ready`，而不是只读脚本文本。
 *
 * `ready` 是提示词里承诺给 Agent 的门禁命令：退出 0 表示"现在就能用"。它的判定逻辑
 * （读清单 → 逐组跑检查项 → 汇总）在 sh 里，Kotlin 单测覆盖不到，只能起一个进程跑。
 * 这里用临时清单 + 假命令，验证"缺命令返回 1、齐了返回 0"，顺带证明清单解析没写坏。
 */
class SandboxScriptBehaviourTest {

    private val script: File by lazy {
        val root = ProductionSources.mainRoot() ?: error("main source root not found")
        File(root, "../../../../assets/default_mount/usr/local/bin/minis-sandbox").canonicalFile
    }

    private fun runReady(conf: File, path: String): Pair<Int, String> {
        val pb = ProcessBuilder("sh", script.absolutePath, "ready")
        pb.redirectErrorStream(true)
        pb.environment()["MINIS_SANDBOX_CONF"] = conf.absolutePath
        pb.environment()["PATH"] = path
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        return p.waitFor() to out
    }

    private fun catalogue(dir: File): File {
        val conf = File(dir, "sandbox.conf")
        // 版本号必须和脚本里的 CONF_VERSION 一致，否则脚本会认为这是老清单并重写它。
        val version = Regex("CONF_VERSION=(\\d+)").find(script.readText())?.groupValues?.get(1)
            ?: error("CONF_VERSION missing")
        conf.writeText(
            """
            # catalogue: $version
            apt|core|t|true|minis-fake-a
            apt|search|t|true|minis-fake-b
            apt|python|t|true|minis-fake-c
            apt|uv|t|true|minis-fake-d
            """.trimIndent() + "\n",
        )
        return conf
    }

    @Test
    fun `ready fails and names what is missing when the base commands are absent`() {
        assumeTrue("/bin/sh exists", File("/bin/sh").exists())
        val dir = Files.createTempDirectory("minis-sbx").toFile()
        val (code, out) = runReady(catalogue(dir), path = "/usr/bin:/bin")
        assertEquals("缺命令时 ready 必须返回非 0", 1, code)
        assertTrue("要指出缺什么：$out", out.contains("minis-fake-a"))
        assertTrue("要给出补齐命令：$out", out.contains("minis-sandbox install"))
    }

    @Test
    fun `ready passes once every group check resolves`() {
        assumeTrue("/bin/sh exists", File("/bin/sh").exists())
        val dir = Files.createTempDirectory("minis-sbx").toFile()
        val bin = File(dir, "bin").apply { mkdirs() }
        listOf("minis-fake-a", "minis-fake-b", "minis-fake-c", "minis-fake-d").forEach {
            val f = File(bin, it)
            f.writeText("#!/bin/sh\nexit 0\n")
            f.setExecutable(true)
        }
        val (code, out) = runReady(catalogue(dir), path = bin.absolutePath + ":/usr/bin:/bin")
        assertEquals("齐了必须返回 0：$out", 0, code)
        assertTrue(out.contains("已就绪"))
    }
}
