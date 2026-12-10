package com.openminis.app.data.context

/**
 * Frozen preview + recoverable offload anchor.
 *
 * A large tool result must leave the context without losing the evidence it
 * carries. The model gets a short, immutable preview and a stub that names the
 * artifact, its sha256, its byte range and the read-back instruction. Cutting
 * at a surrogate boundary (or mid UTF-8 sequence) is the classic way to turn
 * that preview into an invalid string, so truncation walks code points.
 *
 * Pure JVM: no Android, no org.json.
 */
object FrozenPreview {

    const val TAG = "ctx-frozen-preview"
    const val POLICY_VERSION = "board02-1"
    const val MAX_PREVIEW_CHARS = 2_048
    const val STUB_PREFIX = "[FROZEN ARTIFACT]"

    data class Anchor(
        val path: String,
        val sha256: String,
        val byteStart: Long,
        val byteEnd: Long,
        val mime: String,
        val approxTokens: Int,
    )

    data class Frozen(
        val preview: String,
        val stub: String,
        val anchor: Anchor,
        val originalChars: Int,
        val previewChars: Int,
        val utf8Valid: Boolean,
    ) {
        val wasFrozen: Boolean get() = previewChars < originalChars
    }

    /** Cut on a code-point boundary so a surrogate pair is never split. */
    fun safeTruncate(text: String, maxChars: Int): String {
        if (maxChars <= 0 || text.length <= maxChars) return if (maxChars <= 0) "" else text
        var end = maxChars.coerceAtMost(text.length)
        if (end < text.length && Character.isHighSurrogate(text[end - 1]) &&
            Character.isLowSurrogate(text[end])
        ) end--
        return text.substring(0, end)
    }

    fun sha256(text: String): String {
        val bytes = java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(64)
        for (b in bytes) sb.append(((b.toInt() and 0xff) + 0x100).toString(16).substring(1))
        return sb.toString()
    }

    /** A String is UTF-8 safe when it round-trips without replacement chars. */
    fun utf8Safe(text: String): Boolean {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val back = String(bytes, Charsets.UTF_8)
        return back == text && !back.contains('\uFFFD')
    }

    fun freeze(
        content: String,
        path: String,
        maxPreviewChars: Int = MAX_PREVIEW_CHARS,
        mime: String = "text/plain",
        charsPerToken: Int = 4,
    ): Frozen {
        val preview = safeTruncate(content, maxPreviewChars.coerceAtLeast(1))
        val bytes = content.toByteArray(Charsets.UTF_8)
        val anchor = Anchor(
            path = path,
            sha256 = sha256(content),
            byteStart = 0L,
            byteEnd = bytes.size.toLong(),
            mime = mime,
            approxTokens = (content.length / charsPerToken.coerceAtLeast(1)).coerceAtLeast(1),
        )
        val stub = buildString(220) {
            append(STUB_PREFIX).append(" saved to ").append(path)
            append(" | sha256=").append(anchor.sha256)
            append(" | bytes=").append(anchor.byteStart).append('-').append(anchor.byteEnd)
            append(" | mime=").append(mime)
            append(" | ~").append(anchor.approxTokens).append(" tokens")
            append("\nThe frozen preview below is immutable evidence, not the full content. ")
            append("Reopen with file_read on the path, then verify sha256 before reuse.")
        }
        return Frozen(
            preview = preview,
            stub = stub,
            anchor = anchor,
            originalChars = content.length,
            previewChars = preview.length,
            utf8Valid = utf8Safe(preview) && utf8Safe(stub),
        )
    }

    /** Reopen verification: digest and byte range must both match. */
    fun reopen(anchor: Anchor, fullContent: String): Boolean {
        if (anchor.sha256 != sha256(fullContent)) return false
        val size = fullContent.toByteArray(Charsets.UTF_8).size.toLong()
        return anchor.byteStart == 0L && anchor.byteEnd == size && anchor.byteEnd >= anchor.byteStart
    }

    fun line(f: Frozen): String = buildString(200) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"original_chars\":").append(f.originalChars)
        append(",\"preview_chars\":").append(f.previewChars)
        append(",\"max_preview_chars\":").append(MAX_PREVIEW_CHARS)
        append(",\"frozen\":").append(f.wasFrozen)
        append(",\"valid_utf8\":").append(f.utf8Valid)
        append(",\"bytes\":").append(f.anchor.byteEnd)
        append(",\"sha256\":\"").append(f.anchor.sha256.take(16)).append('"')
        append('}')
    }
}
