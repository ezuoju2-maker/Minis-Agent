package com.openminis.app.memory.governor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryLifecycleTest {

    private fun base(): Pair<MemoryLifecycle.Package, Map<String, ByteArray>> {
        val a = "User prefers dark mode.\n".toByteArray(Charsets.UTF_8)
        val b = "User is located in Chongqing.\n".toByteArray(Charsets.UTF_8)
        val files = mapOf("fact-1" to a, "fact-2" to b)
        val pkg = MemoryLifecycle.Package(
            version = "1.0.0",
            entries = listOf(
                MemoryLifecycle.Entry("fact-1", "sess-1",
                    MemoryLifecycle.digest(a), a.size.toLong(), 2),
                MemoryLifecycle.Entry("fact-2", "sess-1",
                    MemoryLifecycle.digest(b), b.size.toLong(), 5),
            ),
        )
        return pkg to files
    }

    @Test
    fun `startup tamper suite detects every case`() {
        val r = MemoryLifecycle.tamperSuite()
        assertEquals(MemoryLifecycle.STARTUP_CASES, r.cases)
        assertEquals(r.cases, r.tamperDetected)
        assertEquals(0, r.tamperMissed)
        assertEquals(1.0, r.detectionRate, 0.0)
        assertTrue(r.wholePackageRefusals > 0)
        assertTrue(r.crossSessionRefusals > 0)
        assertTrue(r.revokedRefusals > 0)
        assertTrue(r.missingSessionRefusals > 0)
        assertEquals(r.cases, r.mutationMissed)
        assertTrue(r.mutationRed)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `full 1000 tamper suite is still 100 percent`() {
        val r = MemoryLifecycle.tamperSuite(cases = MemoryLifecycle.FULL_SUITE_CASES)
        assertEquals(MemoryLifecycle.FULL_SUITE_CASES, r.cases)
        assertEquals(0, r.tamperMissed)
        assertEquals(1.0, r.detectionRate, 0.0)
        assertTrue(r.clean)
    }

    @Test
    fun `a clean package verifies`() {
        val (pkg, files) = base()
        val v = MemoryLifecycle.verify(pkg, files, requestingSessionId = "sess-1")
        assertEquals(MemoryLifecycle.State.VERIFIED, v.state)
        assertTrue(v.accepted)
    }

    @Test
    fun `session id is a required key not a string prefix`() {
        val (pkg, files) = base()
        val v = MemoryLifecycle.verify(pkg, files, requestingSessionId = null)
        assertEquals(MemoryLifecycle.State.REJECTED, v.state)
        assertEquals("session-id-is-a-required-key", v.reason)
        val blank = MemoryLifecycle.verify(pkg, files, requestingSessionId = "   ")
        assertEquals("session-id-is-a-required-key", blank.reason)
    }

    @Test
    fun `cross session records are refused before digest checks`() {
        val (pkg, files) = base()
        val bad = pkg.copy(entries = pkg.entries.map {
            if (it.id == "fact-1") {
                it.copy(sessionId = "other-session", namespace = "session:other")
            } else {
                it
            }
        })
        val v = MemoryLifecycle.verify(bad, files, requestingSessionId = "sess-1")
        assertEquals(MemoryLifecycle.State.REJECTED, v.state)
        assertTrue(v.mismatched.any { it.startsWith("cross-session-isolation") })
    }

    @Test
    fun `a single changed byte refuses the whole package`() {
        val (pkg, files) = base()
        val tampered = files.toMutableMap()
        tampered["fact-1"] = files.getValue("fact-1") + byteArrayOf(0x20)
        val v = MemoryLifecycle.verify(pkg, tampered, requestingSessionId = "sess-1")
        assertEquals("whole-package-refused", v.reason)
        assertTrue(v.mismatched.any { it.startsWith("digest:fact-1") })
        assertTrue(v.mismatched.any { it.startsWith("size:fact-1") })
    }

    @Test
    fun `missing and extra files both refuse the package`() {
        val (pkg, files) = base()
        val missing = MemoryLifecycle.verify(
            pkg, files - "fact-2", requestingSessionId = "sess-1")
        assertTrue(missing.mismatched.any { it.startsWith("missing:") })
        val extra = MemoryLifecycle.verify(
            pkg, files + ("extra.bin" to byteArrayOf(1)), requestingSessionId = "sess-1")
        assertTrue(extra.mismatched.any { it.startsWith("extra:") })
    }

    @Test
    fun `revocation refuses before any digest and rollback returns the previous package`() {
        val (pkg, files) = base()
        val rv = MemoryLifecycle.verify(pkg, files,
            revoked = setOf("memory@1.0.0"), requestingSessionId = "sess-1")
        assertEquals(MemoryLifecycle.State.REVOKED, rv.state)
        val previous = pkg.copy(version = "0.9.0")
        assertEquals(previous, MemoryLifecycle.rollback(rv, previous))
        val ok = MemoryLifecycle.verify(pkg, files, requestingSessionId = "sess-1")
        assertEquals(null, MemoryLifecycle.rollback(ok, previous))
    }

    @Test
    fun `consolidation deduplicates and forgets expired entries`() {
        val sample = listOf(
            MemoryLifecycle.Entry("a", "sess-1", "a".repeat(64), 1, 2),
            MemoryLifecycle.Entry("a", "sess-1", "a".repeat(64), 1, 2),
            MemoryLifecycle.Entry("b", "sess-1", "b".repeat(64), 1, 200),
        )
        assertEquals(1, MemoryLifecycle.consolidate(sample).size)
        assertEquals(1, MemoryLifecycle.forgottenCount(sample))
        assertTrue(MemoryLifecycle.score(sample[0]) > 0.0)
        assertTrue(MemoryLifecycle.score(sample[2]) < MemoryLifecycle.score(sample[0]))
    }

    @Test
    fun `an always allow mutation misses every tamper`() {
        val (pkg, files) = base()
        val tampered = files.toMutableMap()
        tampered["fact-1"] = "totally different".toByteArray()
        val vm = MemoryLifecycle.verify(pkg, tampered,
            requestingSessionId = "sess-1", mutation = true)
        assertTrue(vm.accepted)
        assertEquals("mutation-all-allow", vm.reason)
    }

    @Test
    fun `the keystore root is honestly absent`() {
        assertFalse(MemoryLifecycle.KEYSTORE_ROOT_PRESENT)
        val line = MemoryLifecycle.line()
        assertTrue(line.startsWith("{\"event\":\"memory-lifecycle\""))
        assertTrue(line.contains("\"tamper_missed\":0"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"cross_session_refusals\":"))
        assertTrue(line.contains("\"keystore_root_present\":false"))
        assertTrue(line.contains("directory-pin-is-not-a-keystore-signature-jvm-only"))
        assertTrue(line.length < 1000)
    }
}
