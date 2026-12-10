package com.openminis.app.agent.shell

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.util.regex.Pattern

object BashismDetector {

    enum class Tier { S, E, T1 }

    data class Rule(
        val name: String,
        val tier: Tier,
        val regex: Pattern,
        val behaviorNote: String,
        val fixHint: String,
    )

    data class Hit(
        val line: Int,
        val ruleName: String,
        val tier: Tier,
        val matchedText: String,
        val behaviorNote: String,
        val fixHint: String,
    )

    data class Result(val hits: List<Hit>, val scanComplete: Boolean = true) {
        val needsBash: Boolean get() = hits.isNotEmpty() || !scanComplete
        val mustSwitchInterpreter: Boolean
            get() = !scanComplete || hits.any { it.tier == Tier.S || it.tier == Tier.E }
        val hasSilent: Boolean get() = hits.any { it.tier == Tier.S }
    }

    private const val TAG = "Bashism"
    private const val DELIMITER_STOP = " \t;&|<>()"

    @Volatile private var rules: List<Rule> = emptyList()
    @Volatile private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            rules = try {
                val json = context.assets.open("bashism/bashism_rules.json")
                    .bufferedReader().use { it.readText() }
                parseRules(json)
            } catch (e: Exception) {
                Log.e(TAG, "bashism_rules.json missing or malformed — detector disabled", e)
                emptyList()
            }
            loaded = true
        }
    }

    fun loadRulesForTest(rulesJson: String) {
        rules = parseRules(rulesJson)
        loaded = true
    }

    fun rulesByName(): Map<String, Rule> = rules.associateBy { it.name }

    private fun parseRules(json: String): List<Rule> {
        return try {
            val arr = JSONObject(json).getJSONArray("rules")
            val out = ArrayList<Rule>(arr.length())
            for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                val tier = when (r.getString("tier")) {
                    "S" -> Tier.S; "E" -> Tier.E; "T1" -> Tier.T1
                    else -> continue
                }
                val pattern = try {
                    Pattern.compile(r.getString("pattern"))
                } catch (e: Exception) {
                    Log.e(TAG, "rule '${r.optString("name")}' has an invalid regex — skipped", e)
                    continue
                }
                out.add(
                    Rule(
                        name = r.getString("name"),
                        tier = tier,
                        regex = pattern,
                        behaviorNote = r.optString("behaviorNote"),
                        fixHint = r.optString("fixHint"),
                    )
                )
            }
            Log.i(TAG, "loaded ${out.size} bashism rules")
            out
        } catch (e: Exception) {
            Log.e(TAG, "bashism_rules.json missing or malformed — detector disabled", e)
            emptyList()
        }
    }

    /**
     * Collects the heredoc delimiters opened on one line.
     *
     * A plain `<<word` regex also matches a here-string (`<<<word`) and an arithmetic
     * left shift (`$(( a << 2 ))`), and every such false positive makes [shellLayerLines]
     * swallow the rest of the script as heredoc body. Bash-only syntax after the shift
     * then went unscanned, the command ran under busybox sh, and it failed or silently
     * produced a wrong result. `<<` is therefore only a heredoc when it sits outside
     * quotes, outside arithmetic expansion and outside a comment, and is not part of `<<<`.
     */
    internal fun heredocDelimiters(line: String): List<String> {
        val out = ArrayList<String>()
        val n = line.length
        var i = 0
        var inSingle = false
        var inDouble = false
        var inBacktick = false
        var arithDepth = 0

        while (i < n) {
            val c = line[i]

            if (inSingle) {
                if (c == '\'') inSingle = false
                i++
                continue
            }
            if (inBacktick) {
                if (c == '\\') { i += 2; continue }
                if (c == '`') inBacktick = false
                i++
                continue
            }
            if (c == '\\') {
                i += 2
                continue
            }
            if (inDouble) {
                when {
                    c == '"' -> inDouble = false
                    c == '$' && i + 2 < n && line[i + 1] == '(' && line[i + 2] == '(' -> {
                        arithDepth = 2
                        i += 3
                        continue
                    }
                }
                i++
                continue
            }

            when {
                c == '\'' -> { inSingle = true; i++ }

                c == '`' -> { inBacktick = true; i++ }

                c == '"' -> { inDouble = true; i++ }

                c == '#' && (i == 0 || line[i - 1] in " \t;&|(") -> return out

                c == '$' && i + 2 < n && line[i + 1] == '(' && line[i + 2] == '(' -> {
                    arithDepth = 2
                    i += 3
                }

                c == '(' && i + 1 < n && line[i + 1] == '(' && arithDepth == 0 -> {
                    arithDepth = 2
                    i += 2
                }

                c == '(' -> {
                    if (arithDepth > 0) arithDepth++
                    i++
                }

                c == ')' -> {
                    if (arithDepth > 0) arithDepth--
                    i++
                }

                c == '<' && i + 1 < n && line[i + 1] == '<' -> {
                    if (arithDepth > 0 || (i + 2 < n && line[i + 2] == '<')) {
                        i += if (i + 2 < n && line[i + 2] == '<') 3 else 2
                        continue
                    }
                    var j = i + 2
                    if (j < n && line[j] == '-') j++
                    while (j < n && (line[j] == ' ' || line[j] == '\t')) j++
                    if (j >= n) return out

                    val delim: String?
                    when (line[j]) {
                        '\'', '"' -> {
                            val quote = line[j]
                            val end = line.indexOf(quote, j + 1)
                            if (end < 0) return out
                            delim = line.substring(j + 1, end)
                            j = end + 1
                        }
                        '\\' -> {
                            var e = j + 1
                            while (e < n && line[e] !in DELIMITER_STOP) e++
                            delim = line.substring(j + 1, e)
                            j = e
                        }
                        else -> {
                            var e = j
                            while (e < n && line[e] !in DELIMITER_STOP) e++
                            delim = if (e == j) null else line.substring(j, e)
                            j = e
                        }
                    }
                    if (!delim.isNullOrEmpty()) out.add(delim)
                    i = j
                }

                else -> i++
            }
        }
        return out
    }

    fun shellLayerLines(script: String): List<Pair<Int, String?>> {
        val lines = script.split("\n")
        val out = ArrayList<Pair<Int, String?>>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            out.add((i + 1) to line)
            val delims = heredocDelimiters(line)
            i++
            for (delim in delims) {
                while (i < lines.size && lines[i].trim() != delim) {
                    out.add((i + 1) to null)
                    i++
                }
                if (i < lines.size) {
                    out.add((i + 1) to null)
                    i++
                }
            }
        }
        return out
    }

    fun detect(script: String, fuseMs: Long = 50): Result {
        if (rules.isEmpty()) return Result(emptyList())
        val start = System.currentTimeMillis()
        val hits = ArrayList<Hit>()
        for ((lineNo, maybeText) in shellLayerLines(script)) {
            val text = maybeText ?: continue
            if (text.isEmpty()) continue
            val scan = if (text.length > 4096) text.substring(0, 4096) else text
            for (rule in rules) {
                if (System.currentTimeMillis() - start > fuseMs) {
                    Log.w(TAG, "scan fuse tripped at ${hits.size} hits — fail closed to bash")
                    return Result(hits, scanComplete = false)
                }
                if (rule.regex.matcher(scan).find()) {
                    hits.add(
                        Hit(
                            line = lineNo,
                            ruleName = rule.name,
                            tier = rule.tier,
                            matchedText = scan.trim(),
                            behaviorNote = rule.behaviorNote,
                            fixHint = rule.fixHint,
                        )
                    )
                }
            }
        }
        return Result(hits)
    }
}
