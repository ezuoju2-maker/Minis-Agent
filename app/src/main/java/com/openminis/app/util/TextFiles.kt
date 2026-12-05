package com.openminis.app.util

import java.io.File
import java.io.InputStreamReader

/**
 * Bounded text reads.
 *
 * `File.readText()` allocates the whole file first and only then do callers take the first N
 * characters — a 200 MB crash log or a runaway tool output becomes an OOM before the truncation
 * ever runs. These helpers stop at the cap instead of after it.
 */
object TextFiles {

    const val DEFAULT_LOG_CAP_BYTES = 2 * 1024 * 1024

    /** Reads at most [maxBytes] from the head of [file], decoded as UTF-8. */
    fun readHead(file: File, maxBytes: Int = DEFAULT_LOG_CAP_BYTES): String? {
        if (!file.isFile) return null
        return runCatching {
            file.inputStream().buffered().use { input ->
                val buf = ByteArray(maxBytes)
                var read = 0
                while (read < maxBytes) {
                    val n = input.read(buf, read, maxBytes - read)
                    if (n <= 0) break
                    read += n
                }
                String(buf, 0, read, Charsets.UTF_8)
            }
        }.getOrNull()
    }

    /** Reads at most [maxChars] characters, never holding more than that in memory. */
    fun readHeadChars(file: File, maxChars: Int): String? {
        if (!file.isFile) return null
        return runCatching {
            InputStreamReader(file.inputStream(), Charsets.UTF_8).use { reader ->
                val buf = CharArray(maxChars)
                var read = 0
                while (read < maxChars) {
                    val n = reader.read(buf, read, maxChars - read)
                    if (n <= 0) break
                    read += n
                }
                String(buf, 0, read)
            }
        }.getOrNull()
    }
}
