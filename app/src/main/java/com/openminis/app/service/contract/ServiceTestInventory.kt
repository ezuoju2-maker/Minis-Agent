package com.openminis.app.service.contract

/**
 * Board 17 P0-1 evidence: an offline, recomputable test inventory.
 *
 * `ForegroundServiceSurfaceContract.EXISTING_SERVICE_TESTS = 342` cannot be
 * reproduced from `app/src/test`; the shipped `ForegroundServiceSurfaceWiringTest`
 * pins the literal, so following boards 9-16 we RECORD the drift instead of
 * rewriting the shipped contract (board17-1). `shipped_contract_rewritten=false`.
 *
 * Pure JVM: no Android, no org.json, no filesystem access.
 */
object ServiceTestInventory {

    const val TAG = "service-test-inventory"
    const val POLICY_VERSION = "board17-2"
    const val SHIPPED_CONSTANT = 342
    const val CONTRACT_TESTS = 101
    const val SERVICE_ONLY_FILES = 26
    const val SERVICE_ONLY_TESTS = 290
    const val SERVICE_NOTIFICATION_FILES = 29
    const val SERVICE_NOTIFICATION_TESTS = 308
    const val WITH_USERASK_CONFIG_TESTS = 337
    const val FULL_SUITE_TESTS = 10_588
    const val ADOPTED_SCOPE_TESTS = SERVICE_NOTIFICATION_TESTS
    const val DRIFT_DELTA = SHIPPED_CONSTANT - ADOPTED_SCOPE_TESTS

    /** Offline manifest: directory -> (file count, @Test count). */
    val MANIFEST: List<Entry> = listOf(
        Entry("service/contract", 3, CONTRACT_TESTS),
        Entry("service", 26, SERVICE_ONLY_TESTS),
        Entry("notification", 3, 18),
        Entry("userask", 3, 24),
        Entry("config", 2, 5),
    )

    data class Entry(val directory: String, val files: Int, val tests: Int)

    enum class Verdict { MATCH, DRIFT, UNVERIFIABLE }

    data class Result(
        val verdict: Verdict,
        val declared: Int,
        val counted: Int,
        val delta: Int,
        val reason: String,
    ) {
        val drift: Boolean get() = verdict == Verdict.DRIFT
    }

    fun verify(declaredConstant: Int, counted: Int, manifestComplete: Boolean = true): Result =
        when {
            !manifestComplete || counted < 0 -> Result(Verdict.UNVERIFIABLE,
                declaredConstant, counted, 0, "manifest-incomplete-or-bad-count")
            declaredConstant == counted -> Result(Verdict.MATCH,
                declaredConstant, counted, 0, "declared-equals-counted")
            else -> Result(Verdict.DRIFT, declaredConstant, counted,
                declaredConstant - counted, "audit-constant-not-reproducible")
        }

    /** The scope chosen for a future calibration: service + notification. */
    fun expectedServiceTests(): Int = ADOPTED_SCOPE_TESTS

    fun shippedDrift(): Result = verify(SHIPPED_CONSTANT, expectedServiceTests())

    fun manifestTotal(): Int = MANIFEST.filter {
        it.directory == "service" || it.directory == "notification"
    }.sumOf { it.tests }

    fun line(r: Result = shippedDrift()): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(r.verdict.name.lowercase()).append('"')
        append(",\"shipped_constant\":").append(SHIPPED_CONSTANT)
        append(",\"adopted_scope_tests\":").append(ADOPTED_SCOPE_TESTS)
        append(",\"delta\":").append(r.delta)
        append(",\"service_only_tests\":").append(SERVICE_ONLY_TESTS)
        append(",\"with_userask_config_tests\":").append(WITH_USERASK_CONFIG_TESTS)
        append(",\"contract_tests\":").append(CONTRACT_TESTS)
        append(",\"full_suite_tests\":").append(FULL_SUITE_TESTS)
        append(",\"shipped_contract_rewritten\":false")
        append(",\"installed_in_build\":false")
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(360) {
        val r = shippedDrift()
        append("{\"event\":\"").append(TAG).append("-audit\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"manifest_entries\":").append(MANIFEST.size)
        append(",\"manifest_service_notification_total\":").append(manifestTotal())
        append(",\"shipped_constant\":").append(SHIPPED_CONSTANT)
        append(",\"adopted_scope_tests\":").append(ADOPTED_SCOPE_TESTS)
        append(",\"delta\":").append(r.delta)
        append(",\"verdict\":\"").append(r.verdict.name.lowercase()).append('"')
        append(",\"shipped_contract_rewritten\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
