package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactionGuardTest {

    @Test
    fun `a summary that really shrinks the history is accepted`() {
        assertNull(CompactionGuard.rejectionReason(summaryTokens = 2_000, replacedTokens = 30_000))
        assertTrue(CompactionGuard.judge(2_000, 30_000) is CompactionGuard.Verdict.Accept)
    }

    @Test
    fun `an empty summary is rejected`() {
        assertEquals("empty-summary", CompactionGuard.rejectionReason(0, 30_000))
    }

    @Test
    fun `a summary as large as what it replaces is rejected`() {
        val reason = CompactionGuard.rejectionReason(30_000, 30_000)
        assertTrue(reason != null && reason.startsWith("no-shrink"))
    }

    @Test
    fun `the shrink threshold sits at three quarters`() {
        assertNull("22 400 of 30 000 still shrinks", CompactionGuard.rejectionReason(22_400, 30_000))
        assertTrue(
            "22 600 of 30 000 is theatre",
            CompactionGuard.rejectionReason(22_600, 30_000) != null,
        )
    }

    @Test
    fun `replacing nothing is rejected`() {
        assertEquals("nothing-replaced", CompactionGuard.rejectionReason(100, 0))
    }
}
