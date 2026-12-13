package com.openminis.app.i18n.contract

/**
 * Board 22 P1-1: format-string and CLDR plural-category decisions.
 *
 * The shipped tree has 15 `<plurals>` and 16 `pluralStringResource(`
 * call sites, but no cross-language placeholder-parity check and no
 * `other`-category gate. This is a pure JVM decision layer over injected
 * samples; it does NOT read resources or generate translations.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object FormatStringGuard {

    const val TAG = "format-string-guard"
    const val POLICY_VERSION = "board22-2"
    const val CLDR_CATEGORIES = 6
    const val CORPUS_SIZE = 20

    enum class Verdict { OK, ORDERED_FORMAT_RISK, LONE_PERCENT, MISSING_OTHER, MISMATCH }

    data class Spec(val key: String, val locale: String, val text: String,
        val formatted: Boolean = true)

    /** Positional `%1\$s` and ordered `%s` / `%d`; no values are echoed. */
    fun positional(text: String): Set<Pair<Int, Char>> {
        val out = LinkedHashSet<Pair<Int, Char>>()
        val m = Regex("%(\\d+)\\$([sdif])").findAll(text)
        for (x in m) out.add(x.groupValues[1].toInt() to x.groupValues[2][0])
        return out
    }

    fun ordered(text: String): Int =
        Regex("(?<!\\d\\$)[%]([sdif])").findAll(text.replace(Regex("%\\d+\\$[sdif]"), "")).count()

    fun lonePercent(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            if (text[i] == '%') {
                if (i + 1 >= text.length) return true
                val c = text[i + 1]
                if (c == '%') { i += 2; continue }
                if (c in "sdif") { i += 2; continue }
                if (c.isDigit()) {
                    val j = text.indexOf('$', i)
                    if (j > 0 && j + 1 < text.length && text[j + 1] in "sdif") {
                        i = j + 2; continue
                    }
                }
                return true
            }
            i++
        }
        return false
    }

    data class Decision(val key: String, val locale: String,
        val verdict: Verdict, val reason: String, val positionalCount: Int)

    fun decide(s: Spec, baseline: Set<Pair<Int, Char>> = emptySet()): Decision {
        if (!s.formatted) return Decision(s.key, s.locale, Verdict.OK,
            "formatted_false_exempt", 0)
        val p = positional(s.text)
        val reason = when {
            lonePercent(s.text) -> "LONE_PERCENT"
            ordered(s.text) > 0 -> "ORDERED_FORMAT_RISK"
            baseline.isNotEmpty() && p != baseline -> "TYPE_OR_POSITION_MISMATCH"
            else -> "ok"
        }
        return Decision(s.key, s.locale,
            if (reason == "ok") Verdict.OK else Verdict.valueOf(
                when (reason) {
                    "TYPE_OR_POSITION_MISMATCH" -> "MISMATCH"
                    else -> reason
                }), reason, p.size)
    }

    /** CLDR plural categories; `other` is mandatory for every resource. */
    val CLDR: List<String> = listOf("zero", "one", "two", "few", "many", "other")
    private val REQUIRED_BY_LANG: Map<String, Set<String>> = mapOf(
        "en" to setOf("one", "other"),
        "fa" to setOf("one", "other"),
        "ru" to setOf("one", "few", "many", "other"),
        "ar" to setOf("zero", "one", "two", "few", "many", "other"),
        "zh" to setOf("other"),
    )

    fun pluralVerdict(locale: String, present: Set<String>): Verdict =
        if ("other" !in present || !REQUIRED_BY_LANG.getOrDefault(locale, setOf("other"))
                .all { it in present }) Verdict.MISSING_OTHER else Verdict.OK

    val CORPUS: List<Spec> = listOf(
        Spec("cfgr_ok_en", "en", "Model %1\$s finished in %2\$d ms"),
        Spec("cfgr_ok_zh", "zh", "模型 %1\$s 用时 %2\$d 毫秒"),
        Spec("cfgr_ok_fa", "fa", "%1\$s در %2\$d ms"),
        Spec("cfgr_ordered", "de", "%s finished in %d ms"),
        Spec("cfgr_lone", "fr", "Progress 50% done"),
        Spec("cfgr_mismatch", "es", "Model %1\$d finished in %2\$s ms"),
        Spec("cfgr_unformatted", "ja", "100% literal", formatted = false),
    )

    val MUTATIONS: List<Spec> = listOf(
        Spec("cfgr_bad_type", "en", "Model %1\$d finished in %2\$d ms"),
        Spec("cfgr_bad_order", "en", "%s in %d"),
        Spec("cfgr_bad_percent", "en", "50% done"),
    )

    data class Replay(val cases: Int, val ok: Int, val red: Int,
        val mutationRed: Int, val pluralOk: Int, val pluralRed: Int,
        val clean: Boolean)

    fun replay(): Replay {
        val base = positional(CORPUS.first().text)
        val decisions = CORPUS.map { decide(it, base) } +
            MUTATIONS.map { decide(it, base) }
        val ok = decisions.count { it.verdict == Verdict.OK }
        val red = decisions.size - ok
        val mutationRed = MUTATIONS.count { decide(it, base).verdict != Verdict.OK }
        val plurals = listOf(
            pluralVerdict("en", setOf("one", "other")),
            pluralVerdict("fa", setOf("one", "other")),
            pluralVerdict("ru", setOf("one", "few", "many", "other")),
            pluralVerdict("ar", CLDR.toSet()),
            pluralVerdict("zh", setOf("other")),
            pluralVerdict("en", setOf("one")),
            pluralVerdict("ru", setOf("one", "other")),
        )
        return Replay(decisions.size, ok, red, mutationRed,
            plurals.count { it == Verdict.OK },
            plurals.count { it == Verdict.MISSING_OTHER },
            mutationRed == MUTATIONS.size && red > 0 &&
                plurals.dropLast(2).all { it == Verdict.OK } &&
                plurals.takeLast(2).all { it == Verdict.MISSING_OTHER })
    }

    fun line(): String {
        val r = replay()
        return buildString(700) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"cldr_categories\":").append(CLDR_CATEGORIES)
            append(",\"corpus_cases\":").append(r.cases)
            append(",\"ok\":").append(r.ok)
            append(",\"red\":").append(r.red)
            append(",\"mutation_red\":").append(r.mutationRed)
            append(",\"plural_ok\":").append(r.pluralOk)
            append(",\"plural_missing_other\":").append(r.pluralRed)
            append(",\"clean\":").append(r.clean)
            append(",\"resource_tree_scanned\":false")
            append(",\"model_only\":true")
            append(",\"no_translation_generated\":true")
            append(",\"security_boundary\":false")
            append('}')
        }
    }
}
