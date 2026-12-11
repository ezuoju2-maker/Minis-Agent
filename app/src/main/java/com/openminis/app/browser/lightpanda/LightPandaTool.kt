package com.openminis.app.browser.lightpanda

import android.content.Context
import com.openminis.app.browser.cdp.CdpClient
import com.openminis.app.browser.cdp.CdpCodec
import com.openminis.app.data.model.AgentToolDefinition
import com.openminis.app.data.model.AgentToolParam
import com.openminis.app.tools.ToolExecutionResult
import org.json.JSONObject

object LightPandaTool {

    const val NAME = "browser_headless"

    /** The pinned build. 1.0.6 draws screenshots from the layout engine;
     *  the old "no screenshot at all" note was factually wrong. Kept as a
     *  constant so the tool description and the capability facts cannot drift.
     *  See Lightpanda 1.0.6 release notes and the official layout blog post. */
    const val LIGHT_PANDA_VERSION_NOTE = "1.0.6"

    fun definition(): AgentToolDefinition = AgentToolDefinition(
        name = NAME,
        description = "Drive a real headless browser (Lightpanda, CDP) inside the Linux sandbox. " +
            "Unlike browser_use — which automates the on-device WebView through the accessibility tree — " +
            "this runs an independent Chromium-compatible engine with no visible window, so it keeps working " +
            "while the app is in the background and handles pages that need real script execution. " +
            "It never shares cookies or logins with the on-device browser.\n\n" +
            "First use downloads a 74 MB arm64 build from the Lightpanda project (AGPL-3.0), checks " +
            "its SHA-256, and installs it inside the sandbox, so the first call needs network.\n\n" +
            "Reading tools: `open` (navigate + readable text), `read` (more text, supports `start` paging), " +
            "`links` (list anchors with their hrefs), `html` (raw markup), `find` (keyword with context). " +
            "Interaction: `click`, `type`, `press` (keyboard), `scroll`, `wait` (selector or text appears). " +
            "`eval` runs JavaScript; `screenshot` defaults to a reroute to `browser_use` for " +
                "pixel-accurate capture (this engine has no pixel renderer). With `mode=layout` it " +
                "returns the pinned Lightpanda " + LIGHT_PANDA_VERSION_NOTE +
                " BOX_LAYOUT PNG — layout boxes at getBoundingClientRect positions, NOT page pixels, " +
                "NOT usable for coordinate clicks or visual grounding. " +
            "`toolchain` installs curl/jq/html2text/base64 " +
            "helpers into the sandbox once so shell scripts can fetch and post-process pages. " +
            "`start`/`stop`/`status` control the engine. Prefer this for scraping, JS-heavy pages, and " +
            "anything you want to run without showing the user a browser.",

        parameters = mapOf(
            "tool_title" to AgentToolParam("string", "A concise 5-10 word summary of this call, shown to the user. Use the same language as the user."),
            "action" to AgentToolParam(
                "string",
                "open: load `url`. read: visible text of the current page (`max_chars`, `start`). " +
                    "links: list anchors (`max_links`). html: raw outerHTML (`max_chars`). " +
                    "find: locate `text` in the page and return surrounding snippets. " +
                    "click: click the element matched by `selector`. type: put `text` into `selector`. " +
                    "press: dispatch a key (`key`, e.g. Enter/Tab/Escape/PageDown). " +
                    "scroll: move the viewport (`scroll_y`, negative for up). " +
                    "wait: wait until `selector` exists or `text` appears (`timeout_ms`). " +
                    "eval: evaluate `expression` and return its value. " +
                    "screenshot: unsupported on this engine for pixel-accurate capture; " +
                        "default reroutes to browser_use, mode=layout returns a BOX_LAYOUT PNG " +
                        "(fidelity=box_layout, visual_grounding=false). " +
                    "toolchain: install curl/jq/html2text/base64 inside the sandbox. " +
                    "start / stop: control the engine. status: report install and connection state.",
                enumValues = listOf(
                    "open", "read", "links", "html", "find", "click", "type", "press", "scroll",
                    "wait", "eval", "screenshot", "toolchain", "start", "stop", "status",
                ),
            ),
            "url" to AgentToolParam("string", "action=open. Absolute http/https URL to load."),
            "selector" to AgentToolParam("string", "action=click/type. CSS selector, e.g. `#submit` or `button[type=submit]`. The first match is used."),
            "text" to AgentToolParam("string", "action=type. Text to write into the matched field. It is set directly, then input/change events are dispatched so frameworks notice."),
            "expression" to AgentToolParam("string", "action=eval. JavaScript expression; the awaited value is returned. Wrap statements in an IIFE, e.g. `(() => document.querySelectorAll('a').length)()`."),
            "max_chars" to AgentToolParam("integer", "action=read/open/html. Cap on returned characters (default 6000, max 20000). Long pages are truncated with a marker."),
            "start" to AgentToolParam("integer", "action=read. Character offset to continue reading a long page (default 0). The reply says where the next chunk begins."),
            "max_links" to AgentToolParam("integer", "action=links. Maximum anchors to list (default 60, max 200)."),
            "key" to AgentToolParam("string", "action=press. Key name: Enter, Tab, Escape, ArrowDown, ArrowUp, PageDown, PageUp, Backspace, Space."),
            "scroll_y" to AgentToolParam("integer", "action=scroll. Pixels to scroll vertically; negative scrolls up (default 600)."),
            "timeout_ms" to AgentToolParam("integer", "action=wait. Maximum wait in milliseconds (default 8000, max 30000)."),
            "mode" to AgentToolParam(
                "string",
                "action=screenshot. visual (default) reroutes to browser_use for a " +
                    "pixel-accurate image; layout returns the pinned Lightpanda " +
                    LIGHT_PANDA_VERSION_NOTE + " box-layout PNG (no pixel fidelity, " +
                    "not usable for coordinate clicks). A layout failure is a " +
                    "capability gap, not a dangerous command: degrade, do not retry in a loop.",
                enumValues = listOf("visual", "layout"),
            ),
        ),
        required = listOf("tool_title", "action"),
        propertyOrdering = listOf(
            "tool_title", "action", "url", "selector", "text", "expression",
            "max_chars", "start", "max_links", "key", "scroll_y", "timeout_ms", "mode",
        ),
    )

    suspend fun execute(context: Context, argsJson: String, toolTitle: String): ToolExecutionResult =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runInner(context, argsJson, toolTitle)
        }

    private suspend fun runInner(context: Context, argsJson: String, toolTitle: String): ToolExecutionResult {
        val args = runCatching { JSONObject(argsJson) }.getOrElse { JSONObject() }
        val action = args.optString("action", "open").lowercase()
        val maxChars = args.optInt("max_chars", 6000).coerceIn(500, 20_000)
        val browser = LightPandaBrowser.getInstance(context)

        fun fail(message: String) = ToolExecutionResult(message, false, toolTitle = toolTitle)

        if (action == "status") {
            return ToolExecutionResult(browser.status(), true, toolTitle = toolTitle)
        }
        if (action == "stop") {
            browser.stop()
            return ToolExecutionResult("Lightpanda stopped.", true, toolTitle = toolTitle)
        }

        return try {
            val client = browser.client()
            when (action) {
                "start" -> ToolExecutionResult(browser.status(), true, toolTitle = toolTitle)

                "open" -> {
                    var url = args.optString("url", "").trim()
                    if (url.isEmpty()) return fail("action=open needs `url`")
                    if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://$url"
                    // The headless engine runs inside the sandbox next to the CDP
                    // loopback port and any cloud metadata endpoint. Without this
                    // gate an injected page can navigate it to 127.0.0.1 or
                    // 169.254.169.254 and read the answer back into the model.
                    val verdict = com.openminis.app.web.WebUrlPolicy.check(url)
                    if (!verdict.allowed) return fail("Blocked URL: ${verdict.reason}")
                    // The headless surface shares the same task-scoped
                    // origin set as the on-device WebView. A page cannot aim it
                    // at a different public origin mid-task.
                    val originVerdict = com.openminis.app.web.BrowserOriginSet.checkNavigation(
                        url = url,
                        source = com.openminis.app.web.BrowserOriginSet.Source.AGENT,
                        tainted = com.openminis.app.agent.guard.TaintLedger.isTainted(),
                    )
                    android.util.Log.i(
                        "browser-origin",
                        com.openminis.app.web.BrowserOriginSet.line(originVerdict),
                    )
                    if (!originVerdict.allowed) {
                        com.openminis.app.web.BrowserOriginSet.noteOutcome(originVerdict)
                        return fail("Blocked origin: ${originVerdict.rule} — ${originVerdict.reason}")
                    }
                    com.openminis.app.web.BrowserOriginSet.noteAllow()
                    client.navigate(url)
                    val title = client.evaluateString("document.title")
                    val text = readable(client)
                    val head = buildString {
                        append("Loaded ").append(url)
                        if (title.isNotBlank()) append(" — \"").append(title.trim().take(120)).append('"')
                        append('\n')
                        append(CdpCodec.clamp(text.trim(), maxChars))
                    }
                    ToolExecutionResult(head, true, toolTitle = toolTitle, pageURL = url)
                }

                "read" -> {
                    val title = client.evaluateString("document.title")
                    val href = client.evaluateString("location.href")
                    val text = readable(client)
                    val start = args.optInt("start", 0).coerceAtLeast(0)
                    val slice = if (start < text.length) text.substring(start) else ""
                    val body = CdpCodec.clamp(slice.trim(), maxChars)
                    val nextStart = start + body.length
                    val head = buildString {
                        append(href)
                        if (title.isNotBlank()) append(" — \"").append(title.trim().take(120)).append('"')
                        append("  (").append(text.length).append(" chars)")
                        if (start > 0) append("  [from ").append(start).append(']')
                        append('\n')
                        append(body)
                        if (nextStart < text.length) {
                            append("\n\n[... ").append(text.length - nextStart)
                                .append(" more chars, continue with start=").append(nextStart).append(']')
                        }
                    }
                    ToolExecutionResult(head, true, toolTitle = toolTitle, pageURL = href)
                }

                "links" -> {
                    val cap = args.optInt("max_links", 60).coerceIn(1, 200)
                    val js = """
                        (() => {
                          const out = [];
                          const anchors = document.querySelectorAll('a[href]');
                          for (const a of anchors) {
                            const href = a.href || a.getAttribute('href') || '';
                            if (!href || href.startsWith('javascript:')) continue;
                            const label = (a.innerText || a.getAttribute('aria-label') || a.title || '').trim().replace(/\s+/g, ' ');
                            out.push(label.slice(0, 80) + ' -> ' + href);
                            if (out.length >= $cap) break;
                          }
                          return out.join('
');
                        })()
                    """.trimIndent()
                    val list = client.evaluateString(js)
                    val href = runCatching { client.evaluateString("location.href") }.getOrDefault("")
                    if (list.isBlank()) {
                        return ToolExecutionResult("No links on $href", true, toolTitle = toolTitle, pageURL = href)
                    }
                    ToolExecutionResult(list, true, toolTitle = toolTitle, pageURL = href)
                }

                "html" -> {
                    val href = client.evaluateString("location.href")
                    val html = client.evaluateString("document.documentElement ? document.documentElement.outerHTML : ''")
                    ToolExecutionResult(
                        CdpCodec.clamp(html.trim(), maxChars),
                        true,
                        toolTitle = toolTitle,
                        pageURL = href,
                    )
                }

                "find" -> {
                    val needle = args.optString("text", "").trim()
                    if (needle.isEmpty()) return fail("action=find needs `text`")
                    val js = """
                        (() => {
                          const needle = ${JSONObject.quote(needle)};
                          const hay = (document.body ? document.body.innerText : '') || '';
                          const lowHay = hay.toLowerCase();
                          const lowNeedle = needle.toLowerCase();
                          let idx = lowHay.indexOf(lowNeedle);
                          if (idx < 0) return 'NOT-FOUND';
                          const out = [];
                          let hits = 0;
                          while (idx >= 0 && hits < 12) {
                            const from = Math.max(0, idx - 60);
                            const to = Math.min(hay.length, idx + needle.length + 60);
                            out.push(hay.slice(from, to).replace(/\s+/g, ' ').trim());
                            hits++;
                            idx = lowHay.indexOf(lowNeedle, idx + needle.length);
                          }
                          return hits + ' hit(s):
- ' + out.join('
- ');
                        })()
                    """.trimIndent()
                    val r = client.evaluateString(js)
                    val href = runCatching { client.evaluateString("location.href") }.getOrDefault("")
                    val ok = r != "NOT-FOUND"
                    ToolExecutionResult(
                        CdpCodec.clamp(if (ok) r else "\"$needle\" not found on $href", maxChars),
                        ok,
                        toolTitle = toolTitle,
                        pageURL = href,
                    )
                }

                "press" -> {
                    val key = args.optString("key", "Enter").trim()
                    val code = keyCodeOf(key)
                    if (code == 0) return fail("Unknown key: $key")
                    client.call(
                        "Input.dispatchKeyEvent",
                        JSONObject()
                            .put("type", "keyDown")
                            .put("key", key)
                            .put("windowsVirtualKeyCode", code)
                            .put("nativeVirtualKeyCode", code),
                    )
                    client.call(
                        "Input.dispatchKeyEvent",
                        JSONObject()
                            .put("type", "keyUp")
                            .put("key", key)
                            .put("windowsVirtualKeyCode", code)
                            .put("nativeVirtualKeyCode", code),
                    )
                    ToolExecutionResult("Pressed $key.", true, toolTitle = toolTitle)
                }

                "scroll" -> {
                    val dy = args.optInt("scroll_y", 600)
                    val js = "window.scrollBy(0, $dy); (window.scrollY || 0) + '/' + (document.body ? document.body.scrollHeight : 0)"
                    val pos = client.evaluateString(js)
                    ToolExecutionResult("Scrolled to $pos px.", true, toolTitle = toolTitle)
                }

                "wait" -> {
                    val selector = args.optString("selector", "").trim()
                    val needle = args.optString("text", "").trim()
                    if (selector.isEmpty() && needle.isEmpty()) return fail("action=wait needs `selector` or `text`")
                    val budget = args.optInt("timeout_ms", 8000).coerceIn(500, 30_000)
                    val deadline = System.currentTimeMillis() + budget
                    var ok = false
                    while (System.currentTimeMillis() < deadline) {
                        val probe = if (selector.isNotEmpty()) {
                            "!!document.querySelector(${JSONObject.quote(selector)})"
                        } else {
                            "((document.body ? document.body.innerText : '').includes(${JSONObject.quote(needle)}))"
                        }
                        if (client.evaluateString(probe) == "true") { ok = true; break }
                        kotlinx.coroutines.delay(250)
                    }
                    val what = selector.ifEmpty { "text: $needle" }
                    if (!ok) return fail("Timed out after ${budget}ms waiting for $what")
                    ToolExecutionResult("Appeared: $what", true, toolTitle = toolTitle)
                }

                "toolchain" -> {
                    val cmd = "export DEBIAN_FRONTEND=noninteractive; " +
                        "apt-get update -qq && apt-get install -y -qq curl jq html2text ca-certificates 2>&1 | tail -15; " +
                        "echo; for b in curl jq html2text; do command -v \$b >/dev/null && echo \"\$b ok\" || echo \"\$b missing\"; done"
                    val r = com.openminis.app.sandbox.ShellExecutor.execute(context, cmd, timeout = 420_000)
                    val tail = r.output.trim().takeLast(1200)
                    ToolExecutionResult(
                        "exit=${r.exitCode} in ${r.durationMs}ms\n$tail",
                        r.exitCode == 0,
                        toolTitle = toolTitle,
                    )
                }

                "click" -> {
                    val selector = args.optString("selector", "").trim()
                    if (selector.isEmpty()) return fail("action=click needs `selector`")
                    val js = """
                        (() => {
                          const el = document.querySelector(${JSONObject.quote(selector)});
                          if (!el) return 'no-match';
                          el.scrollIntoView({block: 'center'});
                          el.focus && el.focus();
                          el.click();
                          return 'clicked';
                        })()
                    """.trimIndent()
                    when (val r = client.evaluateString(js)) {
                        "clicked" -> ToolExecutionResult("Clicked $selector.", true, toolTitle = toolTitle)
                        "no-match" -> fail("No element matches $selector")
                        else -> fail("Click failed: $r")
                    }
                }

                "type" -> {
                    val selector = args.optString("selector", "").trim()
                    val value = args.optString("text", "")
                    if (selector.isEmpty()) return fail("action=type needs `selector`")
                    val js = """
                        (() => {
                          const el = document.querySelector(${JSONObject.quote(selector)});
                          if (!el) return 'no-match';
                          el.focus && el.focus();
                          if (el.isContentEditable) { el.textContent = ${JSONObject.quote(value)}; }
                          else { el.value = ${JSONObject.quote(value)}; }
                          el.dispatchEvent(new Event('input', {bubbles: true}));
                          el.dispatchEvent(new Event('change', {bubbles: true}));
                          return 'typed';
                        })()
                    """.trimIndent()
                    when (val r = client.evaluateString(js)) {
                        "typed" -> ToolExecutionResult("Typed ${value.length} characters into $selector.", true, toolTitle = toolTitle)
                        "no-match" -> fail("No element matches $selector")
                        else -> fail("Type failed: $r")
                    }
                }

                "eval" -> {
                    val expr = args.optString("expression", "").trim()
                    if (expr.isEmpty()) return fail("action=eval needs `expression`")
                    val value = client.evaluateString(expr, awaitPromise = true)
                    ToolExecutionResult(CdpCodec.clamp(value, maxChars), true, toolTitle = toolTitle)
                }

                "screenshot" -> {
                    // Board 06 recheck. The pinned Lightpanda 1.0.6 build DOES
                    // implement Page.captureScreenshot — it draws layout boxes via
                    // getBoundingClientRect (--png-mode reader is the old text
                    // rendering; PDF is always reader). That is a PNG but NOT a
                    // pixel-accurate render and NOT usable for visual grounding.
                    // Route by what the task needs, before dispatch: vision and
                    // coordinate tasks still go to the visible surface; a
                    // structure overview can use the cheap box-layout image.
                    val mode = args.optString("mode", "visual").lowercase()
                    val route = com.openminis.app.web.BrowserSurfaceRouter.routeScreenshot(
                        needsVisualGrounding = mode != "layout",
                        available = setOf(
                            com.openminis.app.web.BrowserSurfaceContract.Surface.HEADLESS,
                            com.openminis.app.web.BrowserSurfaceContract.Surface.ON_DEVICE,
                        ),
                    )
                    android.util.Log.i(
                        "browser-route",
                        com.openminis.app.web.BrowserSurfaceRouter.line(route),
                    )
                    if (route.surface != com.openminis.app.web.BrowserSurfaceContract.Surface.HEADLESS) {
                        return fail(
                            "Screenshots are not available on the headless engine. " +
                                "Use browser_use with action=screenshot on " +
                                (route.surface?.wire ?: "a supported surface") +
                                " for pixel-accurate capture.",
                        )
                    }
                    // A BOX_LAYOUT failure is a capability gap, not a dangerous
                    // action. Degrade with a structured hint and never spin.
                    val png = try {
                        client.screenshotPng()
                    } catch (e: Exception) {
                        return fail(
                            "[capability-unavailable] Lightpanda " + LIGHT_PANDA_VERSION_NOTE +
                                " box-layout screenshot failed on this device " +
                                "(${e.javaClass.simpleName}). Use browser_use action=screenshot " +
                                "for a pixel-accurate image; do not retry the same call repeatedly.",
                        )
                    }
                    val href = runCatching { client.evaluateString("location.href") }.getOrDefault("")
                    ToolExecutionResult(
                        "BOX_LAYOUT PNG (${humanSize(png.size)}) at $href — " +
                            "fidelity=box_layout, visual_grounding=false, " +
                            "artifact_kind=BOX_LAYOUT_PNG. This is a layout-box image, not " +
                            "page pixels: do not use it for coordinate clicks or visual grounding.",
                        true,
                        imageData = png,
                        imageMimeType = "image/png",
                        toolTitle = toolTitle,
                        pageURL = href.ifEmpty { null },
                    )
                }

                else -> fail("Unknown action: $action")
            }
        } catch (e: Exception) {
            fail("Lightpanda error: ${e.message ?: e::class.java.simpleName}")
        }
    }

    private suspend fun readable(client: CdpClient): String {
        val js = """
            (() => {
              const drop = ['script','style','noscript','svg','nav','footer','aside','iframe'];
              const clone = document.body ? document.body.cloneNode(true) : null;
              if (!clone) return '';
              for (const tag of drop) {
                for (const el of clone.querySelectorAll(tag)) el.remove();
              }
              const main = clone.querySelector('main, article, [role=main]');
              const pick = main || clone;
              const text = (pick.innerText !== undefined) ? pick.innerText : (pick.textContent || '');
              return text.replace(/ /g, ' ').replace(/[ 	]+/g, ' ').replace(/
{3,}/g, '

').trim();
            })()
        """.trimIndent()
        val text = runCatching { client.evaluateString(js) }.getOrNull()
        if (!text.isNullOrBlank()) return text
        return runCatching { client.evaluateString("document.body ? document.body.innerText : ''") }.getOrDefault("")
    }

    private fun keyCodeOf(key: String): Int = when (key) {
        "Enter" -> 13
        "Tab" -> 9
        "Escape", "Esc" -> 27
        "Backspace" -> 8
        "Space", " " -> 32
        "ArrowLeft" -> 37
        "ArrowUp" -> 38
        "ArrowRight" -> 39
        "ArrowDown" -> 40
        "PageUp" -> 33
        "PageDown" -> 34
        "Home" -> 36
        "End" -> 35
        else -> 0
    }

    private fun humanSize(bytes: Int): String = if (bytes < 1024) "$bytes B" else "${bytes / 1024} KB"
}
