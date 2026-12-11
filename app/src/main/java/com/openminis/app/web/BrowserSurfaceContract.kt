package com.openminis.app.web

/**
 * Machine-readable capability contract for the three web surfaces.
 *
 * `docs/web-toolchain.md` already states, in prose, that a compromised page
 * can influence a later tool call on another surface, that `DataFlowGuard`
 * correlates markers but is not an information-flow control boundary, that
 * shell `curl`/`wget` are outside the outbound policy, and that CDP still
 * listens on loopback. Prose cannot be consumed by a gate, cannot be asserted
 * in CI, and rots quietly when the runtime changes. Board 05 established the
 * pattern for the PRoot runtime; this object applies it to the browser.
 *
 * The literature sharpens why the CDP line matters: Chromium's DevTools
 * WebSocket upgrade path skips the Host-header check applied to HTTP
 * endpoints, so a DNS-rebinding page can reach `--remote-debugging-port` and
 * obtain full browser control (local file reads, arbitrary JS in any tab,
 * cookie theft). `--remote-allow-origins=*` is the documented default for
 * Puppeteer, Selenium and Playwright. The accepted fix is to speak CDP over a
 * pipe (`--remote-debugging-pipe`) so nothing listens on TCP at all. This
 * object does not pretend to have done that; it names the gap, the mitigation,
 * and the gate that must stay live.
 *
 * `WEBVIEW_BASELINE` is the Android Developers' four WebSettings flags that
 * should be off when an app does not deliberately serve `file://`/`content://`
 * content. The on-device agent browser is the most sensitive of the three
 * surfaces (it renders JS, shares the user's logins and exposes a JS bridge),
 * yet `configureWebView` used to leave all four unset while `WebAppActivity`
 * already disabled them. The baseline is declared here as data and evaluated
 * against a snapshot supplied by the call site, so the contract stays pure JVM
 * and the wiring is still testable.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object BrowserSurfaceContract {

    const val TAG = "browser-surface"
    const val POLICY_VERSION = "board06-1"

    enum class Surface(val wire: String) {
        STATIC_FETCH("minis-web"),
        HEADLESS("browser_headless"),
        ON_DEVICE("browser_use"),
    }

    data class SurfaceFact(
        val surface: Surface,
        val agentEgress: Boolean,
        val sharesLogins: Boolean,
        val rendersJs: Boolean,
        val urlPolicyGated: Boolean,
        val untrustedBoundary: Boolean,
        val outputCap: Boolean,
        val isolatedProfile: Boolean,
        val note: String,
    )

    val SURFACES: List<SurfaceFact> = listOf(
        SurfaceFact(Surface.STATIC_FETCH, true, false, false, true, true, true, true,
            "guest CLI, four-layer outbound policy, honest UA, no JS"),
        SurfaceFact(Surface.HEADLESS, true, false, true, true, true, true, true,
            "LightPanda + CDP in the guest; isolated profile; CDP port is loopback"),
        SurfaceFact(Surface.ON_DEVICE, true, true, true, true, true, true, false,
            "app WebView with the user's cookie jar and the __minis__ JS bridge"),
    )

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        OUTBOUND_URL_POLICY,
        UNTRUSTED_CONTENT_BOUNDARY,
        FETCH_AUDIT_LINE,
        ROBOTS_AND_PACING,
        AGENT_ORIGIN_SET,
        DETERMINISTIC_ACTION_GATE,
        WEBVIEW_FILE_ACCESS_BASELINE,
        CROSS_SURFACE_IFC,
        CDP_LOOPBACK_CONFINEMENT,
        SHELL_CURL_WGET_COVERAGE,
        AX_TREE_REFS,
        MAIN_CONTENT_EXTRACTOR,
        SAVED_MD_URL_REDACTION,
        REAL_DEVICE_TLS_PIN_VALIDATION,
        LOGIN_STATE_ISOLATION,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.OUTBOUND_URL_POLICY, Status.PROVIDED,
            "WebUrlPolicy.check + webguard.py four layers (DNS pinning, redirect revalidation)"),
        GapFact(Gap.UNTRUSTED_CONTENT_BOUNDARY, Status.PROVIDED,
            "ToolResultWrap.part + WebContentBoundary + webguard.wrap_external"),
        GapFact(Gap.FETCH_AUDIT_LINE, Status.PROVIDED,
            "WebFetchAuditLine / webguard.audit_line, redacted NDJSON, no URL/query/body"),
        GapFact(Gap.ROBOTS_AND_PACING, Status.PROVIDED,
            "RobotsPolicy RFC 9309 + HostPacer with Crawl-delay and backoff"),
        GapFact(Gap.AGENT_ORIGIN_SET, Status.PROVIDED,
            "BrowserOriginSet: only the user's turn seeds the allowed origin set"),
        GapFact(Gap.DETERMINISTIC_ACTION_GATE, Status.PROVIDED,
            "BrowserActionPolicy: exhaustive action table (30 actions), fail-closed on unmapped"),
        GapFact(Gap.WEBVIEW_FILE_ACCESS_BASELINE, Status.PARTIAL,
            "WEBVIEW_BASELINE wired into BrowserUseManager.configureWebView and evaluated at boot",
            residual = "other WebViews (WebViewHolder / KaTeX / FilePreview) still enable file access under their own trusted-root checks",
            mitigation = "evaluate(WebViewSnapshot) at configureWebView; CI asserts the four flags are false"),
        GapFact(Gap.CROSS_SURFACE_IFC, Status.ABSENT,
            "no information-flow control between the three surfaces",
            residual = "a compromised page can still influence a later tool call on another surface",
            mitigation = "DataFlowGuard marker correlation + BrowserOriginSet + BrowserActionPolicy"),
        GapFact(Gap.CDP_LOOPBACK_CONFINEMENT, Status.ABSENT,
            "CDP still listens on a loopback TCP port inside the guest",
            residual = "Chromium's WebSocket upgrade path skips the Host-header DNS-rebinding check; any in-sandbox process can reach the port",
            mitigation = "WebUrlPolicy blocks agent-driven navigation to loopback; closing it needs --remote-debugging-pipe or a mount namespace"),
        GapFact(Gap.SHELL_CURL_WGET_COVERAGE, Status.ABSENT,
            "shell_execute + curl / wget are outside WebUrlPolicy",
            residual = "loopback is a legitimate in-sandbox target and a lexical shell command cannot classify its URL arguments",
            mitigation = "documented gap + DataFlowGuard secret scan on outbound arguments"),
        GapFact(Gap.AX_TREE_REFS, Status.ABSENT,
            "no accessibility-tree snapshot / numbered @refs",
            residual = "headless returns readable text and links, not a compact AX tree",
            mitigation = "GET_READABLE / GET_BACKBONE / FIND_ELEMENTS on the on-device surface"),
        GapFact(Gap.MAIN_CONTENT_EXTRACTOR, Status.ABSENT,
            "main_region() is a regex over article/main",
            residual = "no Trafilatura-class main-content extraction",
            mitigation = "SPA-shell short-body warning"),
        GapFact(Gap.SAVED_MD_URL_REDACTION, Status.ABSENT,
            "saved .md headers keep the full final URL including any query string",
            residual = "the audit line is redacted but the user-visible file is not",
            mitigation = "user-visible file is intentionally preserved for citation"),
        GapFact(Gap.REAL_DEVICE_TLS_PIN_VALIDATION, Status.ABSENT,
            "pinned-IP TLS (SNI + certificate verification with a pinned IP) has no real-device validation",
            residual = "guest tests use injected resolvers and connection factories",
            mitigation = "final CI / on-device pass"),
        GapFact(Gap.LOGIN_STATE_ISOLATION, Status.ABSENT,
            "the on-device WebView shares the app's cookie jar with arbitrary pages",
            residual = "a prompt-injected page can reach cross-origin session data; third-party cookies are enabled",
            mitigation = "Agent Origin Sets + deterministic action gate; true isolation needs a separate profile or context"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    /** Android Developers: off unless the app deliberately serves local content. */
    val WEBVIEW_BASELINE: List<Pair<String, Boolean>> = listOf(
        "allowFileAccess" to false,
        "allowContentAccess" to false,
        "allowFileAccessFromFileURLs" to false,
        "allowUniversalAccessFromFileURLs" to false,
    )

    data class WebViewSnapshot(
        val allowFileAccess: Boolean,
        val allowContentAccess: Boolean,
        val allowFileAccessFromFileURLs: Boolean,
        val allowUniversalAccessFromFileURLs: Boolean,
        val acceptThirdPartyCookies: Boolean,
        val javascriptInterfaceNames: Int,
    )

    data class Evaluation(
        val compliant: Boolean,
        val failures: List<String>,
        val warnings: List<String>,
    ) {
        val ok: Boolean get() = compliant && failures.isEmpty()
    }

    fun evaluate(s: WebViewSnapshot): Evaluation {
        val values = mapOf(
            "allowFileAccess" to s.allowFileAccess,
            "allowContentAccess" to s.allowContentAccess,
            "allowFileAccessFromFileURLs" to s.allowFileAccessFromFileURLs,
            "allowUniversalAccessFromFileURLs" to s.allowUniversalAccessFromFileURLs,
        )
        val failures = WEBVIEW_BASELINE.filter { (name, required) -> values[name] != required }
            .map { it.first }
        val warnings = mutableListOf<String>()
        if (s.acceptThirdPartyCookies) warnings += "third-party-cookies-on-login-sharing-surface"
        if (s.javascriptInterfaceNames > 0) warnings += "js-bridge-exposed-to-arbitrary-page-content"
        return Evaluation(failures.isEmpty(), failures, warnings)
    }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        if (status(Gap.CROSS_SURFACE_IFC) == Status.ABSENT) {
            gates += "data_flow_guard"
            gates += "external_content_boundary"
        }
        if (status(Gap.LOGIN_STATE_ISOLATION) == Status.ABSENT ||
            status(Gap.CDP_LOOPBACK_CONFINEMENT) == Status.ABSENT) {
            gates += "browser_origin_set"
            gates += "browser_action_gate"
            gates += "web_url_policy"
        }
        if (status(Gap.WEBVIEW_FILE_ACCESS_BASELINE) != Status.PROVIDED) {
            gates += "webview_baseline_eval"
        }
        if (status(Gap.CDP_LOOPBACK_CONFINEMENT) == Status.ABSENT) {
            gates += "cdp_loopback_documented_gap"
        }
        if (status(Gap.SHELL_CURL_WGET_COVERAGE) == Status.ABSENT) {
            gates += "shell_curl_documented_gap"
        }
        if (status(Gap.SAVED_MD_URL_REDACTION) == Status.ABSENT) {
            gates += "saved_md_url_documented_gap"
        }
        if (status(Gap.AX_TREE_REFS) == Status.ABSENT) {
            gates += "ax_tree_documented_gap"
        }
        gates += "outbound_fetch_audit"
        return gates.toList()
    }

    fun fact(surface: Surface): SurfaceFact = SURFACES.first { it.surface == surface }

    /** One bounded NDJSON line per browser task / WebView configuration. */
    fun line(surface: Surface, evaluation: Evaluation? = null): String = buildString(460) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        val f = fact(surface)
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"surface\":\"").append(f.surface.wire).append('"')
        append(",\"agent_egress\":").append(f.agentEgress)
        append(",\"shares_logins\":").append(f.sharesLogins)
        append(",\"renders_js\":").append(f.rendersJs)
        append(",\"isolated_profile\":").append(f.isolatedProfile)
        append(",\"gaps\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"").append(
            esc(absent().joinToString(",") { it.name.lowercase() }),
        ).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"webview_compliant\":").append(evaluation?.ok?.toString() ?: "null")
        append(",\"webview_failures\":").append(evaluation?.failures?.size?.toString() ?: "null")
        append(",\"webview_warnings\":").append(evaluation?.warnings?.size?.toString() ?: "null")
        append(",\"security_boundary\":false")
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
