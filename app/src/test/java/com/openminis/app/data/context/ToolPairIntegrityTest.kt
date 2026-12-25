package com.openminis.app.data.context

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPairIntegrityTest {

    private fun user(text: String) = LLMMessage(
        role = LLMMessage.Role.USER,
        content = text,
        contentParts = listOf(AgentContentPart.Text(text)),
    )

    private fun assistant(vararg parts: AgentContentPart) = LLMMessage(
        role = LLMMessage.Role.ASSISTANT,
        content = "",
        contentParts = parts.toList(),
    )

    private fun resultUser(id: String) = LLMMessage(
        role = LLMMessage.Role.USER,
        content = "",
        contentParts = listOf(AgentContentPart.ToolResult(id, "shell_execute", "ok")),
    )

    private fun call(id: String) = AgentContentPart.ToolUse(id, "shell_execute", JSONObject("{}"))

    @Test
    fun `a complete pair is clean`() {
        val finding = ToolPairIntegrity.inspect(listOf(assistant(call("t1")), resultUser("t1")))
        assertTrue(finding.clean)
        assertEquals("orphan_results=0 orphan_uses=0 duplicates=0", finding.summary())
    }

    @Test
    fun `a result with no call is reported`() {
        val finding = ToolPairIntegrity.inspect(listOf(user("hi"), resultUser("ghost")))
        assertFalse(finding.clean)
        assertEquals(1, finding.orphanToolResults)
    }

    @Test
    fun `a call answered by a later turn is reported`() {
        val finding = ToolPairIntegrity.inspect(
            listOf(assistant(call("t1")), user("never mind, do something else")),
        )
        assertFalse(finding.clean)
        assertEquals(1, finding.orphanToolUses)
    }

    @Test
    fun `a trailing call in flight is not reported`() {
        val finding = ToolPairIntegrity.inspect(listOf(user("go"), assistant(call("t1"))))
        assertTrue("the loop has not moved past this call yet", finding.clean)
    }

    @Test
    fun `duplicate result ids are counted`() {
        val finding = ToolPairIntegrity.inspect(
            listOf(assistant(call("t1")), resultUser("t1"), resultUser("t1")),
        )
        assertEquals(1, finding.duplicateResultIds)
        assertFalse(finding.clean)
    }
}
