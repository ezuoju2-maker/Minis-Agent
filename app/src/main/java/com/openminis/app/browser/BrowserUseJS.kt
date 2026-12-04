package com.openminis.app.browser

object BrowserUseJS {

    fun guardedRead(iife: String, requiresBody: Boolean = true): String = """
(function() {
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
            var el = document.querySelector('${jsQuote(selector)}');
            if (!el) return JSON.stringify({error: 'Element not found: ${jsQuote(selector)}'});
            if (el.disabled) return JSON.stringify({error: 'Element is disabled', tag: el.tagName});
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
            return JSON.stringify({clicked: true, tag: el.tagName, text: (el.innerText || '').substring(0, 100)});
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
            var el = document.querySelector('${jsQuote(selector)}');
            if (!el) return JSON.stringify({error: 'Element not found: ${jsQuote(selector)}'});
            try { el.scrollIntoView({block: 'center', inline: 'center'}); } catch(e) { el.scrollIntoView(); }
            try { el.focus(); } catch(e) {}
            var t = '${jsQuote(text)}';
            var isField = el.tagName === 'INPUT' || el.tagName === 'TEXTAREA';
            var isCE = el.isContentEditable;
            if (isField) {
                var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                var setter = Object.getOwnPropertyDescriptor(proto, 'value');
                if (setter && setter.set) setter.set.call(el, t); else el.value = t;
            } else if (isCE) {
                var sel = window.getSelection();
                var range = document.createRange();
                range.selectNodeContents(el);
                sel.removeAllRanges();
                sel.addRange(range);
                document.execCommand('insertText', false, t);
            } else {
                el.textContent = t;
            }
            // 一个 input 事件就够：先整体写值再逐字符补发 input，会让 React/Vue 受控组件把同一段文字再追加一遍
            el.dispatchEvent(new InputEvent('input', {bubbles: true, cancelable: true, inputType: 'insertText', data: t}));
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
            var now = isField ? el.value : (isCE ? el.innerText : el.textContent);
            return JSON.stringify({typed: true, tag: el.tagName, value: String(now || '').substring(0, 80), length: t.length});
        })()
    """.trimIndent(), requiresBody = false)


    /**
     * 定位一个元素并给出「能不能点」的判断：滚到视口中间、算中心点、
     * 用 elementFromPoint 看有没有被弹层盖住。返回的 vw/vh 用来把 CSS 坐标换算成视图坐标。
     */
    fun elementPoint(selector: String): String = guardedRead("""
        (function() {
            var el = document.querySelector('${jsQuote(selector)}');
            if (!el) return JSON.stringify({found: false});
            try { el.scrollIntoView({block: 'center', inline: 'center'}); } catch(e) { try { el.scrollIntoView(); } catch(e2) {} }
            var r = el.getBoundingClientRect();
            var cx = r.left + r.width / 2;
            var cy = r.top + r.height / 2;
            var top = null;
            try { top = document.elementFromPoint(cx, cy); } catch(e) {}
            var covered = !(top === el || (top && el.contains(top)) || (top && top.contains(el)));
            var st = window.getComputedStyle(el);
            var visible = st.display !== 'none' && st.visibility !== 'hidden' &&
                parseFloat(st.opacity || '1') > 0.05 && r.width > 1 && r.height > 1;
            return JSON.stringify({
                found: true, x: cx, y: cy, w: r.width, h: r.height,
                vw: window.innerWidth, vh: window.innerHeight,
                visible: visible, covered: covered, enabled: !el.disabled,
                tag: el.tagName, text: ((el.innerText || el.textContent || '') + '').trim().substring(0, 60)
            });
        })()
    """.trimIndent(), requiresBody = false)


    /** 轻量页面指纹：点完拿它比对，判断这次点击到底有没有让页面变。 */
    fun pageFingerprint(): String = guardedRead("""
        (function() {
            var t = (document.body && document.body.innerText) || '';
            var h = 0;
            var step = Math.max(1, Math.floor(t.length / 2000));
            for (var i = 0; i < t.length; i += step) { h = (h * 31 + t.charCodeAt(i)) | 0; }
            return JSON.stringify({
                url: location.href, title: document.title, h: h, len: t.length,
                sh: (document.body && document.body.scrollHeight) || 0
            });
        })()
    """.trimIndent(), requiresBody = false)


    /** Markdown 正文抽取：标题层级、链接、列表、代码块、表格都保留，比纯文本更适合喂模型。 */
    fun getMarkdown(): String = guardedRead("""
        (function() {
            var candidates = ['article', '[role="main"]', 'main', '.post-content', '.article-body',
                              '.entry-content', '#content', '.content', '.markdown-body'];
            var root = null;
            var picked = 'document.body';
            for (var i = 0; i < candidates.length; i++) {
                var el = document.querySelector(candidates[i]);
                if (el && (el.innerText || '').trim().length > 200) { root = el; picked = candidates[i]; break; }
            }
            if (!root) root = document.body;
            var out = [];
            var budget = 900;
            function txt(el) { return ((el.innerText || el.textContent || '') + '').replace(/\s+/g, ' ').trim(); }
            function push(line) { if (line && out.length < budget) out.push(line); }
            function cells(tr) {
                var cs = tr.children || [];
                var parts = [];
                for (var i = 0; i < cs.length; i++) { parts.push(txt(cs[i]).replace(/\|/g, '/')); }
                return '| ' + parts.join(' | ') + ' |';
            }
            function walk(node, depth) {
                if (!node || out.length >= budget || depth > 24) return;
                var tag = node.tagName;
                if (!tag) return;
                if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT' || tag === 'SVG' || tag === 'TEMPLATE') return;
                if (tag === 'NAV' || tag === 'FOOTER' || tag === 'ASIDE') return;
                var st = null;
                try { st = window.getComputedStyle(node); } catch(e) {}
                if (st && (st.display === 'none' || st.visibility === 'hidden')) return;
                if (/^H[1-6]$/.test(tag)) {
                    var ht = txt(node);
                    if (ht) { push('\n' + '######'.substring(0, Number(tag.substring(1))) + ' ' + ht + '\n'); return; }
                }
                if (tag === 'P') { var pt = txt(node); if (pt) { push(pt + '\n'); return; } }
                if (tag === 'LI') {
                    var lt = txt(node);
                    if (lt) { push('- ' + lt); return; }
                }
                if (tag === 'PRE') {
                    var code = (node.innerText || '').substring(0, 3000);
                    if (code.trim()) { push('\n```\n' + code.replace(/\n+$/, '') + '\n```\n'); return; }
                }
                if (tag === 'BLOCKQUOTE') { var qt = txt(node); if (qt) { push('> ' + qt + '\n'); return; } }
                if (tag === 'IMG') {
                    var alt = node.getAttribute('alt') || '';
                    var src = (node.currentSrc || node.src || '').substring(0, 160);
                    if (src) push('![' + alt + '](' + src + ')');
                    return;
                }
                if (tag === 'FIGURE') { push(''); }
                if (tag === 'TABLE') {
                    var rows = node.querySelectorAll('tr');
                    var lines = [];
                    for (var i = 0; i < rows.length && i < 40; i++) lines.push(cells(rows[i]));
                    if (lines.length > 0) {
                        push(lines[0]);
                        var sep = [];
                        var headCells = rows[0].children || [];
                        for (var k = 0; k < headCells.length; k++) sep.push('---');
                        push('| ' + sep.join(' | ') + ' |');
                        for (var j = 1; j < lines.length; j++) push(lines[j]);
                        push('');
                    }
                    return;
                }
                if (tag === 'A') {
                    var at = txt(node);
                    var href = node.href || '';
                    if (at && href && href.indexOf('javascript:') !== 0) {
                        if (at.length > 1) { push('[' + at + '](' + href.substring(0, 200) + ')'); return; }
                    }
                }
                if (tag === 'BUTTON') {
                    var bt = txt(node);
                    if (bt) { push('[按钮] ' + bt); return; }
                }
                var kids = node.children || [];
                for (var c = 0; c < kids.length; c++) walk(kids[c], depth + 1);
            }
            walk(root, 0);
            var md = out.join('\n').replace(/\n{3,}/g, '\n\n').trim().substring(0, 18000);
            return JSON.stringify({
                title: document.title, url: location.href, source: picked,
                markdown: md, length: md.length
            });
        })()
    """.trimIndent())


    fun getText(selector: String?): String {
        if (selector != null) {
            val sel = jsQuote(selector)
            return guardedRead("""
                (function() {
                    var el = document.querySelector('$sel');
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
                var found = document.querySelector(candidateSelectors[i]);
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
                    target = document.querySelector(targetSelector);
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
            var el = document.querySelector('${jsQuote(selector)}');
            if (!el) return JSON.stringify({error: 'Element not found: ${jsQuote(selector)}'});
            el.dispatchEvent(new MouseEvent('mouseenter', {bubbles: true}));
            el.dispatchEvent(new MouseEvent('mouseover', {bubbles: true}));
            return JSON.stringify({hovered: true, tag: el.tagName, text: (el.innerText || '').substring(0, 100)});
        })()
    """.trimIndent(), requiresBody = false)


    // -- Find Elements --
    fun findElements(selector: String): String = guardedRead("""
        (function() {
            var els = document.querySelectorAll('${jsQuote(selector)}');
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
            var as = document.querySelectorAll('a[href]');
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
            var ss = document.querySelectorAll('script[src]');
            for (var i = 0; i < ss.length && scripts.length < 60; i++) {
                scripts.push(abs(ss[i].getAttribute('src')));
            }
            var text = '';
            var inl = document.querySelectorAll('script:not([src])');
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
            var ms = document.querySelectorAll('meta[name],meta[property]');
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
            var ifs = document.querySelectorAll('iframe[src]');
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
            var MIN = 8, MAX_SCAN = 6000, MAX_NODES = 700;
            var SKIP = ['SCRIPT','STYLE','NOSCRIPT','META','LINK','TEMPLATE','BR','HR'];
            function visible(el) {
                var st; try { st = window.getComputedStyle(el); } catch(e) { return true; }
                if (st.display === 'none' || st.visibility === 'hidden') return false;
                var op = parseFloat(st.opacity || '1');
                return !(op <= 0.05);
            }
            function collect(root, ox, oy, depth, out) {
                if (!root || depth > 5 || out.length >= MAX_SCAN) return;
                var all;
                try { all = root.querySelectorAll('*'); } catch(e) { return; }
                for (var i = 0; i < all.length && out.length < MAX_SCAN; i++) {
                    var el = all[i];
                    if (SKIP.indexOf(el.tagName) >= 0) continue;
                    var r; try { r = el.getBoundingClientRect(); } catch(e) { continue; }
                    var x = r.left + ox, y = r.top + oy, w = r.width, h = r.height;
                    if (w >= MIN && h >= MIN && visible(el)) {
                        out.push({el: el, x: x, y: y, w: w, h: h, frame: (depth > 0)});
                    }
                    var sr = null; try { sr = el.shadowRoot; } catch(e) {}
                    if (sr) collect(sr, ox, oy, depth + 1, out);
                    if (el.tagName === 'IFRAME') {
                        var doc = null; try { doc = el.contentDocument; } catch(e) {}
                        if (doc && doc.body) collect(doc, x, y, depth + 1, out);
                    }
                }
            }
            var raw = [];
            if (document.body) collect(document.body, 0, 0, 0, raw);

            function shortSelector(el) {
                if (el.id) return '#' + el.id;
                var path = [], cur = el;
                while (cur && cur.parentElement && cur.tagName !== 'BODY' && cur.tagName !== 'HTML') {
                    if (cur.id) { path.unshift('#' + cur.id); break; }
                    var seg = cur.tagName.toLowerCase();
                    var parent = cur.parentElement;
                    if (parent) {
                        var sib = parent.children, same = 0, idx = 0;
                        for (var i = 0; i < sib.length; i++) {
                            if (sib[i].tagName === cur.tagName) { same++; if (sib[i] === cur) idx = same; }
                        }
                        if (same > 1) seg += ':nth-of-type(' + idx + ')';
                    }
                    path.unshift(seg);
                    cur = parent;
                }
                if (path.length > 3) path = path.slice(-3);
                return path.join(' > ');
            }

            var list = [], seen = new Set();
            for (var i = 0; i < raw.length && list.length < MAX_NODES; i++) {
                var it = raw[i], el = it.el;
                if (seen.has(el)) continue;
                var text = ((el.innerText || el.textContent || '') + '').replace(/\s+/g, ' ').trim().substring(0, 200);
                var tag = el.tagName;
                var semantic = ['IMG','SVG','VIDEO','CANVAS','INPUT','TEXTAREA','BUTTON','A','SELECT','IFRAME','LI'].indexOf(tag) >= 0;
                var role = null, aria = null, alt = null;
                try {
                    role = el.getAttribute('role');
                    aria = el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.getAttribute('title');
                    alt = el.getAttribute('alt');
                } catch(e) {}
                if (!semantic && !role && !text && !aria && !alt) continue;
                if (!semantic && !role && text.length < 2) continue;
                seen.add(el);
                list.push({el: el, x: it.x, y: it.y, w: it.w, h: it.h, area: it.w * it.h,
                           text: text, tag: tag, role: role, aria: aria, alt: alt, frame: it.frame});
            }

            list.sort(function(a, b) { return b.area - a.area; });
            var nodes = list.map(function(o) { return {o: o, children: []}; });
            function holds(a, b) {
                var cx = b.x + b.w / 2, cy = b.y + b.h / 2;
                return a.x - 1 <= cx && cx <= a.x + a.w + 1 && a.y - 1 <= cy && cy <= a.y + a.h + 1;
            }
            var roots = [];
            for (var i = 0; i < nodes.length; i++) {
                var best = null, bestArea = Infinity;
                for (var j = 0; j < i; j++) {
                    if (nodes[j].o.area > nodes[i].o.area && nodes[j].o.area < bestArea && holds(nodes[j].o, nodes[i].o)) {
                        best = nodes[j]; bestArea = nodes[j].o.area;
                    }
                }
                if (best) best.children.push(nodes[i]); else roots.push(nodes[i]);
            }
            function trim(node, depth) {
                if (depth >= MAX_DEPTH) { node.children = []; return; }
                for (var i = 0; i < node.children.length; i++) trim(node.children[i], depth + 1);
            }
            for (var i = 0; i < roots.length; i++) trim(roots[i], 1);

            var sX = window.scrollX || window.pageXOffset || 0;
            var sY = window.scrollY || window.pageYOffset || 0;
            var total = 0, maxD = 0, frames = 0;
            function ser(node, depth) {
                total++; if (depth > maxD) maxD = depth;
                var o = node.o;
                var out = {tag: o.tag};
                if (o.el.id) out.id = o.el.id;
                var cls = o.el.className && typeof o.el.className === 'string' ? o.el.className.trim().split(/\s+/).slice(0, 2).join(' ') : '';
                if (cls) out.cls = cls;
                if (o.role) out.role = o.role;
                if (o.aria) out.aria = o.aria;
                if (o.alt) out.alt = o.alt;
                if (o.text) out.text = o.text;
                if (o.frame) out.frame = true;
                if (!o.frame) { try { out.sel = shortSelector(o.el); } catch(e) {} }
                var href = null; try { href = o.el.href || null; } catch(e) {}
                if (href && String(href).indexOf('javascript:') !== 0) out.href = String(href).substring(0, 200);
                if (o.tag === 'IMG') {
                    try { out.img = (o.el.naturalWidth || 0) + 'x' + (o.el.naturalHeight || 0) + ' ' + String(o.el.currentSrc || o.el.src || '').substring(0, 120); } catch(e) {}
                }
                if (o.tag === 'INPUT' || o.tag === 'TEXTAREA' || o.tag === 'SELECT') {
                    var typ = null, val = null, ph = null;
                    try {
                        typ = o.el.type || null;
                        val = o.el.value ? (o.el.type === 'password' ? '[redacted]' : String(o.el.value).substring(0, 60)) : null;
                        ph = o.el.placeholder || null;
                    } catch(e) {}
                    out.input = (typ || 'text') + (val ? ' val=' + val : '') + (ph ? ' ph=' + ph : '');
                }
                out.rect = Math.round(o.x) + ',' + Math.round(o.y) + ' ' + Math.round(o.w) + 'x' + Math.round(o.h);
                out.pageXY = Math.round(o.x + sX) + ',' + Math.round(o.y + sY);
                if (node.children.length > 0) out.children = node.children.map(function(c) { return ser(c, depth + 1); });
                return out;
            }
            var tree = roots.map(function(r) { return ser(r, 1); });
            for (var i = 0; i < raw.length; i++) if (raw[i].frame) frames++;
            return JSON.stringify({backbone: tree, nodeCount: total, depth: maxD, frames: frames});
        })()
    """.trimIndent())


    // -- Fetch (async IIFE) --
    fun fetch(url: String): String {
        val escaped = url.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        return """
            (async function() {
                try {
                    const resp = await fetch("$escaped");
                    const buf = await resp.arrayBuffer();
                    const bytes = new Uint8Array(buf);
                    let binary = '';
                    for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
                    const b64 = btoa(binary);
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
