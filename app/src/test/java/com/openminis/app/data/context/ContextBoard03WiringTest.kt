package com.openminis.app.data.context

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Board 02 -> board 03: the new guards must sit on the real request path. */
class ContextBoard03WiringTest {

    private val vm: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val trim: String by lazy { ProductionSources.read("tools/ToolResultTrim.kt") }
    private val account: String by lazy { ProductionSources.read("data/context/ContextTokenAccount.kt") }

    @Test
    fun `both token account branches record a usage basis`() {
        assertEquals("both loop branches", 2, vm.split("usageBasis =").size - 1)
        assertTrue(vm.contains("ContextTokenAccount.UsageBasis.MISSING"))
        assertTrue(vm.contains("ContextTokenAccount.UsageBasis.REPORTED"))
        assertTrue(vm.contains("usageReportedBeforeExit"))
        assertTrue(vm.contains("usageReportedAfterTools"))
    }

    @Test
    fun `the trimmer uses code point safe cuts on the real path`() {
        assertTrue(trim.contains("headPreservingCodePoints(out, headChars)"))
        assertTrue(trim.contains("tailPreservingCodePoints(out, tailChars)"))
        assertFalse("a plain UTF-16 take must not come back", trim.contains("out.take(headChars)"))
        assertFalse("a plain UTF-16 takeLast must not come back", trim.contains("out.takeLast(charCap)"))
    }

    @Test
    fun `the account and trimmer stay pure JVM`() {
        for (src in listOf(account, trim)) {
            assertFalse("no Android import", src.contains("import android."))
            assertFalse("no org.json import", src.contains("import org.json"))
        }
        assertTrue(account.contains("enum class UsageBasis"))
        assertTrue(account.contains("CONSERVATIVE_AFTER_MISSING = 2"))
    }
}
