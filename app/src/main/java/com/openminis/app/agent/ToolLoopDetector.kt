package com.openminis.app.agent

import com.openminis.app.logging.AppLogger
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

data class ToolCallRecord(
    val toolName: String,
    val argsHash: String,
    val resultHash: String? = null,
    val unknownToolName: String? = null,
    val toolCallId: String? = null,
    val failed: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
)

enum class Level { NONE, WARNING, CRITICAL }

data class LoopCheckResult(
    val level: Level,
    val message: String? = null,
    val warningKey: String? = null,
) {
    companion object {
        val NONE = LoopCheckResult(Level.NONE)
    }
}

data class ToolLoopConfig(
    val historySize: Int = 30,
    val warningThreshold: Int = 10,
    val unknownToolThreshold: Int = 10,
    val criticalThreshold: Int = 20,
    val globalCircuitBreakerThreshold: Int = 30,
    val toolTitleReminderEvery: Int = 10,
    /**
     * A/B/A/B with identical arguments and identical results is a loop even though
     * no single call repeats back-to-back, which is what the streak counters miss.
     * Two full cycles is the earliest point where it is unambiguous.
     */
    val oscillationCycles: Int = 2,
    /**
     * Different arguments, byte-identical result: the agent is rewording the same
     * doomed action (a grep that keeps missing, an edit that keeps failing to apply).
     * Four distinct attempts is enough to call it no-new-information.
     */
    val sameResultStreak: Int = 4,
    /** Consecutive failed tool calls before the model is told to change approach. */
    val failureStreak: Int = 5,
    /**
     * The last N calls all returned material the agent had already seen before.
     * Different calls, different arguments, zero new information — the run is
     * re-reading a closed world and will not get anywhere by continuing.
     */
    val noveltyWindow: Int = 5,
) {
    init {
        require(warningThreshold > 0) { "warningThreshold must be positive" }
        require(toolTitleReminderEvery > 0) { "toolTitleReminderEvery must be positive" }
        require(oscillationCycles >= 1) { "oscillationCycles must be at least 1" }
        require(sameResultStreak >= 2) { "sameResultStreak must be at least 2" }
        require(failureStreak >= 2) { "failureStreak must be at least 2" }
        require(noveltyWindow >= 2) { "noveltyWindow must be at least 2" }
        require(warningThreshold < criticalThreshold) {
            "warningThreshold ($warningThreshold) must be < criticalThreshold ($criticalThreshold)"
        }
        require(criticalThreshold < globalCircuitBreakerThreshold) {
            "criticalThreshold ($criticalThreshold) must be < globalCircuitBreakerThreshold ($globalCircuitBreakerThreshold)"
        }
        require(historySize >= globalCircuitBreakerThreshold) {
            "historySize ($historySize) must be >= globalCircuitBreakerThreshold ($globalCircuitBreakerThreshold)"
        }
    }
}

class ToolLoopDetector(private val config: ToolLoopConfig = ToolLoopConfig()) {

    private val lock = Any()

    private val history = ArrayDeque<ToolCallRecord>()
    private val warningBuckets = HashMap<String, Int>()

    private var missingTitleCount = 0

    private var scheduledFireExemption = 0

    /** History size at the last novelty warning; -1 means none since the last new result. */
    private var lastNoveltyWarningAt = -1

    fun reset() = synchronized(lock) {
        history.clear()
        warningBuckets.clear()
        missingTitleCount = 0
        scheduledFireExemption = 0
        lastNoveltyWarningAt = -1
    }

    fun recordToolTitle(args: JSONObject, titleDeclared: Boolean): String? {
        if (!titleDeclared || !com.openminis.app.ui.chat.ToolTitleReminder.isMissingTitle(args)) return null
        return synchronized(lock) {
            missingTitleCount += 1
            if (!shouldEmitEvery("title:missing", missingTitleCount, config.toolTitleReminderEvery)) {
                null
            } else {
                AppLogger.info("ToolLoopDetector", "loop-detector: tool_title missing count=$missingTitleCount — soft reminder due")
                com.openminis.app.ui.chat.ToolTitleReminder.TEXT
            }
        }
    }

    fun exemptNextCallForScheduledFire() = synchronized(lock) {
        scheduledFireExemption = 1
    }

    internal fun historySnapshot(): List<ToolCallRecord> = synchronized(lock) { history.toList() }


    fun check(toolName: String, params: Map<String, Any?>): LoopCheckResult = synchronized(lock) {
        val argsHash = argsHashFor(toolName, params)

        val unknownStreak = countUnknownStreakFromTail(toolName)
        if (unknownStreak >= config.unknownToolThreshold) {
            val msg = "[LOOP BLOCKED] CRITICAL: attempted unavailable tool '$toolName' " +
                "$unknownStreak times. Stop retrying that missing tool and answer without it."
            AppLogger.warning("ToolLoopDetector",
                "CRITICAL unknown_tool_repeat tool=$toolName streak=$unknownStreak")
            return LoopCheckResult(Level.CRITICAL, msg)
        }

        val noProgressStreak = getNoProgressStreak(toolName, argsHash)

        if (noProgressStreak >= config.globalCircuitBreakerThreshold) {
            val msg = "[LOOP BLOCKED] CRITICAL: $toolName has repeated identical " +
                "no-progress outcomes $noProgressStreak times. Session execution " +
                "blocked by global circuit breaker."
            AppLogger.warning("ToolLoopDetector",
                "CRITICAL global_circuit_breaker tool=$toolName streak=$noProgressStreak")
            return LoopCheckResult(Level.CRITICAL, msg)
        }

        if (isPollTool(toolName, params)) {
            if (noProgressStreak >= config.criticalThreshold) {
                val msg = "[LOOP BLOCKED] CRITICAL: Called $toolName $noProgressStreak " +
                    "times with identical no-progress results. Session execution blocked."
                AppLogger.warning("ToolLoopDetector",
                    "CRITICAL known_poll_no_progress tool=$toolName streak=$noProgressStreak")
                return LoopCheckResult(Level.CRITICAL, msg)
            }
            if (noProgressStreak >= config.warningThreshold) {
                val msg = "[LOOP WARNING] You have called $toolName $noProgressStreak " +
                    "times with no progress. Stop polling and either (1) increase wait " +
                    "time, or (2) report the task as failed."
                AppLogger.debug("ToolLoopDetector",
                    "WARNING known_poll_no_progress tool=$toolName streak=$noProgressStreak")
                return LoopCheckResult(Level.WARNING, msg, "poll:$toolName:$argsHash")
            }
        }

        if (!isPollTool(toolName, params)) {
            val totalCount = history.count { it.toolName == toolName && it.argsHash == argsHash }
            if (totalCount >= config.warningThreshold) {
                val msg = "[LOOP WARNING] You have called $toolName $totalCount times " +
                    "with identical arguments. If this is not making progress, stop " +
                    "retrying and report the task as failed."
                AppLogger.debug("ToolLoopDetector",
                    "WARNING generic_repeat tool=$toolName count=$totalCount")
                return LoopCheckResult(Level.WARNING, msg, "repeat:$toolName:$argsHash")
            }
        }

        return LoopCheckResult.NONE
    }


    fun record(
        toolName: String,
        params: Map<String, Any?>,
        result: String?,
        errorMessage: String? = null,
        toolCallId: String? = null,
    ): LoopCheckResult = synchronized(lock) {
        if (scheduledFireExemption > 0) {
            scheduledFireExemption -= 1
            AppLogger.info("ToolLoopDetector", "loop-detector: $toolName exempted (scheduled fire) — not counted")
            return@synchronized LoopCheckResult.NONE
        }
        val argsHash = argsHashFor(toolName, params)
        val resultHash = resultHashFor(result, errorMessage)
        val unknownToolName = extractUnknownToolName(errorMessage)
        val failed = errorMessage != null

        history.addLast(ToolCallRecord(
            toolName = toolName,
            argsHash = argsHash,
            resultHash = resultHash,
            unknownToolName = unknownToolName,
            toolCallId = toolCallId,
            failed = failed,
        ))
        while (history.size > config.historySize) history.removeFirst()

        // Stalls that the per-call counters above cannot see: a failure run, an
        // A/B/A/B alternation, and different commands returning the same bytes.
        stallVerdict(toolName, failed)?.let { return@synchronized it }

        if (isPollTool(toolName, params)) {
            val streak = getNoProgressStreak(toolName, argsHash)
            if (streak in config.warningThreshold until config.criticalThreshold) {
                val key = "poll:$toolName:$argsHash"
                if (shouldEmitWarning(key, streak)) {
                    val msg = "[LOOP WARNING] You have called $toolName $streak times " +
                        "with no progress. Stop polling and either (1) increase wait " +
                        "time, or (2) report the task as failed."
                    return LoopCheckResult(Level.WARNING, msg, key)
                }
            }
        } else {
            val totalCount = history.count { it.toolName == toolName && it.argsHash == argsHash }
            if (totalCount >= config.warningThreshold) {
                val key = "repeat:$toolName:$argsHash"
                if (shouldEmitWarning(key, totalCount)) {
                    val msg = "[LOOP WARNING] You have called $toolName $totalCount " +
                        "times with identical arguments. If this is not making " +
                        "progress, stop retrying and report the task as failed."
                    return LoopCheckResult(Level.WARNING, msg, key)
                }
            }
        }

        return LoopCheckResult.NONE
    }


    private fun stallVerdict(toolName: String, failed: Boolean): LoopCheckResult? {
        if (failed) {
            val streak = trailingFailureStreak()
            if (streak == config.failureStreak || streak == config.failureStreak * 2) {
                AppLogger.warning(
                    "ToolLoopDetector",
                    "WARNING failure_streak tool=$toolName streak=$streak",
                )
                return LoopCheckResult(
                    Level.WARNING,
                    "[LOOP WARNING] The last $streak tool calls failed. Do not repeat the same " +
                        "approach. Read the last error, change one concrete thing (path, permission, " +
                        "argument), or report the blocker instead of retrying.",
                    "fail:$streak",
                )
            }
        }
        oscillationVerdict()?.let { return it }
        sameResultVerdict()?.let { return it }
        noveltyVerdict()?.let { return it }
        return null
    }

    private fun trailingFailureStreak(): Int {
        var streak = 0
        for (rec in history.reversed()) {
            if (!rec.failed) break
            streak++
        }
        return streak
    }

    /**
     * A,B,A,B,(A,B) with the same arguments and the same results. Each call differs
     * from its immediate predecessor, so the "identical arguments" counter never
     * fires, yet the run is going nowhere.
     */
    private fun oscillationVerdict(): LoopCheckResult? {
        for (period in 2..3) {
            if (history.size < period * 2) continue
            val list = history.toList()
            var matched = period
            var i = list.size - 1 - period
            while (i >= 0) {
                val a = list[i]
                val b = list[i + period]
                val same = a.toolName == b.toolName &&
                    a.argsHash == b.argsHash &&
                    a.resultHash != null &&
                    a.resultHash == b.resultHash
                if (!same) break
                matched++
                i--
            }
            val cycles = matched / period
            val complete = matched % period == 0
            // Speak once, at the first complete cycle; later cycles would repeat it.
            if (!complete || cycles != config.oscillationCycles) continue
            // A repeat of the *same* call is not an oscillation; the identical-argument
            // counters above own that case and warn at their own threshold.
            val cycleEntries = list.takeLast(matched).take(period)
            if (cycleEntries.map { it.toolName to it.argsHash }.distinct().size < 2) continue
            val names = list.takeLast(matched).take(period).map { it.toolName }.distinct()
            AppLogger.warning(
                "ToolLoopDetector",
                "WARNING oscillation period=$period cycles=$cycles tools=$names",
            )
            return LoopCheckResult(
                Level.WARNING,
                "[LOOP WARNING] You are alternating between ${names.joinToString(" and ")} " +
                    "with no new information for $cycles cycles. Pick one, finish it, or change " +
                    "the plan instead of going back and forth.",
                "osc:$period:${list.last().argsHash}",
            )
        }
        return null
    }

    /**
     * Same tool, different arguments, byte-identical result. Rewording a command
     * that keeps producing the same answer is still one step, not four.
     */
    private fun sameResultVerdict(): LoopCheckResult? {
        val n = config.sameResultStreak
        if (history.size < n) return null
        val tail = history.toList().takeLast(n)
        if (tail.map { it.toolName }.distinct().size != 1) return null
        if (tail.map { it.argsHash }.distinct().size != n) return null
        val result = tail.first().resultHash ?: return null
        if (tail.any { it.resultHash != result }) return null
        val tool = tail.first().toolName
        AppLogger.warning("ToolLoopDetector", "WARNING same_result tool=$tool attempts=$n")
        return LoopCheckResult(
            Level.WARNING,
            "[LOOP WARNING] $n different $tool calls produced identical output. The step is not " +
                "advancing; inspect why the result never changes before trying a fifth variation.",
            "same:$tool:$result",
        )
    }

    /**
     * The last N results are all repeats of material that predates the window.
     * Argument variety is required, otherwise this is just the identical-call case
     * (or polling) that the counters above already own.
     */
    private fun noveltyVerdict(): LoopCheckResult? {
        val n = config.noveltyWindow
        if (history.size <= n) {
            lastNoveltyWarningAt = -1
            return null
        }
        val list = history.toList()
        val prior = list.dropLast(n).mapNotNull { it.resultHash }.toHashSet()
        val tail = list.takeLast(n)
        val stale = prior.isNotEmpty() && tail.all { it.resultHash != null && it.resultHash in prior }
        if (!stale) {
            lastNoveltyWarningAt = -1
            return null
        }
        val varied = tail.map { it.toolName }.distinct().size >= 2 ||
            tail.map { it.argsHash }.distinct().size >= 2
        if (!varied) return null
        if (lastNoveltyWarningAt >= 0 && history.size - lastNoveltyWarningAt < n) return null
        lastNoveltyWarningAt = history.size
        val tools = tail.map { it.toolName }.distinct().take(4).joinToString(", ")
        AppLogger.warning("ToolLoopDetector", "WARNING novelty drained window=$n tools=$tools")
        return LoopCheckResult(
            Level.WARNING,
            "[LOOP WARNING] Your last $n calls ($tools) all returned material you had already seen. " +
                "You are re-reading a closed world. Act on what you have, ask the user, or state why " +
                "the goal cannot be reached with the current tools.",
            "novelty:${tail.last().resultHash}",
        )
    }

    private fun countUnknownStreakFromTail(toolName: String): Int {
        var streak = 0
        for (rec in history.reversed()) {
            val unk = rec.unknownToolName ?: break
            if (unk == toolName) streak++ else break
        }
        return streak
    }

    private fun getNoProgressStreak(toolName: String, argsHash: String): Int {
        var streak = 0
        var pinnedHash: String? = null
        for (rec in history.reversed()) {
            if (rec.toolName != toolName || rec.argsHash != argsHash) continue
            val rh = rec.resultHash ?: break
            if (pinnedHash == null) {
                pinnedHash = rh
                streak++
            } else if (rh == pinnedHash) {
                streak++
            } else {
                break
            }
        }
        return streak
    }

    private fun isPollTool(toolName: String, params: Map<String, Any?>): Boolean {
        if (toolName == "command_status") return true
        if (toolName == "process") {
            val action = (params["action"] as? String)?.lowercase()
            if (action == "poll" || action == "log") return true
        }
        return false
    }

    private fun shouldEmitEvery(warningKey: String, count: Int, period: Int): Boolean {
        val bucket = (count - 1) / period.coerceAtLeast(1)
        val last = warningBuckets[warningKey]
        if (last != null && last >= bucket) return false
        warningBuckets[warningKey] = bucket
        return true
    }

    private fun shouldEmitWarning(warningKey: String, currentCount: Int): Boolean {
        val bucket = currentCount / config.warningThreshold
        val last = warningBuckets[warningKey]
        if (last == bucket) return false
        warningBuckets[warningKey] = bucket
        return true
    }


    private fun argsHashFor(toolName: String, params: Map<String, Any?>): String {
        val filtered = if (params.keys.any { it in ARGS_HASH_IGNORED_KEYS }) {
            params.filterKeys { it !in ARGS_HASH_IGNORED_KEYS }
        } else {
            params
        }
        return sha256("$toolName:${stableJson(filtered)}")
    }

    private fun stableJson(value: Any?): String = buildString { appendStable(value) }

    private fun StringBuilder.appendStable(value: Any?) {
        when (value) {
            null -> append("null")
            is Map<*, *> -> {
                append('{')
                value.entries
                    .map { it.key?.toString().orEmpty() to it.value }
                    .sortedBy { it.first }
                    .forEachIndexed { i, (k, v) ->
                        if (i > 0) append(',')
                        append(JSONObject.quote(k)); append(':'); appendStable(v)
                    }
                append('}')
            }
            is List<*> -> {
                append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) append(',')
                    appendStable(v)
                }
                append(']')
            }
            is Array<*> -> appendStable(value.toList())
            is String -> append(JSONObject.quote(value))
            is Number -> append(ToolProgressSignature.canonicalNumber(value))
            is Boolean -> append(value.toString())
            is JSONObject -> appendStable(value.toPlainMap())
            is JSONArray -> appendStable(value.toPlainList())
            else -> append(JSONObject.quote(value.toString()))
        }
    }

    private fun JSONObject.toPlainMap(): Map<String, Any?> {
        val out = HashMap<String, Any?>(length())
        val keys = keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k] = unwrap(get(k))
        }
        return out
    }

    private fun JSONArray.toPlainList(): List<Any?> {
        val out = ArrayList<Any?>(length())
        for (i in 0 until length()) out.add(unwrap(get(i)))
        return out
    }

    private fun unwrap(v: Any?): Any? = when (v) {
        JSONObject.NULL -> null
        is JSONObject -> v.toPlainMap()
        is JSONArray -> v.toPlainList()
        else -> v
    }

    private fun resultHashFor(result: String?, errorMessage: String?): String =
        ToolProgressSignature.signature(result, errorMessage)

    private fun extractUnknownToolName(errorMessage: String?): String? {
        if (errorMessage.isNullOrBlank()) return null
        UNKNOWN_TOOL_RE_1.find(errorMessage)?.groupValues?.getOrNull(1)?.let { return it }
        UNKNOWN_TOOL_RE_2.find(errorMessage)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private fun sha256(s: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(s.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4])
            sb.append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    companion object {
        private val ARGS_HASH_IGNORED_KEYS: Set<String> = setOf("tool_title")

        private val UNKNOWN_TOOL_RE_1 = Regex(
            """unknown tool[:\s]+["']?([a-zA-Z0-9_.\-]+)["']?""",
            RegexOption.IGNORE_CASE,
        )
        private val UNKNOWN_TOOL_RE_2 = Regex(
            """tool\s+["']?([a-zA-Z0-9_.\-]+)["']?\s+(?:not found|is not available)""",
            RegexOption.IGNORE_CASE,
        )
        private val HEX = "0123456789abcdef".toCharArray()
    }
}
