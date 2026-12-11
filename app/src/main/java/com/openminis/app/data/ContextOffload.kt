package com.openminis.app.data

import android.content.Context
import com.openminis.app.data.context.ContextArtifactPolicy
import com.openminis.app.logging.AppLogger
import java.io.File

object ContextOffload {
    const val LINUX_OFFLOADS_DIR = "/var/minis/offloads"

    const val OFFLOADED_PREFIX = "[CONTEXT OFFLOADED]"

    const val SYSTEM_NOTICE_TAG = "[Minis System Notice]"

    const val SYSTEM_REMINDER_OPEN = "<system-reminder>"

    fun toolsDir(context: Context, sessionId: String): File =
        File(context.filesDir, "minis-sessions/$sessionId/offloads/tools")

    private fun ensureToolsDir(context: Context, sessionId: String): File {
        val dir = toolsDir(context, sessionId)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private data class PersistResult(
        val dedupHit: Boolean,
        val reuseVerified: Boolean,
        val replacedCorrupt: Boolean,
    )

    /**
     * Write one content-addressed artifact plus its sidecar. A repeated result
     * resolves to the same file name, so the bytes are not written twice. The
     * full content is always kept: a size cap here would break file_read's
     * promise that the original evidence can be recovered.
     *
     * A reuse is only a hit when the existing bytes still match the digest: a
     * truncated or tampered file of the same length must never be handed back
     * as if it were the original evidence. Both writes go through a temporary
     * file so a killed process cannot leave a half-written artifact.
     */
    private fun persist(
        dir: File,
        decision: ContextArtifactPolicy.Decision,
        bytes: ByteArray,
    ): PersistResult {
        val file = File(dir, decision.fileName)
        val meta = File(dir, decision.sidecarName)
        var corruptReuse = false
        var reuseVerified = true
        var dedupHit = false
        if (file.isFile && file.length() == bytes.size.toLong()) {
            val existing = runCatching { file.readBytes() }.getOrNull()
            if (existing != null && ContextArtifactPolicy.verify(existing, decision.digest)) {
                dedupHit = true
            } else {
                corruptReuse = true
                reuseVerified = false
            }
        }
        if (!dedupHit) atomicWrite(file, bytes)
        val sidecarValid = meta.isFile && runCatching { meta.readText() }.getOrNull()
            ?.contains("\"sha256\":\"${decision.digest}\"") == true
        if (!sidecarValid) {
            atomicWrite(meta, decision.sidecarJson.toByteArray(Charsets.UTF_8))
        }
        return PersistResult(dedupHit, reuseVerified, corruptReuse)
    }

    private fun atomicWrite(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    fun offloadContent(
        context: Context,
        sessionId: String,
        content: String,
        toolId: String,
        toolName: String,
        ext: String = "txt",
        argsHash: String = "",
        exitCode: Int? = null,
    ): String {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val decision = ContextArtifactPolicy.decide(
            toolName = toolName,
            toolId = toolId,
            bytes = bytes,
            ext = ext,
            nowMs = System.currentTimeMillis(),
            argsHash = argsHash,
            exitCode = exitCode,
        )
        return try {
            val result = persist(ensureToolsDir(context, sessionId), decision, bytes)
            reportPersist(decision, result)
            "$LINUX_OFFLOADS_DIR/tools/${decision.fileName}"
        } catch (e: Exception) {
            AppLogger.warning(TAG, "offloadContent failed: ${e.message}")
            ""
        }
    }

    private fun reportPersist(decision: ContextArtifactPolicy.Decision, result: PersistResult) {
        AppLogger.info(
            ContextArtifactPolicy.TAG,
            ContextArtifactPolicy.line(decision, result.dedupHit, result.reuseVerified),
        )
        if (result.replacedCorrupt) {
            AppLogger.warning(
                TAG,
                "[ctx-artifact] replaced corrupt artifact ${decision.fileName}",
            )
        }
    }

    fun offloadImage(
        context: Context,
        sessionId: String,
        bytes: ByteArray,
        toolId: String,
        mimeType: String,
    ): String {
        val ext = when (mimeType) {
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            else -> "bin"
        }
        val decision = ContextArtifactPolicy.decide(
            toolName = "image",
            toolId = toolId,
            bytes = bytes,
            ext = ext,
            nowMs = System.currentTimeMillis(),
        )
        return try {
            val result = persist(ensureToolsDir(context, sessionId), decision, bytes)
            reportPersist(decision, result)
            "$LINUX_OFFLOADS_DIR/tools/${decision.fileName}"
        } catch (e: Exception) {
            AppLogger.warning(TAG, "offloadImage failed: ${e.message}")
            ""
        }
    }

    fun stub(approxTokens: Int, byteCount: Int, linuxPath: String): String =
        "$OFFLOADED_PREFIX Content (~$approxTokens tokens, $byteCount bytes) saved to: $linuxPath\n" +
            "Use file_read tool to retrieve if needed."

    fun prunedArgumentNotice(approxTokens: Int, byteCount: Int, linuxPath: String): String =
        "$SYSTEM_REMINDER_OPEN\n" +
            "$SYSTEM_NOTICE_TAG The original content (~$approxTokens tokens, " +
            "$byteCount bytes) of this tool argument has been pruned to save context " +
            "and offloaded to: $linuxPath\n\n" +
            "CRITICAL: This is a placeholder notice, NOT actual file content. NEVER pass " +
            "this placeholder or reuse it in subsequent file_write or file_edit calls. " +
            "If you need the original content, call file_read on the offloaded path first.\n" +
            "</system-reminder>"

    fun isOffloadPlaceholder(value: String): Boolean {
        val trimmed = value.trimStart()
        if (trimmed.startsWith(SYSTEM_REMINDER_OPEN) && trimmed.contains(SYSTEM_NOTICE_TAG)) {
            return true
        }
        return trimmed.startsWith(OFFLOADED_PREFIX)
    }

    fun placeholderWriteRefusal(field: String, path: String): String =
        "Error: '$field' is an offload placeholder, not real " +
            "content — the original text was moved out of context to free tokens and only " +
            "this reference remains in the conversation. Nothing was written to $path; the " +
            "file is unchanged. Use file_read on the path named inside the placeholder to " +
            "recover the real content, then re-issue this write with it."

    fun offloadReadbackPath(content: String): String? {
        if (!content.startsWith("[")) return null
        val close = content.indexOf(']')
        if (close <= 1) return null
        val header = content.substring(1, close)
        val path = header.substringBefore('|').trim()
        if (path.isEmpty()) return null
        if (path != LINUX_OFFLOADS_DIR && !path.startsWith("$LINUX_OFFLOADS_DIR/")) return null
        return path
    }

    private const val TAG = "ContextOffload"
}
