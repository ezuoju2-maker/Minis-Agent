package com.openminis.app.devicecontrol

/**
 * Task completion is decided by the device layer, not by the model announcing
 * "done". A terminal condition is data, so it can be replayed and asserted.
 */
object GoalVerifier {
    enum class Kind { TEXT_CONTAINS, NODE_PRESENT, NODE_ABSENT, PACKAGE, ACTIVITY, CHECKED, MAX_STEPS }
    enum class Terminal { DONE, CONTINUE, FAILED }

    data class Expectation(val kind: Kind, val value: String)
    data class Result(val terminal: Terminal, val reason: String, val matched: Int, val required: Int) {
        val done: Boolean get() = terminal == Terminal.DONE
        val failed: Boolean get() = terminal == Terminal.FAILED
    }

    fun parse(spec: String): List<Expectation> {
        if (spec.isBlank()) return emptyList()
        val out = ArrayList<Expectation>()
        for (part in spec.split("|")) {
            val p = part.trim()
            val eq = p.indexOf('=')
            if (eq <= 0) continue
            val k = p.substring(0, eq).trim().lowercase()
            val v = p.substring(eq + 1).trim()
            val e: Expectation? = when (k) {
                "text", "text_contains", "expecttext" -> Expectation(Kind.TEXT_CONTAINS, v)
                "node", "expectnode" -> Expectation(Kind.NODE_PRESENT, v)
                "absent", "expectabsent" -> Expectation(Kind.NODE_ABSENT, v)
                "pkg", "package", "expectpackage" -> Expectation(Kind.PACKAGE, v)
                "activity", "act" -> Expectation(Kind.ACTIVITY, v)
                "checked", "expectchecked" -> Expectation(Kind.CHECKED, v)
                "maxsteps", "max_steps" -> Expectation(Kind.MAX_STEPS, v)
                else -> null
            }
            if (e != null) out.add(e)
        }
        return out
    }

    fun verify(
        expectations: List<Expectation>,
        observedText: String,
        observedKeys: Set<String>,
        checkedKeys: Set<String>,
        pkg: String,
        activity: String,
        steps: Int,
    ): Result {
        if (expectations.isEmpty()) return Result(Terminal.CONTINUE, "no terminal condition", 0, 0)
        var matched = 0
        for (e in expectations) {
            val ok = when (e.kind) {
                Kind.TEXT_CONTAINS -> observedText.contains(e.value)
                Kind.NODE_PRESENT -> observedKeys.contains(e.value)
                Kind.NODE_ABSENT -> !observedKeys.contains(e.value)
                Kind.PACKAGE -> pkg == e.value
                Kind.ACTIVITY -> activity == e.value || (e.value.startsWith(".") && activity.endsWith(e.value))
                Kind.CHECKED -> checkedKeys.contains(e.value)
                Kind.MAX_STEPS -> steps <= (e.value.toIntOrNull() ?: Int.MAX_VALUE)
            }
            if (ok) {
                matched++
            } else if (e.kind == Kind.MAX_STEPS) {
                return Result(Terminal.FAILED, "step limit exceeded", matched, expectations.size)
            }
        }
        return if (matched == expectations.size) {
            Result(Terminal.DONE, "all terminal conditions met", matched, expectations.size)
        } else {
            Result(Terminal.CONTINUE, "${expectations.size - matched} condition(s) unmet", matched, expectations.size)
        }
    }
}
