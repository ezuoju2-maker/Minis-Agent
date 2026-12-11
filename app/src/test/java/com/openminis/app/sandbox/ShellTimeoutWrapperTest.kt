package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regression corpus: safe wrappers used to decide the runtime budget.
 * Every line here is a normal command whose deadline was wrong on `main`
 * before this fix; a future rule that reintroduces the misclassification
 * fails this test. (Verified with a re-runnable replica of forCommand.)
 */
class ShellTimeoutWrapperTest {

    @Test
    fun `safe wrappers no longer decide how long a command may run`() {
        val cases = listOf(
            Triple("timeout 5 ls -la", ShellTimeoutPolicy.QUICK_TIMEOUT_MS, "quick wrapper"),
            Triple("env CI=1 make -j4", ShellTimeoutPolicy.BUILD_TIMEOUT_MS, "build under env"),
            Triple("nice -n 5 cargo build", ShellTimeoutPolicy.BUILD_TIMEOUT_MS, "build under nice"),
            Triple("command ls -la", ShellTimeoutPolicy.QUICK_TIMEOUT_MS, "builtin wrapper"),
            Triple("stdbuf -oL curl -sL https://example.com", ShellTimeoutPolicy.NETWORK_TIMEOUT_MS, "network under stdbuf"),
            Triple("/usr/bin/make -j4", ShellTimeoutPolicy.BUILD_TIMEOUT_MS, "absolute argv0"),
            Triple("timeout 300 npm install", ShellTimeoutPolicy.INSTALL_TIMEOUT_MS, "install under timeout"),
        )
        for ((cmd, expected, why) in cases) {
            assertEquals("$cmd ($why)", expected, ShellTimeoutPolicy.forCommand(cmd))
        }
    }

    @Test
    fun `the existing timeout taxonomy is unchanged`() {
        assertEquals(ShellTimeoutPolicy.QUICK_TIMEOUT_MS, ShellTimeoutPolicy.forCommand("ls -la /tmp"))
        assertEquals(ShellTimeoutPolicy.BUILD_TIMEOUT_MS, ShellTimeoutPolicy.forCommand("cd /opt && make -j4"))
        assertEquals(ShellTimeoutPolicy.INSTALL_TIMEOUT_MS, ShellTimeoutPolicy.forCommand("export CI=1; npm install"))
        assertEquals(ShellTimeoutPolicy.DEFAULT_TIMEOUT_MS, ShellTimeoutPolicy.forCommand("find / -name *.so"))
        assertEquals(ShellTimeoutPolicy.DEFAULT_TIMEOUT_MS, ShellTimeoutPolicy.forCommand("grep -r ERROR /var/log"))
        assertEquals(ShellTimeoutPolicy.NETWORK_TIMEOUT_MS, ShellTimeoutPolicy.forCommand("curl -sL https://example.com"))
        assertEquals(ShellTimeoutPolicy.LONG_RUNNING_TIMEOUT_MS, ShellTimeoutPolicy.forCommand("nmap -sT -p- 10.0.0.0/24"))
        assertEquals(ShellTimeoutPolicy.DEFAULT_TIMEOUT_MS, ShellTimeoutPolicy.forCommand("   "))
    }

    @Test
    fun `a quoted pipe still cannot split the budget`() {
        assertEquals(ShellTimeoutPolicy.QUICK_TIMEOUT_MS, ShellTimeoutPolicy.forCommand("grep \"a|b\" f.txt"))
        assertEquals(ShellTimeoutPolicy.BUILD_TIMEOUT_MS, ShellTimeoutPolicy.forCommand("echo \"a;b\" | make -j4"))
    }
}
