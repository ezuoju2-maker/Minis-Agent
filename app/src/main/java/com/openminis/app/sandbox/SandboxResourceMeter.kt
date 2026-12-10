package com.openminis.app.sandbox

import java.util.Locale

/**
 * One monotonic clock and one resource-attribution record per shell run.
 *
 * `docs/sandbox-execution.md` lists three missing controls: a monotonic clock,
 * CPU / RSS / file-byte attribution, and an `rlimit` pass. The deadline already
 * uses `System.nanoTime()` in production (`SandboxBudgetClock.forTimeout`), but
 * the *reported* duration and the audit line still came from
 * `System.currentTimeMillis()` and carried no CPU / RSS / file-byte numbers.
 *
 * This object does not install an rlimit or read `/proc`: those need a device
 * and a kernel. What it does is make the gap explicit and machine-readable:
 *  - a monotonic elapsed value derived from the same `nanoTime` source;
 *  - CPU / file-byte **proxies** from the wall duration and the real stream
 *    stats, tagged `source=proxy` so nobody can mistake them for /proc data;
 *  - `rss_mib = -1` means not measured, never zero;
 *  - three application-level limits (cpu / file bytes / RSS) with a 0.95
 *    watermark and a single `exhaustedBy` field, so the sandbox can degrade
 *    before a hard stop instead of only timing out.
 *
 * Pure JVM, deterministic when the clock is injected, no Android, no org.json.
 */
object SandboxResourceMeter {

    const val TAG = "sandbox-resource"
    const val POLICY_VERSION = "board05-3"
    const val NOT_MEASURED = -1
    const val WATERMARK = 0.95
    const val DEFAULT_CPU_MS = 30_000L
    const val DEFAULT_MAX_FILE_BYTES = 64L * 1024L * 1024L
    const val DEFAULT_MAX_RSS_MIB = 120
    const val SESSION_DISK_BYTES = 64L * 1024L * 1024L
    const val GLOBAL_DISK_BYTES = 512L * 1024L * 1024L

    data class Limits(
        val cpuMs: Long = DEFAULT_CPU_MS,
        val maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES,
        val maxRssMib: Int = DEFAULT_MAX_RSS_MIB,
        val watermark: Double = WATERMARK,
    ) {
        init {
            require(cpuMs > 0L && maxFileBytes > 0L && maxRssMib > 0)
            require(watermark in 0.5..1.0)
        }

        /** First limit to reach its watermark, or empty when all are inside budget. */
        fun degraded(cpuMsNow: Long, fileBytesNow: Long, rssMibNow: Int): String = when {
            rssMibNow > NOT_MEASURED && rssMibNow >= (maxRssMib * watermark).toInt() -> "rss"
            fileBytesNow >= (maxFileBytes.toDouble() * watermark).toLong() -> "file_bytes"
            cpuMsNow >= (cpuMs.toDouble() * watermark).toLong() -> "cpu"
            else -> ""
        }

        fun exhausted(cpuMsNow: Long, fileBytesNow: Long, rssMibNow: Int): String = when {
            rssMibNow > NOT_MEASURED && rssMibNow >= maxRssMib -> "rss"
            fileBytesNow >= maxFileBytes -> "file_bytes"
            cpuMsNow >= cpuMs -> "cpu"
            else -> ""
        }
    }

    data class Snapshot(
        val wallMs: Long,
        val elapsedMonotonicMs: Long,
        val cpuMs: Long,
        val rssMib: Int,
        val fileBytes: Long,
        val source: String,
        val monotonic: Boolean,
        val degradedBy: String,
        val exhaustedBy: String,
        val limits: Limits = Limits(),
    ) {
        val exhausted: Boolean get() = exhaustedBy.isNotEmpty()
        val rssMeasured: Boolean get() = rssMib != NOT_MEASURED

        /** Bounded JSON object, appended verbatim to `SandboxAuditLine`. */
        fun json(): String = buildString(240) {
            append("{\"source\":\"").append(source).append('"')
            append(",\"monotonic\":").append(monotonic)
            append(",\"wall_ms\":").append(wallMs)
            append(",\"elapsed_monotonic_ms\":").append(elapsedMonotonicMs)
            append(",\"cpu_ms\":").append(cpuMs)
            append(",\"rss_mib\":").append(rssMib)
            append(",\"file_bytes\":").append(fileBytes)
            append(",\"degraded_by\":\"").append(degradedBy).append('"')
            append(",\"exhausted\":").append(exhausted)
            append(",\"exhausted_by\":\"").append(exhaustedBy).append('"')
            append(",\"watermark\":").append(
                java.lang.String.format(Locale.US, "%.2f", limits.watermark),
            )
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append('}')
        }

        /** Short redacted summary for the chained audit event's decision inputs. */
        fun attribution(): String = buildString(120) {
            append("mono=").append(monotonic)
            append(",cpu_ms=").append(cpuMs)
            append(",rss_mib=").append(rssMib)
            append(",file_bytes=").append(fileBytes)
            append(",exhausted=").append(exhaustedBy.ifEmpty { "none" })
        }
    }

    /**
     * Derived only from what the runtime already has. CPU is a wall-clock
     * proxy, file bytes are the real stdout+stderr totals (a proxy for writes,
     * not a disk counter), RSS stays not-measured.
     */
    fun proxy(
        durationMs: Long,
        stdout: StreamStats? = null,
        stderr: StreamStats? = null,
        limits: Limits = Limits(),
        monotonicElapsedMs: Long = durationMs,
    ): Snapshot {
        val wall = durationMs.coerceAtLeast(0L)
        val cpu = wall // no /proc utime/stime yet: explicit proxy
        val bytes = (stdout?.totalBytes ?: 0L) + (stderr?.totalBytes ?: 0L)
        val rss = NOT_MEASURED
        return Snapshot(
            wallMs = wall,
            elapsedMonotonicMs = monotonicElapsedMs.coerceAtLeast(0L),
            cpuMs = cpu,
            rssMib = rss,
            fileBytes = bytes,
            source = "proxy",
            monotonic = true,
            degradedBy = limits.degraded(cpu, bytes, rss),
            exhaustedBy = limits.exhausted(cpu, bytes, rss),
            limits = limits,
        )
    }

    /** Real device-side numbers, once a /proc sampler exists. */
    fun measured(
        wallMs: Long,
        elapsedMonotonicMs: Long,
        cpuMs: Long,
        rssMib: Int,
        fileBytes: Long,
        limits: Limits = Limits(),
    ): Snapshot = Snapshot(
        wallMs = wallMs.coerceAtLeast(0L),
        elapsedMonotonicMs = elapsedMonotonicMs.coerceAtLeast(0L),
        cpuMs = cpuMs.coerceAtLeast(0L),
        rssMib = rssMib,
        fileBytes = fileBytes.coerceAtLeast(0L),
        source = "proc",
        monotonic = true,
        degradedBy = limits.degraded(cpuMs, fileBytes, rssMib),
        exhaustedBy = limits.exhausted(cpuMs, fileBytes, rssMib),
        limits = limits,
    )

    /**
     * Monotonic meter used by the coordinator. The clock is injectable so a
     * JVM test can prove a wall-clock jump cannot change the elapsed value.
     */
    class Meter(
        private val limits: Limits = Limits(),
        private val nanoTime: () -> Long = { System.nanoTime() },
    ) {
        private val originNanos = nanoTime()
        private var maxCpuMs = 0L
        private var maxFileBytes = 0L
        private var maxRssMib = NOT_MEASURED

        fun elapsedMonotonicMs(): Long =
            ((nanoTime() - originNanos).coerceAtLeast(0L)) / 1_000_000L

        fun sample(cpuMs: Long, fileBytes: Long, rssMib: Int = NOT_MEASURED) {
            maxCpuMs = maxOf(maxCpuMs, cpuMs.coerceAtLeast(0L))
            maxFileBytes = maxOf(maxFileBytes, fileBytes.coerceAtLeast(0L))
            if (rssMib > NOT_MEASURED) maxRssMib = maxOf(maxRssMib, rssMib)
        }

        fun snapshot(wallMs: Long): Snapshot = Snapshot(
            wallMs = wallMs.coerceAtLeast(0L),
            elapsedMonotonicMs = elapsedMonotonicMs(),
            cpuMs = maxCpuMs,
            rssMib = maxRssMib,
            fileBytes = maxFileBytes,
            source = if (maxRssMib > NOT_MEASURED) "proc" else "proxy",
            monotonic = true,
            degradedBy = limits.degraded(maxCpuMs, maxFileBytes, maxRssMib),
            exhaustedBy = limits.exhausted(maxCpuMs, maxFileBytes, maxRssMib),
            limits = limits,
        )
    }

    /** One bounded NDJSON line for the run report. */
    fun line(s: Snapshot): String = buildString(300) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"source\":\"").append(s.source).append('"')
        append(",\"monotonic\":").append(s.monotonic)
        append(",\"cpu_ms\":").append(s.cpuMs)
        append(",\"rss_mib\":").append(s.rssMib)
        append(",\"file_bytes\":").append(s.fileBytes)
        append(",\"exhausted\":").append(s.exhausted)
        append(",\"exhausted_by\":\"").append(s.exhaustedBy).append('"')
        append(",\"watermark\":").append(
            java.lang.String.format(Locale.US, "%.2f", s.limits.watermark),
        )
        append('}')
    }
}
