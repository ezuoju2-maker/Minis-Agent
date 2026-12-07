package com.openminis.app.data

/**
 * 按字符（用户看到的一个字）而不是 UTF-16 单元截断。
 *
 * Kotlin 的 `take(n)` / `substring(0, n)` 数的是 UTF-16 单元：emoji、部分中日韩扩展字、
 * 带变体选择符的符号都占两个单元，按单元切会把一个字符劈成两半，留下一个孤立代理项。
 * 这种字符串写进 JSON 会变成 `\ud83d` 之类的垃圾，进日志会显示成方块，进模型上下文则
 * 是"为什么这个技能描述末尾有个乱码"。
 */
object SafeText {

    fun takeCodePoints(value: String, max: Int): String {
        if (max <= 0) return ""
        if (value.length <= max) return value
        var count = 0
        var index = 0
        while (index < value.length && count < max) {
            val cp = value.codePointAt(index)
            index += Character.charCount(cp)
            count++
        }
        return value.substring(0, index)
    }

    /** 截断并在末尾加省略号；没截断就原样返回。 */
    fun ellipsizeByCodePoints(value: String, max: Int, ellipsis: String = "…"): String {
        if (value.codePointCount(0, value.length) <= max) return value
        return takeCodePoints(value, max) + ellipsis
    }
}
