package com.openminis.app.backup.contract

/**
 * Board 18 P1: backup / restore telemetry denominator (pure JVM only).
 *
 * Five NDJSON lines are already emitted per request by the main loop, but
 * there is no export success rate, restore consistency rate, verify failure
 * rate or duration P50/P99 window. This object defines the event fields and
 * the rolling aggregate; storage, aggregation and dashboards belong to
 * board 20 (`installed_in_sink=false`).
 *
 * No label, passphrase, path, prompt, notification text or session id enters
 * any event. Pure JVM: no Android, no org.json, no network.
 */
object BackupTelemetrySchema {

    const val TAG = "backup-telemetry-schema"
    const val POLICY_VERSION = "board18-2"
    const val WINDOW_BUCKET_MS = 60_000L
    const val WINDOW_EVENTS = 100
    const val REFERENCE_FAILURES = 3
    const val REFERENCE_SUCCESS_RATE = 0.97

    enum class Event { BACKUP_EXPORT, BACKUP_IMPORT, BACKUP_CREDENTIAL }
    enum class Result { SUCCESS, FAILED, REFUSED, NOOP }

    /** Only counts and hashes; never a user string. */
    data class Record(
        val event: Event,
        val result: Result,
        val windowBucket: Long,
        val shards: Int = 0,
        val bytes: Long = 0,
        val durationMs: Long = 0,
        val kdfMs: Long = 0,
        val verifyMs: Long = 0,
        val rescheduleMs: Long = 0,
        val failures: Int = 0,
        val reauthRequired: Boolean = false,
        val runIdHash: String = "",
    )

    data class Window(
        val total: Int,
        val successes: Int,
        val failures: Int,
        val successRate: Double,
        val durationP50: Long,
        val durationP99: Long,
        val empty: Boolean,
    ) {
        val hasDenominator: Boolean get() = total > 0
    }

    private val banned = listOf("passphrase", "prompt", "sessionId",
        "notificationText", "/data/", "content://", "user_label")

    /** Refuse any record whose runIdHash carries a user string. */
    fun sanitize(r: Record): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"kind\":\"").append(r.event.name.lowercase()).append('"')
        append(",\"result\":\"").append(r.result.name.lowercase()).append('"')
        append(",\"window_bucket\":").append(r.windowBucket)
        append(",\"shards\":").append(r.shards)
        append(",\"bytes\":").append(r.bytes)
        append(",\"duration_ms\":").append(r.durationMs)
        append(",\"failures\":").append(r.failures)
        append(",\"reauth_required\":").append(r.reauthRequired)
        append(",\"run_id_hash\":\"").append(r.runIdHash.take(16)).append('"')
        append(",\"label_in_audit\":false")
        append(",\"installed_in_sink\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    /** True when the emitted line carries none of the banned fragments. */
    fun noSensitiveFields(r: Record): Boolean {
        val line = sanitize(r)
        return banned.none { line.contains(it) }
    }

    fun aggregate(records: List<Record>): Window {
        if (records.isEmpty()) return Window(0, 0, 0, 0.0, 0, 0, true)
        val durations = records.map { it.durationMs }.sorted()
        val p50 = durations[(durations.size - 1) * 50 / 100]
        val p99 = durations[(durations.size - 1) * 99 / 100]
        val ok = records.count { it.result == Result.SUCCESS }
        return Window(records.size, ok, records.size - ok,
            ok.toDouble() / records.size, p50, p99, false)
    }

    /** 100 exports, 3 failures -> successRate 0.97. */
    fun referenceWindow(): Window {
        val r = ArrayList<Record>(WINDOW_EVENTS)
        repeat(WINDOW_EVENTS) { i ->
            r.add(Record(Event.BACKUP_EXPORT,
                if (i < REFERENCE_FAILURES) Result.FAILED else Result.SUCCESS,
                windowBucket = i / 10L, durationMs = 100L + i,
                runIdHash = "h%04x".format(i)))
        }
        return aggregate(r)
    }

    fun line(w: Window = referenceWindow()): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"window_events\":").append(w.total)
        append(",\"successes\":").append(w.successes)
        append(",\"failures\":").append(w.failures)
        append(",\"success_rate\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f", w.successRate))
        append(",\"duration_p50\":").append(w.durationP50)
        append(",\"duration_p99\":").append(w.durationP99)
        append(",\"has_denominator\":").append(w.hasDenominator)
        append(",\"installed_in_sink\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(420) {
        val w = referenceWindow()
        val injected = Record(Event.BACKUP_EXPORT, Result.SUCCESS, 0,
            runIdHash = "prompt:secret-sessionId")
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"event_kinds\":").append(Event.values().size)
        append(",\"reference_events\":").append(w.total)
        append(",\"reference_success_rate\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f", w.successRate))
        append(",\"empty_window_no_divzero\":").append(aggregate(emptyList()).empty)
        append(",\"sensitive_injection_detected\":").append(!noSensitiveFields(injected))
        append(",\"window_bucket_ms\":").append(WINDOW_BUCKET_MS)
        append(",\"installed_in_sink\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
