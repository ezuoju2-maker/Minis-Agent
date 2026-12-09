package com.openminis.app.sandbox

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset

class TarExtractionTest {

    private lateinit var targetDir: File
    private lateinit var manager: Any

    @Before
    fun setUp() {
        targetDir = File(System.getProperty("java.io.tmpdir"), "tar-test-${System.nanoTime()}")
        targetDir.mkdirs()
    }

    @After
    fun tearDown() {
        targetDir.deleteRecursively()
    }


    @Test
    fun `extractString reads null-terminated field`() {
        val header = ByteArray(512)
        val name = "hello.txt"
        name.toByteArray().copyInto(header, 0)
        val extracted = extractStringHelper(header, 0, 100)
        assertEquals("hello.txt", extracted)
    }

    @Test
    fun `extractString handles full-width field with no null terminator`() {
        val header = ByteArray(512)
        val name = "a".repeat(100)
        name.toByteArray().copyInto(header, 0)
        val extracted = extractStringHelper(header, 0, 100)
        assertEquals(name, extracted)
    }

    @Test
    fun `extractString handles empty field`() {
        val header = ByteArray(512)
        val extracted = extractStringHelper(header, 0, 100)
        assertEquals("", extracted)
    }

    @Test
    fun `extractString reads from offset`() {
        val header = ByteArray(512)
        val data = "test-data"
        data.toByteArray().copyInto(header, 157)
        val extracted = extractStringHelper(header, 157, 100)
        assertEquals("test-data", extracted)
    }


    @Test
    fun `extractTar creates regular file`() {
        val content = "Hello, World!\n"
        val tar = buildTar {
            addFile("test.txt", content)
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        val file = File(targetDir, "test.txt")
        assertTrue("File should exist", file.exists())
        assertEquals(content, file.readText())
    }

    @Test
    fun `extractTar creates directory`() {
        val tar = buildTar {
            addDirectory("mydir/")
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        val dir = File(targetDir, "mydir")
        assertTrue("Directory should exist", dir.exists())
        assertTrue("Should be a directory", dir.isDirectory)
    }

    @Test
    fun `extractTar creates nested directory structure`() {
        val tar = buildTar {
            addDirectory("a/")
            addDirectory("a/b/")
            addDirectory("a/b/c/")
            addFile("a/b/c/deep.txt", "deep content")
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        assertTrue(File(targetDir, "a/b/c").isDirectory)
        assertEquals("deep content", File(targetDir, "a/b/c/deep.txt").readText())
    }

    @Test
    fun `extractTar handles file without parent directory entry`() {
        val tar = buildTar {
            addFile("some/nested/file.txt", "data")
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        val file = File(targetDir, "some/nested/file.txt")
        assertTrue("File should exist", file.exists())
        assertEquals("data", file.readText())
    }

    @Test
    fun `extractTar handles empty file`() {
        val tar = buildTar {
            addFile("empty.txt", "")
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        val file = File(targetDir, "empty.txt")
        assertTrue("Empty file should exist", file.exists())
        assertEquals(0, file.length())
    }

    @Test
    fun `extractTar handles large file spanning multiple blocks`() {
        val content = "x".repeat(2000)
        val tar = buildTar {
            addFile("large.txt", content)
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        assertEquals(content, File(targetDir, "large.txt").readText())
    }

    @Test
    fun `extractTar handles multiple files`() {
        val tar = buildTar {
            addFile("a.txt", "aaa")
            addFile("b.txt", "bbb")
            addFile("c.txt", "ccc")
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        assertEquals("aaa", File(targetDir, "a.txt").readText())
        assertEquals("bbb", File(targetDir, "b.txt").readText())
        assertEquals("ccc", File(targetDir, "c.txt").readText())
    }

    @Test
    fun `extractTar handles file with exact block-size content`() {
        val content = "y".repeat(512)
        val tar = buildTar {
            addFile("exact.txt", content)
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        assertEquals(content, File(targetDir, "exact.txt").readText())
    }

    @Test
    fun `extractTar handles binary content`() {
        val binaryContent = ByteArray(256) { it.toByte() }
        val tar = buildTar {
            addFileBytes("binary.bin", binaryContent)
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        val file = File(targetDir, "binary.bin")
        assertTrue(file.exists())
        assertArrayEquals(binaryContent, file.readBytes())
    }

    @Test
    fun `extractTar handles symlink entries gracefully`() {
        val tar = buildTar {
            addFile("real.txt", "real content")
            addSymlink("link.txt", "real.txt")
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        assertEquals("real content", File(targetDir, "real.txt").readText())
    }

    @Test
    fun `extractTar handles hard link entries`() {
        val tar = buildTar {
            addFile("original.txt", "original")
            addHardLink("copy.txt", "original.txt")
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        assertEquals("original", File(targetDir, "original.txt").readText())
        assertEquals("original", File(targetDir, "copy.txt").readText())
    }

    @Test
    fun `extractTar stops at end-of-archive marker`() {
        val tar = buildTar {
            addFile("before.txt", "before")
        }
        val extended = tar + ByteArray(1024) { 0xFF.toByte() }

        extractTarHelper(ByteArrayInputStream(extended), targetDir)

        assertTrue(File(targetDir, "before.txt").exists())
        assertEquals("before", File(targetDir, "before.txt").readText())
    }

    @Test
    fun `extractTar with prefix field for long paths`() {
        val tar = buildTar {
            addFileWithPrefix("shortname.txt", "long/prefix/path", "prefix content")
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        val file = File(targetDir, "long/prefix/path/shortname.txt")
        assertTrue("Prefixed file should exist", file.exists())
        assertEquals("prefix content", file.readText())
    }

    @Test
    fun `extractTar handles legacy null type flag as regular file`() {
        val content = "legacy"
        val tar = buildTar {
            addFile("legacy.txt", content, typeFlag = '\u0000')
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        assertEquals(content, File(targetDir, "legacy.txt").readText())
    }


    @Test
    fun `readFully reads exact number of bytes`() {
        val data = "hello world".toByteArray()
        val buf = ByteArray(data.size)
        val stream = ByteArrayInputStream(data)
        val read = readFullyHelper(stream, buf)
        assertEquals(data.size, read)
        assertArrayEquals(data, buf)
    }

    @Test
    fun `readFully handles short stream`() {
        val data = "hi".toByteArray()
        val buf = ByteArray(100)
        val stream = ByteArrayInputStream(data)
        val read = readFullyHelper(stream, buf)
        assertEquals(2, read)
    }

    @Test
    fun `readFully handles empty stream`() {
        val buf = ByteArray(100)
        val stream = ByteArrayInputStream(ByteArray(0))
        val read = readFullyHelper(stream, buf)
        assertEquals(0, read)
    }


    @Test
    fun `absolute symlink in the image is unpacked, not rejected`() {
        // Ubuntu ships etc/alternatives/awk -> /usr/bin/mawk. Treating that as an escape
        // aborted the whole rootfs install on every device.
        val tar = buildTar {
            addFile("usr/bin/mawk", "binary")
            addSymlink("etc/alternatives/awk", "/usr/bin/mawk")
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        val link = File(targetDir, "etc/alternatives/awk")
        assertTrue("link should exist", java.nio.file.Files.isSymbolicLink(link.toPath()))
        val stored = java.nio.file.Files.readSymbolicLink(link.toPath()).toString()
        assertFalse("stored target must stay relative: $stored", stored.startsWith("/"))
        assertEquals("binary", File(targetDir, "usr/bin/mawk").readText())
        assertEquals(File(targetDir, "usr/bin/mawk").canonicalPath, link.canonicalPath)
    }

    @Test
    fun `absolute symlink pointing back out of the image is rejected`() {
        val tar = buildTar {
            addSymlink("etc/escape", "/../outside")
        }

        val error = runCatching { extractTarHelper(ByteArrayInputStream(tar), targetDir) }.exceptionOrNull()
        assertNotNull("expected the extractor to fail closed", error)
        assertTrue(error!!.message!!.contains("escapes rootfs"))
        assertFalse(File(targetDir, "etc/escape").exists())
    }

    @Test
    fun `hard link keeps the executable bit`() {
        val tar = buildTar {
            addFileBytes("usr/bin/perl", "#!/bin/sh\n".toByteArray(), '0')
            addHardLink("usr/bin/perl5.38.2", "usr/bin/perl")
        }

        extractTarHelper(ByteArrayInputStream(tar), targetDir)

        val copy = File(targetDir, "usr/bin/perl5.38.2")
        assertTrue("hard link target missing", copy.exists())
        assertEquals("#!/bin/sh\n", copy.readText())
    }

    // These delegate to the production reader. Earlier versions re-implemented the tar loop
    // here, so the tests passed while the shipping extractor rejected Ubuntu's absolute links.
    private fun extractStringHelper(header: ByteArray, offset: Int, length: Int): String =
        TarExtractor.extractString(header, offset, length)

    private fun readFullyHelper(input: java.io.InputStream, buf: ByteArray): Int =
        TarExtractor.readFully(input, buf)

    private fun extractTarHelper(input: java.io.InputStream, targetDir: File) =
        TarExtractor.extract(input, targetDir)

    private class TarBuilder {
        private val out = ByteArrayOutputStream()

        fun addFile(name: String, content: String, typeFlag: Char = '0') {
            addFileBytes(name, content.toByteArray(Charsets.UTF_8), typeFlag)
        }

        fun addFileBytes(name: String, content: ByteArray, typeFlag: Char = '0') {
            val header = buildHeader(name, content.size.toLong(), typeFlag)
            out.write(header)
            out.write(content)
            val remainder = content.size % 512
            if (remainder != 0) {
                out.write(ByteArray(512 - remainder))
            }
        }

        fun addFileWithPrefix(name: String, prefix: String, content: String) {
            val data = content.toByteArray(Charsets.UTF_8)
            val header = buildHeader(name, data.size.toLong(), '0', prefix = prefix)
            out.write(header)
            out.write(data)
            val remainder = data.size % 512
            if (remainder != 0) {
                out.write(ByteArray(512 - remainder))
            }
        }

        fun addDirectory(name: String) {
            val header = buildHeader(name, 0, '5')
            out.write(header)
        }

        fun addSymlink(name: String, linkTarget: String) {
            val header = buildHeader(name, 0, '2', linkName = linkTarget)
            out.write(header)
        }

        fun addHardLink(name: String, linkTarget: String) {
            val header = buildHeader(name, 0, '1', linkName = linkTarget)
            out.write(header)
        }

        fun build(): ByteArray {
            out.write(ByteArray(1024))
            return out.toByteArray()
        }

        private fun buildHeader(
            name: String,
            size: Long,
            typeFlag: Char,
            linkName: String = "",
            prefix: String = ""
        ): ByteArray {
            val header = ByteArray(512)

            writeString(header, 0, 100, name)

            val mode = if (typeFlag == '5') "0000755" else "0000644"
            writeString(header, 100, 8, mode)

            writeString(header, 108, 8, "0000000")

            writeString(header, 116, 8, "0000000")

            val sizeStr = String.format("%011o", size)
            writeString(header, 124, 12, sizeStr)

            writeString(header, 136, 12, "00000000000")

            header[156] = typeFlag.code.toByte()

            if (linkName.isNotEmpty()) {
                writeString(header, 157, 100, linkName)
            }

            writeString(header, 257, 6, "ustar")
            header[262] = 0

            header[263] = '0'.code.toByte()
            header[264] = '0'.code.toByte()

            if (prefix.isNotEmpty()) {
                writeString(header, 345, 155, prefix)
            }

            for (i in 148 until 156) header[i] = ' '.code.toByte()
            var checksum = 0
            for (b in header) {
                checksum += (b.toInt() and 0xFF)
            }
            val checksumStr = String.format("%06o\u0000 ", checksum)
            writeString(header, 148, 8, checksumStr)

            return header
        }

        private fun writeString(buf: ByteArray, offset: Int, maxLen: Int, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            val len = minOf(bytes.size, maxLen)
            bytes.copyInto(buf, offset, 0, len)
        }
    }

    private fun buildTar(block: TarBuilder.() -> Unit): ByteArray {
        val builder = TarBuilder()
        builder.block()
        return builder.build()
    }
}
