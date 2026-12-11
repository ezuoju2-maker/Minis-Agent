package com.openminis.app.observability

/**
 * Per-event field-completeness gate for the audit chain.
 *
 * `AuditIntegrity.REQUIRED_FIELDS` declares a 28-field wide-event contract and
 * `eventFieldCoverage()` can measure ONE line, but until now nothing checked a
 * line *before it is written*, counted missing fields across a run, or produced
 * an aggregate completeness figure. "We have a field list" and "our events can
 * be shown to be complete" were therefore the same claim, which they are not.
 *
 * This gate:
 *  - checks each NDJSON line against the 28-field contract;
 *  - accumulates a missing-field histogram and a run-level completeness rate;
 *  - exposes `wouldReject` so the write path can refuse an incomplete event;
 *  - honestly reports that enforcement is **OFF** in this build. The shipped
 *    chain emits `AuditIntegrity.LEGACY_CHAIN_FIELDS` (14 fields, 6 of which
 *    intersect the 28-field contract). Turning rejection on today would drop
 *    every real event, so `ENFORCED=false` is a deliberate, recorded state,
 *    not a missing feature. Enabling it requires widening the producer first.
 *
 * Key detection is a top-level `"key":` scan, not a nested JSON parse: this
 * object is pure JVM with no org.json and never inspects values (values may
 * contain secrets). Pure JVM, synchronised, deterministic.
 */
object AuditFieldGate {

    const val TAG = "audit-field-completeness"
    const val POLICY_VERSION = "board04-1"

    /** Deliberately false: producers still emit the legacy 14-field line. */
    const val ENFORCED = false

    val REQUIRED: List<String> = AuditIntegrity.REQUIRED_FIELDS

    data class FieldReport(
        val present: Int,
        val required: Int,
        val missing: List<String>,
        val completeness: Double,
        val wouldReject: Boolean,
        val enforce: Boolean,
    ) {
        val complete: Boolean get() = missing.isEmpty()
    }

    data class Aggregate(
        val events: Int,
        val completeEvents: Int,
        val fieldSlots: Int,
        val presentSlots: Int,
        val completeness: Double,
        val missingHistogram: Map<String, Int>,
        val wouldRejectCount: Int,
        val enforced: Boolean,
    )

    private val histogram = LinkedHashMap<String, Int>()
    private var events = 0
    private var completeEvents = 0
    private var presentSlots = 0
    private var wouldRejectCount = 0

    private val KEY_RE = Regex("\"([a-z0-9_]+)\"\\s*:")

    /** Top-level key names only; a blank or malformed line counts as zero. */
    fun keysOf(ndjsonLine: String): Set<String> {
        if (ndjsonLine.isBlank() || !ndjsonLine.trimStart().startsWith("{")) return emptySet()
        return KEY_RE.findAll(ndjsonLine).map { it.groupValues[1] }.toSet()
    }

    fun check(ndjsonLine: String, enforce: Boolean = ENFORCED): FieldReport {
        val keys = keysOf(ndjsonLine)
        val missing = REQUIRED.filter { it !in keys }
        val present = REQUIRED.size - missing.size
        return FieldReport(
            present = present,
            required = REQUIRED.size,
            missing = missing,
            completeness = present.toDouble() / REQUIRED.size,
            wouldReject = enforce && missing.isNotEmpty(),
            enforce = enforce,
        )
    }

    /**
     * Check and accumulate one event. Returns the report so the caller can act
     * on `wouldReject`; with ENFORCED=false nothing is dropped and the count is
     * reported as a *would-have-been* signal, never as an actual refusal.
     */
    @Synchronized
    fun record(ndjsonLine: String, enforce: Boolean = ENFORCED): FieldReport {
        val r = check(ndjsonLine, enforce)
        events++
        presentSlots += r.present
        if (r.complete) completeEvents++
        for (k in r.missing) histogram[k] = (histogram[k] ?: 0) + 1
        if (r.wouldReject) wouldRejectCount++
        return r
    }

    @Synchronized
    fun report(): Aggregate = Aggregate(
        events = events,
        completeEvents = completeEvents,
        fieldSlots = events * REQUIRED.size,
        presentSlots = presentSlots,
        completeness = if (events == 0) 0.0 else
            presentSlots.toDouble() / (events * REQUIRED.size),
        missingHistogram = histogram.toMap(),
        wouldRejectCount = wouldRejectCount,
        enforced = ENFORCED,
    )

    @Synchronized
    fun line(): String = buildString(360) {
        val a = report()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"events\":").append(a.events)
        append(",\"required_fields\":").append(REQUIRED.size)
        append(",\"complete_events\":").append(a.completeEvents)
        append(",\"completeness\":")
        append(String.format(java.util.Locale.US, "%.3f", a.completeness))
        append(",\"would_reject\":").append(a.wouldRejectCount)
        append(",\"enforced\":").append(ENFORCED)
        append(",\"enforcement_note\":\"producer-still-emits-legacy-14-field-line\"")
        append(",\"missing_fields\":\"")
        append(a.missingHistogram.entries.sortedByDescending { it.value }.take(6)
            .joinToString(",") { "${it.key}:${it.value}" })
        append('"')
        append('}')
    }

    @Synchronized
    fun reset() {
        histogram.clear()
        events = 0
        completeEvents = 0
        presentSlots = 0
        wouldRejectCount = 0
    }
}
