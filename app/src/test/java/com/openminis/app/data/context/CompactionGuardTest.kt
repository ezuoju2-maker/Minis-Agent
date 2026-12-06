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
    fun `the ratio threshold sits at three quarters`() {
        assertNull("22 400 of 30 000 still shrinks", CompactionGuard.rejectionReason(22_400, 30_000))
        assertNull(
            "22 600 of 30 000 saves 7 400 tokens — above the ratio line, still worth it",
            CompactionGuard.rejectionReason(22_600, 30_000),
        )
    }

    @Test
    fun `above the ratio line a compaction must save enough tokens to be worth a model call`() {
        // 10 000 → 8 000: 省 2 000，低于绝对下限，且比例 0.80 越线 → 拒绝
        assertTrue(CompactionGuard.rejectionReason(8_000, 10_000) != null)
        // 10 000 → 5 500: 省 4 500，达到绝对下限 → 放行
        assertNull(CompactionGuard.rejectionReason(5_500, 10_000))
    }

    @Test
    fun `a summary that barely shrinks anything is always rejected`() {
        // 0.95 以上不看绝对节省：100 000 → 96 000 只省 4 000，正好卡在下限也不放行
        assertTrue(CompactionGuard.rejectionReason(96_000, 100_000) != null)
        assertTrue(CompactionGuard.rejectionReason(99_000, 100_000) != null)
    }

    @Test
    fun `replacing nothing is rejected`() {
        assertEquals("nothing-replaced", CompactionGuard.rejectionReason(100, 0))
    }
}
