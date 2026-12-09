package com.openminis.app.sandbox

import java.io.File
import java.io.InputStream
import java.nio.charset.Charset

/**
 * The tar reader used to unpack the bundled container image.
 *
 * It lives in its own object rather than on [RootfsManager] so the tests can drive the code
 * that actually runs. `TarExtractionTest` used to exercise a hand-copied duplicate of this
 * loop, which is how the absolute-symlink rejection shipped without a failing test.
 */
internal object TarExtractor {

    fun extract(input: InputStream, targetDir: File) {
        val header = ByteArray(512)
        val limits = TarSafety.Limits()

        while (true) {
            val bytesRead = readFully(input, header)
            if (bytesRead < 512) break

            if (header.all { it == 0.toByte() }) break

            val name = extractString(header, 0, 100)
            val modeOctal = extractString(header, 100, 8)
            val sizeOctal = extractString(header, 124, 12)
            val typeFlag = header[156].toInt().toChar()
            val linkName = extractString(header, 157, 100)
            val mode = modeOctal.trim().toIntOrNull(8) ?: 0

            val prefix = extractString(header, 345, 155)
            val fullName = if (prefix.isNotEmpty()) "$prefix/$name" else name

            if (fullName.isEmpty()) break

            val size = sizeOctal.trim().toLongOrNull(8) ?: 0L
            // Fail closed on any entry that escapes the rootfs, on oversized entries and on
            // archives with too many entries. A half-extracted tree is deleted by the caller.
            limits.record(size)
            val outFile = TarSafety.safeTarget(targetDir, fullName)
                ?: throw java.io.IOException("tar entry escapes rootfs: $fullName")

            when (typeFlag) {
                '5', 'D' -> {
                    if (!outFile.mkdirs() && !outFile.isDirectory) {
                        throw java.io.IOException("cannot create directory entry: $fullName")
                    }
                }
                '2' -> {
                    val stored = TarSafety.storedLinkName(targetDir, fullName, linkName)
                        ?: throw java.io.IOException("tar symlink escapes rootfs: $fullName -> $linkName")
                    outFile.parentFile?.mkdirs()
                    java.nio.file.Files.createSymbolicLink(
                        outFile.toPath(),
                        java.nio.file.Paths.get(stored)
                    )
                }
                '0', '\u0000' -> {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { output ->
                        var remaining = size
                        val buf = ByteArray(8192)
                        while (remaining > 0) {
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            val n = input.read(buf, 0, toRead)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            remaining -= n
                        }
                    }
                    if (mode and 0b001_001_001 != 0) {
                        outFile.setExecutable(true, false)
                    }
                    val remainder = (size % 512).toInt()
                    if (remainder != 0) {
                        skipFully(input, (512 - remainder).toLong())
                    }
                    continue
                }
                '1' -> {
                    // Hard links name another archive member, so an absolute name is a malformed
                    // header rather than a guest path; resolve it the same way and fail closed.
                    val linkTarget = TarSafety.linkDestination(targetDir, fullName, linkName)
                        ?: throw java.io.IOException("tar hardlink escapes rootfs: $fullName -> $linkName")
                    // Tar hard links name another ARCHIVE member: the link name is
                    // relative to the archive root, not to the link's own directory
                    // (that rule belongs to symlinks). Fall back to a root-relative
                    // resolution when the entry-relative one is not a real member.
                    val resolved = if (linkTarget.exists()) linkTarget
                        else TarSafety.safeTarget(targetDir, linkName.trim()) ?: linkTarget
                    outFile.parentFile?.mkdirs()
                    if (resolved.exists()) {
                        // A real hard link keeps the mode and the inode, which is what the image
                        // intends (gunzip/uncompress, perl/perl5.x). Copying would silently
                        // drop the executable bit and double the bytes.
                        val linked = runCatching {
                            java.nio.file.Files.createLink(outFile.toPath(), resolved.toPath())
                        }.isSuccess
                        if (!linked) {
                            resolved.copyTo(outFile, overwrite = true)
                            if (resolved.canExecute()) outFile.setExecutable(true, false)
                        }
                    }
                }
                else -> {
                }
            }

            if (typeFlag != '0' && typeFlag != '\u0000' && size > 0) {
                val blocks = (size + 511) / 512 * 512
                skipFully(input, blocks)
            }
        }
    }

    fun extractString(header: ByteArray, offset: Int, length: Int): String {
        val end = minOf(offset + length, header.size)
        var actualEnd = offset
        for (i in offset until end) {
            if (header[i] == 0.toByte()) break
            actualEnd = i + 1
        }
        return String(header, offset, actualEnd - offset, Charset.forName("UTF-8"))
    }

    fun readFully(input: InputStream, buf: ByteArray): Int {
        var offset = 0
        while (offset < buf.size) {
            val n = input.read(buf, offset, buf.size - offset)
            if (n < 0) return offset
            offset += n
        }
        return offset
    }

    fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        val buf = ByteArray(8192)
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, toRead)
            if (n < 0) break
            remaining -= n
        }
    }
}
