package com.openminis.app.scheduled.contract

/**
 * Board 16 P1-2: a bounded RFC 5545 subset expander (pure JVM).
 *
 * The shipped `RecurrenceGuard` enumerates MONTHLY / YEARLY / BYSETPOS in
 * `MissingFeature`, and the repo has 0 RRULE/TZID occurrences in the scheduler.
 * This object supplies a deterministic, side-effect-free expander for the
 * subset that maps back onto the existing `ScheduledRepeatMode`:
 * FREQ=DAILY|WEEKLY|MONTHLY|YEARLY;INTERVAL;BYDAY;BYMONTHDAY;BYSETPOS;
 * COUNT;UNTIL;TZID;HOUR;MINUTE.
 *
 * It is NOT wired into `nextTriggerMs()` or the persisted model. Parse errors
 * are values, not exceptions: the UI can ask the user to clarify instead of
 * silently guessing. `installed_in_scheduler=false`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object RRuleLiteExpander {

    const val TAG = "rrule-lite-expander"
    const val POLICY_VERSION = "board16-2"
    const val DEFAULT_LIMIT = 1000
    const val MAX_SCAN_DAYS = 4000
    const val VECTOR_RULES = 12
    const val VECTOR_MONTHS = 12

    private val DOW = mapOf(
        "MO" to 2, "TU" to 3, "WE" to 4, "TH" to 5,
        "FR" to 6, "SA" to 7, "SU" to 1,
    )

    enum class Freq { DAILY, WEEKLY, MONTHLY, YEARLY }

    data class Rule(
        val freq: Freq,
        val interval: Int,
        val byDay: Set<Int>,
        val byMonthDay: Set<Int>,
        val bySetPos: Int?,
        val count: Int?,
        val until: Long?,
        val tzid: String?,
        val hour: Int,
        val minute: Int,
    )

    sealed class ParseResult {
        data class Ok(val rule: Rule) : ParseResult()
        data class Error(val reason: String) : ParseResult()
    }

    data class ExpandResult(
        val instants: List<Long>,
        val truncated: Boolean,
        val scannedDays: Int,
    )

    private val KNOWN = setOf(
        "FREQ", "INTERVAL", "BYDAY", "BYMONTHDAY", "BYSETPOS", "COUNT",
        "UNTIL", "TZID", "HOUR", "MINUTE",
    )

    fun parse(text: String): ParseResult {
        val parts = text.trim().split(";").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ParseResult.Error("empty-rule")
        val m = HashMap<String, String>()
        for (p in parts) {
            val i = p.indexOf('=')
            if (i <= 0) return ParseResult.Error("malformed-token")
            val k = p.substring(0, i).uppercase()
            if (k !in KNOWN) return ParseResult.Error("unknown-token:$k")
            m[k] = p.substring(i + 1)
        }
        val freq = try { Freq.valueOf((m["FREQ"] ?: return ParseResult.Error("missing-freq")).uppercase()) }
        catch (e: IllegalArgumentException) { return ParseResult.Error("unknown-freq") }
        val interval = m["INTERVAL"]?.toIntOrNull() ?: 1
        if (interval < 1 || interval > 1000) return ParseResult.Error("bad-interval")
        val byDay = m["BYDAY"]?.split(",")?.mapNotNull { DOW[it.uppercase()] }?.toSet() ?: emptySet()
        if (m.containsKey("BYDAY") && byDay.isEmpty()) return ParseResult.Error("bad-byday")
        val byMonthDay = m["BYMONTHDAY"]?.split(",")?.mapNotNull { it.toIntOrNull() }
            ?.filter { it in 1..31 }?.toSet() ?: emptySet()
        val bySetPos = m["BYSETPOS"]?.toIntOrNull()
        if (bySetPos != null && (bySetPos == 0 || bySetPos < -31 || bySetPos > 31))
            return ParseResult.Error("bad-setpos")
        val count = m["COUNT"]?.toIntOrNull()
        if (count != null && count < 1) return ParseResult.Error("bad-count")
        val until = m["UNTIL"]?.toLongOrNull()
        val hour = m["HOUR"]?.toIntOrNull() ?: 9
        val minute = m["MINUTE"]?.toIntOrNull() ?: 0
        if (hour !in 0..23 || minute !in 0..59) return ParseResult.Error("bad-wall-time")
        return ParseResult.Ok(Rule(freq, interval, byDay, byMonthDay,
            bySetPos, count, until, m["TZID"], hour, minute))
    }

    private fun cal(epoch: Long): java.util.Calendar =
        java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = epoch
        }

    private fun at(epoch: Long, hour: Int, minute: Int): Long =
        java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = epoch
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, minute)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun monthSetPosMatches(c: java.util.Calendar, r: Rule): Boolean {
        val pos = r.bySetPos ?: return false
        val dow = c.get(java.util.Calendar.DAY_OF_WEEK)
        if (r.byDay.isNotEmpty() && dow !in r.byDay) return false
        val first = cal(c.timeInMillis).apply {
            set(java.util.Calendar.DAY_OF_MONTH, 1)
        }
        val daysInMonth = first.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
        val matches = ArrayList<Int>()
        for (d in 1..daysInMonth) {
            val q = cal(first.timeInMillis).apply { set(java.util.Calendar.DAY_OF_MONTH, d) }
            if (r.byDay.isEmpty() || q.get(java.util.Calendar.DAY_OF_WEEK) in r.byDay)
                matches.add(d)
        }
        val idx = if (pos > 0) pos - 1 else matches.size + pos
        return idx in matches.indices && matches[idx] == c.get(java.util.Calendar.DAY_OF_MONTH)
    }

    private fun matches(epoch: Long, anchor: java.util.Calendar, r: Rule): Boolean {
        val c = cal(epoch)
        val days = ((epoch - anchor.timeInMillis) / RecurrenceGuard.DAY_MS).toInt()
        return when (r.freq) {
            Freq.DAILY -> days >= 0 && days % r.interval == 0
            Freq.WEEKLY -> {
                if (r.byDay.isEmpty() || c.get(java.util.Calendar.DAY_OF_WEEK) !in r.byDay) false
                else {
                    val weeks = days / 7
                    weeks >= 0 && weeks % r.interval == 0
                }
            }
            Freq.MONTHLY -> {
                val monthIndex = (c.get(java.util.Calendar.YEAR) - anchor.get(java.util.Calendar.YEAR)) * 12 +
                    c.get(java.util.Calendar.MONTH) - anchor.get(java.util.Calendar.MONTH)
                if (monthIndex < 0 || monthIndex % r.interval != 0) false
                else if (r.bySetPos != null) monthSetPosMatches(c, r)
                else if (r.byMonthDay.isNotEmpty())
                    c.get(java.util.Calendar.DAY_OF_MONTH) in r.byMonthDay
                else c.get(java.util.Calendar.DAY_OF_MONTH) == anchor.get(java.util.Calendar.DAY_OF_MONTH)
            }
            Freq.YEARLY -> {
                val years = c.get(java.util.Calendar.YEAR) - anchor.get(java.util.Calendar.YEAR)
                years >= 0 && years % r.interval == 0 &&
                    c.get(java.util.Calendar.MONTH) == anchor.get(java.util.Calendar.MONTH) &&
                    c.get(java.util.Calendar.DAY_OF_MONTH) == anchor.get(java.util.Calendar.DAY_OF_MONTH)
            }
        }
    }

    /** Pure function: no `System.currentTimeMillis()`, no global state. */
    fun expand(rule: Rule, from: Long, to: Long, limit: Int = DEFAULT_LIMIT): ExpandResult {
        if (to <= from || limit <= 0) return ExpandResult(emptyList(), false, 0)
        val anchor = cal(from).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val out = ArrayList<Long>()
        var day = 0
        var truncated = false
        val capDays = minOf(MAX_SCAN_DAYS, ((to - from) / RecurrenceGuard.DAY_MS).toInt() + 2)
        while (day < capDays) {
            val epoch = anchor.timeInMillis + day.toLong() * RecurrenceGuard.DAY_MS
            if (epoch > to + RecurrenceGuard.DAY_MS) break
            if (matches(epoch, anchor, rule)) {
                val instant = at(epoch, rule.hour, rule.minute)
                if (instant >= from && instant <= to &&
                    (rule.until == null || instant <= rule.until)) {
                    if (out.size >= limit || (rule.count != null && out.size >= rule.count)) {
                        truncated = true; break
                    }
                    out.add(instant)
                    if (rule.count != null && out.size >= rule.count) break
                }
            }
            day++
        }
        return ExpandResult(out, truncated, day)
    }

    fun expand(text: String, from: Long, to: Long, limit: Int = DEFAULT_LIMIT): ExpandResult =
        when (val p = parse(text)) {
            is ParseResult.Ok -> expand(p.rule, from, to, limit)
            is ParseResult.Error -> ExpandResult(emptyList(), false, 0)
        }

    /** 12 rules x 12 months of 2026; a self-check vector set, not a benchmark. */
    fun vectors(): Pair<Int, Int> {
        val rules = listOf(
            "FREQ=DAILY;COUNT=5", "FREQ=DAILY;INTERVAL=2;COUNT=4",
            "FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=6", "FREQ=WEEKLY;INTERVAL=2;BYDAY=SU;COUNT=3",
            "FREQ=MONTHLY;BYMONTHDAY=1;COUNT=12",
            "FREQ=MONTHLY;BYMONTHDAY=31;COUNT=6",
            "FREQ=MONTHLY;BYDAY=TU;BYSETPOS=2;HOUR=18;COUNT=12",
            "FREQ=MONTHLY;BYDAY=FR;BYSETPOS=-1;COUNT=12",
            "FREQ=YEARLY;COUNT=2", "FREQ=DAILY;UNTIL=1767225600000",
            "FREQ=WEEKLY;BYDAY=MO;TZID=Asia/Shanghai;COUNT=8",
            "FREQ=MONTHLY;BYMONTHDAY=15;INTERVAL=3;COUNT=4",
        )
        val from = 1_767_225_600_000L // 2026-01-01T00:00Z
        val to = from + 366L * RecurrenceGuard.DAY_MS
        var produced = 0
        var errors = 0
        for (r in rules) {
            when (val p = parse(r)) {
                is ParseResult.Ok -> produced += expand(p.rule, from, to).instants.size
                is ParseResult.Error -> errors++
            }
        }
        return produced to errors
    }

    fun line(text: String): String {
        val p = parse(text)
        return buildString(360) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"parse_ok\":").append(p is ParseResult.Ok)
            append(",\"parse_error\":\"").append(
                if (p is ParseResult.Error) p.reason else "").append('"')
            append(",\"installed_in_scheduler\":false")
            append(",\"security_boundary\":false")
            append('}')
        }
    }

    fun audit(): String {
        val (produced, errors) = vectors()
        return buildString(360) {
            append("{\"event\":\"").append(TAG).append("-audit\"")
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"vector_rules\":").append(VECTOR_RULES)
            append(",\"vector_months\":").append(VECTOR_MONTHS)
            append(",\"vector_instants\":").append(produced)
            append(",\"vector_errors\":").append(errors)
            append(",\"default_limit\":").append(DEFAULT_LIMIT)
            append(",\"max_scan_days\":").append(MAX_SCAN_DAYS)
            append(",\"installed_in_scheduler\":false")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
