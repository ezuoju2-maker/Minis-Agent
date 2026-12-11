package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedTailUtf8Test {

    @Test
    fun `a four byte emoji cut at the tail is dropped not replaced`() {
        // A stream can end after F0 9F 98 of a 4-byte emoji. The old decoder
        // emitted U+FFFD in place of a possible error line.
        val a = BoundedOutputAccumulator(capBytes = 6)
        a.append("ABCDE")
        a.append(byteArrayOf(0xF0.toByte(), 0x9F.toByte(), 0x98.toByte()))
        val text = a.text()
        assertFalse("must not contain a replacement char: $text", text.contains("\ufffd"))
        assertTrue("readable prefix must survive: $text", text.endsWith("CDE"))
    }

    @Test
    fun `a complete emoji tail is preserved`() {
        val a = BoundedOutputAccumulator(capBytes = 8)
        a.append("AB")
        a.append("\ud83d\ude00")
        assertEquals("AB\ud83d\ude00", a.text())
    }

    @Test
    fun `the last error line still survives a bounded tail`() {
        val a = BoundedOutputAccumulator(capBytes = 96)
        repeat(200) { a.append("compiling file-$it ... ok\n") }
        a.append("error: SELinux denied execmem\n")
        val text = a.text()
        assertTrue(text.contains("error: SELinux denied execmem"))
        assertTrue(a.stats().truncated)
        assertTrue(a.stats().droppedBytes > 0L)
    }

    @Test
    fun `the existing head cut behaviour is untouched`() {
        val a = BoundedOutputAccumulator(capBytes = 2)
        a.append("\u4e2d")
        assertEquals("", a.text())
        val b = BoundedOutputAccumulator(capBytes = 4)
        b.append("B\u4e2d")
        assertEquals("B\u4e2d", b.text())
    }
}
