package com.openminis.app.tools

/**
 * 模型偶尔会把工具名写错：`file-read`、`fileRead`、`read_file`、`bash`。分发层只回一句
 * "Unknown tool"，模型只能盲试一次，白花一整轮。这里给最接近的合法名字。
 *
 * 只做"打字错误"级别修复，不做语义猜测：距离太远就返回 null，让模型自己看工具列表，
 * 免得把 `file_write` 误"修"成 `file_read` 之后悄悄跑错工具。
 */
object ToolNameRepair {

    /** 常见叫法 → 真实工具名。只收那些一眼能确定、且不会命中别的工具的词。 */
    private val ALIASES = mapOf(
        "bash" to "shell_execute",
        "shell" to "shell_execute",
        "terminal" to "shell_execute",
        "exec" to "shell_execute",
        "read" to "file_read",
        "read_file" to "file_read",
        "cat" to "file_read",
        "write" to "file_write",
        "write_file" to "file_write",
        "edit" to "file_edit",
        "edit_file" to "file_edit",
        "patch" to "apply_patch",
        "grep" to "file_search",
        "search" to "file_search",
        "glob" to "file_find",
        "todo" to "todo_write",
        "todos" to "todo_write",
        "memory" to "memory_write",
    )

    fun suggest(name: String, known: Collection<String>): String? {
        if (name.isBlank() || known.isEmpty()) return null
        val normalized = normalize(name)
        known.firstOrNull { normalize(it) == normalized }?.let { return it }

        ALIASES[normalized]?.let { alias -> if (alias in known) return alias }

        var best: String? = null
        var bestDistance = Int.MAX_VALUE
        for (candidate in known) {
            val d = distance(normalized, normalize(candidate), limit = 3)
            if (d < bestDistance) {
                bestDistance = d
                best = candidate
            }
        }
        // 1 次以内当打字错误；2 次只在名字够长时接受，短名字两步就能撞到别的工具。
        val limit = if (normalized.length >= 8) 2 else 1
        return best.takeIf { bestDistance <= limit }
    }

    /** `file-read` / `fileRead` / `File Read` 统一成 `file_read` 再比。 */
    fun normalize(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for ((i, c) in raw.trim().withIndex()) {
            when {
                c == '-' || c == ' ' || c == '.' || c == '/' -> if (sb.isNotEmpty() && sb.last() != '_') sb.append('_')
                c.isUpperCase() -> {
                    if (i > 0 && sb.isNotEmpty() && sb.last() != '_') sb.append('_')
                    sb.append(c.lowercaseChar())
                }
                c == '_' -> if (sb.isNotEmpty() && sb.last() != '_') sb.append('_')
                else -> sb.append(c.lowercaseChar())
            }
        }
        return sb.toString().trim('_')
    }

    /** 带上限的编辑距离：超过 [limit] 立刻返回 limit + 1，避免长字符串白算。 */
    private fun distance(a: String, b: String, limit: Int): Int {
        if (a == b) return 0
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > limit) return limit + 1
            val swap = prev
            prev = cur
            cur = swap
        }
        return prev[b.length]
    }
}
