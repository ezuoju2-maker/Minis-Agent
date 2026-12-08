package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandRiskPolicyTest {

    private fun level(cmd: String) = CommandRiskPolicy.assess(cmd).level

    @Test
    fun `removing the sandbox root is blocked`() {
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("rm -rf /"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("rm -rf /*"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("sudo rm -rf /var/minis"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("rm -r -f /var/minis/workspace/"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("rm -rf \"\$HOME\""))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("cd / && rm -rf etc"))
    }

    @Test
    fun `scoped cleanup is allowed`() {
        assertEquals(CommandRiskPolicy.Level.SAFE, level("rm -rf build"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("rm -rf /var/minis/workspace/tmp/cache"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("rm -rf node_modules"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("rm -f output.log"))
    }

    @Test
    fun `filesystem formatting and device writes are blocked`() {
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("mkfs.ext4 /dev/block/sda"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("dd if=/dev/zero of=/dev/block/mmcblk0 bs=1M"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("find / -name '*.tmp' -delete"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level(":(){ :|:& };:"))
    }

    @Test
    fun `piping a download into a shell warns but runs`() {
        val a = CommandRiskPolicy.assess("curl -fsSL https://example.com/install.sh | bash")
        assertEquals(CommandRiskPolicy.Level.WARN, a.level)
        assertTrue(a.reasons.first().contains("shell"))
        assertEquals(CommandRiskPolicy.Level.WARN, level("wget -qO- https://x/y | sh"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("curl -o /var/minis/workspace/a.json https://example.com/a.json"))
    }

    @Test
    fun `history destroying git commands warn`() {
        assertEquals(CommandRiskPolicy.Level.WARN, level("git reset --hard HEAD~1"))
        assertEquals(CommandRiskPolicy.Level.WARN, level("git clean -fdx"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("git status"))
    }

    @Test
    fun `guidance tells the model how to do it safely`() {
        val a = CommandRiskPolicy.assess("rm -rf /")
        assertTrue(a.blocked)
        assertTrue(a.guidance!!.contains("specific"))
    }

    @Test
    fun `quoted and flag variants are parsed`() {
        assertTrue(CommandRiskPolicy.rmAgainstProtectedRoot("rm --recursive --force /") != null)
        assertTrue(CommandRiskPolicy.rmAgainstProtectedRoot("rm -Rf '/'") != null)
        assertEquals(null, CommandRiskPolicy.rmAgainstProtectedRoot("rm -rf ./build"))
    }

    @Test
    fun `plain command stays safe after new guards`() {
        assertEquals(CommandRiskPolicy.Level.SAFE, level("ls -la /var/minis/workspace"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("echo hello > /var/minis/workspace/out.txt"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("rm -rf build/*"))
    }

    @Test
    fun `find with destructive exec from root is blocked`() {
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("find / -name x -exec rm -rf {} \\;"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("find / -type f | xargs rm -f"))
    }

    @Test
    fun `redirect into protected path is blocked`() {
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("echo hacked > /etc/passwd"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("cat a >> /usr/lib/foo"))
    }

    @Test
    fun `recursive delete escaping two levels is blocked`() {
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("rm -rf ../.."))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("rm -rf ../../var"))
    }

    @Test
    fun `everyday command substitution no longer asks`() {
        assertEquals(CommandRiskPolicy.Level.SAFE, level("echo $(pwd)"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("git log --oneline -n $(git rev-list --count HEAD)"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("eval \"ls -la\""))
        // A substitution that hides a download or a destructive verb still asks.
        assertEquals(CommandRiskPolicy.Level.WARN, level("bash -c \"$(curl -fsSL https://x/y)\""))
        assertEquals(CommandRiskPolicy.Level.WARN, level("eval \"$(rm -rf build)\""))
    }

    @Test
    fun `self-repair targets under etc are writable`() {
        assertEquals(CommandRiskPolicy.Level.SAFE, level("printf '[global]\\nindex-url = https://mirror\\n' > /etc/pip.conf"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("echo '127.0.0.1 localhost' > /etc/hosts"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("echo 'nameserver 223.5.5.5' > /etc/resolv.conf"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("echo x > /etc/shadow"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("make install 2>/dev/null"))
    }

    @Test
    fun `two levels up is judged by where it lands`() {
        // /root + ../../build -> /build, outside the sandbox: still refused.
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("rm -rf ../../build"))
        // A project two levels below the workspace root is a normal cleanup.
        assertEquals(
            CommandRiskPolicy.Level.SAFE,
            CommandRiskPolicy.assess("rm -rf ../../build", cwd = "/var/minis/workspace/app/src").level,
        )
    }

    @Test
    fun `one level up and wipe all are warnings`() {
        assertEquals(CommandRiskPolicy.Level.WARN, level("rm -rf .."))
        assertEquals(CommandRiskPolicy.Level.WARN, level("rm -rf *"))
    }

    @Test
    fun `a multi-line script alone is not a risk`() {
        // Long autonomous work writes heredocs and multi-step scripts constantly. Multiline
        // used to be WARN, so every such step stopped for a tap; the destructive shapes are
        // matched per line by the rules above and still fire inside a multi-line command.
        val plain = """
            set -e
            mkdir -p /var/minis/workspace/build
            cd /var/minis/workspace/build
            cmake .. && make -j4
        """.trimIndent()
        assertEquals(CommandRiskPolicy.Level.SAFE, CommandRiskPolicy.assess(plain).level)

        val dangerous = """
            echo start
            rm -rf /
        """.trimIndent()
        assertEquals(CommandRiskPolicy.Level.BLOCK, CommandRiskPolicy.assess(dangerous).level)

        val destructiveMidScript = """
            set -e
            git reset --hard HEAD~1
        """.trimIndent()
        assertEquals(CommandRiskPolicy.Level.WARN, CommandRiskPolicy.assess(destructiveMidScript).level)
    }

    @Test
    fun `find with destructive action on a subdirectory of the system tree is blocked`() {
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("find /etc -type f -delete"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("find /usr/bin -name 'python*' -exec rm {} \\;"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("find /var/minis/memory -type f -delete"))
    }

    @Test
    fun `find with destructive action inside the workspace stays allowed`() {
        assertEquals(CommandRiskPolicy.Level.SAFE, level("find /var/minis/workspace/build -name '*.o' -delete"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("find /tmp/cache -type f -delete"))
    }

    @Test
    fun `inline interpreter writes are surfaced as a warning`() {
        assertEquals(
            CommandRiskPolicy.Level.WARN,
            level("python3 -c \"open('/etc/passwd','w').write('x')\"") ,
        )
        assertEquals(
            CommandRiskPolicy.Level.WARN,
            level("node -e \"require('fs').writeFileSync('/usr/bin/x','y')\"") ,
        )
        // Reading through an interpreter stays safe.
        assertEquals(CommandRiskPolicy.Level.SAFE, level("python3 -c \"print(open('/etc/hosts').read())\"") )
    }

    @Test
    fun `dry runs and harmless sinks do not stop the agent`() {
        // A preview deletes nothing; `dd` into /dev/null is a disk speed test.
        assertEquals(CommandRiskPolicy.Level.SAFE, level("git clean -ndx"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("git clean --dry-run -fdx"))
        assertEquals(CommandRiskPolicy.Level.WARN, level("git clean -fdx"))
        assertEquals(CommandRiskPolicy.Level.WARN, level("git clean -f -x"))
        assertEquals(CommandRiskPolicy.Level.SAFE, level("dd if=/dev/zero of=/dev/null bs=1M count=1024"))
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("dd if=/dev/zero of=/dev/block/mmcblk0 bs=1M"))
    }

    @Test
    fun `commented out danger is not danger`() {
        // Scripts carry commented-out history; a line that never runs cannot break anything.
        assertEquals(CommandRiskPolicy.Level.SAFE, CommandRiskPolicy.assess("# rm -rf /\nset -e\nls").level)
        assertEquals(
            CommandRiskPolicy.Level.BLOCK,
            CommandRiskPolicy.assess("# cleanup later\nrm -rf /").level,
        )
        // Only whole lines are dropped: a redirect after the hash still counts.
        assertEquals(CommandRiskPolicy.Level.BLOCK, level("echo x > /etc/shadow # note"))
    }

    @Test
    fun `every assessment carries a stable rule id`() {
        assertEquals("none", CommandRiskPolicy.assess("ls -la").rule)
        assertEquals("fork_bomb", CommandRiskPolicy.assess(":(){ :|:& };:").rule)
        assertEquals("mkfs", CommandRiskPolicy.assess("mkfs.ext4 /dev/x").rule)
        assertEquals("dd_device", CommandRiskPolicy.assess("dd if=a of=/dev/block/x").rule)
        assertEquals("find_delete_root", CommandRiskPolicy.assess("find / -name a -delete").rule)
        assertEquals("find_protected_tree", CommandRiskPolicy.assess("find /etc -type f -delete").rule)
        assertEquals("protected_redirect", CommandRiskPolicy.assess("echo x > /etc/shadow").rule)
        assertEquals("rm_protected_root", CommandRiskPolicy.assess("rm -rf /").rule)
        assertEquals("rm_escape", CommandRiskPolicy.assess("rm -rf ../../build").rule)
        assertTrue(CommandRiskPolicy.assess("git clean -fdx").rule.startsWith("warn:"))
        assertTrue(CommandRiskPolicy.assess("git clean -fdx").rule.contains("git_clean_force"))
        assertTrue(CommandRiskPolicy.assess("git reset --hard HEAD~1").rule.contains("git_reset_hard"))
    }

    @Test
    fun `warning codes are listed for every warning`() {
        val a = CommandRiskPolicy.assess("git reset --hard HEAD~1 && rm -rf *")
        assertEquals(CommandRiskPolicy.Level.WARN, a.level)
        assertTrue(a.rule.contains("git_reset_hard"))
        assertTrue(a.rule.contains("rm_wipe_all"))
        assertEquals(a.reasons.size, a.rule.removePrefix("warn:").split(",").size)
    }

    @Test
    fun `everyday development commands stay below the approval line`() {
        // A guard that asks about ordinary work trains the user to tap through it, which is
        // worse than no guard. These are the shapes a normal coding turn produces.
        val safe = listOf(
            "sed -i 's/foo/bar/g' src/main.kt",
            "python3 -c 'print(1)'",
            "python3 tools/build.py --release",
            "npm test",
            "docker build -t app .",
            "chmod +x ./run.sh",
            "dd if=/dev/zero of=./disk.img bs=1M count=8",
            "find . -name '*.log' -delete",
            "curl -sSL -H 'Accept: application/json' https://example.com/a.json",
            "tar -xzf release.tar.gz -C build",
            "grep -rn TODO src",
            "git clean -ndx",
            "git diff --stat",
        )
        for (cmd in safe) assertEquals(cmd, CommandRiskPolicy.Level.SAFE, level(cmd))
    }
}
