package com.openminis.app.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tool-call markup that reaches the reasoning channel instead of the parser.
 * The check only fires on a turn with no text and no tool calls: a model that
 * *explains* markup while answering normally must not be retried.
 */
class DsmlLeakTest {

    @Test
    fun `deepseek markup is detected`() {
        val reasoning = "<｜DSML｜tool_calls> <｜tool▁call▁begin｜>shell_execute"
        assertNotNull(DsmlLeak.marker(reasoning))
        assertTrue(DsmlLeak.isLeak(false, false, "stop", reasoning))
    }

    @Test
    fun `qwen and glm tool_call markup is detected`() {
        assertNotNull(DsmlLeak.marker("<tool_call>{\"name\":\"shell_execute\"}</tool_call>"))
        assertTrue(DsmlLeak.isLeak(false, false, "end_turn", "<tool_call>{\"name\":\"x\"}"))
    }

    @Test
    fun `llama and mistral markers are detected`() {
        assertNotNull(DsmlLeak.marker("<|python_tag|>{\"name\":\"shell_execute\"}"))
        assertNotNull(DsmlLeak.marker("[TOOL_CALLS] [{\"name\":\"shell_execute\"}]"))
    }

    @Test
    fun `a turn with text is never treated as a leak`() {
        assertFalse(DsmlLeak.isLeak(true, false, "stop", "<tool_call>{\"name\":\"x\"}"))
    }

    @Test
    fun `a turn with tool calls is never treated as a leak`() {
        assertFalse(DsmlLeak.isLeak(false, true, "tool_use", "<tool_call>{\"name\":\"x\"}"))
    }

    @Test
    fun `an unfinished turn is not retried`() {
        assertFalse(DsmlLeak.isLeak(false, false, "length", "<tool_call>{\"name\":\"x\"}"))
        assertFalse(DsmlLeak.isLeak(false, false, null, "<tool_call>{\"name\":\"x\"}"))
    }

    @Test
    fun `ordinary reasoning is clean`() {
        assertNull(DsmlLeak.marker("I should read the file first, then patch the parser."))
        assertFalse(DsmlLeak.isLeak(false, false, "stop", "The tests pass; done."))
    }

    @Test
    fun `retries stop after two attempts`() {
        assertTrue(DsmlLeak.next(0) is DsmlLeak.Step.Retry)
        assertTrue(DsmlLeak.next(1) is DsmlLeak.Step.Retry)
        assertEquals(DsmlLeak.Step.GiveUp, DsmlLeak.next(2))
    }
}
