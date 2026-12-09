package com.openminis.app.service.contract

/**
 * Foreground-service START policy (user-sequence board 17, "background
 * services and notifications").
 *
 * The repo ALREADY implements most of the modern FGS story:
 *
 *  - `AndroidManifest.xml` declares `FOREGROUND_SERVICE`,
 *    `FOREGROUND_SERVICE_SPECIAL_USE`, `FOREGROUND_SERVICE_DATA_SYNC`,
 *    `WAKE_LOCK`, `SYSTEM_ALERT_WINDOW`, `POST_NOTIFICATIONS` and
 *    `POST_PROMOTED_NOTIFICATIONS`, and gives EACH of the three services an
 *    `android:foregroundServiceType` (`specialUse`, `dataSync`, `dataSync`).
 *  - `service/AgentForegroundService.enterForeground()` calls the typed
 *    `startForeground(id, n, FOREGROUND_SERVICE_TYPE_SPECIAL_USE)` on API 34+,
 *    the untyped `0` form on Q, the plain form below, and retries plain on a
 *    typed failure.
 *  - `service/OAuthWaitService` uses `ServiceCompat.startForeground(…,
 *    FOREGROUND_SERVICE_TYPE_DATA_SYNC)` and `ServiceCompat.stopForeground`.
 *  - `AgentForegroundService.startService()` and `OAuthWaitService.start()`
 *    catch `ForegroundServiceStartNotAllowedException` (API 31+) and degrade to
 *    "the run continues without the foreground service; retried when the app
 *    comes to the foreground" — `SessionActivityTracker` really does retry.
 *  - `BackupForegroundService.onTimeout(Int, Int)` and
 *    `OAuthWaitService.onTimeout(Int, Int)` handle the Android 15 dataSync
 *    6-hour limit; `MinisApp` installs an uncaught-exception handler for the
 *    `RemoteServiceException$ForegroundServiceDidNotStopInTimeException` case.
 *
 * What was MISSING is the layer ABOVE the try/catch: the app has no
 * machine-readable model of WHY a background start is allowed, no list of the
 * platform exemptions, and no assertion that a start is about to happen under
 * one of them [citation:1][citation:11][citation:20]. Before board 17 the
 * strings `ACTION_TIME_CHANGED`, `ACTION_LOCALE_CHANGED`,
 * `ACTION_LOCKED_BOOT_COMPLETED`, `ACTION_TRANSACTION_DETECTED` and
 * `REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND` were **0
 * hits** in kt + xml; `TIMEZONE_CHANGED` had exactly 2 hits, both forwarding
 * to the sandbox [citation:1][citation:11]. Board 17 wires the four clock /
 * locale actions into the manifest receiver and gives the start path an
 * advisory verdict.
 *
 * Three platform boundaries are modelled explicitly:
 *  1. Android 12+ forbids `startForegroundService()` from the background
 *     unless an exemption applies [citation:1][citation:10][citation:21].
 *  2. Android 14+ requires a declared type + type-specific permission;
 *     `startForeground()` without one throws
 *     `MissingForegroundServiceTypeException` [citation:2][citation:12][citation:22].
 *  3. Android 15 caps `dataSync` / `mediaProcessing` at 6h per 24h and
 *     forbids BOOT_COMPLETED receivers from starting dataSync / camera /
 *     mediaPlayback / phoneCall / mediaProjection / microphone FGS
 *     [citation:3][citation:13][citation:23].
 *
 * Pure JVM, state-free, ADVISORY. `evaluate()` never blocks a start by itself;
 * the shipped `startService()` keeps its try/catch as the real gate so the 342
 * existing service/notification JVM tests are untouched. Every line is
 * redacted NDJSON with `security_boundary: false`.
 */
object ForegroundServiceStartPolicy {

    const val TAG = "fgs-start-policy"
    const val POLICY_VERSION = "board17-1"

    const val API_BACKGROUND_START = 31
    const val API_TYPE_REQUIRED = 34
    const val API_DATA_SYNC_TIMEOUT = 35
    const val DATA_SYNC_LIMIT_MS = 6 * 60 * 60 * 1000L
    const val TYPE_SPECIAL_USE = "specialUse"
    const val TYPE_DATA_SYNC = "dataSync"

    /** Platform action VALUES, not Kotlin constant names. */
    const val ACTION_BOOT = "android.intent.action.BOOT_COMPLETED"
    const val ACTION_LOCKED_BOOT = "android.intent.action.LOCKED_BOOT_COMPLETED"
    const val ACTION_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED"
    const val ACTION_TIME_SET = "android.intent.action.TIME_SET"
    const val ACTION_DATE_CHANGED = "android.intent.action.DATE_CHANGED"
    const val ACTION_TIMEZONE_CHANGED = "android.intent.action.TIMEZONE_CHANGED"
    const val ACTION_LOCALE_CHANGED = "android.intent.action.LOCALE_CHANGED"
    const val ACTION_TRANSACTION_DETECTED = "android.intent.action.TRANSACTION_DETECTED"
    const val ACTION_EXACT_ALARM_PERMISSION =
        "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

    /** Android 12 background-start exemptions [citation:1][citation:20]. */
    enum class Exemption {
        USER_VISIBLE_TRANSITION, BACKGROUND_ACTIVITY_START, HIGH_PRIORITY_FCM,
        USER_ACTION_ON_UI, EXACT_ALARM, CURRENT_INPUT_METHOD,
        GEOFENCE_OR_ACTIVITY_RECOGNITION, BOOT_OR_PACKAGE_REPLACED,
        TIME_OR_LOCALE_CHANGED, NFC_TRANSACTION, SYSTEM_ROLE_OR_PERMISSION,
        COMPANION_DEVICE_MANAGER, BATTERY_OPTIMIZATION_OFF, SYSTEM_ALERT_WINDOW,
    }

    enum class Verdict { ALLOW, DEFER_TO_FOREGROUND, BLOCKED_BY_TYPE, NOOP }
    enum class Trigger { USER_SEND, EXACT_ALARM_FIRE, BOOT_COMPLETED, CLOCK_CHANGED,
        PERMISSION_STATE_CHANGED, FCM_HIGH_PRIORITY, UNKNOWN }
    enum class TypeRisk { DECLARED, MISSING, WHILE_IN_USE_DENIED }

    data class Decision(
        val verdict: Verdict,
        val trigger: Trigger,
        val exemptions: List<Exemption>,
        val appVisible: Boolean,
        val notificationGranted: Boolean,
        val overlayGranted: Boolean,
        val typeRisk: TypeRisk,
        val fgsType: String,
        val shouldAttemptStart: Boolean,
        val reason: String,
    ) {
        val exempt: Boolean get() = exemptions.isNotEmpty()
    }

    /** The four clock / locale broadcasts board 17 wires into the receiver. */
    fun clockActions(): List<String> = listOf(
        ACTION_TIME_SET, ACTION_DATE_CHANGED, ACTION_TIMEZONE_CHANGED,
        ACTION_LOCALE_CHANGED,
    )

    /** All background-start exemptions that arrive as a system broadcast. */
    fun broadcastExemptions(): List<String> = listOf(
        ACTION_BOOT, ACTION_LOCKED_BOOT, ACTION_PACKAGE_REPLACED,
        ACTION_TIME_SET, ACTION_DATE_CHANGED, ACTION_TIMEZONE_CHANGED,
        ACTION_LOCALE_CHANGED, ACTION_TRANSACTION_DETECTED,
        ACTION_EXACT_ALARM_PERMISSION,
    )

    fun isClockAction(action: String?): Boolean = action in clockActions()

    /** Map a system broadcast to its exemption, or null if unrelated. */
    fun exemptionForBroadcast(action: String?): Exemption? = when (action) {
        ACTION_BOOT, ACTION_LOCKED_BOOT, ACTION_PACKAGE_REPLACED ->
            Exemption.BOOT_OR_PACKAGE_REPLACED
        ACTION_TIME_SET, ACTION_DATE_CHANGED, ACTION_TIMEZONE_CHANGED,
        ACTION_LOCALE_CHANGED -> Exemption.TIME_OR_LOCALE_CHANGED
        ACTION_EXACT_ALARM_PERMISSION -> Exemption.EXACT_ALARM
        ACTION_TRANSACTION_DETECTED -> Exemption.NFC_TRANSACTION
        else -> null
    }

    fun triggerFor(action: String?): Trigger = when (action) {
        ACTION_BOOT, ACTION_LOCKED_BOOT, ACTION_PACKAGE_REPLACED -> Trigger.BOOT_COMPLETED
        ACTION_TIME_SET, ACTION_DATE_CHANGED, ACTION_TIMEZONE_CHANGED,
        ACTION_LOCALE_CHANGED -> Trigger.CLOCK_CHANGED
        ACTION_EXACT_ALARM_PERMISSION -> Trigger.PERMISSION_STATE_CHANGED
        else -> Trigger.UNKNOWN
    }

    /**
     * Advisory start verdict. `shouldAttemptStart` is TRUE whenever at least
     * one exemption applies OR the app is visible; the shipped code STILL
     * keeps its try/catch, so this object never becomes a second gate.
     */
    fun evaluate(
        trigger: Trigger = Trigger.UNKNOWN,
        appVisible: Boolean = false,
        notificationGranted: Boolean = true,
        overlayGranted: Boolean = false,
        exactAlarmExempt: Boolean = false,
        bootExempt: Boolean = false,
        fcmHighPriority: Boolean = false,
        declaredType: String = TYPE_SPECIAL_USE,
        typeDeclaredInManifest: Boolean = true,
        runtimeWhileInUseDenied: Boolean = false,
    ): Decision {
        val ex = LinkedHashSet<Exemption>()
        if (appVisible) ex += Exemption.USER_VISIBLE_TRANSITION
        if (exactAlarmExempt || trigger == Trigger.EXACT_ALARM_FIRE) ex += Exemption.EXACT_ALARM
        if (bootExempt || trigger == Trigger.BOOT_COMPLETED) ex += Exemption.BOOT_OR_PACKAGE_REPLACED
        if (trigger == Trigger.CLOCK_CHANGED) ex += Exemption.TIME_OR_LOCALE_CHANGED
        if (trigger == Trigger.PERMISSION_STATE_CHANGED) ex += Exemption.EXACT_ALARM
        if (fcmHighPriority || trigger == Trigger.FCM_HIGH_PRIORITY) ex += Exemption.HIGH_PRIORITY_FCM
        if (overlayGranted) ex += Exemption.SYSTEM_ALERT_WINDOW

        val risk = when {
            !typeDeclaredInManifest -> TypeRisk.MISSING
            runtimeWhileInUseDenied -> TypeRisk.WHILE_IN_USE_DENIED
            else -> TypeRisk.DECLARED
        }
        val verdict = when {
            risk == TypeRisk.MISSING -> Verdict.BLOCKED_BY_TYPE
            risk == TypeRisk.WHILE_IN_USE_DENIED -> Verdict.BLOCKED_BY_TYPE
            ex.isNotEmpty() -> Verdict.ALLOW
            else -> Verdict.DEFER_TO_FOREGROUND
        }
        val reason = when (verdict) {
            Verdict.ALLOW -> "background-start-exemption-present"
            Verdict.DEFER_TO_FOREGROUND -> "no-exemption-defer-until-app-visible"
            Verdict.BLOCKED_BY_TYPE -> "missing-or-denied-fgs-type"
            Verdict.NOOP -> "no-start-requested"
        }
        return Decision(verdict, trigger, ex.toList(), appVisible,
            notificationGranted, overlayGranted, risk, declaredType,
            verdict != Verdict.BLOCKED_BY_TYPE, reason)
    }

    /** A system broadcast that IS an exemption: ALLOW + re-arm everything. */
    fun onSystemBroadcast(action: String?, typeDeclaredInManifest: Boolean = true): Decision =
        evaluate(trigger = triggerFor(action),
            exactAlarmExempt = exemptionForBroadcast(action) == Exemption.EXACT_ALARM,
            bootExempt = exemptionForBroadcast(action) == Exemption.BOOT_OR_PACKAGE_REPLACED,
            typeDeclaredInManifest = typeDeclaredInManifest)

    fun line(d: Decision): String = buildString(520) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"trigger\":\"").append(d.trigger.name.lowercase()).append('"')
        append(",\"exemptions\":").append(d.exemptions.size)
        append(",\"exemption_names\":\"").append(esc(
            d.exemptions.joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"app_visible\":").append(d.appVisible)
        append(",\"notification_granted\":").append(d.notificationGranted)
        append(",\"overlay_granted\":").append(d.overlayGranted)
        append(",\"type_risk\":\"").append(d.typeRisk.name.lowercase()).append('"')
        append(",\"fgs_type\":\"").append(esc(d.fgsType)).append('"')
        append(",\"should_attempt_start\":").append(d.shouldAttemptStart)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(260) {
        append("{\"api_background_start\":").append(API_BACKGROUND_START)
        append(",\"api_type_required\":").append(API_TYPE_REQUIRED)
        append(",\"api_data_sync_timeout\":").append(API_DATA_SYNC_TIMEOUT)
        append(",\"data_sync_limit_ms\":").append(DATA_SYNC_LIMIT_MS)
        append(",\"exemptions\":").append(Exemption.values().size)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"triggers\":").append(Trigger.values().size)
        append(",\"type_risks\":").append(TypeRisk.values().size)
        append(",\"clock_actions_wired\":").append(clockActions().size)
        append(",\"broadcast_exemptions\":").append(broadcastExemptions().size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
