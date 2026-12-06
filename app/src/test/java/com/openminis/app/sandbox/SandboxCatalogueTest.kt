package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 工具链清单的静态契约。
 *
 * 清单是 sh 脚本里的 heredoc，装错一行不会让编译失败，只会在用户手机上某个组"部分 3/4"，
 * 而且没人会发现。这里把"清单必须满足的形状"钉死：
 *   - 每行 5 个字段，组名唯一，检查项非空；
 *   - 包名里不写版本号（版本由 Agent 用 switch 决定，写死会让新任务被迫降级）；
 *   - 关键组和关键命令必须在（Agent 的提示词已经承诺了它们存在）；
 *   - 标准集必须排除 offsec 组。
 */
class SandboxCatalogueTest {

    private val script: String by lazy {
        val root = ProductionSources.mainRoot() ?: error("main source root not found")
        File(root, "../../../../assets/default_mount/usr/local/bin/minis-sandbox").canonicalFile.readText()
    }

    private val catalogueLines: List<String> by lazy {
        val block = script.substringAfter("<<'DEFAULT'", "").substringBefore("\nDEFAULT\n")
        assertTrue("DEFAULT 清单块缺失", block.isNotBlank())
        block.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
    }

    @Test
    fun `catalogue version matches the marker appended to the config`() {
        val declared = Regex("CONF_VERSION=(\\d+)").find(script)?.groupValues?.get(1)?.toInt()
        // 版本号本身会被每次改清单推进，这里只钉住"存在且是递增过的整数"，
        // 真正的同步约束由 ToolchainCatalogueTest 比较 Kotlin 与 shell 两处版本保证。
        assertTrue("CONF_VERSION 必须是正整数", declared != null && declared >= 5)
        assertTrue("配置尾巴必须写回当前版本", script.contains("printf '# catalogue: %s\\n' \"\$CONF_VERSION\""))
    }

    @Test
    fun `every line has five fields and a unique group name`() {
        val groups = mutableListOf<String>()
        for (line in catalogueLines) {
            val fields = line.split("|")
            assertEquals("字段数不是 5：$line", 5, fields.size)
            assertTrue("类型只能是 apt/pip/npm：$line", fields[0] in setOf("apt", "pip", "npm"))
            assertTrue("组名重复：${fields[1]}", groups.add(fields[1]))
            assertTrue("组名为空：$line", fields[1].isNotBlank())
            assertTrue("说明为空：$line", fields[2].isNotBlank())
            assertTrue("包列表为空：$line", fields[3].isNotBlank())
            assertTrue("检查项为空：$line", fields[4].isNotBlank())
        }
    }

    @Test
    fun `package list never pins a version`() {
        for (line in catalogueLines) {
            val packages = line.split("|")[3].split(" ")
            for (p in packages) {
                // `@scope/name` 的 @ 是 npm 包名的一部分；版本后缀（`=1.2`、`@1.2`）才禁止。
                val body = p.removePrefix("@")
                assertTrue(
                    "包名不应带版本号（用 switch 决定版本）：$p in $line",
                    !body.contains("=") && !body.contains("@"),
                )
            }
        }
    }

    @Test
    fun `core groups and headline commands are present`() {
        val groups = catalogueLines.map { it.split("|")[1] }.toSet()
        listOf(
            "core", "search", "python", "uv", "docs", "media", "node", "net",
            "build", "debug", "archive", "db", "crypto", "science", "data", "agent", "dev", "web", "ts",
            "modern", "code",
        ).forEach { assertTrue("缺少组：$it", it in groups) }

        val tree = catalogueLines.flatMap { it.split("|")[3].split(" ") }.toSet()
        listOf(
            "ripgrep", "jq", "yq", "bat", "python3", "sqlite3", "pandoc", "ffmpeg",
            "nodejs", "clang", "cmake", "openssl", "miller", "gron", "hyperfine",
        ).forEach { assertTrue("缺少关键包：$it", it in tree) }

        val pipPkgs = catalogueLines.filter { it.startsWith("pip|") }
            .flatMap { it.split("|")[3].split(" ") }.toSet()
        listOf("numpy", "pandas", "polars", "duckdb", "pypdf", "pytest", "ruff")
            .forEach { assertTrue("缺少关键 PyPI 包：$it", it in pipPkgs) }
    }

    @Test
    fun `repository, session and download tooling ship by default`() {
        val tree = catalogueLines.flatMap { it.split("|")[3].split(" ") }.toSet()
        // gh 让 Agent 能直接开 issue / 发 release；tmux 让长时间跑的进程活过一条命令；
        // aria2 处理大文件下载；graphviz 画依赖图和流程图。
        listOf("gh", "tmux", "aria2", "graphviz", "ncdu", "fzf").forEach {
            assertTrue("缺少常用工具：$it", it in tree)
        }
    }

    @Test
    fun `standard install excludes offensive tooling`() {
        assertTrue(
            "standard 必须排除 offsec 组，否则普通用户一装就是 nmap/sqlmap",
            Regex("standard\\|recommended\\|full\\)[^\\n]*grep -v '\\^offsec'").containsMatchIn(script),
        )
    }

    @Test
    fun `ready probe is wired into the dispatcher`() {
        assertTrue("缺少 cmd_ready 实现", script.contains("cmd_ready()"))
        assertTrue("ready 未接入分发", Regex("\\n\\s+ready\\)\\s+shift; cmd_ready").containsMatchIn(script))
    }
}
