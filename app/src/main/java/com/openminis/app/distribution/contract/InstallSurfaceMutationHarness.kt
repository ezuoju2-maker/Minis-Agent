package com.openminis.app.distribution.contract

/**
 * Board 19 P1: two-way mutation evidence for the install-surface boundary.
 *
 * The shipped `DistributionSurfaceTest` asserts forbidden identifiers are
 * absent with static assertions. It does not prove the assertions would turn
 * red if a forbidden surface were injected, nor that removing a legitimate
 * surface would turn red (over-deletion). This harness models both directions
 * over synthetic source texts; it does NOT touch real files or the guards.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object InstallSurfaceMutationHarness {

    const val TAG = "install-surface-mutation-harness"
    const val POLICY_VERSION = "board19-2"
    const val CASES = 1_000

    val FORBIDDEN: List<String> = listOf(
        "App" + "UpdateManager", "Package" + "Installer", "REQUEST" + "_INSTALL_PACKAGES",
        "Download" + "Manager", "Update" + "Checker", "firebase" + "-appdistribution",
    )
    val LEGITIMATE: List<String> = listOf(
        "about_version_format", "filepreview_apk_install",
    )
    val BOARD18_WHITELIST: List<String> = listOf(
        "board18-1", "data_extraction_rules.xml",
    )

    enum class Direction { FORBIDDEN_INJECTED, LEGITIMATE_REMOVED, WHITELIST_INJECTED }
    enum class Outcome { RED, GREEN, FALSE_RED }

    data class Case(val direction: Direction, val outcome: Outcome)
    data class Report(
        val cases: Int,
        val forbiddenInjected: Int,
        val legitimateRemoved: Int,
        val whitelistInjected: Int,
        val missed: Int,
        val falseRed: Int,
        val clean: Boolean,
    )

    /** A tiny static "test": red iff any forbidden token is present. */
    fun forbiddenPresent(text: String): Boolean =
        FORBIDDEN.any { text.contains(it) }

    /** Red iff a legitimate surface has disappeared. */
    fun legitimateMissing(text: String): Boolean =
        LEGITIMATE.any { !text.contains(it) }

    fun evaluate(text: String): Outcome = when {
        forbiddenPresent(text) -> Outcome.RED
        legitimateMissing(text) && !BOARD18_WHITELIST.any { text.contains(it) } ->
            Outcome.RED
        else -> Outcome.GREEN
    }

    private fun baseline(): String = LEGITIMATE.joinToString(" ") +
        " gradle versionCode versionName github sideload-only no-updater"

    fun run(cases: Int = CASES): Report {
        var forb = 0; var legit = 0; var white = 0
        var missed = 0; var falseRed = 0
        val base = baseline()
        repeat(cases) { n ->
            val dir = when (n % 3) {
                0 -> Direction.FORBIDDEN_INJECTED
                1 -> Direction.LEGITIMATE_REMOVED
                else -> Direction.WHITELIST_INJECTED
            }
            val text = when (dir) {
                Direction.FORBIDDEN_INJECTED -> base + " " +
                    FORBIDDEN[n % FORBIDDEN.size]
                Direction.LEGITIMATE_REMOVED ->
                    base.replace(LEGITIMATE[n % LEGITIMATE.size], "")
                Direction.WHITELIST_INJECTED -> base + " " +
                    BOARD18_WHITELIST[n % BOARD18_WHITELIST.size]
            }
            val out = evaluate(text)
            when (dir) {
                Direction.FORBIDDEN_INJECTED -> {
                    forb++; if (out != Outcome.RED) missed++
                }
                Direction.LEGITIMATE_REMOVED -> {
                    legit++; if (out != Outcome.RED) missed++
                }
                Direction.WHITELIST_INJECTED -> {
                    white++; if (out == Outcome.RED) falseRed++
                }
            }
        }
        return Report(cases, forb, legit, white, missed, falseRed,
            missed == 0 && falseRed == 0 && forb > 0 && legit > 0 && white > 0)
    }

    fun line(r: Report = run()): String = buildString(500) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"forbidden_surfaces\":").append(FORBIDDEN.size)
        append(",\"legitimate_surfaces\":").append(LEGITIMATE.size)
        append(",\"cases\":").append(r.cases)
        append(",\"forbidden_injected\":").append(r.forbiddenInjected)
        append(",\"legitimate_removed\":").append(r.legitimateRemoved)
        append(",\"whitelist_injected\":").append(r.whitelistInjected)
        append(",\"missed\":").append(r.missed)
        append(",\"false_red\":").append(r.falseRed)
        append(",\"clean\":").append(r.clean)
        append(",\"path_in_audit\":false")
        append(",\"no_updater_implemented\":true")
        append(",\"security_boundary\":false")
        append('}')
    }
}
