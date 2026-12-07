package com.openminis.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeTextTest {

    @Test
    fun `plain ascii behaves like take`() {
        assertEquals("abc", SafeText.takeCodePoints("abcdef", 3))
        assertEquals("abcdef", SafeText.takeCodePoints("abcdef", 10))
        assertEquals("", SafeText.takeCodePoints("abc", 0))
    }

    @Test
    fun `an emoji counts as one character and is never split`() {
        val s = "a😀b"
        assertEquals("a😀", SafeText.takeCodePoints(s, 2))
        assertFalse("must not end on a lone high surrogate", SafeText.takeCodePoints(s, 2).last().isHighSurrogate())
    }

    @Test
    fun `chinese is not cut in the middle of a surrogate pair either`() {
        val s = "技能说明".repeat(80)
        val cut = SafeText.ellipsizeByCodePoints(s, 200)
        assertEquals(200 + 1, cut.codePointCount(0, cut.length))
        assertTrue(cut.endsWith("…"))
    }

    @Test
    fun `no truncation means no ellipsis`() {
        assertEquals("短", SafeText.ellipsizeByCodePoints("短", 200))
    }
}
