package com.openminis.app.sandbox

import java.io.InputStream
import java.nio.charset.StandardCharsets

internal class StderrDrain(
    private val stream: InputStream,
    private val log: (String) -> Unit,
) {
    /**
     * Bounded while draining. The old unbounded buffer kept every line a child
     * ever wrote, so `cat /dev/urandom`-class output grew the heap even though
     * TerminalSanitizer would later trim the *result*. Overflow keeps draining
     * and discards the oldest bytes: stopping the read would wedge the writer
     * on a full pipe and turn a noisy command into a hung one.
     *
     * The primary constructor keeps its original two-argument shape: existing
     * call sites use a trailing lambda for `log`, and adding a third parameter
     * after it makes Kotlin bind that lambda to the wrong slot. A cap is opted
     * into through the secondary constructor, before [start].
     */
    private var kept = BoundedOutputAccumulator(BoundedOutputAccumulator.DEFAULT_CAP_BYTES)
    private val thread = Thread({ drain() }, "FreshProcessShell-stderr").apply { isDaemon = true }

    constructor(stream: InputStream, log: (String) -> Unit, capBytes: Int) : this(stream, log) {
        kept = BoundedOutputAccumulator(capBytes)
    }

    fun start(): StderrDrain = apply { thread.start() }

    private fun drain() {
        try {
            stream.bufferedReader(StandardCharsets.UTF_8).forEachLine { line ->
                if (isProotDebugLine(line)) {
                    log(line)
                } else {
                    kept.append(line)
                    kept.append("\n")
                }
            }
        } catch (_: Exception) {
        }
    }

    fun finish(waitMs: Long): String {
        runCatching { thread.join(waitMs) }
        runCatching { stream.close() }
        return kept.text()
    }

    /** Byte counts for the audit line; readable after [finish]. */
    fun stats(): StreamStats = kept.stats()

    companion object {
        private val PROOT_DEBUG_PREFIXES = listOf("[native_offload] ", "[fake_netlink] ", "[xnet] ")

        fun isProotDebugLine(line: String): Boolean = PROOT_DEBUG_PREFIXES.any { line.startsWith(it) }
    }
}
