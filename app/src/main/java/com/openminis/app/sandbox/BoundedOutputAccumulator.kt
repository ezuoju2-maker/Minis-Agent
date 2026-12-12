package com.openminis.app.sandbox

import java.nio.charset.StandardCharsets

/** Byte counts for one stream, whether or not it was cut. */
data class StreamStats(
    val totalBytes: Long,
    val keptBytes: Int,
    val truncated: Boolean,
    val capBytes: Int,
    /** Board 05 full rewalk: was the retained tail decoded without U+FFFD? */
    val utf8Valid: Boolean = true,
) {
    val droppedBytes: Long get() = (totalBytes - keptBytes).coerceAtLeast(0L)
}

/**
 * Bounds captured output **while the bytes arrive**, not after the whole
 * stream has been collected into a String.
 *
 * `TerminalSanitizer.truncateIfNeeded` bounds what reaches the model, but the
 * caller has already materialised the full stdout/stderr to call it. A fast
 * producer can grow that String without limit before the deadline fires. The
 * drain must keep reading even after the cap is hit — a pipe nobody reads
 * fills, and a writer the kernel has stopped cannot answer its own deadline —
 * so overflow **discards** bytes instead of stopping the job.
 *
 * The retained window is a tail, not a head: for a failed build or a test run
 * the last lines (the stack trace, the exit summary) are the useful ones. The
 * window is a byte ring, so peak memory is exactly `capBytes` per stream plus
 * the caller's read buffer, independent of how much the command wrote.
 */
class BoundedOutputAccumulator(
    val capBytes: Int = DEFAULT_CAP_BYTES,
) {
    init {
        require(capBytes > 0) { "capBytes must be positive: $capBytes" }
    }

    private val lock = Any()
    private val ring = ByteArray(capBytes)
    private var start = 0
    private var kept = 0
    private var total = 0L

    fun append(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size) {
        val off = offset.coerceIn(0, bytes.size)
        val len = length.coerceIn(0, bytes.size - off)
        if (len == 0) return
        synchronized(lock) {
            total += len
            if (len >= capBytes) {
                System.arraycopy(bytes, off + len - capBytes, ring, 0, capBytes)
                start = 0
                kept = capBytes
            } else {
                val free = capBytes - kept
                if (len > free) {
                    val overflow = len - free
                    start = (start + overflow) % capBytes
                    kept -= overflow
                }
                write(bytes, off, len)
                kept += len
            }
        }
    }

    fun append(value: String) {
        val b = value.toByteArray(StandardCharsets.UTF_8)
        append(b, 0, b.size)
    }

    /** Decode the retained tail. Never throws on a cut multi-byte character. */
    fun text(): String = synchronized(lock) {
        val b = ordered()
        if (b.isEmpty()) {
            ""
        } else {
            var from = 0
            // A tail window can begin in the middle of a UTF-8 sequence. Skip
            // dangling continuation bytes instead of emitting U+FFFD noise.
            if ((b[0].toInt() and 0xC0) == 0x80) {
                while (from < b.size && (b[from].toInt() and 0xC0) == 0x80) from++
            }
            var to = b.size
            // Board 05 recheck: the tail can also END in the middle of a
            // sequence. Walk back to the last lead byte; if its continuation
            // bytes were cut off, drop the incomplete sequence rather than
            // letting the decoder emit U+FFFD where an error line might be.
            if (to > from) {
                var i = to - 1
                while (i >= from && (b[i].toInt() and 0xC0) == 0x80) i--
                if (i < from) {
                    to = from
                } else {
                    val lead = b[i].toInt() and 0xFF
                    val needed = when {
                        lead < 0x80 -> 1
                        lead in 0xC2..0xDF -> 2
                        lead in 0xE0..0xEF -> 3
                        lead in 0xF0..0xF4 -> 4
                        else -> 1
                    }
                    if (to - i < needed) to = i
                }
            }
            if (to <= from) "" else String(b, from, to - from, StandardCharsets.UTF_8)
        }
    }

    fun stats(): StreamStats = synchronized(lock) {
        // `text()` is re-entrant on the same monitor and already applies the
        // head-skip + tail-walk-back UTF-8 repairs. A replacement character in
        // the retained window is a real defect signal, not a cosmetic one.
        val clean = !text().contains('\uFFFD')
        StreamStats(
            totalBytes = total,
            keptBytes = kept,
            truncated = total > kept,
            capBytes = capBytes,
            utf8Valid = clean,
        )
    }

    fun clear() = synchronized(lock) {
        start = 0
        kept = 0
        total = 0L
    }

    /** Write `len` bytes at the logical end of the ring, wrapping once. */
    private fun write(bytes: ByteArray, off: Int, len: Int) {
        val pos = (start + kept) % capBytes
        val first = minOf(len, capBytes - pos)
        System.arraycopy(bytes, off, ring, pos, first)
        if (len > first) System.arraycopy(bytes, off + first, ring, 0, len - first)
    }

    /** Copy the ring into one contiguous array, oldest byte first. */
    private fun ordered(): ByteArray {
        val out = ByteArray(kept)
        if (kept == 0) return out
        val first = minOf(kept, capBytes - start)
        System.arraycopy(ring, start, out, 0, first)
        if (kept > first) System.arraycopy(ring, 0, out, first, kept - first)
        return out
    }

    companion object {
        /** 512 KiB per stream, matching the common shell-output default. */
        const val DEFAULT_CAP_BYTES = 512 * 1024
    }
}
