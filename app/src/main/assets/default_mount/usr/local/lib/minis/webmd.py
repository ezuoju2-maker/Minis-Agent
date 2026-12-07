#!/usr/bin/env python3
"""minis-web — 网页转 Markdown，落盘可引用（Firecrawl 的本地平替，零依赖）"""
import html as htmllib
import os
import re
import sys
import time
from html.parser import HTMLParser

# The UA identifies MinisWebFetch honestly instead of impersonating a person's
# Chrome on Android. The fetch itself now goes through webguard (SSRF, DNS
# rebinding, redirect re-validation, bounded reads, robots and audit).
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import webguard  # noqa: E402

UA = webguard.USER_AGENT
OUT_DEFAULT = "/var/minis/web"
# One policy + one pacer per CLI process: the 24h robots cache and the
# per-host pacing survive across a `batch` / multi-URL `extract` run instead of
# being rebuilt on every URL.
_ROBOTS = webguard.RobotsPolicy()
_PACER = webguard.HostPacer()
SKIP = {"script", "style", "noscript", "svg", "canvas", "form", "iframe", "template",
        "nav", "header", "footer", "aside"}
BLOCK = {"p", "div", "section", "article", "main", "header", "footer", "tr", "ul", "ol",
         "table", "blockquote", "figure", "figcaption", "dd", "dt"}


def fetch(url, timeout=25):
    """Fetch one page through the shared outbound policy.

    Back-compat: callers still get `(final_url, text, content_type)`. Refusals
    raise `webguard.WebFetchError` with a stable code, which `main()` renders as
    `fail <url>: CODE: reason`. The audit line goes to stderr so stdout stays
    valid JSON for `extract` / plain Markdown for `text`.
    """
    cap = int(os.environ.get("MINIS_WEB_MAX_BYTES", "0") or 0) or webguard.DEFAULT_MAX_BYTES
    result = webguard.safe_fetch(
        url,
        timeout_ms=int(timeout * 1000),
        max_bytes=max(1024, min(cap, 20 * 1024 * 1024)),
        robots=_ROBOTS, pacer=_PACER, enforce_robots=True,
        audit_sink=lambda line: print(line, file=sys.stderr),
    )
    return result.as_tuple()


class MD(HTMLParser):
    def __init__(self, base):
        super().__init__(convert_charrefs=True)
        self.base = base
        self.out = []
        self.skip = 0
        self.pre = 0
        self.href = None
        self.link_text = []
        self.title = ""
        self.in_title = False
        self.desc = ""
        self.article_depth = 0
        self.main_depth = 0
        self.collect_article = 0
        self.lines = []
        self.buf = []
        self.list_depth = 0

    # -- helpers
    def _flush(self):
        s = "".join(self.buf)
        s = re.sub(r"[ \t\u00a0]+", " ", s).strip()
        self.buf = []
        if s:
            self.lines.append(s)

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag == "title":
            self.in_title = True
        if tag in SKIP:
            self.skip += 1
            return
        if tag == "meta" and (a.get("name") or "").lower() in ("description", "og:description"):
            self.desc = self.desc or (a.get("content") or "").strip()
        if tag == "article":
            self.article_depth += 1
        if tag == "main":
            self.main_depth += 1
        if tag in ("h1", "h2", "h3", "h4", "h5", "h6"):
            self._flush()
            self.lines.append("#" * int(tag[1]) + " ")
            self.buf.append("")
        elif tag == "p" or tag in BLOCK:
            self._flush()
        elif tag == "br":
            self._flush()
        elif tag in ("ul", "ol"):
            self._flush()
            self.list_depth += 1

        if tag == "li":
            self._flush()
            self.buf.append("  " * max(0, self.list_depth - 1) + "- ")
        elif tag == "blockquote":
            self._flush()
            self.buf.append("> ")
        elif tag in ("strong", "b"):
            self.buf.append("**")
        elif tag in ("em", "i"):
            self.buf.append("*")
        elif tag == "code" and not self.pre:
            self.buf.append("`")
        elif tag == "pre":
            self._flush()
            self.pre += 1
            self.lines.append("```")
        elif tag == "a":
            self.href = a.get("href")
            self.link_text = []
        elif tag == "img":
            src = a.get("src") or ""
            alt = (a.get("alt") or "").strip()
            if src:
                self.buf.append(f"![{alt}]({self._abs(src)})")

    def handle_startendtag(self, tag, attrs):
        self.handle_starttag(tag, attrs)

    def handle_endtag(self, tag):
        if tag == "title":
            self.in_title = False
        if tag in SKIP:
            self.skip = max(0, self.skip - 1)
            return
        if tag == "article":
            self.article_depth = max(0, self.article_depth - 1)
        if tag == "main":
            self.main_depth = max(0, self.main_depth - 1)
        if tag in ("h1", "h2", "h3", "h4", "h5", "h6", "p", "li", "blockquote") or tag in BLOCK:
            self._flush()
        if tag in ("ul", "ol"):
            self.list_depth = max(0, self.list_depth - 1)
            self._flush()
        if tag in ("strong", "b"):
            self.buf.append("**")
        elif tag in ("em", "i"):
            self.buf.append("*")
        elif tag == "code" and not self.pre:
            self.buf.append("`")
        elif tag == "pre":
            self._flush()
            self.lines.append("```")
            self.pre = max(0, self.pre - 1)
        elif tag == "a" and self.href is not None:
            text = "".join(self.link_text).strip() or self.href
            href = self._abs(self.href)
            self.buf.append(f"[{text}]({href})")
            self.href = None
            self.link_text = []

    def handle_data(self, data):
        if self.skip:
            return
        if self.in_title:
            self.title += data
            return
        if self.pre:
            for line in data.rstrip("\n").split("\n"):
                self.lines.append("    " + line.strip())
            return
        if self.href is not None:
            self.link_text.append(data)
            return
        self.buf.append(data)

    def _abs(self, url):
        if not url:
            return ""
        if url.startswith(("http://", "https://", "mailto:", "#")):
            return url
        if url.startswith("//"):
            return "https:" + url
        base = self.base
        if url.startswith("/"):
            m = re.match(r"(https?://[^/]+)", base)
            return (m.group(1) if m else base) + url
        return base.rsplit("/", 1)[0] + "/" + url


def main_region(text):
    """挑正文容器：article > main > 全文。"""
    for tag in ("article", "main"):
        m = re.search(r"<%s\b[^>]*>(.*?)</%s>" % (tag, tag), text, re.S | re.I)
        if m and len(m.group(1)) > 400:
            return m.group(1)
    return text


def convert(url):
    final, text, _ctype = fetch(url)
    if "<" not in text[:200]:
        return final, "", text
    t = re.search(r"<title[^>]*>(.*?)</title>", text, re.S | re.I)
    title_hint = htmllib.unescape(t.group(1)).strip() if t else ""
    p = MD(final)
    p.feed(main_region(text))
    p._flush()
    # 拼接：把标题行与正文合并
    lines, cur = [], ""
    for ln in p.lines:
        if re.match(r"^#{1,6} $", ln):
            cur = ln
            continue
        if cur:
            ln = cur + ln
            cur = ""
        lines.append(ln)
    md = []
    blank = 0
    for ln in lines:
        if not ln.strip():
            blank += 1
            continue
        if blank and md:
            md.append("")
        blank = 0
        md.append(ln)
    body = "\n".join(md)
    body = re.sub(r"\n{3,}", "\n\n", body).strip()
    if len(body) < 400 and re.search(r"id=[\"']root[\"']|window\.__|__NEXT_DATA__|data-reactroot", text, re.I):
        print("warn: 正文很短且页面像前端渲染（SPA），静态抓取拿不到内容；"
              "可改用该站的 API/文档源，或在 App 内用 WebView 打开后再保存。", file=sys.stderr)
    return final, (p.title.strip() or title_hint), body


def slugify(title, url):
    s = re.sub(r"[^\w\u4e00-\u9fff\-]+", "-", title or "").strip("-")
    if not s:
        s = re.sub(r"[^\w\-]+", "-", url.split("//")[-1]).strip("-")
    return (s[:60] or "page").lower()


def save(url, outdir, name=None, show=False):
    final, title, body = convert(url)
    if not body.strip():
        print(f"empty content: {url}", file=sys.stderr)
        return None
    os.makedirs(outdir, exist_ok=True)
    base = name or slugify(title, final)
    path = os.path.join(outdir, base + ".md")
    n = 1
    while os.path.exists(path):
        n += 1
        path = os.path.join(outdir, f"{base}-{n}.md")
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(f"# {title or base}\n\n")
        fh.write(f"> 来源: {final}\n> 抓取: {time.strftime('%Y-%m-%d %H:%M')}\n\n")
        fh.write(body + "\n")
    print(f"{path}  {len(body)} chars  {title[:40]}")
    if show:
        print(body[:2000])
    return path


def extract(url):
    final, title, body = convert(url)
    headings = [ln.lstrip("# ").strip() for ln in body.splitlines() if re.match(r"^#{1,6} \S", ln)]
    links = re.findall(r"\[([^\]]{1,80})\]\((https?://[^)\s]+)\)", body)
    codes = len(re.findall(r"^```", body, re.M)) // 2
    paras = len([ln for ln in body.splitlines() if ln.strip() and not ln.startswith(("#", "-", ">", "```", "!"))])
    return {
        "url": final,
        "title": title,
        "chars": len(body),
        "headings": headings[:60],
        "links": [{"text": t, "url": u} for t, u in links[:80]],
        "code_blocks": codes,
        "paragraphs": paras,
        "summary": body[:600],
    }


def main(argv):
    # `--help` is how a caller checks whether a tool exists; it must not look like an error.
    if len(argv) < 3 or argv[1] in ("-h", "--help", "help"):
        print("usage: minis-web to-md <url> [-o 目录] [--name 名字] [--print] | batch <清单文件> [-o 目录] | text <url>")
        return 0 if len(argv) >= 2 and argv[1] in ("-h", "--help", "help") else 1
    cmd, rest = argv[1], argv[2:]
    outdir, name, show, urls = OUT_DEFAULT, None, False, []
    i = 0
    while i < len(rest):
        a = rest[i]
        if a in ("-o", "--out") and i + 1 < len(rest):
            outdir = rest[i + 1]; i += 2
        elif a == "--name" and i + 1 < len(rest):
            name = rest[i + 1]; i += 2
        elif a == "--print":
            show = True; i += 1
        else:
            urls.append(a); i += 1
    if cmd == "extract":
        import json as _json
        out = []
        for u in urls:
            try:
                item = extract(u)
                if name:
                    item["json"] = True
                out.append(item)
            except Exception as e:
                print(f"fail {u}: {e}", file=sys.stderr)
        if show:
            print(_json.dumps(out, ensure_ascii=False, indent=1))
            return 0 if out else 1
        if save_dir := os.environ.get("MINIS_WEB_EXTRACT_DIR"):
            os.makedirs(save_dir, exist_ok=True)
            p = os.path.join(save_dir, slugify(out[0]["title"] if out else "page", urls[0] if urls else "") + ".json")
            with open(p, "w", encoding="utf-8") as fh:
                _json.dump(out, fh, ensure_ascii=False, indent=1)
            print(p)
            return 0
        print(_json.dumps(out, ensure_ascii=False, indent=1))
        return 0 if out else 1
    if cmd == "text":
        for u in urls:
            final, title, body = convert(u)
            print(body)
        return 0
    if cmd == "batch":
        if not urls:
            print("usage: minis-web batch <清单文件>", file=sys.stderr)
            return 2
        with open(urls[0], encoding="utf-8") as fh:
            targets = [ln.strip() for ln in fh if ln.strip() and not ln.startswith("#")]
        ok = 0
        for u in targets:
            try:
                if save(u, outdir):
                    ok += 1
            except Exception as e:
                print(f"fail {u}: {e}", file=sys.stderr)
        print(f"done {ok}/{len(targets)} -> {outdir}")
        return 0
    if cmd in ("to-md", "md", "scrape"):
        if not urls:
            print("usage: minis-web to-md <url>", file=sys.stderr)
            return 2
        rc = 0
        for u in urls:
            try:
                if not save(u, outdir, name, show):
                    rc = 1
            except Exception as e:
                print(f"fail {u}: {e}", file=sys.stderr)
                rc = 1
        return rc
    print(f"unknown command: {cmd}")
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
