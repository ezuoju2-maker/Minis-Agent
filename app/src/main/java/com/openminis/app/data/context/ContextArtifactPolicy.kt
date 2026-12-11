package com.openminis.app.data.context

import java.security.MessageDigest
import java.util.Locale

/**
 * Content-addressed naming for offloaded tool results.
 *
 * The old name was `<tool>_<call id>.<ext>`: two calls that returned the same
 * bytes wrote two full copies, and nothing recorded what those bytes were. The
 * name now carries a digest of the content, so a repeated result resolves to
 * one file; a small sidecar records the hash, byte count and caller metadata so
 * a later read can verify rather than trust the artifact.
 *
 * This is a naming and metadata policy only. It does not truncate content:
 * dropping bytes to fit a size cap would break the promise that file_read can
 * recover the original evidence. Pure JVM: no Android, no org.json.
 */
object ContextArtifactPolicy {

    const val TAG = "ctx-artifact"
    const val POLICY_VERSION = "board02-2"
    const val SCHEMA_VERSION = 1
    const val HASH_CHARS = 12
    const val MAX_TOOL_NAME_CHARS = 48

    private const val HEX = "0123456789abcdef"
    private val UNSAFE_NAME = Regex("[^A-Za-z0-9._-]")
    private val SAFE_EXT = Regex("[a-z0-9]{1,8}")

    data class Decision(
        val fileName: String,
        val sidecarName: String,
        val digest: String,
        val bytes: Int,
        val sidecarJson: String,
    )

    fun digest(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(md.size * 2)
        for (b in md) {
            val v = b.toInt() and 0xff
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return sb.toString()
    }

    fun digest(text: String): String = digest(text.toByteArray(Charsets.UTF_8))

    /** Reused artifacts must be checked against the digest, not trusted by size. */
    fun verify(bytes: ByteArray, digestHex: String): Boolean = digest(bytes) == digestHex

    /** Keep names readable but never let a tool name become a path. */
    fun safeToolName(raw: String): String {
        val cleaned = UNSAFE_NAME.replace(raw, "_").replace("..", "_")
        val trimmed = cleaned.trim('_', '.').take(MAX_TOOL_NAME_CHARS)
        return trimmed.ifEmpty { "tool" }
    }

    fun safeExt(raw: String): String {
        val lower = raw.trim().lowercase(Locale.US).removePrefix(".")
        return lower.takeIf { SAFE_EXT.matches(it) } ?: "txt"
    }

    fun fileName(toolName: String, digest: String, ext: String): String =
        "${safeToolName(toolName)}_${digest.take(HASH_CHARS)}.${safeExt(ext)}"

    fun decide(
        toolName: String,
        toolId: String,
        bytes: ByteArray,
        ext: String,
        nowMs: Long,
        argsHash: String = "",
        exitCode: Int? = null,
    ): Decision {
        val sum = digest(bytes)
        val name = fileName(toolName, sum, ext)
        val sidecar = sidecarJson(
            toolName = toolName,
            toolId = toolId,
            digest = sum,
            bytes = bytes.size,
            fileName = name,
            nowMs = nowMs,
            argsHash = argsHash,
            exitCode = exitCode,
        )
        return Decision(
            fileName = name,
            sidecarName = "$name.meta.json",
            digest = sum,
            bytes = bytes.size,
            sidecarJson = sidecar,
        )
    }

    fun sidecarJson(
        toolName: String,
        toolId: String,
        digest: String,
        bytes: Int,
        fileName: String,
        nowMs: Long,
        argsHash: String,
        exitCode: Int?,
    ): String = buildString(240) {
        append("{\"schema_version\":").append(SCHEMA_VERSION)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"tool\":\"").append(esc(toolName)).append('"')
        append(",\"tool_id\":\"").append(esc(toolId.takeLast(12))).append('"')
        append(",\"file\":\"").append(esc(fileName)).append('"')
        append(",\"sha256\":\"").append(digest).append('"')
        append(",\"bytes\":").append(bytes)
        append(",\"args_hash\":\"").append(esc(argsHash)).append('"')
        append(",\"exit_code\":").append(exitCode?.toString() ?: "null")
        append(",\"created_at_ms\":").append(nowMs)
        append('}')
    }

    /** One bounded NDJSON line per offload, including a dedup hit. */
    fun line(d: Decision, dedupHit: Boolean, reuseVerified: Boolean = true): String = buildString(240) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"file\":\"").append(esc(d.fileName)).append('"')
        append(",\"sha256\":\"").append(d.digest).append('"')
        append(",\"bytes\":").append(d.bytes)
        append(",\"dedup_hit\":").append(dedupHit)
        append(",\"reuse_verified\":").append(reuseVerified)
        append(",\"sidecar\":\"").append(esc(d.sidecarName)).append('"')
        append('}')
    }

    fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
