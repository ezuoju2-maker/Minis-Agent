package com.openminis.app.browser

object BrowserUseJS {

    /**
     * Every element lookup goes through here: same-origin iframes are walked
     * recursively and shadow roots are pierced, so components rendered by a
     * design system are reachable instead of "Element not found".
     */
    const val DEEP_JS = """
    function __minisRoots() {
        var out = [];
        if (!document || !document.querySelectorAll) return out;
        out.push(document);
        function walk(doc) {
            var ifr = doc.querySelectorAll('iframe');
            for (var i = 0; i < ifr.length; i++) {
                try {
                    var d = ifr[i].contentDocument;
                    if (d && d.body) { out.push(d); walk(d); }
                } catch (e) {}
            }
        }
        walk(document);
        return out;
    }
    function __minisQuery(sel) {
        var docs = __minisRoots();
        for (var i = 0; i < docs.length; i++) {
            if (!docs[i].querySelector) continue;
            try { var el = docs[i].querySelector(sel); if (el) return el; } catch (e) {}
            var all = docs[i].querySelectorAll('*');
            for (var j = 0; j < all.length; j++) {
                var sr = all[j].shadowRoot;
                if (!sr) continue;
                try { var e2 = sr.querySelector(sel); if (e2) return e2; } catch (e) {}
            }
        }
        return null;
    }
    function __minisAll(sel, limit) {
        var docs = __minisRoots(), out = [], max = limit || 80;
        for (var i = 0; i < docs.length && out.length < max; i++) {
            try {
                var list = docs[i].querySelectorAll(sel);
                for (var k = 0; k < list.length && out.length < max; k++) out.push(list[k]);
            } catch (e) {}
        }
        return out;
    }
    function __minisText(el) {
        return ((el.innerText || el.textContent || el.getAttribute('aria-label') || el.getAttribute('value') || '') + '')
            .replace(/\s+/g, ' ').trim();
    }
    function __minisReveal(el) {
        try { el.scrollIntoView({block: 'center', inline: 'center'}); } catch (e) { try { el.scrollIntoView(); } catch (e2) {} }
        var r = el.getBoundingClientRect();
        return {x: r.left + r.width / 2, y: r.top + r.height / 2, w: r.width, h: r.height};
    }
    function __minisOccluded(el) {
        try {
            var r = el.getBoundingClientRect();
            var x = Math.min(Math.max(r.left + r.width / 2, 0), window.innerWidth - 1);
            var y = Math.min(Math.max(r.top + r.height / 2, 0), window.innerHeight - 1);
            var top = document.elementFromPoint(x, y);
            if (!top) return false;
            return top !== el && !el.contains(top) && !top.contains(el);
        } catch (e) { return false; }
    }
    function __initPrelude() { return true; }
    """

    fun guardedRead(iife: String, requiresBody: Boolean = true): String = """
(function() {
$DEEP_JS
${if (requiresBody) BODY_CHECK_JS else ""}
    try {
        return $iife;
    } catch (e) {
        return JSON.stringify({error: 'Script threw: ' + ((e && e.name) || 'Error') + ': ' + ((e && e.message) || String(e))});
    }
})()
""".trim()

    const val BODY_CHECK_JS = """
    var __b = document.body;
    if (!__b || (document.readyState === 'loading' && !__b.firstElementChild && !(__b.textContent || '').trim())) {
        var __rs = document.readyState, __u = String(location.href).substring(0, 200);
        if (__rs === 'loading' || !__b && __rs !== 'complete') {
            return JSON.stringify({error: 'The page has no body yet (readyState=' + __rs + ', url=' + __u + '). Wait for it to finish loading - e.g. call wait_for_dom_stable or get_page_info first - then retry.'});
        }
        return JSON.stringify({error: 'This document has no <body> (readyState=' + __rs + ', contentType=' + (document.contentType || '?') + ', url=' + __u + ') - it is not an HTML page (e.g. SVG, XML or an image). Use execute_js with document.documentElement instead.'});
    }"""

    const val SCRIPT_THREW_JS =
        "'Script threw: ' + ((e && e.name) || 'Error') + ': ' + ((e && e.message) || String(e))"

    fun syntaxCheck(script: String): String = """
(function() {
    try {
        new (Object.getPrototypeOf(async function() {}).constructor)(${org.json.JSONObject.quote(script)});
        return '';
    } catch (e) {
        return ((e && e.name) || 'Error') + ': ' + ((e && e.message) || String(e));
    }
})()
""".trim()

    fun jsQuote(s: String): String = buildString {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '\'' -> append("\\'")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }


    fun click(selector: String): String = guardedRead("""
        (function() {
            var el = __minisQuery('${jsQuote(selector)}');
            if (!el) return JSON.stringify({error: 'Element not found: ${jsQuote(selector)}', retryable: true});
            if (el.disabled) return JSON.stringify({error: 'Element is disabled', tag: el.tagName});
            var pos = __minisReveal(el);
            var occluded = __minisOccluded(el);
            var bOpts = {bubbles: true, cancelable: true, view: window};
            var nbOpts = {bubbles: false, cancelable: true, view: window};
            el.dispatchEvent(new MouseEvent('mouseover', bOpts));
            el.dispatchEvent(new MouseEvent('mouseenter', nbOpts));
            el.dispatchEvent(new MouseEvent('mousemove', bOpts));
            el.dispatchEvent(new MouseEvent('mousedown', bOpts));
            el.dispatchEvent(new MouseEvent('mouseup', bOpts));
            el.click();
            el.dispatchEvent(new MouseEvent('mouseleave', nbOpts));
            el.dispatchEvent(new MouseEvent('mouseout', bOpts));
            return JSON.stringify({clicked: true, tag: el.tagName, text: __minisText(el).substring(0, 100), occluded: occluded, x: Math.round(pos.x), y: Math.round(pos.y)});
        })()
    """.trimIndent(), requiresBody = false)

    fun clickCoordinate(x: Int, y: Int): String = guardedRead("""
        (function() {
            var el = document.elementFromPoint($x, $y);
            if (!el) return JSON.stringify({error: 'No element at ($x, $y)'});
            if (el.disabled) return JSON.stringify({error: 'Element is disabled', tag: el.tagName, x: $x, y: $y});
            var bOpts = {bubbles: true, cancelable: true, view: window};
            var nbOpts = {bubbles: false, cancelable: true, view: window};
            el.dispatchEvent(new MouseEvent('mouseover', bOpts));
            el.dispatchEvent(new MouseEvent('mouseenter', nbOpts));
            el.dispatchEvent(new MouseEvent('mousemove', bOpts));
            el.dispatchEvent(new MouseEvent('mousedown', bOpts));
            el.dispatchEvent(new MouseEvent('mouseup', bOpts));
            el.click();
            el.dispatchEvent(new MouseEvent('mouseleave', nbOpts));
            el.dispatchEvent(new MouseEvent('mouseout', bOpts));
            return JSON.stringify({clicked: true, tag: el.tagName, x: $x, y: $y, text: (el.innerText || '').substring(0, 100)});
        })()
    """.trimIndent(), requiresBody = false)


    fun type(selector: String, text: String): String = guardedRead("""
        (function() {
            var el = __minisQuery('${jsQuote(selector)}');
            if (!el) return JSON.stringify({error: 'Element not found: ${jsQuote(selector)}', retryable: true});
            __minisReveal(el);
            el.focus();
            if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') {
                var nativeSetter = Object.getOwnPropertyDescriptor(
                    el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype, 'value'
                );
                if (nativeSetter && nativeSetter.set) {
                    nativeSetter.set.call(el, '${jsQuote(text)}');
                } else {
                    el.value = '${jsQuote(text)}';
                }
            } else {
                el.innerText = '${jsQuote(text)}';
            }
            var chars = '${jsQuote(text)}';
            for (var i = 0; i < chars.length; i++) {
                var c = chars[i];
                el.dispatchEvent(new KeyboardEvent('keydown', {key: c, bubbles: true}));
                el.dispatchEvent(new KeyboardEvent('keypress', {key: c, bubbles: true}));
                el.dispatchEvent(new InputEvent('input', {data: c, inputType: 'insertText', bubbles: true}));
                el.dispatchEvent(new KeyboardEvent('keyup', {key: c, bubbles: true}));
            }
            el.dispatchEvent(new Event('change', {bubbles: true}));
            try {
                if (window.angular) {
                    var ngEl = window.angular.element(el);
                    var scope = ngEl.scope() || (ngEl.injector && ngEl.injector().get('${'$'}rootScope'));
                    if (scope && !scope.${'$'}${'$'}phase) scope.${'$'}apply();
                }
            } catch(e) {}
            try {
                if (el.__vue__) el.__vue__.${'$'}forceUpdate();
                if (el._vei || el.__vueParentComponent) el.dispatchEvent(new Event('input', {bubbles: true}));
            } catch(e) {}
            if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.isContentEditable) {
                el.dispatchEvent(new FocusEvent('blur', {bubbles: true, relatedTarget: null}));
                el.dispatchEvent(new FocusEvent('focusout', {bubbles: true, relatedTarget: null}));
            }
            return JSON.stringify({typed: true, selector: '${jsQuote(selector)}', length: chars.length});
        })()
    """.trimIndent(), requiresBody = false)


    fun getText(selector: String?): String {
        if (selector != null) {
            val sel = jsQuote(selector)
            return guardedRead("""
                (function() {
                    var el = __minisQuery('$sel');
                    if (!el) return JSON.stringify({error: 'Element not found: $sel'});
                    var innerTextVal = el.innerText || '';
                    var textContentVal = el.textContent || '';
                    var text = innerTextVal.substring(0, 10000);
                    return JSON.stringify({text: text, length: text.length});
                })()
            """.trimIndent())
        }
        return guardedRead("""
            (function() {
                var innerTextVal = document.body.innerText || '';
                var text = innerTextVal.substring(0, 10000);
                return JSON.stringify({text: text, length: text.length, url: location.href, title: document.title});
            })()
        """.trimIndent())
    }


    fun getReadable(): String = guardedRead("""
        (function() {
            var candidateSelectors = [
                'article', '[role="main"]', 'main', '.post-content',
                '.article-body', '.entry-content', '#content', '.content'
            ];
            var el = null;
            var matchedSelector = null;
            for (var i = 0; i < candidateSelectors.length; i++) {
                var found = __minisQuery(candidateSelectors[i]);
                if (found && window.getComputedStyle(found).display !== 'none' && (found.innerText || '').length > 0) {
                    el = found; matchedSelector = candidateSelectors[i]; break;
                }
            }
            if (!el) { el = document.body; matchedSelector = 'document.body (fallback)'; }
            var title = document.title || '';
            var innerTextVal = el.innerText || '';
            var text = innerTextVal.replace(/\s+/g, ' ').trim().substring(0, 15000);
            return JSON.stringify({title: title, text: text, length: text.length, source: matchedSelector});
        })()
    """.trimIndent())


    fun scroll(direction: ScrollDirection, amount: Int, selector: String?): String {
        val pixels = if (direction == ScrollDirection.DOWN) amount else -amount
        val dir = direction.value
        val selectorJS = if (selector != null) "'${jsQuote(selector)}'" else "null"
        return guardedRead("""
            (function() {
                var targetSelector = $selectorJS;
                var target = null;
                var scrolledElement = 'window';
                if (targetSelector) {
                    target = __minisQuery(targetSelector);
                    if (!target) return JSON.stringify({error: 'Element not found: ' + targetSelector});
                } else {
                    var beforeY = window.scrollY;
                    window.scrollBy(0, $pixels);
                    if (window.scrollY !== beforeY) {
                        var sh = document.documentElement.scrollHeight || document.body.scrollHeight;
                        return JSON.stringify({scrolled: true, element: 'window', direction: '$dir', amount: $amount, scrollY: window.scrollY, scrollHeight: sh, viewportHeight: window.innerHeight});
                    }
                    var best = null;
                    var bestArea = 0;
                    function walk(el, depth) {
                        if (depth > 10) return;
                        var children = el.children;
                        for (var i = 0; i < children.length; i++) {
                            var child = children[i];
                            var st = window.getComputedStyle(child);
                            var oy = st.overflowY;
                            if ((oy === 'auto' || oy === 'scroll') && child.scrollHeight > child.clientHeight + 5) {
                                var area = child.clientWidth * child.clientHeight;
                                if (area > bestArea) { best = child; bestArea = area; }
                            }
                            walk(child, depth + 1);
                        }
                    }
                    walk(document.body, 0);
                    if (best) { target = best; scrolledElement = best.tagName.toLowerCase(); }
                    else {
                        document.documentElement.scrollTop += $pixels;
                        return JSON.stringify({scrolled: true, element: 'document.documentElement', direction: '$dir', amount: $amount, scrollY: document.documentElement.scrollTop});
                    }
                }
                if (target) {
                    target.scrollBy(0, $pixels);
                    return JSON.stringify({scrolled: true, element: scrolledElement, direction: '$dir', amount: $amount, scrollTop: target.scrollTop, scrollHeight: target.scrollHeight, clientHeight: target.clientHeight});
                }
                return JSON.stringify({scrolled: false, error: 'No scrollable target found'});
            })()
        """.trimIndent(), requiresBody = false)
    }


    fun hover(selector: String): String = guardedRead("""
        (function() {
            var el = __minisQuery('${jsQuote(selector)}');
            if (!el) return JSON.stringify({error: 'Element not found: ${jsQuote(selector)}'});
            el.dispatchEvent(new MouseEvent('mouseenter', {bubbles: true}));
            el.dispatchEvent(new MouseEvent('mouseover', {bubbles: true}));
            return JSON.stringify({hovered: true, tag: el.tagName, text: (el.innerText || '').substring(0, 100)});
        })()
    """.trimIndent(), requiresBody = false)


    // -- Find Elements --
    fun findElements(selector: String): String = guardedRead("""
        (function() {
            var els = __minisAll('${jsQuote(selector)}');
            var results = [];
            var limit = Math.min(els.length, 20);
            var scrollX = window.scrollX || window.pageXOffset || 0;
            var scrollY = window.scrollY || window.pageYOffset || 0;
            for (var i = 0; i < limit; i++) {
                var el = els[i];
                var rect = el.getBoundingClientRect();
                results.push({
                    index: i, tag: el.tagName, id: el.id || null,
                    className: el.className || null,
                    text: (el.innerText || '').substring(0, 80),
                    href: el.href || null,
                    rect: {x: Math.round(rect.x), y: Math.round(rect.y), width: Math.round(rect.width), height: Math.round(rect.height), pageX: Math.round(rect.x + scrollX), pageY: Math.round(rect.y + scrollY), visible: rect.width > 0 && rect.height > 0 && rect.top < window.innerHeight && rect.bottom > 0}
                });
            }
            return JSON.stringify({count: els.length, shown: limit, elements: results});
        })()
    """.trimIndent(), requiresBody = false)


    fun pageProbe(): String = guardedRead("""
        (function() {
            function abs(h) { try { return new URL(h, location.href).href; } catch (e) { return h; } }
            var links = [], forms = [], scripts = [], endpoints = {}, comments = [], emails = {};
            var as = __minisAll('a[href]');
            for (var i = 0; i < as.length && links.length < 300; i++) {
                links.push({href: as[i].href, text: (as[i].textContent || '').trim().slice(0, 60)});
            }
            var fs = document.forms;
            for (var i = 0; i < fs.length && forms.length < 50; i++) {
                var f = fs[i], fields = [];
                for (var j = 0; j < f.elements.length && fields.length < 40; j++) {
                    var el = f.elements[j];
                    fields.push({name: el.name || '', type: (el.type || el.tagName || '').toLowerCase()});
                }
                forms.push({action: abs(f.getAttribute('action') || location.href),
                            method: (f.method || 'get').toUpperCase(), fields: fields});
            }
            var ss = __minisAll('script[src]');
            for (var i = 0; i < ss.length && scripts.length < 60; i++) {
                scripts.push(abs(ss[i].getAttribute('src')));
            }
            var text = '';
            var inl = __minisAll('script:not([src])');
            for (var i = 0; i < inl.length; i++) { text += (inl[i].textContent || '') + '\n'; }
            var rules = [
                ['path', /["'](\/(?:api|v\d|rest|graphql|admin|internal|service|user|order|upload|auth|login)[A-Za-z0-9_\-\/\.]*)["']/g],
                ['url', /https?:\/\/[A-Za-z0-9\.\-_]+(?::\d+)?[A-Za-z0-9_\-\.\/\?=&%]*/g],
                ['secret', /["'](?:token|secret|apiKey|apikey|accessKey|password)["']\s*[:=]\s*["'][^"']{6,}["']/g]
            ];
            for (var r = 0; r < rules.length; r++) {
                var name = rules[r][0], re = rules[r][1], hit = [];
                var m;
                while ((m = re.exec(text)) !== null && hit.length < 80) {
                    var v = m[1] || m[0];
                    if (hit.indexOf(v) === -1) { hit.push(v); }
                }
                if (hit.length) { endpoints[name] = hit; }
            }
            var w = document.createTreeWalker(document.documentElement, NodeFilter.SHOW_COMMENT, null);
            while (w.nextNode() && comments.length < 30) {
                var c = (w.currentNode.nodeValue || '').trim();
                if (c.length > 3) { comments.push(c.slice(0, 200)); }
            }
            var resources = [];
            try {
                performance.getEntriesByType('resource').forEach(function(e) {
                    if (resources.length < 200) { resources.push(e.name); }
                });
            } catch (e) {}
            var meta = {};
            var ms = __minisAll('meta[name],meta[property]');
            for (var i = 0; i < ms.length && i < 40; i++) {
                var k = ms[i].getAttribute('name') || ms[i].getAttribute('property');
                if (k) { meta[k] = (ms[i].getAttribute('content') || '').slice(0, 200); }
            }
            var storage = {local: [], session: []};
            try { for (var i = 0; i < localStorage.length && i < 40; i++) { storage.local.push(localStorage.key(i)); } } catch (e) {}
            try { for (var i = 0; i < sessionStorage.length && i < 40; i++) { storage.session.push(sessionStorage.key(i)); } } catch (e) {}
            var cookies = [];
            try {
                document.cookie.split(';').forEach(function(p) {
                    var n = p.split('=')[0].trim();
                    if (n && cookies.length < 40) { cookies.push(n); }
                });
            } catch (e) {}
            var iframes = [];
            var ifs = __minisAll('iframe[src]');
            for (var i = 0; i < ifs.length && iframes.length < 30; i++) { iframes.push(abs(ifs[i].getAttribute('src'))); }
            return JSON.stringify({
                url: location.href, title: document.title, links: links, forms: forms,
                scripts: scripts, endpoints: endpoints, comments: comments, meta: meta,
                resources: resources, storage: storage, cookieNames: cookies, iframes: iframes
            });
        })()
    """.trimIndent())

    fun getPageInfo(): String = guardedRead("""
        (function() {
            return JSON.stringify({
                url: window.location.href,
                title: document.title,
                scrollY: window.scrollY,
                scrollHeight: document.body ? document.body.scrollHeight : (document.documentElement ? document.documentElement.scrollHeight : 0),
                viewportWidth: window.innerWidth,
                viewportHeight: window.innerHeight,
                readyState: document.readyState,
                forms: document.forms.length,
                links: document.links.length,
                images: document.images.length
            });
        })()
    """.trimIndent(), requiresBody = false)


    // -- Get Backbone --
    fun getBackbone(maxDepth: Int): String = guardedRead("""
        (function() {
            var MAX_DEPTH = $maxDepth;
            var MERGE_THRESHOLD = 10;
            var MIN_SIZE = 8;
            function isVisible(el) {
                if (!el.getBoundingClientRect) return false;
                var st = window.getComputedStyle(el);
                if (st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0') return false;
                var r = el.getBoundingClientRect();
                return r.width >= MIN_SIZE && r.height >= MIN_SIZE;
            }
            var SEMANTIC_TAGS = new Set(['IMG','SVG','VIDEO','CANVAS','INPUT','TEXTAREA','BUTTON','A','SELECT','IFRAME']);
            var SKIP_TAGS = new Set(['SCRIPT','STYLE','NOSCRIPT','BR','HR','META','LINK','TEMPLATE']);
            function isLeaf(el) {
                if (SKIP_TAGS.has(el.tagName)) return false;
                if (SEMANTIC_TAGS.has(el.tagName)) return true;
                var children = el.children;
                for (var i = 0; i < children.length; i++) {
                    if (!SKIP_TAGS.has(children[i].tagName) && isVisible(children[i])) return false;
                }
                return true;
            }
            function rectsClose(a, b) {
                return Math.abs(a.left - b.left) <= MERGE_THRESHOLD && Math.abs(a.top - b.top) <= MERGE_THRESHOLD &&
                       Math.abs(a.right - b.right) <= MERGE_THRESHOLD && Math.abs(a.bottom - b.bottom) <= MERGE_THRESHOLD;
            }
            function shortSelector(el) {
                if (el.id) return '#' + el.id;
                var path = [];
                var cur = el;
                while (cur && cur !== document.body && cur !== document.documentElement) {
                    if (cur.id) { path.unshift('#' + cur.id); break; }
                    var seg = cur.tagName.toLowerCase();
                    var parent = cur.parentElement;
                    if (parent) {
                        var siblings = parent.children;
                        var sameTag = 0, idx = 0;
                        for (var i = 0; i < siblings.length; i++) {
                            if (siblings[i].tagName === cur.tagName) { sameTag++; if (siblings[i] === cur) idx = sameTag; }
                        }
                        if (sameTag > 1) seg += ':nth-of-type(' + idx + ')';
                    }
                    path.unshift(seg);
                    cur = parent;
                }
                if (path.length > 3 && path[0].charAt(0) === '#') path = [path[0]].concat(path.slice(-2));
                else if (path.length > 2) path = path.slice(-2);
                return path.join(' > ');
            }
            function getText(el) { return ((el.innerText || el.textContent || '').trim()).substring(0, 120); }
            function hasMeaningfulContent(el, rect) {
                if (rect.width < 12 || rect.height < 12) return false;
                if (getText(el).length > 1) return true;
                if (['INPUT','TEXTAREA','SELECT','BUTTON'].indexOf(el.tagName) >= 0) return true;
                if (el.tagName === 'IMG' && rect.width >= 24 && rect.height >= 24) return true;
                if (['VIDEO','CANVAS','IFRAME'].indexOf(el.tagName) >= 0) return true;
                if (el.tagName === 'A' && el.href && el.href.indexOf('javascript:') !== 0) return true;
                return false;
            }
            var allEls = document.body.querySelectorAll('*');
            var leaves = [];
            for (var i = 0; i < allEls.length; i++) {
                var el = allEls[i];
                if (isVisible(el) && isLeaf(el)) {
                    var r = el.getBoundingClientRect();
                    if (hasMeaningfulContent(el, r)) leaves.push(el);
                }
            }
            var seen = new Set();
            var representatives = [];
            var mergedCount = 0;
            for (var i = 0; i < leaves.length; i++) {
                var rep = leaves[i];
                var cur = rep.parentElement;
                while (cur && cur !== document.body && cur !== document.documentElement) {
                    if (!isVisible(cur)) break;
                    if (rectsClose(rep.getBoundingClientRect(), cur.getBoundingClientRect())) { rep = cur; mergedCount++; }
                    else break;
                    cur = cur.parentElement;
                }
                if (!seen.has(rep)) { seen.add(rep); representatives.push(rep); }
            }
            var ancestorMap = new Map();
            for (var i = 0; i < representatives.length; i++) {
                var cur = representatives[i].parentElement;
                var depth = 0;
                while (cur && cur !== document.body && cur !== document.documentElement && depth < 6) {
                    if (!ancestorMap.has(cur)) ancestorMap.set(cur, 0);
                    ancestorMap.set(cur, ancestorMap.get(cur) + 1);
                    cur = cur.parentElement; depth++;
                }
            }
            var groupNodes = [];
            ancestorMap.forEach(function(count, el) {
                if (count >= 2 && !seen.has(el) && isVisible(el)) { seen.add(el); groupNodes.push(el); }
            });
            var allReps = representatives.concat(groupNodes);
            var nodes = allReps.map(function(el) {
                var r = el.getBoundingClientRect();
                var info = {el: el, tag: el.tagName, rect: {x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height)}, area: r.width * r.height, children: [], isGroup: groupNodes.indexOf(el) >= 0};
                if (el.id) info.id = el.id;
                var cn = el.className && typeof el.className === 'string' ? el.className.trim().split(/\s+/).slice(0, 2).join(' ') : '';
                if (cn) info.className = cn;
                info.selector = shortSelector(el);
                if (!info.isGroup) { var txt = getText(el); if (txt) info.text = txt; }
                if (el.tagName === 'IMG') { info.src = (el.src || '').substring(0, 120); info.imgSize = el.naturalWidth + 'x' + el.naturalHeight; }
                if (el.tagName === 'A' && el.href && el.href.indexOf('javascript:') !== 0) {
                    try { var u = new URL(el.href); info.href = u.pathname + (u.search ? u.search.substring(0, 40) : ''); } catch(e) { info.href = el.href.substring(0, 80); }
                }
                // [T-android-browser-password-redact] A password field's value is
                // redacted at capture, so the plaintext never enters the node tree
                // (and never reaches the model). Whether it is filled is still
                // reported: the agent needs that to drive a login form. iOS parity
                // (BrowserUseJavaScript.swift).
                if (['INPUT','TEXTAREA','SELECT'].indexOf(el.tagName) >= 0) { info.inputType = el.type || null; if (el.value) info.value = (el.type === 'password') ? '[redacted]' : el.value.substring(0, 60); if (el.placeholder) info.placeholder = el.placeholder.substring(0, 60); }
                var role = el.getAttribute('role'); if (role) info.role = role;
                return info;
            });
            nodes.sort(function(a, b) { return b.area - a.area; });
            function domContains(a, b) { return a.el.contains(b.el); }
            var roots = [];
            for (var i = 0; i < nodes.length; i++) {
                var node = nodes[i]; var bestParent = null; var bestArea = Infinity;
                for (var j = 0; j < i; j++) {
                    if (nodes[j].el !== node.el && domContains(nodes[j], node) && nodes[j].area < bestArea) { bestParent = nodes[j]; bestArea = nodes[j].area; }
                }
                if (bestParent) bestParent.children.push(node); else roots.push(node);
            }
            function prune(node) {
                for (var i = 0; i < node.children.length; i++) prune(node.children[i]);
                if (node.isGroup && node.children.length === 1 && !node.text) {
                    var child = node.children[0];
                    node.children = child.children;
                    if (child.text && !node.text) node.text = child.text;
                    if (child.href && !node.href) node.href = child.href;
                    if (child.src) { node.src = child.src; node.imgSize = child.imgSize; }
                    if (!node.id && child.id) node.id = child.id;
                    node.tag = child.tag; node.selector = child.selector; node.isGroup = false;
                }
                node.children = node.children.filter(function(c) { return !(c.isGroup && c.children.length === 0 && !c.text); });
            }
            for (var i = 0; i < roots.length; i++) prune(roots[i]);
            roots = roots.filter(function(r) { return !(r.isGroup && r.children.length === 0 && !r.text); });
            function trimDepth(node, depth) { if (depth >= MAX_DEPTH) { node.children = []; return; } for (var i = 0; i < node.children.length; i++) trimDepth(node.children[i], depth + 1); }
            for (var i = 0; i < roots.length; i++) trimDepth(roots[i], 1);
            var totalNodes = 0, maxD = 0;
            var sX = window.scrollX || window.pageXOffset || 0;
            var sY = window.scrollY || window.pageYOffset || 0;
            function ser(node, depth) {
                totalNodes++; if (depth > maxD) maxD = depth;
                var o = {tag: node.tag};
                if (node.id) o.id = node.id;
                if (node.className) o.cls = node.className;
                o.sel = node.selector;
                if (node.role) o.role = node.role;
                if (node.text) o.text = node.text;
                if (node.href) o.href = node.href;
                if (node.src) o.img = node.imgSize + ' ' + node.src;
                if (node.inputType !== undefined) o.input = node.inputType + (node.value ? ' val=' + node.value : '') + (node.placeholder ? ' ph=' + node.placeholder : '');
                o.rect = node.rect.x + ',' + node.rect.y + ' ' + node.rect.w + 'x' + node.rect.h;
                o.pageXY = (node.rect.x + sX) + ',' + (node.rect.y + sY);
                if (node.children.length > 0) o.children = node.children.map(function(c) { return ser(c, depth + 1); });
                return o;
            }
            var tree = roots.map(function(r) { return ser(r, 1); });
            return JSON.stringify({backbone: tree, nodeCount: totalNodes, depth: maxD, merged: mergedCount});
        })()
    """.trimIndent())


    // -- Fetch (async IIFE) --
    /**
     * Click by visible label - what a person does. Matches button/link/role
     * elements on normalised text, falling back to the smallest clickable
     * container that carries the label.
     */
    fun clickText(label: String): String = guardedRead("""
        (function() {
            var target = '${jsQuote(label)}'.replace(/\s+/g, '').toLowerCase();
            var cands = __minisAll('button,a,[role=button],input[type=submit],input[type=button],label,summary,li,span,div', 4000);
            var best = null, bestScore = 1e9;
            for (var i = 0; i < cands.length; i++) {
                var el = cands[i];
                var t = __minisText(el).replace(/\s+/g, '').toLowerCase();
                if (!t || t.indexOf(target) < 0) continue;
                if (el.offsetWidth < 4 || el.offsetHeight < 4) continue;
                var score = t.length - target.length;
                if (el.tagName === 'BUTTON' || el.tagName === 'A') score -= 6;
                if (score < bestScore) { bestScore = score; best = el; }
            }
            if (!best) return JSON.stringify({error: 'No element labelled "' + '${jsQuote(label)}' + '"', retryable: true});
            var pos = __minisReveal(best);
            var occluded = __minisOccluded(best);
            best.dispatchEvent(new MouseEvent('mouseover', {bubbles: true, cancelable: true, view: window}));
            best.dispatchEvent(new MouseEvent('mousedown', {bubbles: true, cancelable: true, view: window}));
            best.dispatchEvent(new MouseEvent('mouseup', {bubbles: true, cancelable: true, view: window}));
            best.click();
            return JSON.stringify({clicked: true, byText: '${jsQuote(label)}', tag: best.tagName, text: __minisText(best).substring(0, 100), occluded: occluded, x: Math.round(pos.x), y: Math.round(pos.y)});
        })()
    """.trimIndent(), requiresBody = false)

    /** Real key events: Enter submits forms, Escape closes dialogs, arrows move lists. */
    fun press(key: String): String = guardedRead("""
        (function() {
            var KEYS = {
                'ENTER': {key: 'Enter', code: 'Enter', keyCode: 13},
                'TAB': {key: 'Tab', code: 'Tab', keyCode: 9},
                'ESCAPE': {key: 'Escape', code: 'Escape', keyCode: 27},
                'ESC': {key: 'Escape', code: 'Escape', keyCode: 27},
                'SPACE': {key: ' ', code: 'Space', keyCode: 32},
                'BACKSPACE': {key: 'Backspace', code: 'Backspace', keyCode: 8},
                'ARROWDOWN': {key: 'ArrowDown', code: 'ArrowDown', keyCode: 40},
                'ARROWUP': {key: 'ArrowUp', code: 'ArrowUp', keyCode: 38},
                'ARROWLEFT': {key: 'ArrowLeft', code: 'ArrowLeft', keyCode: 37},
                'ARROWRIGHT': {key: 'ArrowRight', code: 'ArrowRight', keyCode: 39}
            };
            var name = '${jsQuote(key)}'.toUpperCase().replace(/[\s_-]/g, '');
            var def = KEYS[name];
            if (!def) return JSON.stringify({error: 'Unsupported key: ' + '${jsQuote(key)}', supported: Object.keys(KEYS)});
            var el = document.activeElement || document.body;
            function send(type) {
                var ev = new KeyboardEvent(type, {key: def.key, code: def.code, keyCode: def.keyCode, which: def.keyCode, bubbles: true, cancelable: true});
                el.dispatchEvent(ev);
            }
            send('keydown'); send('keypress'); send('keyup');
            if (name === 'ENTER' && el.form && !el.form.__minisSubmitted) {
                try { el.form.__minisSubmitted = true; el.form.requestSubmit ? el.form.requestSubmit() : el.form.submit(); } catch (e) {}
            }
            return JSON.stringify({pressed: name, on: el.tagName});
        })()
    """.trimIndent(), requiresBody = false)

    /** <select> never reacts to a click: set the value and fire change. */
    fun selectOption(selector: String, option: String): String = guardedRead("""
        (function() {
            var el = __minisQuery('${jsQuote(selector)}');
            if (!el) return JSON.stringify({error: 'Element not found: ${jsQuote(selector)}', retryable: true});
            if (el.tagName !== 'SELECT') return JSON.stringify({error: 'Not a <select>: ' + el.tagName});
            var want = '${jsQuote(option)}'.replace(/\s+/g, '').toLowerCase();
            var chosen = null;
            for (var i = 0; i < el.options.length; i++) {
                var o = el.options[i];
                var t = ((o.text || '') + '').replace(/\s+/g, '').toLowerCase();
                var v = ((o.value || '') + '').replace(/\s+/g, '').toLowerCase();
                if (t === want || v === want) { chosen = o; break; }
                if (!chosen && (t.indexOf(want) >= 0 || v.indexOf(want) >= 0)) chosen = o;
            }
            if (!chosen) return JSON.stringify({error: 'No option "' + '${jsQuote(option)}' + '"', options: el.options.length});
            el.value = chosen.value;
            el.selectedIndex = chosen.index;
            el.dispatchEvent(new Event('input', {bubbles: true}));
            el.dispatchEvent(new Event('change', {bubbles: true}));
            return JSON.stringify({selected: chosen.text, value: chosen.value, index: chosen.index});
        })()
    """.trimIndent(), requiresBody = false)

    /**
     * One synchronous sample of "is the page still busy": readiness, element
     * count, resource count and a text fingerprint. The caller polls it, so no
     * Promise ever has to cross the JS bridge.
     */
    fun idleProbe(): String = guardedRead("""
        (function() {
            var b = document.body;
            var els = b ? b.querySelectorAll('*') : [];
            var t = 0;
            for (var i = 0; i < els.length && i < 400; i += 5) {
                t += (els[i].textContent || '').length;
            }
            var res = (performance.getEntriesByType ? performance.getEntriesByType('resource').length : 0);
            return JSON.stringify({
                readyState: document.readyState,
                nodes: els.length,
                resources: res,
                sig: els.length + ':' + t + ':' + res,
                url: String(location.href).substring(0, 200)
            });
        })()
    """.trimIndent(), requiresBody = false)

    /**
     * 一次抓取最多带走 24MB。超过这个量级，bytes 会先在 WebView 里变成 base64（体积 ×1.37），
     * 再穿过 JS 桥，再被 Kotlin 解码一次——三次驻留内存，够把中端机直接 OOM 掉。
     * 更大的文件不该走浏览器：让模型改用 shell 的 curl -o，写到 workspace。
     */
    const val MAX_FETCH_BYTES = 24 * 1024 * 1024

    private const val FETCH_LIMIT_LABEL = "24MB"

    fun fetch(url: String): String {
        val escaped = url.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        return """
            (async function() {
                try {
                    const limit = $MAX_FETCH_BYTES;
                    const resp = await fetch("$escaped");
                    const declared = Number(resp.headers.get('content-length') || '0');
                    if (declared > limit) {
                        return JSON.stringify({
                            error: 'body is ' + declared + ' bytes, over the $FETCH_LIMIT_LABEL limit; ' +
                                'download it with curl -o inside the sandbox instead',
                            size: declared, tooLarge: true, contentType: resp.headers.get('content-type') || ''
                        });
                    }
                    const buf = await resp.arrayBuffer();
                    if (buf.byteLength > limit) {
                        return JSON.stringify({
                            error: 'body is ' + buf.byteLength + ' bytes, over the $FETCH_LIMIT_LABEL limit; ' +
                                'download it with curl -o inside the sandbox instead',
                            size: buf.byteLength, tooLarge: true, contentType: resp.headers.get('content-type') || ''
                        });
                    }
                    const bytes = new Uint8Array(buf);
                    // 分块拼再 join：逐字符 += 在大文件上是二次复杂度，几十 MB 会卡满主线程。
                    const chunks = [];
                    const CHUNK = 0x8000;
                    for (let i = 0; i < bytes.length; i += CHUNK) {
                        chunks.push(String.fromCharCode.apply(null, bytes.subarray(i, i + CHUNK)));
                    }
                    const b64 = btoa(chunks.join(''));
                    return JSON.stringify({
                        base64: b64,
                        contentType: resp.headers.get('content-type') || '',
                        contentDisposition: resp.headers.get('content-disposition') || '',
                        status: resp.status,
                        url: resp.url,
                        size: bytes.length
                    });
                } catch(e) {
                    return JSON.stringify({error: e.message});
                }
            })()
        """.trimIndent()
    }
}

object BrowserJSResult {

    const val NO_RESULT_ERROR =
        "JavaScript error: the page script stopped without returning a result. " +
            "Android WebView does not report the exception, so the reason is unknown - " +
            "often the page was mid-navigation or is not an HTML page. Call get_page_info, then retry."

    fun decode(callbackValue: String?): String? {
        if (callbackValue == null || callbackValue == "null") return null
        if (callbackValue.length >= 2 && callbackValue.startsWith("\"") && callbackValue.endsWith("\"")) {
            return try {
                org.json.JSONObject("{\"v\":$callbackValue}").getString("v")
            } catch (_: Exception) {
                callbackValue
            }
        }
        return callbackValue
    }

    sealed interface Outcome {
        data object NoResult : Outcome
        data class ScriptError(val message: String) : Outcome
        data class Json(val json: org.json.JSONObject) : Outcome
        data class Text(val text: String) : Outcome
    }

    fun classify(decoded: String?): Outcome {
        if (decoded == null) return Outcome.NoResult
        val json = try { org.json.JSONObject(decoded) } catch (_: Exception) { null }
            ?: return Outcome.Text(decoded)
        return if (json.has("error")) Outcome.ScriptError(json.getString("error")) else Outcome.Json(json)
    }

    fun syntaxErrorMessage(detail: String?): String = when {
        detail != null && detail.startsWith("SyntaxError") ->
            "JavaScript error: the script does not parse, so it never ran - $detail"
        detail == "" ->
            "JavaScript error: the script did not run. It compiles on its own, so either the page navigated " +
                "away while it was injected, or the script breaks out of execute_js's async wrapper " +
                "(e.g. a stray `})`). Retry, or simplify the script."
        else ->
            "JavaScript error: the script does not parse, so it never ran (a syntax error; this page " +
                "does not report the details). Check for unbalanced braces, parentheses or quotes."
    }
}
