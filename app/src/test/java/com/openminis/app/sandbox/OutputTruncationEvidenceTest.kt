package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputTruncationEvidenceTest {

    @Test
    fun `the startup probe is clean and honestly small`() {
        val r = OutputTruncationEvidence.run(samples = OutputTruncationEvidence.STARTUP_SAMPLES)
        assertEquals(OutputTruncationEvidence.STARTUP_SAMPLES, r.samples)
        assertEquals(0, r.invalid)
        assertEquals(1.0, r.utf8ValidRate, 0.0)
        assertTrue(r.capNeverExceeded)
        assertTrue(r.droppedBytesConsistent)
        assertTrue("defective control never failed", r.naiveInvalid > 0)
        assertTrue(r.mutationRed)
        assertTrue(r.clean)
    }

    /** The 100,000-case acceptance report: zero U+FFFD, hard cap never exceeded. */
    @Test
    fun `full 100k suite decodes clean and the defective control fails`() {
        val r = OutputTruncationEvidence.run(
            samples = OutputTruncationEvidence.FULL_SUITE_SAMPLES,
        )
        assertEquals(OutputTruncationEvidence.FULL_SUITE_SAMPLES, r.samples)
        assertEquals(r.samples, r.utf8Valid)
        assertEquals(0, r.invalid)
        assertEquals(1.0, r.utf8ValidRate, 0.0)
        assertTrue(r.maxKeptBytes <= OutputTruncationEvidence.FUZZ_CAP_BYTES)
        assertTrue(r.capNeverExceeded)
        assertTrue(r.droppedBytesConsistent)
        assertTrue("naive control must produce U+FFFD", r.naiveInvalid > 0)
        assertTrue(r.mutationRed)
        assertTrue(r.clean)
    }

    @Test
    fun `mutation mode makes the same suite go red`() {
        val r = OutputTruncationEvidence.run(samples = 2_000, mutation = true)
        assertTrue("removing the fix must be detectable", r.invalid > 0)
        assertFalse(r.clean)
        assertFalse(r.mutationRed)
        assertTrue(r.utf8ValidRate < 1.0)
    }

    @Test
    fun `the real 65536 byte cap also holds`() {
        val r = OutputTruncationEvidence.capBoundary()
        assertEquals(OutputTruncationEvidence.CAP_BYTES, r.capBytes)
        assertEquals(0, r.invalid)
        assertTrue(r.maxKeptBytes <= OutputTruncationEvidence.CAP_BYTES)
        assertTrue(r.capNeverExceeded)
        assertTrue(r.droppedBytesConsistent)
        assertTrue(r.clean)
    }

    @Test
    fun `the fuzz is deterministic for a fixed seed`() {
        val a = OutputTruncationEvidence.run(samples = 500, seed = 77L)
        val b = OutputTruncationEvidence.run(samples = 500, seed = 77L)
        assertEquals(a.utf8Valid, b.utf8Valid)
        assertEquals(a.naiveInvalid, b.naiveInvalid)
        assertEquals(a.maxKeptBytes, b.maxKeptBytes)
        assertEquals(a.droppedBytesConsistent, b.droppedBytesConsistent)
    }

    @Test
    fun `a cut four byte emoji at the tail is dropped not replaced`() {
        val emoji = "\uD83D\uDE00".toByteArray(Charsets.UTF_8) // F0 9F 98 80
        val acc = BoundedOutputAccumulator(capBytes = 16)
        acc.append("prefix-".toByteArray(Charsets.UTF_8))
        acc.append(emoji, 0, 2) // only the first half of the sequence
        val text = acc.text()
        assertFalse("U+FFFD must not appear: $text", text.contains('\uFFFD'))
        assertFalse(text.contains("\uD83D\uDE00"))
        assertTrue(acc.stats().utf8Valid)
    }

    @Test
    fun `stats exposes utf8 valid and the audit line carries it`() {
        val acc = BoundedOutputAccumulator(capBytes = 32)
        acc.append("hello ".toByteArray(Charsets.UTF_8))
        val stats = acc.stats()
        assertTrue(stats.utf8Valid)
        val line = SandboxAuditLine.build(
            executable = "echo",
            strategy = "fresh_process",
            termination = ShellTermination.classify(0, false, false, false),
            durationMs = 1L,
            stdout = stats,
        )
        assertTrue(line.contains("\"utf8_valid\":true"))
    }

    @Test
    fun `StreamStats keeps its four positional constructor arguments`() {
        val s = StreamStats(900L, 512, true, 512)
        assertEquals(388L, s.droppedBytes)
        assertTrue(s.utf8Valid) // default does not break existing callers
    }

    @Test
    fun `the startup line reports the small probe and the full suite separately`() {
        val line = OutputTruncationEvidence.line(samples = 500)
        assertTrue(line.startsWith("{\"event\":\"sandbox-output-evidence\""))
        assertTrue(line.contains("\"startup_probe_samples\":500"))
        assertTrue(line.contains("\"full_suite_samples\":100000"))
        assertTrue(line.contains("\"acceptance_cap_bytes\":65536"))
        assertTrue(line.contains("\"utf8_valid_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"evidence_note\":\"startup-probe-only-full-suite-in-CI\""))
        assertTrue(line.length < 700)
    }
}
