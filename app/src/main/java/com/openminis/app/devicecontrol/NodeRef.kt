package com.openminis.app.devicecontrol

/**
 * A node identity that survives a redraw. Pure data: the Android layer builds
 * these from AccessibilityNodeInfo; nothing here keeps a live Binder handle.
 */
data class NodeRef(
    val windowType: String = "application",
    val windowId: Int = 0,
    val pkg: String = "",
    val className: String = "",
    val resourceId: String = "",
    val label: String = "",
    val structurePath: String = "",
    val siblingOrdinal: Int = 0,
    val bounds: String = "",
    val flags: Int = 0,
) {
    fun key(): String = buildString(96) {
        append(windowType).append('|').append(windowId).append('|').append(pkg).append('|')
        append(className).append('|').append(resourceId).append('|')
        append(normalizeLabel(label)).append('|').append(structurePath).append('|').append(siblingOrdinal)
    }

    companion object {
        /** Clock, counters and badge numbers must not make a whole tree look new. */
        fun normalizeLabel(raw: String): String {
            val sb = StringBuilder(raw.length)
            var lastDigit = false
            for (ch in raw.trim().lowercase()) {
                when {
                    ch.isDigit() -> if (!lastDigit) {
                        sb.append('#')
                        lastDigit = true
                    }
                    ch.isWhitespace() -> Unit
                    ch == ':' || ch == '/' || ch == '-' || ch == '.' -> {
                        sb.append('-')
                        lastDigit = false
                    }
                    else -> {
                        sb.append(ch)
                        lastDigit = false
                    }
                }
            }
            return sb.toString()
        }
    }
}

object TreeFingerprint {
    fun of(refs: List<NodeRef>): String {
        if (refs.isEmpty()) return "empty"
        val keys = refs.map { it.key() }.sorted()
        var hash = -3750763034362895579L
        for (key in keys) {
            for (ch in key) {
                hash = hash xor ch.toInt().toLong()
                hash *= 1099511628211L
            }
            hash = hash xor 10L
            hash *= 1099511628211L
        }
        return java.lang.Long.toHexString(hash)
    }

    fun changed(before: String, after: String): Boolean = before != after
}
