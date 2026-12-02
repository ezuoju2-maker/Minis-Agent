package com.openminis.app.sandbox

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionIsolationTest {

    private val filesDir: File = Files.createTempDirectory("minis-files").toFile()

    @After
    fun cleanUp() {
        filesDir.deleteRecursively()
        for (sub in SessionMounts.SESSION_SUBDIRS) PRootKernel.bindMounts.remove("/var/minis/$sub")
    }


    @Test
    fun `a session gets its own four dirs plus the four global ones, all created`() {
        val built = SessionMounts.build(filesDir, "A")
        assertEquals(emptyList<String>(), built.skipped)
        for (sub in SessionMounts.SESSION_SUBDIRS) {
            val host = File(built.mounts.getValue("/var/minis/$sub"))
            assertEquals(File(filesDir, "minis-sessions/A/$sub").absolutePath, host.absolutePath)
            assertTrue("$sub must exist before it is bound", host.isDirectory)
        }
        for (sub in SessionMounts.GLOBAL_SUBDIRS) {
            assertEquals(File(filesDir, "minis-global/$sub").absolutePath, built.mounts["/var/minis/$sub"])
        }
    }

    @Test
    fun `two sessions never share a per-session dir, and do share the global ones`() {
        val a = SessionMounts.build(filesDir, "A").mounts
        val b = SessionMounts.build(filesDir, "B").mounts
        for (sub in SessionMounts.SESSION_SUBDIRS) {
            assertNotEquals("/var/minis/$sub", a["/var/minis/$sub"], b["/var/minis/$sub"])
        }
        for (sub in SessionMounts.GLOBAL_SUBDIRS) {
            assertEquals(a["/var/minis/$sub"], b["/var/minis/$sub"])
        }
    }

    @Test
    fun `home and tmp are private per session, so scripts and temp files never leak`() {
        val a = SessionMounts.build(filesDir, "A").mounts
        val b = SessionMounts.build(filesDir, "B").mounts
        assertEquals(File(filesDir, "minis-sessions/A/home").absolutePath, a.getValue("/root"))
        assertEquals(File(filesDir, "minis-sessions/A/tmp").absolutePath, a.getValue("/tmp"))
        assertNotEquals(a.getValue("/root"), b.getValue("/root"))
        assertNotEquals(a.getValue("/tmp"), b.getValue("/tmp"))
        assertTrue(File(a.getValue("/root")).isDirectory)
        assertTrue(File(a.getValue("/tmp")).isDirectory)
    }

    @Test
    fun `building mounts leaves the global table without per-session entries`() {
        SessionMounts.build(filesDir, "A")
        SessionMounts.build(filesDir, "B")
        assertTrue(PRootKernel.bindMounts.keys.none { PRootKernel.isPerSessionPath(it) })
    }

    @Test
    fun `a shell with no session gets the global dirs only`() {
        val built = SessionMounts.build(filesDir, null)
        assertTrue(built.mounts.keys.none { PRootKernel.isPerSessionPath(it) })
        assertEquals(SessionMounts.GLOBAL_SUBDIRS.map { "/var/minis/$it" }, built.mounts.keys.toList())
    }

    @Test
    fun `a dir that cannot be created is skipped and reported, not bound`() {
        File(filesDir, "minis-sessions/A").mkdirs()
        File(filesDir, "minis-sessions/A/workspace").writeText("not a directory")
        val built = SessionMounts.build(filesDir, "A")
        assertEquals(listOf("/var/minis/workspace"), built.skipped)
        assertFalse(built.mounts.containsKey("/var/minis/workspace"))
        assertTrue("the others are still bound", built.mounts.containsKey("/var/minis/attachments"))
    }

    @Test
    fun `external mounts pass through unchanged`() {
        val ext = File(filesDir, "sd/photos").apply { mkdirs() }
        val built = SessionMounts.build(filesDir, "A", listOf("/var/minis/mounts/photos" to ext.absolutePath))
        assertEquals(ext.absolutePath, built.mounts["/var/minis/mounts/photos"])
    }

    @Test
    fun `argv pairs are -b host colon guest in bind order`() {
        val args = SessionMounts.toProotArgs(linkedMapOf("/var/minis/workspace" to "/h/ws", "/var/minis/shared" to "/h/sh"))
        assertEquals(listOf("-b", "/h/ws:/var/minis/workspace", "-b", "/h/sh:/var/minis/shared"), args)
    }


    @Test
    fun `the global table refuses per-session mounts and accepts global ones`() {
        PRootKernel.addBindMount("/var/minis/workspace", "/h/ws")
        PRootKernel.addBindMount("/var/minis/attachments/sub", "/h/at")
        assertNull(PRootKernel.bindMounts["/var/minis/workspace"])
        assertNull(PRootKernel.bindMounts["/var/minis/attachments/sub"])
        PRootKernel.addBindMount("/var/minis/test-global-probe", "/h/g")
        assertEquals("/h/g", PRootKernel.bindMounts.remove("/var/minis/test-global-probe"))
    }

    @Test
    fun `per-session path classification`() {
        for (p in listOf("/var/minis/workspace", "/var/minis/attachments/a.png", "/var/minis/offloads/x", "/var/minis/browser/s.jpg")) {
            assertTrue(p, PRootKernel.isPerSessionPath(p))
        }
        for (p in listOf("/var/minis/shared/a", "/var/minis/memory", "/var/minis/mounts/x", "/var/minis/workspace2", "/root/workspace")) {
            assertFalse(p, PRootKernel.isPerSessionPath(p))
        }
    }

    @Test
    fun `a lookup with no session gets the legacy most-recent-session answer, explicitly`() {
        PRootKernel.noteLegacySession(filesDir, "B")
        val before = PRootKernel.legacyResolveCount
        val f = PRootKernel.resolveHostPath("/var/minis/attachments/cat.png")
        assertEquals(File(filesDir, "minis-sessions/B/attachments/cat.png").absolutePath, f?.absolutePath)
        assertEquals(before + 1, PRootKernel.legacyResolveCount)
        val scoped = SessionMounts.sessionDir(filesDir, "A", "attachments")
        assertEquals(File(filesDir, "minis-sessions/A/attachments").absolutePath, scoped.absolutePath)
    }


    private fun src(path: String) = File("src/main/java/com/openminis/app/$path").readText()

    @Test
    fun `the coordinator builds private mounts and no longer writes the global table`() {
        val coord = src("sandbox/ExecutionCoordinator.kt")
        assertFalse(coord.contains("PRootKernel.addBindMount("))
        assertTrue(coord.contains("SessionMounts.forContext(appContext, sessionId)"))
        assertTrue(src("sandbox/PersistentShell.kt").contains("for ((linuxPath, hostPath) in sessionBindMounts)"))
        assertTrue(src("sandbox/FreshProcessShell.kt").contains("for ((linuxPath, hostPath) in sessionBindMounts)"))
    }

    @Test
    fun `the terminal mounts its chat's dirs and says which files it sees`() {
        val term = src("sandbox/TerminalSession.kt")
        assertTrue(term.contains("buildInteractiveCommand(sessionId)"))
        assertTrue(term.contains("_outputBytes.emit(banner(sessionId).toByteArray())"))
        assertTrue(term.contains("Global terminal — not tied to any chat"))
    }
}
