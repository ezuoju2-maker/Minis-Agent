package com.openminis.app.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanGuardTest {

    @Test
    fun `unfinished counts both pending and in progress`() {
        assertEquals(3, PlanGuard.Counts(pending = 2, inProgress = 1).unfinished)
        assertEquals(0, PlanGuard.Counts(pending = 0, inProgress = 0).unfinished)
    }

    @Test
    fun `a finished plan produces no nudge`() {
        assertNull(PlanGuard.nudge(PlanGuard.Counts(pending = 0, inProgress = 0)))
    }

    @Test
    fun `the nudge names how many items are left and how to close them`() {
        val text = PlanGuard.nudge(PlanGuard.Counts(pending = 2, inProgress = 1))!!
        assertTrue(text.contains("3 unfinished"))
        assertTrue(text.contains("2 pending"))
        assertTrue(text.contains("1 in progress"))
        assertTrue(text.contains("todo_write"))
        assertTrue("must not ask for more than one step", text.contains("One verification step"))
    }

    @Test
    fun `pending-only and in-progress-only plans still get a nudge`() {
        assertTrue(PlanGuard.nudge(PlanGuard.Counts(pending = 1, inProgress = 0))!!.contains("1 pending"))
        assertTrue(PlanGuard.nudge(PlanGuard.Counts(pending = 0, inProgress = 1))!!.contains("1 in progress"))
    }
}
