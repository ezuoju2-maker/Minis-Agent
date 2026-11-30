package com.openminis.app.provider

object ReplySanitizer {

    private fun isPictograph(cp: Int): Boolean = when (cp) {
        in 0x1F000..0x1FAFF -> true
        in 0x2600..0x27BF -> true
        in 0x2B00..0x2BFF -> true
        in 0xFE00..0xFE0F -> true
        in 0xE0000..0xE01EF -> true
        in 0x1F1E6..0x1F1FF -> true
        (cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0xFEFF) -> true
        (cp == 0x20E3) -> true
        in 0x2700..0x27BF -> true
        (cp == 0x2B50 || cp == 0x2B06 || cp == 0x2B07) -> true
        else -> false
    }

    fun clean(raw: String): String {
        if (raw.isEmpty()) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val cp = raw.codePointAt(i)
            if (!isPictograph(cp)) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        var out = sb.toString()
        out = out.replace("[]", "").replace("[ ]", "").replace("[x]", "")
        out = out.replace(Regex("""\s{2,}"""), " ")
        return out
    }
}
