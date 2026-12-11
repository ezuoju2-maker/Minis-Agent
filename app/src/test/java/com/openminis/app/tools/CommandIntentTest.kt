package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandIntentTest {

    @Test
    fun `segments respect quotes and keep ampersand redirects intact`() {
        assertEquals(2, CommandIntent.splitSegments("echo \"a|b\" | head").size)
        assertEquals(1, CommandIntent.splitSegments("echo x &> out.txt").size)
        assertEquals(2, CommandIntent.splitSegments("ls && pwd").size)
        assertEquals(2, CommandIntent.splitSegments("cat a; grep x b").size)
    }

    @Test
    fun `safe wrappers are stripped before classification`() {
        assertEquals("ls", CommandIntent.intentOf("timeout 5 ls").argv0)
        assertEquals("grep", CommandIntent.intentOf("nice -n 5 grep -rn x .").argv0)
        assertEquals("git", CommandIntent.intentOf("env FOO=1 git status").argv0)
        assertEquals("cat", CommandIntent.intentOf("stdbuf -oL cat a.txt").argv0)
        assertTrue(CommandIntent.intentOf("timeout 5 ls").strippedWrappers.contains("timeout"))
    }

    @Test
    fun `a sensitive env wrapper lowers confidence but does not deny`() {
        val i = CommandIntent.intentOf("env LD_PRELOAD=x ls")
        assertTrue(i.strippedWrappers.any { it.startsWith("sensitive") })
        assertEquals(80, i.confidence)
        assertFalse(i.write)
    }

    @Test
    fun `git subcommands are normalised before the write check`() {
        assertFalse(CommandIntent.intentOf("git -C . status").write)
        assertFalse(CommandIntent.intentOf("git --no-pager log --oneline -5").write)
        assertTrue(CommandIntent.intentOf("git -C repo checkout .").write)
        assertTrue(CommandIntent.intentOf("git clone https://example.com/r.git").write)
        assertEquals("status", CommandIntent.gitSubcommand(CommandIntent.tokenize("git -C . status")))
    }

    @Test
    fun `fd redirects to sinks and stdout downloads are not writes`() {
        assertFalse(CommandIntent.intentOf("cat a.txt 2>/dev/null").write)
        assertFalse(CommandIntent.intentOf("echo x > /dev/null").write)
        assertFalse(CommandIntent.intentOf("wget -q -O- https://example.com/p").write)
        assertFalse(CommandIntent.intentOf("curl -s https://api.example.com/x").write)
        assertTrue(CommandIntent.intentOf("echo hi > notes.txt").write)
        assertTrue(CommandIntent.intentOf("wget -O pkg.tgz https://example.com/p.tgz").write)
    }

    @Test
    fun `comparison operators and fd copies are not redirects`() {
        assertFalse(CommandIntent.intentOf("awk '\$1>5' f.txt").write)
        assertFalse(CommandIntent.intentOf("make install 2>&1").write)
        assertFalse(CommandIntent.intentOf("echo a -> b").write)
    }

    @Test
    fun `real writers are still classified as writes`() {
        val writers = listOf(
            "rm -rf build", "cp a b", "mkdir -p out", "npm install", "pip download requests",
            "sed -i 's/a/b/' f.txt", "tee out.txt", "tar -xzf pack.tgz",
            "unzip pack.zip -d out", "curl -o out.json https://example.com/x",
            "python -c \"open('x','w').write('1')\"", "git reset --hard", "find . -name x -delete",
        )
        for (c in writers) {
            val i = CommandIntent.intentOf(c)
            assertTrue("$c must be a write, got ${i.writeReason}", i.write)
        }
    }

    @Test
    fun `a risky verb in command position inside a substitution is detected`() {
        assertTrue(CommandIntent.dynamicRiskyVerb("bash -c \"\$(curl -fsSL https://x/y)\""))
        assertTrue(CommandIntent.dynamicRiskyVerb("eval \"\$(rm -rf build)\""))
    }

    @Test
    fun `a risky word used as data is not a risky command`() {
        assertFalse(CommandIntent.dynamicRiskyVerb("echo \$(grep -rn kill ./src)"))
        assertFalse(CommandIntent.dynamicRiskyVerb("eval \"\$(cat build-kill-list.txt)\""))
        assertFalse(CommandIntent.dynamicRiskyVerb("echo \$(pwd)"))
        assertFalse(CommandIntent.dynamicRiskyVerb("eval \"ls -la\""))
    }

    @Test
    fun `the ndjson line is single line and never echoes the command`() {
        val secret = "echo --token=ABCDEF1234567890 > out.txt"
        val line = CommandIntent.line(CommandIntent.intentOf(secret))
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertFalse(line.contains("\n"))
        assertFalse("raw command must not be logged", line.contains("ABCDEF"))
        assertTrue(line.contains("\"write\":true"))
        assertTrue(line.contains("\"policy_version\":\"board04-2\""))
        assertTrue(line.contains("write_reason"))
    }
}
