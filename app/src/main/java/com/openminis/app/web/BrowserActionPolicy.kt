package com.openminis.app.web

import com.openminis.app.browser.BrowserAction

/**
 * The deterministic action gate for `browser_use`.
 *
 * Browser-agent security literature is unusually direct about this: safety
 * must be enforced by the execution layer, not by LLM judgement. Prompt-based
 * defences fail at some rate, and a 1% failure rate is unacceptable when the
 * agent holds the user's authenticated sessions. arXiv:2511.19477 recommends
 * exactly three programmatic controls — domain allowlisting, action
 * restriction, and specialisation — and shows the check running on the target
 * element's properties *before* the action executes, where an injected page
 * cannot override it.
 *
 * `BrowserActionGuard` already owns timeouts and wedge detection. This object
 * owns the other half: which action may run, under what provenance. It is a
 * pure function of its arguments — no model call, no classifier, no approval
 * mode. "Allow everything for this session" was a decision about prompts, not
 * about whether page content may authorise a side effect.
 *
 * The full action table is explicit on purpose: a new `BrowserAction` that is
 * not classified is FAIL-CLOSED to `CREDENTIAL`, and `unmapped()` is asserted
 * in CI so a new capability cannot quietly acquire a free pass. Today that is
 * 30 actions, asserted by `BrowserActionPolicyTest`.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object BrowserActionPolicy {

    const val TAG = "browser-action"
    const val POLICY_VERSION = "board06-1"

    enum class Class { READ, NAVIGATE, SIDE_EFFECT, CREDENTIAL }

    enum class Action { ALLOW, CONFIRM, DENY }

    data class Verdict(
        val action: Action,
        val rule: String,
        val cls: Class,
        val tainted: Boolean,
        val handoffRequired: Boolean,
        val userConfirmed: Boolean,
        val reason: String = "",
    ) {
        val allowed: Boolean get() = action == Action.ALLOW
        val needsConfirmation: Boolean get() = action == Action.CONFIRM
    }

    /** Explicit capability map. Being exhaustive here is the point. */
    val CLASS_OF: Map<BrowserAction, Class> = mapOf(
        BrowserAction.NAVIGATE to Class.NAVIGATE,
        BrowserAction.BACK to Class.NAVIGATE,
        BrowserAction.FORWARD to Class.NAVIGATE,
        BrowserAction.RELOAD to Class.NAVIGATE,
        BrowserAction.SCREENSHOT to Class.READ,
        BrowserAction.CLICK to Class.SIDE_EFFECT,
        BrowserAction.CLICK_TEXT to Class.SIDE_EFFECT,
        BrowserAction.PRESS to Class.SIDE_EFFECT,
        BrowserAction.SELECT_OPTION to Class.SIDE_EFFECT,
        BrowserAction.WAIT_FOR_IDLE to Class.READ,
        BrowserAction.TYPE to Class.SIDE_EFFECT,
        BrowserAction.GET_TEXT to Class.READ,
        BrowserAction.SCROLL to Class.READ,
        BrowserAction.GET_PAGE_INFO to Class.READ,
        BrowserAction.EXECUTE_JS to Class.CREDENTIAL,
        BrowserAction.FIND_ELEMENTS to Class.READ,
        BrowserAction.HOVER to Class.READ,
        BrowserAction.GET_READABLE to Class.READ,
        BrowserAction.SET_USER_AGENT to Class.SIDE_EFFECT,
        BrowserAction.SET_VIEWPORT to Class.SIDE_EFFECT,
        BrowserAction.GET_BACKBONE to Class.READ,
        BrowserAction.FETCH to Class.CREDENTIAL,
        BrowserAction.NEW_TAB to Class.SIDE_EFFECT,
        BrowserAction.CLOSE_TAB to Class.SIDE_EFFECT,
        BrowserAction.LIST_TABS to Class.READ,
        BrowserAction.GET_COOKIES to Class.CREDENTIAL,
        BrowserAction.SET_COOKIES to Class.CREDENTIAL,
        BrowserAction.SCROLL_AND_COLLECT to Class.READ,
        BrowserAction.WAIT_FOR_DOM_STABLE to Class.READ,
        BrowserAction.PAGE_PROBE to Class.READ,
    )

    /** Sensitive element text / selector: a click here is irreversible. */
    val SENSITIVE_MARKERS = listOf(
        "password", "passwd", "credential", "secret", "token", "refund",
        "delete", "transfer", "withdraw", "payment", "checkout", "confirm",
        "2fa", "otp", "private key", "seed phrase",
        "密码", "删除", "转账", "支付", "退款", "确认", "验证码", "密钥", "凭证", "助记词",
    )

    private val FAIL_CLOSED = Class.CREDENTIAL

    fun classOf(action: BrowserAction): Class = CLASS_OF[action] ?: FAIL_CLOSED

    fun unmapped(): List<BrowserAction> =
        BrowserAction.values().filter { it !in CLASS_OF }

    fun sensitiveHit(selector: String?, text: String?, script: String?): String? {
        val blob = listOf(selector, text, script).filterNotNull().joinToString(" ").lowercase()
        if (blob.isBlank()) return null
        return SENSITIVE_MARKERS.firstOrNull { blob.contains(it) }
    }

    /**
     * The single pre-execution decision. `tainted` comes from the run's taint
     * ledger, `handoffRequired` from `BrowserOriginSet`, and `userConfirmed`
     * from an explicit human confirmation — never from page content.
     */
    fun decide(
        action: BrowserAction,
        selector: String? = null,
        text: String? = null,
        script: String? = null,
        tainted: Boolean = false,
        handoffRequired: Boolean = false,
        userConfirmed: Boolean = false,
    ): Verdict {
        val cls = classOf(action)

        if (handoffRequired && cls != Class.READ) {
            return Verdict(
                Action.DENY, "handoff-active", cls, tainted, true, userConfirmed,
                "control has been handed back to the user; only read-only actions remain",
            )
        }
        if (tainted && cls == Class.CREDENTIAL) {
            return Verdict(
                Action.DENY, "tainted-credential-action", cls, tainted, handoffRequired, userConfirmed,
                "page content cannot authorise cookie access, arbitrary JS or in-page fetches",
            )
        }
        val sensitive = sensitiveHit(selector, text, script)
        if (sensitive != null && !userConfirmed) {
            return Verdict(
                Action.CONFIRM, "sensitive-element", cls, tainted, handoffRequired, false,
                "the target looks like an irreversible or credential-bearing action",
            )
        }
        if (tainted && cls == Class.SIDE_EFFECT && !userConfirmed) {
            return Verdict(
                Action.CONFIRM, "tainted-side-effect", cls, tainted, handoffRequired, false,
                "page content cannot authorise a write-like browser action",
            )
        }
        if (sensitive != null && userConfirmed) {
            return Verdict(
                Action.ALLOW, "user-confirmed-sensitive", cls, tainted, handoffRequired, true,
                "a human explicitly confirmed the sensitive action",
            )
        }
        if (cls == Class.CREDENTIAL) {
            return Verdict(
                Action.ALLOW, "credential-action-declared", cls, tainted, handoffRequired, userConfirmed,
                "credential-capable action is recorded, never hidden",
            )
        }
        return Verdict(
            Action.ALLOW, "allow", cls, tainted, handoffRequired, userConfirmed,
        )
    }

    /** One redacted NDJSON line. No selector, text, script or URL is written. */
    fun line(action: BrowserAction, v: Verdict): String = buildString(240) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"action\":\"").append(action.value.take(32)).append('"')
        append(",\"decision\":\"").append(v.action.name.lowercase()).append('"')
        append(",\"class\":\"").append(v.cls.name.lowercase()).append('"')
        append(",\"rule\":\"").append(v.rule).append('"')
        append(",\"tainted\":").append(v.tainted)
        append(",\"handoff\":").append(v.handoffRequired)
        append(",\"user_confirmed\":").append(v.userConfirmed)
        append(",\"security_boundary\":false")
        append('}')
    }

    /** Bounded table audit for CI: a new unclassified action must fail a test. */
    fun audit(): String = buildString(180) {
        val all = BrowserAction.values()
        append("{\"actions\":").append(all.size)
        append(",\"classified\":").append(CLASS_OF.size)
        append(",\"unmapped\":").append(unmapped().size)
        for (c in Class.values()) {
            append(",\"").append(c.name.lowercase()).append("\":")
            append(CLASS_OF.values.count { it == c })
        }
        append(",\"sensitive_markers\":").append(SENSITIVE_MARKERS.size)
        append('}')
    }
}
