#!/usr/bin/env python3
"""minis-poc — 轻量 POC 模板引擎（nuclei 模板子集，纯标准库）。

为什么不用 nuclei：Go 二进制几十 MB，PRoot 里跑不动也不便分发。
这里实现最常用的那部分语法，模板可复用现成的 nuclei yaml。

支持的字段（够用且不承诺全兼容）：
  id / info{name,severity,tags,description} / requests[]{
    method, path[], headers{}, body, raw[],
    matchers-condition: and|or, matchers[]{type, part, words[], regex[], status[], size[], negative, condition}
  }
  stop-at-first-match

用法：
  minis-poc list [--tag x] [--sev high]
  minis-poc show <id>
  minis-poc run <id|all|目录|文件> <target> [-j] [--save] [--var k=v] [--tags x] [--sev high]
  minis-poc new <文件>            生成一个模板骨架
  minis-poc import <url|文件>     导入外部模板（nuclei yaml 直接放进来）
  minis-poc path                  打印模板目录

模板目录：/etc/minis/pocs（可用 MINIS_POC_DIR 覆盖），首次运行自动铺内置模板。
仅用于已获授权的目标。
"""
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request
import ssl
import concurrent.futures as cf

POC_DIR = os.environ.get("MINIS_POC_DIR", "/etc/minis/pocs")
BUILTIN_DIR = os.path.join(POC_DIR, "builtin")
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0 Safari/537.36"
TIMEOUT = 10.0
JSON_OUT = False
RANDSTR = "minis" + "".join(__import__("random").choice("abcdefghijklmnopqrstuvwxyz0123456789") for _ in range(8))


# ---------------------------------------------------------------- 迷你 YAML

def _scalar(s):
    s = s.strip()
    if not s:
        return None
    if s[0] in "\"'" and s[-1] == s[0] and len(s) >= 2:
        return s[1:-1]
    low = s.lower()
    if low in ("true", "yes", "on"):
        return True
    if low in ("false", "no", "off"):
        return False
    if low in ("null", "~"):
        return None
    if s.startswith("[") and s.endswith("]"):
        inner = s[1:-1].strip()
        if not inner:
            return []
        return [_scalar(x) for x in _split_inline(inner)]
    if re.fullmatch(r"-?\d+", s):
        return int(s)
    if re.fullmatch(r"-?\d+\.\d+", s):
        return float(s)
    return s


def _split_inline(s):
    parts, buf, q = [], [], None
    for ch in s:
        if q:
            buf.append(ch)
            if ch == q:
                q = None
        elif ch in "\"'":
            q = ch
            buf.append(ch)
        elif ch == ",":
            parts.append("".join(buf).strip())
            buf = []
        else:
            buf.append(ch)
    if buf:
        parts.append("".join(buf).strip())
    return parts


def parse_yaml(text):
    lines = []
    for raw in text.replace("\t", "  ").splitlines():
        if not raw.strip() or raw.lstrip().startswith("#"):
            continue
        ind = len(raw) - len(raw.lstrip(" "))
        body = raw.strip()
        body = re.sub(r"\s+#.*$", "", body) if "#" in body and not body.startswith("#") else body
        lines.append((ind, body))
    if not lines:
        return {}
    val, _ = _node(lines, 0, lines[0][0])
    return val


def _node(lines, i, ind):
    if i >= len(lines):
        return None, i
    if lines[i][1].startswith("- "):
        return _list(lines, i, ind)
    if lines[i][1] == "-":
        return _list(lines, i, ind)
    return _map(lines, i, ind)


def _map(lines, i, ind):
    d = {}
    while i < len(lines):
        cur_ind, body = lines[i]
        if cur_ind < ind or body.startswith("- "):
            break
        if cur_ind > ind:
            i += 1
            continue
        key, sep, rest = body.partition(":")
        key = key.strip().strip("\"'")
        if not sep:
            i += 1
            continue
        rest = rest.strip()
        i += 1
        if rest:
            d[key] = _scalar(rest)
        else:
            if i < len(lines) and (lines[i][0] > ind or (lines[i][0] == ind and lines[i][1].startswith("-"))):
                d[key], i = _node(lines, i, lines[i][0])
            else:
                d[key] = None
    return d, i


def _list(lines, i, ind):
    arr = []
    while i < len(lines):
        cur_ind, body = lines[i]
        if cur_ind < ind:
            break
        if cur_ind > ind:
            i += 1
            continue
        if not (body.startswith("- ") or body == "-"):
            break
        rest = body[1:].strip()
        i += 1
        if not rest:
            if i < len(lines) and lines[i][0] > ind:
                v, i = _node(lines, i, lines[i][0])
            else:
                v = None
            arr.append(v)
            continue
        if ":" in rest and not rest.startswith(("\"", "'", "[", "{")):
            key, _, val = rest.partition(":")
            item = {}
            val = val.strip()
            if val:
                item[key.strip()] = _scalar(val)
            else:
                if i < len(lines) and lines[i][0] > ind and not lines[i][1].startswith("- "):
                    item[key.strip()], i = _node(lines, i, lines[i][0])
                else:
                    item[key.strip()] = None
            # 同一条目的后续键
            while i < len(lines) and lines[i][0] > ind and not lines[i][1].startswith("- "):
                sub, i = _map(lines, i, lines[i][0])
                item.update(sub or {})
            arr.append(item)
        else:
            arr.append(_scalar(rest))
    return arr, i


# ---------------------------------------------------------------- 模板装载

def _load_file(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            d = parse_yaml(f.read())
    except Exception as e:
        return None, "解析失败 %s: %s" % (path, e)
    if not isinstance(d, dict) or not d.get("id"):
        return None, "缺少 id: " + path
    d.setdefault("info", {})
    if not isinstance(d["info"], dict):
        d["info"] = {}
    d["_path"] = path
    return d, None


def load_templates(spec):
    items = []
    if spec in ("all", "*"):
        roots = [BUILTIN_DIR, POC_DIR]
    elif os.path.isdir(spec):
        roots = [spec]
    elif os.path.exists(spec):
        t, e = _load_file(spec)
        return ([t], [e]) if t else ([], [e])
    else:
        roots = [BUILTIN_DIR, POC_DIR]
    seen = set()
    for root in roots:
        if not os.path.isdir(root):
            continue
        for dirpath, _, names in os.walk(root):
            for n in sorted(names):
                if not n.endswith((".yaml", ".yml")):
                    continue
                t, e = _load_file(os.path.join(dirpath, n))
                if t and t["id"] not in seen:
                    seen.add(t["id"])
                    items.append(t)
    if spec not in ("all", "*") and not os.path.isdir(spec) and not os.path.exists(spec):
        items = [t for t in items if t["id"] == spec or spec in (t["info"].get("tags") or "")]
    return items, []


# ---------------------------------------------------------------- 请求与匹配

def fetch(url, method="GET", headers=None, body=None, timeout=None, follow=False):
    h = {"User-Agent": UA, "Accept": "*/*", "Connection": "close"}
    h.update(headers or {})
    data = body.encode() if isinstance(body, str) else body
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    handlers = [urllib.request.HTTPSHandler(context=ctx)]
    if not follow:
        class _NR(urllib.request.HTTPRedirectHandler):
            def redirect_request(self, *a, **k):
                return None
        handlers.append(_NR())
    op = urllib.request.build_opener(*handlers)
    req = urllib.request.Request(url, data=data, headers=h, method=method)
    started = time.time()
    try:
        r = op.open(req, timeout=timeout or TIMEOUT)
        b = r.read(2 * 1024 * 1024)
        return {"status": r.status, "headers": dict(r.headers), "body": b,
                "elapsed": round(time.time() - started, 3)}
    except urllib.error.HTTPError as e:
        b = e.read(2 * 1024 * 1024) if e.fp else b""
        return {"status": e.code, "headers": dict(e.headers or {}), "body": b,
                "elapsed": round(time.time() - started, 3)}
    except Exception as e:
        return {"status": 0, "headers": {}, "body": b"", "elapsed": 0,
                "error": "%s: %s" % (type(e).__name__, e)}


def _part_text(resp, part):
    body = (resp.get("body") or b"").decode("utf-8", "replace")
    head = "\r\n".join("%s: %s" % (k, v) for k, v in (resp.get("headers") or {}).items())
    if part == "header":
        return head
    if part == "all":
        return head + "\r\n\r\n" + body
    return body


def _dsl(expr, resp, ctx=None):
    body = (resp.get("body") or b"").decode("utf-8", "replace")
    head = "\r\n".join("%s: %s" % (k, v) for k, v in (resp.get("headers") or {}).items())
    import hashlib as _h
    env = {
        "status_code": resp.get("status") or 0,
        "body": body, "header": head, "all": head + body, "content_length": len(body),
        "contains": lambda a, b: str(b) in str(a),
        "icontains": lambda a, b: str(b).lower() in str(a).lower(),
        "regex": lambda p, a: bool(re.search(str(p), str(a), re.I | re.M)),
        "md5": lambda s: _h.md5(str(s).encode()).hexdigest(),
        "len": len, "tolower": lambda s: str(s).lower(), "toupper": lambda s: str(s).upper(),
        "concat": lambda a, b: str(a) + str(b), "trim": lambda s: str(s).strip(),
    }
    for idx, r in enumerate(ctx or [], 1):
        rb = (r.get("body") or b"").decode("utf-8", "replace")
        rh = "\r\n".join("%s: %s" % (k, v) for k, v in (r.get("headers") or {}).items())
        env["status_code_%d" % idx] = r.get("status") or 0
        env["body_%d" % idx] = rb
        env["header_%d" % idx] = rh
        env["duration_%d" % idx] = r.get("elapsed") or 0
        env["len_%d" % idx] = len(rb)
    py = str(expr).replace("&&", " and ").replace("||", " or ")
    py = re.sub(r"\bstatus\b", "status_code", py)
    py = re.sub(r"!(?!=)", " not ", py)
    try:
        return bool(eval(py, {"__builtins__": {}}, env))
    except Exception:
        return False


def _match_one(m, resp, ctx=None):
    t = (m.get("type") or "").lower()
    neg = bool(m.get("negative"))
    part = (m.get("part") or "body").lower()
    ok = False
    if t == "status":
        st = m.get("status") or m.get("status_code") or []
        if not isinstance(st, list):
            st = [st]
        ok = int(resp.get("status") or 0) in [int(x) for x in st if str(x).isdigit()]
    elif t == "size":
        sz = m.get("size") or []
        if not isinstance(sz, list):
            sz = [sz]
        ok = len(resp.get("body") or b"") in [int(x) for x in sz if str(x).isdigit()]
    elif t == "word":
        words = m.get("words") or []
        if not isinstance(words, list):
            words = [words]
        text = _part_text(resp, part)
        hits = [w for w in words if w and str(w) in text]
        cond = (m.get("condition") or "or").lower()
        ok = bool(hits) and (len(hits) == len(words) if cond == "and" else True)
    elif t == "dsl":
        exprs = m.get("dsl") or []
        if not isinstance(exprs, list):
            exprs = [exprs]
        ok = any(_dsl(e, resp, ctx) for e in exprs)
    elif t == "regex":
        pats = m.get("regex") or m.get("patterns") or []
        if not isinstance(pats, list):
            pats = [pats]
        text = _part_text(resp, part)
        hits = 0
        for p in pats:
            try:
                if re.search(p, text, re.M | re.I):
                    hits += 1
            except re.error:
                pass
        cond = (m.get("condition") or "or").lower()
        ok = hits > 0 and (hits == len(pats) if cond == "and" else True)
    return (not ok) if neg else ok


def match_request(req, resp, ctx=None):
    ms = req.get("matchers") or []
    if not ms:
        return True, []
    cond = (req.get("matchers-condition") or "or").lower()
    detail = []
    for m in ms:
        r = _match_one(m, resp, ctx)
        detail.append({"type": m.get("type"), "hit": r})
    ok = all(d["hit"] for d in detail) if cond == "and" else any(d["hit"] for d in detail)
    return ok, detail


def oob_host(label="poc"):
    try:
        import subprocess
        p = subprocess.run(["minis-oob", "new", label], capture_output=True, text=True, timeout=25)
        for line in (p.stdout or "").splitlines():
            line = line.strip()
            if line and not line.startswith("token=") and "." in line:
                return line
    except Exception:
        pass
    return ""


def substitute(s, base, vars=None):
    if not isinstance(s, str):
        return s
    if vars:
        for k, v in vars.items():
            s = s.replace("{{%s}}" % k, str(v))
    s = s.replace("{{randstr}}", RANDSTR)
    s = s.replace("{{BaseURL}}", base.rstrip("/"))
    s = s.replace("{{RootURL}}", base.rstrip("/"))
    u = urllib.parse.urlsplit(base)
    s = s.replace("{{Hostname}}", u.netloc)
    s = s.replace("{{Host}}", u.hostname or "")
    s = s.replace("{{Scheme}}", u.scheme or "https")
    s = s.replace("{{Port}}", str(u.port or (443 if u.scheme == "https" else 80)))
    s = s.replace("{{BasePath}}", u.path.rstrip("/"))
    return s


def _combos(payloads, attack):
    if not payloads or not isinstance(payloads, dict):
        return [{}]
    keys = list(payloads.keys())
    lists = [payloads[k] if isinstance(payloads[k], list) else [payloads[k]] for k in keys]
    out = []
    if (attack or "clusterbomb").lower() in ("pitchfork", "batteringram"):
        n = max(len(x) for x in lists)
        for i in range(min(n, 200)):
            out.append({k: (l[i] if i < len(l) else l[-1]) for k, l in zip(keys, lists)})
    else:
        import itertools
        for combo in itertools.product(*lists):
            out.append(dict(zip(keys, combo)))
            if len(out) >= 200:
                break
    return out or [{}]


def _extract(req, resp, variables):
    for ex in (req.get("extractors") or []):
        if not isinstance(ex, dict):
            continue
        name = ex.get("name") or "extracted"
        part = (ex.get("part") or "body").lower()
        text = _part_text(resp, part)
        group = int(ex.get("group") or 1)
        val = ""
        if (ex.get("type") or "regex").lower() == "regex":
            pats = ex.get("regex") or ex.get("patterns") or []
            if not isinstance(pats, list):
                pats = [pats]
            for pat in pats:
                try:
                    m = re.search(pat, text, re.S)
                except re.error:
                    continue
                if m:
                    try:
                        val = m.group(group) or ""
                    except Exception:
                        val = m.group(0)
                    break
        elif (ex.get("type") or "").lower() == "kval":
            keys = ex.get("kval") or []
            h = {k.lower(): v for k, v in (resp.get("headers") or {}).items()}
            for k in keys:
                if str(k).lower() in h:
                    val = h[str(k).lower()]
                    break
        if val:
            variables[name] = val
    return variables


def run_template(tpl, base, extra=None):
    info = tpl.get("info") or {}
    hits = []
    combos = _combos(tpl.get("payloads"), tpl.get("attack"))
    reqs = tpl.get("requests") or tpl.get("http") or []
    for pv in combos:
        variables = dict(extra or {})
        variables.update(pv or {})
        responses = []
        matched = False
        for req in reqs:
            if not isinstance(req, dict):
                continue
            follow = bool(req.get("redirects") or req.get("follow-redirects"))
            method = (req.get("method") or "GET").upper()
            paths = req.get("path") or req.get("paths") or ["/"]
            if not isinstance(paths, list):
                paths = [paths]
            headers = {substitute(k, base, variables): substitute(v, base, variables)
                       for k, v in (req.get("headers") or {}).items()}
            body = req.get("body")
            if isinstance(body, str):
                body = substitute(body, base, variables)
            raws = req.get("raw") or []
            if raws:
                first = raws[0] if isinstance(raws, list) else str(raws)
                parts = str(first).split()
                if len(parts) >= 2:
                    method, paths = parts[0].upper(), [parts[1]]
                    for line in raws[1:]:
                        if ":" in str(line):
                            k, _, v = str(line).partition(":")
                            headers[substitute(k.strip(), base, variables)] = substitute(v.strip(), base, variables)
            for p in paths:
                url = substitute(str(p), base, variables)
                if not url.startswith("http"):
                    url = base.rstrip("/") + "/" + url.lstrip("/")
                resp = fetch(url, method=method, headers=headers, body=body, follow=follow)
                responses.append(resp)
                ok, detail = match_request(req, resp, responses)
                _extract(req, resp, variables)
                if ok:
                    hits.append({"id": tpl["id"], "name": info.get("name") or tpl["id"],
                                 "severity": (info.get("severity") or "info").lower(),
                                 "url": url, "method": method, "status": resp.get("status"),
                                 "len": len(resp.get("body") or b""),
                                 "step": len(responses), "payload": pv or None,
                                 "vars": {k: v for k, v in variables.items() if k not in (pv or {})},
                                 "detail": detail})
                    matched = True
                    break
            if matched and (tpl.get("stop-at-first-match") or req.get("stop-at-first-match")):
                break
        if matched and tpl.get("stop-at-first-match"):
            break
    return hits


# ---------------------------------------------------------------- 内置模板

T = {}

T["git-config"] = """
id: git-config
info:
  name: .git 目录暴露
  severity: high
  tags: exposure,git
requests:
  - method: GET
    path:
      - "{{BaseURL}}/.git/config"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: word
        words: ["[core]", "repositoryformatversion"]
        condition: and
        part: body
"""

T["git-head"] = """
id: git-head
info:
  name: .git/HEAD 可读（可完整还原源码）
  severity: high
  tags: exposure,git
requests:
  - method: GET
    path:
      - "{{BaseURL}}/.git/HEAD"
      - "{{BaseURL}}/.git/logs/HEAD"
    matchers:
      - type: regex
        regex: ["ref: refs/heads/", "^[0-9a-f]{40}"]
        part: body
"""

T["env-file"] = """
id: env-file
info:
  name: .env 环境变量泄露
  severity: high
  tags: exposure,config
requests:
  - method: GET
    path:
      - "{{BaseURL}}/.env"
      - "{{BaseURL}}/.env.local"
      - "{{BaseURL}}/env"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["(?i)(APP_KEY|DB_PASSWORD|SECRET_KEY|AWS_SECRET|MAIL_PASSWORD)\\s*="]
        part: body
"""

T["svn-entries"] = """
id: svn-entries
info:
  name: .svn/entries 泄露
  severity: medium
  tags: exposure,svn
requests:
  - method: GET
    path:
      - "{{BaseURL}}/.svn/entries"
      - "{{BaseURL}}/.svn/wc.db"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["^\\d+$", "svn|SQLite"]
        part: body
"""

T["backup-archive"] = """
id: backup-archive
info:
  name: 备份压缩包可下载
  severity: high
  tags: exposure,backup
requests:
  - method: GET
    path:
      - "{{BaseURL}}/backup.zip"
      - "{{BaseURL}}/www.zip"
      - "{{BaseURL}}/web.zip"
      - "{{BaseURL}}/site.zip"
      - "{{BaseURL}}/backup.tar.gz"
      - "{{BaseURL}}/db.sql"
      - "{{BaseURL}}/dump.sql"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["PK\\x03\\x04", "\\x1f\\x8b", "(?i)CREATE TABLE|INSERT INTO"]
        part: body
"""

T["spring-actuator"] = """
id: spring-actuator
info:
  name: Spring Actuator 暴露
  severity: high
  tags: exposure,spring
requests:
  - method: GET
    path:
      - "{{BaseURL}}/actuator/env"
      - "{{BaseURL}}/env"
      - "{{BaseURL}}/actuator/heapdump"
      - "{{BaseURL}}/actuator/mappings"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["propertySources", "systemProperties", "JAVA_TOOL_OPTIONS"]
        part: body
"""

T["swagger-openapi"] = """
id: swagger-openapi
info:
  name: Swagger/OpenAPI 文档暴露
  severity: low
  tags: exposure,api
requests:
  - method: GET
    path:
      - "{{BaseURL}}/v3/api-docs"
      - "{{BaseURL}}/v2/api-docs"
      - "{{BaseURL}}/openapi.json"
      - "{{BaseURL}}/swagger-ui/index.html"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["(?i)\"openapi\"\\s*:|swagger-ui", "paths|swagger"]
        part: body
"""

T["phpinfo"] = """
id: phpinfo
info:
  name: phpinfo 页面暴露
  severity: medium
  tags: exposure,php
requests:
  - method: GET
    path:
      - "{{BaseURL}}/phpinfo.php"
      - "{{BaseURL}}/info.php"
      - "{{BaseURL}}/test.php"
    matchers:
      - type: word
        words: ["PHP Version", "phpinfo()"]
        condition: and
        part: body
"""

T["directory-listing"] = """
id: directory-listing
info:
  name: 目录浏览开启
  severity: low
  tags: exposure,misconfig
requests:
  - method: GET
    path:
      - "{{BaseURL}}/uploads/"
      - "{{BaseURL}}/static/"
      - "{{BaseURL}}/images/"
      - "{{BaseURL}}/files/"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["Index of /", "\\[To Parent Directory\\]"]
        part: body
"""

T["ds-store"] = """
id: ds-store
info:
  name: .DS_Store 泄露目录结构
  severity: low
  tags: exposure
requests:
  - method: GET
    path:
      - "{{BaseURL}}/.DS_Store"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: word
        words: ["Bud1"]
        part: body
"""

T["docker-registry"] = """
id: docker-registry
info:
  name: Docker Registry 未授权
  severity: high
  tags: exposure,docker
requests:
  - method: GET
    path:
      - "{{BaseURL}}/v2/_catalog"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["\"repositories\"\\s*:"]
        part: body
"""

T["k8s-api"] = """
id: k8s-api
info:
  name: Kubernetes API 匿名可读
  severity: critical
  tags: exposure,k8s
requests:
  - method: GET
    path:
      - "{{BaseURL}}/api/v1/namespaces"
      - "{{BaseURL}}/api/v1/pods"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["\"kind\"\\s*:\\s*\"(Namespace|Pod)List\""]
        part: body
"""

T["jenkins-script"] = """
id: jenkins-script
info:
  name: Jenkins 脚本控制台未授权
  severity: critical
  tags: exposure,jenkins
requests:
  - method: GET
    path:
      - "{{BaseURL}}/script"
      - "{{BaseURL}}/manage"
      - "{{BaseURL}}/api/json"
    matchers-condition: and
    matchers:
      - type: regex
        regex: ["(?i)jenkins", "Groovy script|Script Console|_class"]
        part: body
"""

T["elasticsearch"] = """
id: elasticsearch
info:
  name: Elasticsearch 未授权访问
  severity: high
  tags: exposure,es
requests:
  - method: GET
    path:
      - "{{BaseURL}}/_cat/indices"
      - "{{BaseURL}}/"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["\"cluster_name\"|green\\s+open|yellow\\s+open"]
        part: body
"""

T["rabbitmq-mgmt"] = """
id: rabbitmq-mgmt
info:
  name: RabbitMQ 管理接口暴露
  severity: high
  tags: exposure,rabbitmq
requests:
  - method: GET
    path:
      - "{{BaseURL}}/api/overview"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["rabbitmq_version", "\"management_version\""]
        part: body
"""

T["tomcat-manager"] = """
id: tomcat-manager
info:
  name: Tomcat Manager 暴露
  severity: high
  tags: exposure,tomcat
requests:
  - method: GET
    path:
      - "{{BaseURL}}/manager/html"
      - "{{BaseURL}}/host-manager/html"
    matchers-condition: and
    matchers:
      - type: status
        status: [200, 401]
      - type: regex
        regex: ["(?i)tomcat", "manager"]
        part: body
"""

T["solr-admin"] = """
id: solr-admin
info:
  name: Solr 管理后台暴露
  severity: high
  tags: exposure,solr
requests:
  - method: GET
    path:
      - "{{BaseURL}}/solr/"
      - "{{BaseURL}}/solr/admin/cores?wt=json"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["(?i)solr", "responseHeader|SolrCore"]
        part: body
"""

T["wp-config-backup"] = """
id: wp-config-backup
info:
  name: wp-config 备份文件泄露
  severity: high
  tags: exposure,wordpress
requests:
  - method: GET
    path:
      - "{{BaseURL}}/wp-config.php.bak"
      - "{{BaseURL}}/wp-config.php~"
      - "{{BaseURL}}/wp-config.txt"
      - "{{BaseURL}}/.wp-config.php.swp"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["DB_PASSWORD|DB_NAME|table_prefix"]
        part: body
"""

T["consul-ui"] = """
id: consul-ui
info:
  name: Consul 未授权
  severity: medium
  tags: exposure,consul
requests:
  - method: GET
    path:
      - "{{BaseURL}}/v1/agent/members"
      - "{{BaseURL}}/v1/catalog/services"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["\"Member\"|\\{\\s*\""]
        part: body
"""

T["grafana-anon"] = """
id: grafana-anon
info:
  name: Grafana 匿名可访问
  severity: low
  tags: exposure,grafana
requests:
  - method: GET
    path:
      - "{{BaseURL}}/api/dashboards/home"
      - "{{BaseURL}}/api/health"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["\"dashboard\"|database.*ok", "version"]
        part: body
"""

T["debug-page"] = """
id: debug-page
info:
  name: 调试页面/堆栈泄露
  severity: low
  tags: exposure,debug
requests:
  - method: GET
    path:
      - "{{BaseURL}}/trace"
      - "{{BaseURL}}/debug"
      - "{{BaseURL}}/console"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["(?i)(traceback|stack trace|at [\\w.$]+\\(.*\\.java:\\d+\\)|Whoops\\\\Exception)"]
        part: body
"""

T["cors-wildcard"] = """
id: cors-wildcard
info:
  name: CORS 任意源 + 凭证
  severity: medium
  tags: misconfig,cors
requests:
  - method: GET
    path:
      - "{{BaseURL}}/"
    headers:
      Origin: "https://minis-probe.example"
    matchers-condition: and
    matchers:
      - type: regex
        regex: ["(?i)access-control-allow-origin:\\s*https://minis-probe\\.example", "access-control-allow-origin:\\s*\\*"]
        part: header
"""

T["security-txt"] = """
id: security-txt
info:
  name: security.txt 缺失（信息项）
  severity: info
  tags: info
requests:
  - method: GET
    path:
      - "{{BaseURL}}/.well-known/security.txt"
    matchers:
      - type: status
        status: [404, 403]
"""

T["nacos-unauth"] = """
id: nacos-unauth
info:
  name: Nacos 未授权访问
  severity: critical
  tags: exposure,nacos
requests:
  - method: GET
    path:
      - "{{BaseURL}}/nacos/v1/auth/users?pageNo=1&pageSize=9"
      - "{{BaseURL}}/nacos/v1/console/namespaces"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["pageItems|username", "namespace"]
        part: body
"""

T["druid-monitor"] = """
id: druid-monitor
info:
  name: Druid 监控台暴露
  severity: high
  tags: exposure,druid
requests:
  - method: GET
    path:
      - "{{BaseURL}}/druid/index.html"
      - "{{BaseURL}}/druid/websession.html"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: word
        words: ["Druid Stat Index", "druid"]
        part: body
"""

T["xxl-job"] = """
id: xxl-job
info:
  name: XXL-JOB 调度台暴露
  severity: medium
  tags: exposure,xxljob
requests:
  - method: GET
    path:
      - "{{BaseURL}}/xxl-job-admin/"
      - "{{BaseURL}}/xxl-job-admin/toLogin"
    matchers:
      - type: word
        words: ["XXL-JOB", "任务调度中心"]
        part: body
"""

T["harbor-api"] = """
id: harbor-api
info:
  name: Harbor 接口暴露
  severity: medium
  tags: exposure,harbor
requests:
  - method: GET
    path:
      - "{{BaseURL}}/api/v2.0/systeminfo"
      - "{{BaseURL}}/api/v2.0/projects"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["harbor_version|with_*chartmuseum|project_name"]
        part: body
"""

T["minio-health"] = """
id: minio-health
info:
  name: MinIO 控制台暴露
  severity: medium
  tags: exposure,minio
requests:
  - method: GET
    path:
      - "{{BaseURL}}/minio/health/live"
      - "{{BaseURL}}/minio/"
    matchers:
      - type: regex
        regex: ["MinIO|minio"]
        part: header
"""

T["etcd-version"] = """
id: etcd-version
info:
  name: etcd 未授权
  severity: high
  tags: exposure,etcd
requests:
  - method: GET
    path:
      - "{{BaseURL}}/version"
      - "{{BaseURL}}/v2/keys/?recursive=true"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["etcdserver|etcdcluster|\"node\"\\s*:"]
        part: body
"""

T["php-fpm-status"] = """
id: php-fpm-status
info:
  name: PHP-FPM 状态页暴露
  severity: medium
  tags: exposure,php
requests:
  - method: GET
    path:
      - "{{BaseURL}}/status?full"
      - "{{BaseURL}}/php-status?full"
      - "{{BaseURL}}/fpm-status"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["pool:\\s+www|process manager|accepted conn"]
        part: body
"""

T["apache-server-status"] = """
id: apache-server-status
info:
  name: Apache server-status 暴露
  severity: low
  tags: exposure,apache
requests:
  - method: GET
    path:
      - "{{BaseURL}}/server-status"
      - "{{BaseURL}}/server-status?auto"
    matchers:
      - type: regex
        regex: ["Apache Server Status|Total Accesses|Server uptime"]
        part: body
"""

T["git-logs"] = """
id: git-logs
info:
  name: .git/logs 泄露提交者信息
  severity: medium
  tags: exposure,git
requests:
  - method: GET
    path:
      - "{{BaseURL}}/.git/logs/HEAD"
      - "{{BaseURL}}/.git/logs/refs/heads/main"
      - "{{BaseURL}}/.git/logs/refs/heads/master"
    matchers-condition: and
    matchers:
      - type: status
        status: [200]
      - type: regex
        regex: ["[0-9a-f]{40} [0-9a-f]{40} .* <.*> \\d{10}"]
        part: body
"""


def ensure_builtin():
    os.makedirs(BUILTIN_DIR, exist_ok=True)
    for tid, text in T.items():
        p = os.path.join(BUILTIN_DIR, tid + ".yaml")
        if os.path.exists(p):
            continue
        try:
            with open(p, "w", encoding="utf-8") as f:
                f.write(text.lstrip("\n"))
        except Exception:
            pass


# ---------------------------------------------------------------- 落库

def save_hit(h, target):
    try:
        sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
        import assets as A
        c = A.conn()
        proj = A.cur_project(c)
        row = A.find_asset(c, proj, target)
        aid = row["id"] if row else None
        if not row:
            c.execute("INSERT INTO assets(project, value, kind, status, source, note, ts) VALUES(?,?,?,?,?,?,?)",
                      (proj, target, A.guess_kind(target), "alive", "minis-poc", "", time.time()))
            c.commit()
            row = A.find_asset(c, proj, target)
            aid = row["id"] if row else None
        c.execute("INSERT INTO findings(project, asset, title, sev, conf, evidence, created) VALUES(?,?,?,?,?,?,?)",
                  (proj, aid, "%s (%s)" % (h["name"], h["id"]), h["severity"], "confirmed",
                   "%s %s -> %s" % (h["method"], h["url"], h["status"]), time.time()))
        c.commit()
        return True
    except Exception:
        return False


# ---------------------------------------------------------------- CLI

def opt(args, name, default=None):
    if name in args:
        i = args.index(name)
        if i + 1 < len(args):
            return args[i + 1]
    return default


def jout(o):
    print(json.dumps(o, ensure_ascii=False, indent=1))


SEV_ORDER = {"critical": 0, "high": 1, "medium": 2, "low": 3, "info": 4}


def cmd_list(args):
    tpls, errs = load_templates("all")
    tag = opt(args, "--tag")
    sev = opt(args, "--sev")
    rows = []
    for t in tpls:
        info = t.get("info") or {}
        tags = info.get("tags") or ""
        if tag and tag not in str(tags):
            continue
        if sev and (info.get("severity") or "").lower() != sev.lower():
            continue
        rows.append({"id": t["id"], "name": info.get("name") or t["id"],
                     "severity": (info.get("severity") or "info").lower(), "tags": tags})
    rows.sort(key=lambda r: SEV_ORDER.get(r["severity"], 9))
    if JSON_OUT:
        return jout(rows)
    for r in rows:
        print("%-8s %-16s %s  [%s]" % (r["severity"], r["id"], r["name"], r["tags"]))
    print("共 %d 个模板" % len(rows))


def cmd_show(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        return print("用法: minis-poc show <id>")
    tpls, _ = load_templates(vals[0])
    for t in tpls:
        if t["id"] != vals[0]:
            continue
        print(open(t["_path"], encoding="utf-8").read() if t.get("_path") and os.path.exists(t["_path"]) else json.dumps(t, ensure_ascii=False, indent=1))
        return
    print("没找到模板: " + vals[0])


def cmd_run(args):
    vals = [a for a in args[1:] if not a.startswith("-") and a != opt(args, "--concurrency") and a != opt(args, "--timeout")]
    if len(vals) < 2:
        return print("用法: minis-poc run <id|all|目录|文件> <target> [-j] [--save]")
    spec, target = vals[0], vals[1]
    if "://" not in target:
        target = "https://" + target
    tpls, errs = load_templates(spec)
    tag = opt(args, "--tags") or opt(args, "--tag")
    sev = opt(args, "--sev")
    if tag:
        tpls = [t for t in tpls if tag in str((t.get("info") or {}).get("tags") or "")]
    if sev:
        tpls = [t for t in tpls if str((t.get("info") or {}).get("severity") or "").lower() == sev.lower()]
    if not tpls:
        return print("没有可用模板" + ("：" + "; ".join(errs) if errs else ""))
    conc = int(opt(args, "--concurrency", "8"))
    global TIMEOUT
    TIMEOUT = float(opt(args, "--timeout", str(TIMEOUT)))
    extra = {}
    i = 0
    while i < len(args):
        if args[i] == "--var" and i + 1 < len(args) and "=" in args[i + 1]:
            k, _, v = args[i + 1].partition("=")
            extra[k.strip()] = v.strip()
            i += 1
        i += 1
    if any("{{oob}}" in json.dumps(t, ensure_ascii=False) for t in tpls):
        host = oob_host("poc")
        if host:
            extra["oob"] = host
            print("OOB 域名: %s（minis-oob wait 取回连）" % host, file=sys.stderr)
    hits = []
    with cf.ThreadPoolExecutor(max_workers=conc) as ex:
        futs = {ex.submit(run_template, t, target, extra): t for t in tpls}
        for f in cf.as_completed(futs):
            try:
                hits.extend(f.result())
            except Exception:
                pass
    hits.sort(key=lambda h: SEV_ORDER.get(h["severity"], 9))
    if opt(args, "--save") and hits:
        for h in hits:
            save_hit(h, target)
    if JSON_OUT:
        return jout({"target": target, "tested": len(tpls), "hits": hits})
    if not hits:
        return print("跑了 %d 个模板，无命中 (%s)" % (len(tpls), target))
    for h in hits:
        print("[%s] %-16s %s  %s %s -> %s" % (h["severity"], h["id"], h["name"], h["method"], h["url"], h["status"]))
    print("命中 %d / 测试 %d" % (len(hits), len(tpls)))


def cmd_new(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        return print("用法: minis-poc new <文件名>")
    p = vals[0] if vals[0].endswith((".yaml", ".yml")) else vals[0] + ".yaml"
    if os.path.exists(p):
        return print("已存在: " + p)
    tpl = T["git-config"].replace("id: git-config", "id: my-check").replace(
        "name: .git 目录暴露", "name: 我的检查").replace("{{BaseURL}}/.git/config", "{{BaseURL}}/path")
    with open(p, "w", encoding="utf-8") as f:
        f.write(tpl.lstrip("\n"))
    print("已生成: %s（改 path / matchers 后 minis-poc run %s https://目标）" % (p, p))


def cmd_import(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        return print("用法: minis-poc import <url|文件>")
    src = vals[0]
    os.makedirs(POC_DIR, exist_ok=True)
    if src.startswith("http"):
        try:
            r = urllib.request.urlopen(src, timeout=20)
            text = r.read().decode("utf-8", "replace")
        except Exception as e:
            return print("下载失败: %s" % e)
        name = os.path.basename(urllib.parse.urlparse(src).path) or ("import-%d.yaml" % int(time.time()))
        p = os.path.join(POC_DIR, name)
        with open(p, "w", encoding="utf-8") as f:
            f.write(text)
        d, e = _load_file(p)
        return print(("已导入 %s (%s)" % (p, d["id"])) if d else ("导入但解析失败: " + str(e)))
    if not os.path.exists(src):
        return print("文件不存在: " + src)
    d, e = _load_file(src)
    if not d:
        return print("解析失败: " + str(e))
    p = os.path.join(POC_DIR, d["id"] + ".yaml")
    with open(src, encoding="utf-8", errors="replace") as f:
        text = f.read()
    with open(p, "w", encoding="utf-8") as f:
        f.write(text)
    print("已导入 %s (%s)" % (p, d["id"]))


def main():
    global JSON_OUT
    args = sys.argv[1:]
    if "-j" in args or "--json" in args:
        JSON_OUT = True
    if not args or args[0] in ("help", "-h", "--help"):
        print(__doc__)
        return
    ensure_builtin()
    cmd = args[0]
    if cmd == "list":
        cmd_list(args)
    elif cmd == "show":
        cmd_show(args)
    elif cmd == "run":
        cmd_run(args)
    elif cmd == "new":
        cmd_new(args)
    elif cmd == "import":
        cmd_import(args)
    elif cmd == "path":
        print(POC_DIR)
    else:
        print("未知子命令: %s（minis-poc help）" % cmd)


if __name__ == "__main__":
    main()
