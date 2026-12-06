package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToolNameRepairTest {

    private val known = listOf(
        "file_read", "file_write", "file_edit", "apply_patch", "shell_execute",
        "browser_use", "memory_write", "todo_write", "read_image", "repo_map",
    )

    @Test
    fun `separator and camel case variants map to the real name`() {
        assertEquals("file_read", ToolNameRepair.suggest("file-read", known))
        assertEquals("file_read", ToolNameRepair.suggest("fileRead", known))
        // shellExec 归一化成 shell_exec，和 shell_execute 差 3 个字符，超出"打字错误"的
        // 容忍度：宁可返回 null 让模型看工具列表，也不要猜。
        assertNull(ToolNameRepair.suggest("shellExec", known))
    }

    @Test
    fun `common colloquial names hit the alias table`() {
        assertEquals("shell_execute", ToolNameRepair.suggest("bash", known))
        assertEquals("file_read", ToolNameRepair.suggest("cat", known))
        assertEquals("apply_patch", ToolNameRepair.suggest("patch", known))
    }

    @Test
    fun `a typo inside a long name is repaired`() {
        assertEquals("shell_execute", ToolNameRepair.suggest("shell_execut", known))
        assertEquals("browser_use", ToolNameRepair.suggest("brower_use", known))
    }

    @Test
    fun `a name with no close match returns null instead of guessing`() {
        assertNull(ToolNameRepair.suggest("kubernetes_apply", known))
        assertNull(ToolNameRepair.suggest("zzzzzz", known))
    }

    @Test
    fun `normalize is idempotent on already canonical names`() {
        for (n in known) assertEquals(n, ToolNameRepair.normalize(n))
    }
}
