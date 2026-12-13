package com.openminis.app.distribution.contract

/**
 * Board 19 P2: version-identity mirror as a pure comparison, no decision made.
 *
 * `ReleaseIdentityGuard.VERSION_CODE/VERSION_NAME` is emitted as the current
 * release identity but is four codes behind `app/build.gradle.kts`. The final
 * delivery step owns the choice between injecting from BuildConfig and
 * renaming to an explicit `*_AT_BOARD19` snapshot. This object exposes both
 * strategies as pure functions and selects NEITHER.
 *
 * Pure JVM: no Android, no org.json, no I/O.
 */
object VersionIdentitySourceOfTruth {

    const val TAG = "version-identity-source-of-truth"
    const val POLICY_VERSION = "board19-2"
    const val GRADLE_VERSION_CODE = 254
    const val GRADLE_VERSION_NAME = "2.2.23"
    const val DELTA = GRADLE_VERSION_CODE - ReleaseIdentityGuard.VERSION_CODE

    enum class Verdict { MIRROR_MATCH, MIRROR_DRIFT }
    enum class Strategy { INJECT_FROM_BUILDCONFIG, RENAME_TO_AT_BOARD19, UNDECIDED }

    data class Decision(
        val verdict: Verdict,
        val guardCode: Int,
        val gradleCode: Int,
        val delta: Int,
        val nameMatches: Boolean,
        val chosenStrategy: Strategy,
        val reason: String,
    )

    fun compare(
        guardCode: Int = ReleaseIdentityGuard.VERSION_CODE,
        guardName: String = ReleaseIdentityGuard.VERSION_NAME,
        gradleCode: Int = GRADLE_VERSION_CODE,
        gradleName: String = GRADLE_VERSION_NAME,
    ): Decision {
        val match = guardCode == gradleCode && guardName == gradleName
        return Decision(
            if (match) Verdict.MIRROR_MATCH else Verdict.MIRROR_DRIFT,
            guardCode, gradleCode, gradleCode - guardCode,
            guardName == gradleName, Strategy.UNDECIDED,
            if (match) "guard-mirror-equals-gradle" else
                "guard-mirror-is-a-board19-snapshot-not-the-live-build")
    }

    /** Pure projection: what each strategy would emit, without choosing one. */
    fun wouldEmit(strategy: Strategy, gradleCode: Int = GRADLE_VERSION_CODE): Int =
        if (strategy == Strategy.INJECT_FROM_BUILDCONFIG) gradleCode
        else ReleaseIdentityGuard.VERSION_CODE

    fun shipped(): Decision = compare()

    fun line(d: Decision = shipped()): String = buildString(500) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"guard_code\":").append(d.guardCode)
        append(",\"gradle_code\":").append(d.gradleCode)
        append(",\"delta\":").append(d.delta)
        append(",\"name_matches\":").append(d.nameMatches)
        append(",\"chosen_strategy\":\"").append(
            d.chosenStrategy.name.lowercase()).append('"')
        append(",\"reason\":\"").append(d.reason).append('"')
        append(",\"shipped_guard_rewritten\":false")
        append(",\"strategy_owner\":\"final-delivery-step\"")
        append(",\"security_boundary\":false")
        append('}')
    }
}
