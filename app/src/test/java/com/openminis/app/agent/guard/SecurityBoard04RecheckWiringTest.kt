package com.openminis.app.agent.guard

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The low-false-positive fixes must sit on the shipped paths, not only in tests. */
class SecurityBoard04RecheckWiringTest {

    @Test
    fun `read only mode uses the intent classifier`() {
        val s = ProductionSources.read("agent/guard/SandboxGuard.kt")
        assertTrue(s.contains("CommandIntent.isWriteCommand(command)"))
        assertFalse("whole-string regex list must be gone", s.contains("WRITE_WORDS"))
    }

    @Test
    fun `substitution and eval verdicts use command position`() {
        val s = ProductionSources.read("tools/CommandRiskPolicy.kt")
        assertTrue(s.contains("CommandIntent.dynamicRiskyVerb(compact)"))
        assertFalse("whole-string verb regex must be gone", s.contains("RISKY_IN_SUBSTITUTION"))
    }

    @Test
    fun `the loop emits an intent line and a safe decision baseline`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("CommandIntent.intentOf(command)"))
        assertTrue(vm.contains("CommandIntent.line(commandIntent)"))
        assertTrue(vm.contains("rule = \"none\", action = \"allow\""))
    }

    @Test
    fun `the intent classifier stays pure JVM`() {
        val s = ProductionSources.read("tools/CommandIntent.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun dynamicRiskyVerb("))
        assertTrue(s.contains("fun isWriteCommand("))
        assertTrue(s.contains("fun line("))
    }
}
