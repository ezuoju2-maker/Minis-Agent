package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `shell_execute` 和交互终端是两条不同的启动路径：终端在 `TerminalSession` 里补 LANG，
 * 工具 shell 走 `PRootKernel.customEnvironment`。两边都要有 UTF-8 locale，否则同一条命令
 * 在终端里能 print 中文、在工具里抛 UnicodeEncodeError。
 *
 * 这类断言看源码文本，是因为真正的装配发生在 boot 里，需要 rootfs 与宿主机目录；
 * 单元测试的价值只在于"有人删掉这几行时立刻红"。
 */
class SandboxLocaleTest {

    @Test
    fun `tool shell exports a utf8 locale`() {
        val src = ProductionSources.read("sandbox/PRootKernel.kt")
        assertTrue("PRootKernel must export LANG", src.contains("customEnvironment.putIfAbsent(\"LANG\""))
        assertTrue("PRootKernel must export LC_ALL", src.contains("customEnvironment.putIfAbsent(\"LC_ALL\""))
        assertTrue(src.contains("\"C.UTF-8\""))
    }

    @Test
    fun `the interactive terminal keeps its own utf8 locale`() {
        val src = ProductionSources.read("sandbox/TerminalSession.kt")
        assertTrue(src.contains("\"LANG\"") && src.contains("\"LC_ALL\""))
    }

    @Test
    fun `locale is a default, not an override`() {
        // A user who exports LANG=zh_CN.UTF-8 in settings must win over the built-in default.
        val src = ProductionSources.read("sandbox/PRootKernel.kt")
        val block = src.substringAfter("customEnvironment.putIfAbsent(\"LANG\"", "")
            .substringBefore("TMPDIR")
        assertTrue(block.contains("putIfAbsent"))
        assertTrue(!block.contains("customEnvironment[\"LANG\"] ="))
    }
}
