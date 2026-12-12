package com.openminis.app.devicecontrol

import com.openminis.app.sandbox.RuntimeEvidenceLedger

/**
 * Three-state capability probe for the device surface.
 *
 * `DeviceCapabilityContract` declares 18 gap facts as `PROVIDED / PARTIAL /
 * ABSENT`, but they are **declared** strings: there is no `evidence_class` /
 * `runtime_class` split, no `null + NO_DEVICE` for unmeasured fields, and no
 * statement of what is physically unreachable on Android 13 without root.
 * Board 05 established the orthogonal `EvidenceClass × RuntimeClass`
 * vocabulary; board 07 must reuse it, not invent a fourth one.
 *
 * The API 33 matrix below is deliberately explicit about one trap:
 * `GLOBAL_ACTION_TAKE_SCREENSHOT` is API 34+, so on the Android 13 baseline a
 * screenshot must go through `AccessibilityService.takeScreenshot` (API 30+).
 * The shipped code already does this; the matrix records the fact instead of
 * quietly implying the global action exists.
 *
 * Pure JVM, no Android, no org.json.
 */
object DeviceCapabilityProbe {

    const val TAG = "device-capability-probe"
    const val POLICY_VERSION = "board07-2"
    const val API_BASELINE = 33
    const val NO_DEVICE = RuntimeEvidenceLedger.NO_DEVICE

    enum class State { AVAILABLE, DEGRADED, ABSENT }

    data class Fact(
        val key: String,
        val state: State,
        val evidenceClass: RuntimeEvidenceLedger.EvidenceClass,
        val runtimeClass: RuntimeEvidenceLedger.RuntimeClass?,
        val value: String?,
        val reason: String?,
        val defaultEnabled: Boolean,
    ) {
        val missing: Boolean get() = value == null
    }

    /** API 33 global actions, verified against the platform reference tier. */
    val API33_GLOBAL_ACTIONS: List<Pair<String, Int>> = listOf(
        "GLOBAL_ACTION_BACK" to 16,
        "GLOBAL_ACTION_HOME" to 16,
        "GLOBAL_ACTION_RECENTS" to 16,
        "GLOBAL_ACTION_NOTIFICATIONS" to 16,
        "GLOBAL_ACTION_QUICK_SETTINGS" to 17,
        "GLOBAL_ACTION_LOCK_SCREEN" to 28,
        "GLOBAL_ACTION_POWER_DIALOG" to 30,
        "GLOBAL_ACTION_ACCESSIBILITY_SHORTCUT" to 30,
    )

    /** Not on the default capability surface; no stub schema is kept. */
    val NOT_SUITABLE: List<Pair<String, String>> = listOf(
        "UIAUTOMATOR2_APPIUM_MAESTRO" to "needs adb instrumentation and a host computer",
        "INJECT_EVENTS" to "needs platform signature, not available to an installed app",
        "SENDEVENT_DEV_INPUT" to "needs root or shell uid",
        "SHIZUKU_WIRELESS_ADB" to "needs user pairing, lost on reboot, OEM variance",
        "REMOTE_VLM_GROUNDING" to "network dependency and UI content leaving the device",
        "DEFAULT_ACCESSIBILITY_AUTOGRANT" to "requires explicit user consent and a Play declaration",
        "GLOBAL_ACTION_TAKE_SCREENSHOT" to "API 34+; on API 33 use takeScreenshot (API 30+) instead",
    )

    /** Host-layer capabilities that need a real device before they can be MEASURED. */
    private val DEVICE_MEASURED_KEYS = listOf(
        "a11y_service_enabled", "window_content_retrievable", "webview_semantics_tree",
        "compose_semantics_tree", "flutter_semantics_tree", "oem_reboot_survival",
        "battery_optimisation_whitelist", "split_screen_bounds", "foldable_coordinates",
        "flag_secure_refusal", "gesture_cancel_rate", "long_task_anr",
    )

    fun facts(): List<Fact> {
        val out = ArrayList<Fact>()
        for ((name, api) in API33_GLOBAL_ACTIONS) {
            out.add(
                Fact(
                    key = name.lowercase(),
                    state = State.AVAILABLE,
                    evidenceClass = RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                    runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
                    value = "api<=33",
                    reason = null,
                    defaultEnabled = true,
                ),
            )
        }
        for ((name, reason) in NOT_SUITABLE) {
            out.add(
                Fact(
                    key = name.lowercase(),
                    state = State.ABSENT,
                    evidenceClass = RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                    runtimeClass = null,
                    value = null,
                    reason = reason,
                    defaultEnabled = false,
                ),
            )
        }
        // AccessibilityService gesture + screenshot are real on API 33, but
        // only a device can turn DECLARED into MEASURED.
        out.add(
            Fact(
                key = "dispatch_gesture_api24",
                state = State.AVAILABLE,
                evidenceClass = RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
                value = "declared",
                reason = null,
                defaultEnabled = true,
            ),
        )
        out.add(
            Fact(
                key = "take_screenshot_api30",
                state = State.DEGRADED,
                evidenceClass = RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                runtimeClass = RuntimeEvidenceLedger.RuntimeClass.JVM,
                value = "declared",
                reason = "FLAG_SECURE surfaces cannot be captured",
                defaultEnabled = true,
            ),
        )
        for (key in DEVICE_MEASURED_KEYS) {
            out.add(
                Fact(
                    key = key,
                    state = State.ABSENT,
                    evidenceClass = RuntimeEvidenceLedger.EvidenceClass.DECLARED,
                    runtimeClass = null,
                    value = null,
                    reason = NO_DEVICE,
                    defaultEnabled = false,
                ),
            )
        }
        // A fingerprint alone does not make any fact MEASURED: only a
        // DEVICE-class NDJSON with that fingerprint does. `line()` reports
        // whether one was supplied; it never upgrades an evidence class.
        return out
    }

    fun invariants(facts: List<Fact>): List<String> = buildList {
        for ((i, f) in facts.withIndex()) {
            if (f.state == State.ABSENT &&
                f.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED
            ) add("ABSENT_MARKED_MEASURED:$i:${f.key}")
            if (f.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED &&
                f.runtimeClass != RuntimeEvidenceLedger.RuntimeClass.DEVICE
            ) add("MEASURED_WITHOUT_DEVICE_CLASS:$i:${f.key}")
            if (f.runtimeClass == RuntimeEvidenceLedger.RuntimeClass.DEVICE &&
                f.value.isNullOrBlank()
            ) add("DEVICE_WITHOUT_FINGERPRINT:$i:${f.key}")
            if (f.value == "-1") add("MINUS_ONE_SENTINEL:$i:${f.key}")
            if (f.value == null && f.reason != NO_DEVICE &&
                NOT_SUITABLE.none { it.second == f.reason }
            ) add("NULL_WITHOUT_REASON:$i:${f.key}")
            if (f.state == State.ABSENT && f.defaultEnabled) {
                add("ABSENT_BUT_DEFAULT_ENABLED:$i:${f.key}")
            }
        }
    }

    fun counts(facts: List<Fact> = facts()): Triple<Int, Int, Int> = Triple(
        facts.count { it.state == State.AVAILABLE },
        facts.count { it.state == State.DEGRADED },
        facts.count { it.state == State.ABSENT },
    )

    fun line(deviceFingerprint: String? = null): String {
        val f = facts()
        val (available, degraded, absent) = counts(f)
        val v = invariants(f)
        return buildString(480) {
            append("{\"event\":\"").append(TAG).append('"')
            append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
            append(",\"api_baseline\":").append(API_BASELINE)
            append(",\"facts\":").append(f.size)
            append(",\"available\":").append(available)
            append(",\"degraded\":").append(degraded)
            append(",\"absent\":").append(absent)
            append(",\"not_suitable\":").append(NOT_SUITABLE.size)
            append(",\"null_no_device\":").append(f.count { it.reason == NO_DEVICE && it.value == null })
            append(",\"measured\":").append(
                f.count { it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED },
            )
            append(",\"invariant_violations\":").append(v.size)
            append(",\"device_fingerprint_present\":").append(!deviceFingerprint.isNullOrBlank())
            append(",\"simulated_evidence\":true")
            append(",\"evidence_note\":\"declared-static-matrix-jvm-only-no-device-measurement\"")
            append('}')
        }
    }
}
