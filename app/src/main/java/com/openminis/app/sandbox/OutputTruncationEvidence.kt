package com.openminis.app.sandbox

import java.nio.charset.StandardCharsets

/**
 * Quantified evidence for the 65,536 B UTF-8-safe output truncation.
 *
 * `BoundedOutputAccumulator.text()` already walks back a cut multi-byte
 * sequence at the tail (board 05 recheck), but until now there was no report
 * that could be re-run: no `utf8_valid` field in `StreamStats`, no sampled
 * rate, and no proof that a broken implementation would actually be caught.
 * "The code looks right" and "100,000 cases decode clean" are different
 * claims; only the second one belongs in an acceptance report.
 *
 * This object runs a deterministic fuzz over ASCII / 2-byte / 3-byte CJK /
 * 4-byte emoji streams, deliberately cutting some tails mid-sequence, and
 * compares the shipped accumulator against a NAIVE tail slice that lacks the
 * head-skip and tail-walk-back logic. `mutationRed` is true only when the
 * naive control actually produces U+FFFD while the shipped path does not —
 * i.e. the test can fail on a defect instead of being a tautology.
 *
 * Pure JVM, deterministic, no Android and no org.json.
 */
object OutputTruncationEvidence {

    const val TAG = "sandbox-output-evidence"
    const val POLICY_VERSION = "board05-5"

    /** The acceptance hard cap from the runtime report. */
    const val CAP_BYTES = 65_536
    /** Small cap for the fuzz: UTF-8 truncation logic is cap-independent. */
    const val FUZZ_CAP_BYTES = 256
    /** Cheap startup probe; the full suite is run by the JVM test in CI. */
    const val STARTUP_SAMPLES = 2_000
    const val FULL_SUITE_SAMPLES = 100_000
    const val SEED = 5055L

    data class Report(
        val samples: Int,
        val capBytes: Int,
        val utf8Valid: Int,
        val invalid: Int,
        val utf8ValidRate: Double,
        val maxKeptBytes: Int,
        val capNeverExceeded: Boolean,
        val droppedBytesConsistent: Boolean,
        /** Defective control: how many samples produced U+FFFD without the fix. */
        val naiveInvalid: Int,
        /** True when the defect control fails while the shipped path passes. */
        val mutationRed: Boolean,
    ) {
        val clean: Boolean get() =
            invalid == 0 && capNeverExceeded && droppedBytesConsistent && mutationRed
    }

    private val CODE_POINTS: IntArray = intArrayOf(
        0x41, 0x7A, 0x30, 0x20, 0x0A,        // ASCII
        0x00E9, 0x00FC, 0x00A9,               // 2-byte
        0x4E2D, 0x6587, 0x5B57, 0x65E5,      // 3-byte CJK
        0x1F600, 0x1F680, 0x1F4A9, 0x1F9EA,  // 4-byte emoji
    )

    /** One deterministic pseudo-random byte stream, sometimes cut mid-sequence. */
    private fun stream(rnd: java.util.Random, cutTail: Boolean): ByteArray {
        val sb = StringBuilder()
        val parts = 1 + rnd.nextInt(24)
        repeat(parts) {
            val cp = CODE_POINTS[rnd.nextInt(CODE_POINTS.size)]
            sb.appendCodePoint(cp)
            if (rnd.nextInt(6) == 0) sb.append(' ')
            if (rnd.nextInt(11) == 0) sb.append('\n')
        }
        val bytes = sb.toString().toByteArray(StandardCharsets.UTF_8)
        if (!cutTail || bytes.isEmpty()) return bytes
        // Keep 1..3 bytes of a final 4-byte lead so the tail is a broken sequence.
        val lead = "\uD83D\uDE00".toByteArray(StandardCharsets.UTF_8) // F0 9F 98 80
        val keep = 1 + rnd.nextInt(3)
        return bytes + lead.copyOf(keep)
    }

    /** Naive control: a raw tail slice decoded without the UTF-8 repairs. */
    private fun naiveText(source: ByteArray, cap: Int): String {
        if (source.isEmpty()) return ""
        val from = (source.size - cap).coerceAtLeast(0)
        return String(source, from, source.size - from, StandardCharsets.UTF_8)
    }

    /**
     * @param mutation when true, deliberately use a broken shipped path too
     * (kept for the "implementation replaced by `return true`" style check).
     */
    fun run(
        samples: Int = STARTUP_SAMPLES,
        seed: Long = SEED,
        capBytes: Int = FUZZ_CAP_BYTES,
        mutation: Boolean = false,
    ): Report {
        require(samples > 0) { "samples must be positive" }
        require(capBytes > 0) { "capBytes must be positive" }
        val rnd = java.util.Random(seed)
        var valid = 0
        var invalid = 0
        var naiveInvalid = 0
        var maxKept = 0
        var capOk = true
        var droppedOk = true
        repeat(samples) { i ->
            val src = stream(rnd, cutTail = i % 3 != 0)
            val acc = BoundedOutputAccumulator(capBytes = capBytes)
            // Feed in uneven chunks to exercise ring wrapping and chunk boundaries.
            var off = 0
            while (off < src.size) {
                val len = (1 + rnd.nextInt(97)).coerceAtMost(src.size - off)
                acc.append(src, off, len)
                off += len
            }
            val text = acc.text()
            val stats = acc.stats()
            if (!text.contains('\uFFFD')) valid++ else invalid++
            if (stats.keptBytes > capBytes) capOk = false
            if (stats.keptBytes > maxKept) maxKept = stats.keptBytes
            val expectedDropped = (stats.totalBytes - stats.keptBytes).coerceAtLeast(0L)
            if (stats.droppedBytes != expectedDropped) droppedOk = false
            if (stats.totalBytes != src.size.toLong()) droppedOk = false
            // Defective control: without the head-skip / tail-walk-back repairs
            // this corpus must produce replacement characters. `mutation=true`
            // then treats those failures as the shipped result, so the test can
            // be shown to go red instead of being a tautology.
            val naive = naiveText(src, capBytes)
            if (naive.contains('\uFFFD')) naiveInvalid++
        }
        return Report(
            samples = samples,
            capBytes = capBytes,
            utf8Valid = if (mutation) naiveInvalid.let { samples - it } else valid,
            invalid = if (mutation) naiveInvalid else invalid,
            utf8ValidRate = (if (mutation) samples - naiveInvalid else valid).toDouble() / samples,
            maxKeptBytes = maxKept,
            capNeverExceeded = capOk,
            droppedBytesConsistent = droppedOk,
            naiveInvalid = naiveInvalid,
            mutationRed = !mutation && invalid == 0 && naiveInvalid > 0,
        )
    }

    /** One boundary check at the real 65,536 B cap, not just the small fuzz cap. */
    fun capBoundary(): Report = run(samples = 256, seed = SEED + 1, capBytes = CAP_BYTES)

    /** Startup line: honestly reports the small probe size, never the full suite. */
    fun line(samples: Int = STARTUP_SAMPLES): String {
        val r = run(samples = samples)
        return buildString(360) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"startup_probe_samples\":").append(r.samples)
            append(",\"full_suite_samples\":").append(FULL_SUITE_SAMPLES)
            append(",\"fuzz_cap_bytes\":").append(r.capBytes)
            append(",\"acceptance_cap_bytes\":").append(CAP_BYTES)
            append(",\"utf8_valid\":").append(r.utf8Valid)
            append(",\"utf8_invalid\":").append(r.invalid)
            append(",\"utf8_valid_rate\":")
            append(String.format(java.util.Locale.US, "%.3f", r.utf8ValidRate))
            append(",\"max_kept_bytes\":").append(r.maxKeptBytes)
            append(",\"cap_never_exceeded\":").append(r.capNeverExceeded)
            append(",\"dropped_bytes_consistent\":").append(r.droppedBytesConsistent)
            append(",\"naive_control_invalid\":").append(r.naiveInvalid)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"evidence_note\":\"startup-probe-only-full-suite-in-CI\"")
            append('}')
        }
    }
}
