package com.openminis.app.diagnostics.contract

/**
 * Board 20 P1: SLO denominator model (paired events, rolling windows).
 *
 * Board 19 marked its publication-SLO dimension HARD_NO_METRIC because no
 * event denominator existed. This object supplies the pure JVM model: paired
 * started/finished events, duplicate rejection, orphan rejection, good/valid
 * rates, error budget and burn rates. It does NOT create a real window of
 * device events, so `window_measured=false` and `model_only=true`.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object SloDenominatorModel {

    const val TAG = "slo-denominator-model"
    const val POLICY_VERSION = "board20-2"
    const val SLO_TARGET = 0.99
    const val CASES = 10_000
    const val BAD_EVENTS = 100
    const val WINDOWS = 3

    enum class Window(val label: String, val seconds: Long) {
        M5("5m", 300L), H1("1h", 3600L), H24("24h", 86400L)
    }

    data class Event(
        val eventId: String,
        val atSeconds: Long,
        val kind: String,
        val good: Boolean,
    )

    data class WindowResult(
        val label: String,
        val valid: Int,
        val good: Int,
        val bad: Int,
    ) {
        val goodRate: Double get() = if (valid == 0) 0.0 else good.toDouble() / valid
    }

    data class Report(
        val emitted: Int,
        val valid: Int,
        val good: Int,
        val bad: Int,
        val duplicates: Int,
        val orphans: Int,
        val windows: List<WindowResult>,
        val errorBudget: Double,
        val budgetConsumed: Double,
        val burnRates: List<String>,
    ) {
        val denominatorNonEmpty: Boolean get() = valid > 0
    }

    /** Pair started/finished by id; only paired, unique events count. */
    fun fold(events: List<Event>): Report {
        val byKey = LinkedHashMap<String, Event>()
        var duplicates = 0
        for (e in events) {
            val k = e.eventId + "/" + e.kind
            if (byKey.containsKey(k)) duplicates++ else byKey[k] = e
        }
        val finished = byKey.values.filter { it.kind == "request_finished" }
        val startedIds = byKey.values.filter { it.kind == "request_started" }
            .map { it.eventId }.toSet()
        val validEvents = finished.filter { it.eventId in startedIds }
        val orphans = finished.size - validEvents.size
        val good = validEvents.count { it.good }
        val bad = validEvents.size - good
        val windows = Window.values().map { w ->
            val inWindow = validEvents.filter { it.atSeconds <= w.seconds }
            WindowResult(w.label, inWindow.size, inWindow.count { it.good },
                inWindow.size - inWindow.count { it.good })
        }
        val budget = 1.0 - SLO_TARGET
        val consumed = if (validEvents.isEmpty()) 0.0
            else (bad.toDouble() / validEvents.size) / budget
        val rates = listOf(1, 6, 14).map { "burn_%dx=%s".format(it,
            java.lang.String.format(java.util.Locale.US, "%.3f", consumed * it)) }
        return Report(events.size, validEvents.size, good, bad, duplicates,
            orphans, windows, budget, consumed, rates)
    }

    /** A reproducible 10,000-event corpus with exactly 100 bad events. */
    fun corpus(cases: Int = CASES, bad: Int = BAD_EVENTS): List<Event> =
        buildList {
            repeat(cases) { i ->
                val id = "event-%06d".format(i)
                add(Event(id, (i % 86400).toLong(), "request_started", true))
                add(Event(id, (i % 86400).toLong() + 1, "request_finished",
                    i < cases - bad))
            }
        }

    fun line(r: Report = fold(corpus())): String = buildString(680) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"emitted\":").append(r.emitted)
        append(",\"valid\":").append(r.valid)
        append(",\"good\":").append(r.good)
        append(",\"bad\":").append(r.bad)
        append(",\"duplicates\":").append(r.duplicates)
        append(",\"orphans\":").append(r.orphans)
        append(",\"windows\":").append(r.windows.size)
        append(",\"slo_target\":").append(SLO_TARGET)
        append(",\"error_budget\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f", r.errorBudget))
        append(",\"budget_consumed\":")
        append(java.lang.String.format(java.util.Locale.US, "%.3f", r.budgetConsumed))
        append(",\"denominator_non_empty\":").append(r.denominatorNonEmpty)
        append(",\"board19_event_emitted\":").append(r.valid)
        append(",\"window_measured\":false")
        append(",\"model_only\":true")
        append(",\"no_uploader\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
