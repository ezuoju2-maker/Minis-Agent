#!/usr/bin/env python3
"""minis-bb — 黑盒攻击基础工具箱（仅依赖 Python 标准库）。仅用于已获书面授权的目标。

设计原则：每个子命令只做一件事，输出稳定可解析（默认纯文本，-j 出 JSON），
不规定使用顺序，Agent 可以按自己的思路任意组合。

  bb http   <url...>            存活探测：状态码/标题/服务器/跳转链/TLS/安全头/耗时
  bb ports  <host> [-p ...]     端口探测（connect 扫描 + banner）
  bb dns    <domain> [-t A]     权威查询 A/AAAA/NS/MX/TXT/CNAME/SOA/CAA
  bb axfr   <domain>            区域传送尝试
  bb sub    <domain>            子域枚举（字典 + 泛解析识别）
  bb ct     <domain>            证书透明日志找子域（certspotter）
  bb dir    <url> [-w 字典] [-s 200,302] [--ext php,zip] [--depth 2] [--bypass] [--resume]
  bb tech   <url>               指纹识别（响应头 / Cookie / 页面特征）
  bb crawl  <url> [-d 2]        抓取链接、表单、脚本、注释、邮箱
  bb js     <url|file>          JS 里的接口、路径、密钥特征、sourcemap
  bb cors   <url>               CORS 配置探测（反射 / 凭证）
  bb tls    <host>              证书 SAN、有效期、协议、套件
  bb takeover <domain>          CNAME 接管指纹
  bb geo    <ip...>             归属地 / IDC / 代理标记
  bb digest <file>              大文件摘要（体积、行数、头尾、高频模式）
  bb evade  <url> [-p 参数 -v 载荷] [--auto]  载荷变形 + 组合收敛，实测哪种写法没被拦
  bb evade  <url> -p 参数 --learn      逐字符探测哪些能过 WAF，出可用字符表
  bb vhost  <url> -d 域名 [-w 字典]  虚拟主机枚举（Host 头）
  bb param  <url> [-w 字典]      隐藏参数发现（加参看响应差异）
  bb fuzz   <url> [--params a,b]  参数 × 六类探针一把梭（sqli/xss/traversal/ssti/redirect/crlf）
  bb api    <url|js> [--save]     从页面与 JS 里抽接口清单（axios/fetch/$.ajax/路径字面量）
  bb alive  <文件|url...>         批量存活（https→http 自动回退，可写资产库）
  bb cidr   <ip|AS号>            ASN/归属 → 网段列表（bgpview 免费）
  bb suball <域名> [--brute --perm --http]  被动+字典+排列合并的子域总攻
  bb forms  <url>               表单结构（action/method/字段/是否有 csrf）
  bb passive <domain>           被动子域：crt.sh/certspotter/otx/urlscan/rapiddns/hackertarget
  bb sourcemap <js-url> [--save 目录]  拉 sourcemap 并还原前端源码
  bb help

通用：-j 输出 JSON；-t 超时秒；--proxy http://127.0.0.1:7890 走代理；--delay 秒（每请求间隔）；
      --rotate 多账号轮换（读 /etc/minis/auth 下所有档案，适合 bb fuzz/dir 这类批量场景）。
"""
import base64
import ipaddress
import json
import os
import re
import shutil
import socket
import ssl
import struct
import subprocess
import sys
import threading
import time
import random
import hashlib
import urllib.parse
import urllib.request
import urllib.error
import concurrent.futures as cf

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import evade as EV

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0 Safari/537.36"
JSON_OUT = False
TIMEOUT = 12.0
PROXY = None
DELAY = 0.0


# ---------------------------------------------------------------- 基础

def jout(obj):
    print(json.dumps(obj, ensure_ascii=False, indent=1))


def out(s=""):
    print(s)


def err(s):
    print(s, file=sys.stderr)


def die(s, code=1):
    err("x " + s)
    sys.exit(code)


def parse_global(argv):
    global JSON_OUT, TIMEOUT, PROXY, DELAY
    rest = []
    seen_cmd = False
    i = 0
    while i < len(argv):
        a = argv[i]
        if a in ("-j", "--json"):
            JSON_OUT = True
        elif seen_cmd:
            rest.append(a)
        elif a in ("-t", "--timeout") and i + 1 < len(argv):
            i += 1
            TIMEOUT = float(argv[i])
        elif a == "--proxy" and i + 1 < len(argv):
            i += 1
            PROXY = argv[i]
        elif a == "--rotate":
            os.environ["MINIS_AUTH_ROTATE"] = "1"
        elif a == "--delay" and i + 1 < len(argv):
            i += 1
            DELAY = float(argv[i])
        else:
            rest.append(a)
            if not a.startswith("-"):
                seen_cmd = True
        i += 1
    return rest


def opt(args, name, default=None):
    if name in args:
        i = args.index(name)
        if i + 1 < len(args):
            return args[i + 1]
    return default


def opt_all(args, name):
    res = []
    i = 0
    while i < len(args):
        if args[i] == name and i + 1 < len(args):
            res.append(args[i + 1])
            i += 1
        i += 1
    return res


_ROT = {"i": 0, "lock": threading.Lock()}


def _rotate_profile():
    """MINIS_AUTH_ROTATE=1 时，按请求轮换 /etc/minis/auth 下的档案。"""
    d = "/etc/minis/auth"
    try:
        names = sorted(f[:-5] for f in os.listdir(d) if f.endswith(".json"))
    except Exception:
        return None
    if not names:
        return None
    with _ROT["lock"]:
        name = names[_ROT["i"] % len(names)]
        _ROT["i"] += 1
    return name


def _opener():
    handlers = []
    if PROXY:
        handlers.append(urllib.request.ProxyHandler({"http": PROXY, "https": PROXY}))
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    handlers.append(urllib.request.HTTPSHandler(context=ctx))
    return urllib.request.build_opener(*handlers)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


_HOST_NEXT = {}
_RATE_LOCK = threading.Lock()


def _rate_wait(url):
    """按 MINIS_RATE（每域每秒请求数）限速，带 ±30% 抖动，避免整齐的机器人节奏。"""
    try:
        rate = float(os.environ.get("MINIS_RATE", "0") or 0)
    except ValueError:
        rate = 0.0
    if rate <= 0:
        return
    host = urllib.parse.urlsplit(url).netloc.split(":")[0].lower()
    gap = (1.0 / rate) * random.uniform(0.7, 1.3)
    while True:
        with _RATE_LOCK:
            now = time.time()
            nxt = _HOST_NEXT.get(host, 0)
            if now >= nxt:
                _HOST_NEXT[host] = now + gap
                return
            wait = nxt - now
        time.sleep(min(wait, gap))


def fetch(url, method="GET", data=None, headers=None, timeout=None, redirect=True):
    """返回 dict(status, headers, body(bytes), url, chain, elapsed, error)。"""
    timeout = timeout or TIMEOUT
    h = {"User-Agent": random.choice(UA_POOL) if os.environ.get("MINIS_UA_ROTATE") == "1" else UA,
         "Accept": "*/*", "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.8"}
    prof = os.environ.get("MINIS_AUTH_PROFILE", "").strip()
    if os.environ.get("MINIS_AUTH_ROTATE") == "1":
        prof = _rotate_profile() or prof
    if prof:
        try:
            with open(os.path.join("/etc/minis/auth", prof + ".json"), encoding="utf-8") as _f:
                _d = json.load(_f)
            h.update(_d.get("headers") or {})
            _ck = _d.get("cookies") or {}
            if _ck:
                h["Cookie"] = "; ".join("%s=%s" % (k, v) for k, v in _ck.items())
        except Exception:
            pass
    if headers:
        h.update(headers)
    _rate_wait(url)
    if isinstance(data, str):
        data = data.encode()
    if DELAY:
        time.sleep(DELAY + random.uniform(0, DELAY))
    chain = []
    cur = url
    started = time.time()
    for _ in range(6):
        req = urllib.request.Request(cur, data=data, headers=h, method=method)
        op = _opener() if redirect else urllib.request.build_opener(NoRedirect())
        try:
            r = op.open(req, timeout=timeout)
            body = r.read(3 * 1024 * 1024)
            status, hdrs = r.status, dict(r.headers)
        except urllib.error.HTTPError as e:
            body = e.read(3 * 1024 * 1024) if e.fp else b""
            status, hdrs = e.code, dict(e.headers or {})
        except Exception as e:
            return {"status": 0, "headers": {}, "body": b"", "url": cur,
                    "chain": chain, "elapsed": round(time.time() - started, 3),
                    "error": "%s: %s" % (type(e).__name__, e)}
        if status in (429, 503) and method == "GET":
            ra = 0
            for k, v in hdrs.items():
                if k.lower() == "retry-after":
                    try:
                        ra = int(str(v).strip())
                    except ValueError:
                        ra = 0
            if 0 < ra <= 20:
                time.sleep(ra + random.uniform(0.2, 0.8))
                _rate_wait(cur)
                chain.append((status, "retry-after=%ds" % ra))
                continue
        if redirect and status in (301, 302, 303, 307, 308) and hdrs.get("Location"):
            nxt = urllib.parse.urljoin(cur, hdrs["Location"])
            chain.append((status, nxt))
            cur = nxt
            continue
        return {"status": status, "headers": hdrs, "body": body, "url": cur,
                "chain": chain, "elapsed": round(time.time() - started, 3)}
    return {"status": 0, "headers": {}, "body": b"", "url": cur, "chain": chain,
            "elapsed": round(time.time() - started, 3), "error": "too many redirects"}


def text_of(resp):
    body = resp.get("body") or b""
    ctype = ""
    for k, v in (resp.get("headers") or {}).items():
        if k.lower() == "content-type":
            ctype = str(v)
    m = re.search(r"charset=([\w-]+)", ctype, re.I)
    enc = m.group(1) if m else "utf-8"
    try:
        return body.decode(enc, "replace")
    except Exception:
        return body.decode("utf-8", "replace")


def title_of(html):
    m = re.search(r"<title[^>]*>(.*?)</title>", html or "", re.I | re.S)
    if not m:
        return ""
    return re.sub(r"\s+", " ", m.group(1)).strip()[:120]


def host_of(url):
    if "://" not in url:
        url = "http://" + url
    return urllib.parse.urlparse(url).hostname or ""


# ---------------------------------------------------------------- DNS

QTYPE = {"A": 1, "NS": 2, "CNAME": 5, "SOA": 6, "PTR": 12, "MX": 15, "TXT": 16,
         "AAAA": 28, "SRV": 33, "CAA": 257}
QTYPE_NAME = {v: k for k, v in QTYPE.items()}


def resolvers():
    res = []
    try:
        with open("/etc/resolv.conf") as f:
            for line in f:
                if line.strip().startswith("nameserver"):
                    res.append(line.split()[1])
    except Exception:
        pass
    return res or ["8.8.8.8", "1.1.1.1"]


def _enc_name(name):
    b = b""
    for part in name.rstrip(".").split("."):
        b += bytes([len(part)]) + part.encode()
    return b + b"\x00"


def _dec_name(buf, off):
    labels = []
    jumped = False
    end = off
    hops = 0
    while True:
        if off >= len(buf):
            break
        ln = buf[off]
        if ln == 0:
            off += 1
            if not jumped:
                end = off
            break
        if ln & 0xC0 == 0xC0:
            ptr = struct.unpack("!H", buf[off:off + 2])[0] & 0x3FFF
            if not jumped:
                end = off + 2
            off = ptr
            jumped = True
            hops += 1
            if hops > 20:
                break
            continue
        labels.append(buf[off + 1:off + 1 + ln].decode("utf-8", "replace"))
        off += 1 + ln
        if not jumped:
            end = off
    return ".".join(labels), end


def dns_raw(name, qtype, server=None, timeout=4, tcp=False):
    qid = random.randint(0, 65535)
    q = struct.pack("!HHHHHH", qid, 0x0100, 1, 0, 0, 0) + _enc_name(name) + struct.pack("!HH", qtype, 1)
    servers = [server] if server else resolvers()
    last = None
    for srv in servers:
        try:
            if tcp:
                s = socket.create_connection((srv, 53), timeout)
                s.sendall(struct.pack("!H", len(q)) + q)
                ln = struct.unpack("!H", s.recv(2))[0]
                buf = b""
                while len(buf) < ln:
                    chunk = s.recv(ln - len(buf))
                    if not chunk:
                        break
                    buf += chunk
                s.close()
                return buf
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            s.settimeout(timeout)
            s.sendto(q, (srv, 53))
            buf, _ = s.recvfrom(4096)
            s.close()
            return buf
        except Exception as e:
            last = e
            continue
    raise last or RuntimeError("dns failed")


def dns_parse(buf, want_tcp_multi=False):
    if len(buf) < 12:
        return [], [], False
    qid, flags, qd, an, ns, ar = struct.unpack("!HHHHHH", buf[:12])
    off = 12
    for _ in range(qd):
        _, off = _dec_name(buf, off)
        off += 4
    answers, additional = [], []
    for bucket, count in ((answers, an), (additional, ar)):
        for _ in range(count):
            nm, off = _dec_name(buf, off)
            if off + 10 > len(buf):
                break
            rtype, rclass, ttl, rdlen = struct.unpack("!HHIH", buf[off:off + 10])
            off += 10
            rdata = buf[off:off + rdlen]
            off += rdlen
            val = ""
            try:
                if rtype == 1 and rdlen == 4:
                    val = socket.inet_ntoa(rdata)
                elif rtype == 28 and rdlen == 16:
                    val = socket.inet_ntop(socket.AF_INET6, rdata)
                elif rtype in (2, 5, 12):
                    val, _ = _dec_name(buf, off - rdlen)
                elif rtype == 15:
                    pref = struct.unpack("!H", rdata[:2])[0]
                    nmx, _ = _dec_name(buf, off - rdlen + 2)
                    val = "%d %s" % (pref, nmx)
                elif rtype == 16:
                    i = 0
                    parts = []
                    while i < len(rdata):
                        ln = rdata[i]
                        parts.append(rdata[i + 1:i + 1 + ln].decode("utf-8", "replace"))
                        i += 1 + ln
                    val = " ".join(parts)
                elif rtype == 6:
                    mn, p = _dec_name(buf, off - rdlen)
                    rn, p2 = _dec_name(buf, p)
                    val = "%s %s" % (mn, rn)
                elif rtype == 33:
                    pri, wei, port = struct.unpack("!HHH", rdata[:6])
                    tgt, _ = _dec_name(buf, off - rdlen + 6)
                    val = "%d %d %d %s" % (pri, wei, port, tgt)
                elif rtype == 257:
                    val = rdata[:200].decode("utf-8", "replace")
                else:
                    val = rdata[:80].hex()
            except Exception:
                val = rdata[:80].hex()
            bucket.append({"name": nm, "type": QTYPE_NAME.get(rtype, str(rtype)), "ttl": ttl, "value": val})
    return answers, additional, bool(flags & 0x0002)


def dns(name, qtype="A"):
    try:
        buf = dns_raw(name, QTYPE.get(qtype.upper(), 1))
        ans, add, tc = dns_parse(buf)
        if tc and qtype.upper() in ("ANY", "AXFR"):
            buf = dns_raw(name, QTYPE.get(qtype.upper(), 1), tcp=True)
            ans, add, _ = dns_parse(buf)
        return ans
    except Exception as e:
        return [{"name": name, "type": qtype, "ttl": 0, "value": "", "error": str(e)}]


def resolve_chain(name, depth=6):
    chain = []
    cur = name
    for _ in range(depth):
        recs = [a for a in dns(cur, "CNAME") if a.get("type") == "CNAME"]
        if not recs:
            break
        cur = recs[0]["value"].rstrip(".")
        chain.append(cur)
    return chain


# ---------------------------------------------------------------- http

def cmd_http(args):
    urls = [a for a in args[1:] if not a.startswith("-")]
    if not urls:
        die("用法: bb http <url...>")
    rows = []
    stealth_on = "--stealth" in args
    profile = opt(args, "--profile", "chrome-win")

    def one(u):
        if "://" not in u:
            u = "https://" + u
        if stealth_on:
            try:
                sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
                import stealth
                sr = stealth.get(u, profile)
                r = {"url": u, "final": sr["url"], "status": sr["status"], "headers": sr["headers"],
                     "body": sr["body"], "elapsed": 0, "chain": []}
            except Exception as e:
                err("! 伪装请求失败(%s)，退回普通请求" % e)
                r = fetch(u)
        else:
            r = fetch(u)
        html = text_of(r) if "html" in str(r.get("headers", {})).lower() or r.get("status") else ""
        row = {
            "url": u, "final": r.get("url"), "status": r.get("status"),
            "title": title_of(html), "server": r.get("headers", {}).get("Server", ""),
            "powered": r.get("headers", {}).get("X-Powered-By", ""),
            "type": r.get("headers", {}).get("Content-Type", ""),
            "len": len(r.get("body") or b""), "ms": int((r.get("elapsed") or 0) * 1000),
            "chain": [c[1] for c in r.get("chain") or []],
            "error": r.get("error"),
        }
        row["missing_headers"] = [h for h in ("Strict-Transport-Security", "Content-Security-Policy",
                                              "X-Frame-Options", "X-Content-Type-Options",
                                              "Referrer-Policy")
                                  if not any(k.lower() == h.lower() for k in r.get("headers", {}))]
        return row

    with cf.ThreadPoolExecutor(max_workers=min(8, len(urls))) as ex:
        rows = list(ex.map(one, urls))
    if JSON_OUT:
        return jout(rows)
    for r in rows:
        out("%-3s %-6s %-45s %s" % (r["status"], str(r["ms"]) + "ms", r["url"][:45], r["title"]))
        if r["server"]:
            out("     server: %s%s" % (r["server"], (" | " + r["powered"]) if r["powered"] else ""))
        if r["chain"]:
            out("     跳转: " + " -> ".join(r["chain"][:5]))
        if r["missing_headers"]:
            out("     缺安全头: " + ", ".join(r["missing_headers"]))
        if r["error"]:
            out("     错误: " + r["error"])


TOP_PORTS = ("21 22 23 25 53 67 69 80 81 88 110 111 123 135 137 139 143 161 389 443 445 465 500 "
             "512 513 514 515 548 554 587 623 631 636 873 902 989 990 993 995 1025 1080 1099 1433 "
             "1521 1701 1723 1883 2049 2082 2083 2181 2222 2375 2376 3000 3128 3268 3306 3389 4000 "
             "4443 4505 4506 5000 5432 5555 5601 5672 5900 5984 6000 6379 6443 7001 7002 7077 8000 "
             "8008 8009 8010 8020 8042 8080 8081 8088 8090 8161 8180 8443 8500 8888 9000 9001 9042 "
             "9090 9092 9100 9200 9300 9418 9443 9999 10000 10250 10255 11211 15672 27017 27018 50000 50070")


def grab_banner(host, port, timeout=3.0):
    try:
        s = socket.create_connection((host, port), timeout)
        s.settimeout(2.0)
        try:
            if port in (80, 8080, 8000, 8888, 3128):
                s.sendall(b"HEAD / HTTP/1.0\r\nHost: %s\r\n\r\n" % host.encode())
            elif port in (443, 8443, 9443):
                ctx = ssl._create_unverified_context()
                s = ctx.wrap_socket(s, server_hostname=host)
                return (s.version() or "") + " " + (s.cipher()[0] if s.cipher() else "")
            data = s.recv(256)
            s.close()
            return data.decode("utf-8", "replace").strip().replace("\r", " ").replace("\n", " ")[:80]
        finally:
            try:
                s.close()
            except Exception:
                pass
    except Exception:
        return ""


def cmd_ports(args):
    if len(args) < 2:
        die("用法: bb ports <host> [-p 1-1000,3306] [--top]")
    host = args[1]
    spec = opt(args, "-p") or opt(args, "--ports")
    if spec:
        ports = []
        for part in spec.split(","):
            if "-" in part:
                a, b = part.split("-")
                ports.extend(range(int(a), int(b) + 1))
            elif part.strip():
                ports.append(int(part))
    else:
        ports = [int(p) for p in TOP_PORTS.split()]
    ports = ports[:4000]
    open_ports = []

    def one(p):
        try:
            s = socket.create_connection((host, p), min(TIMEOUT, 4))
            s.close()
            return p
        except Exception:
            return None

    with cf.ThreadPoolExecutor(max_workers=64) as ex:
        for p in ex.map(one, ports):
            if p:
                open_ports.append(p)
    open_ports.sort()
    rows = [{"port": p, "banner": grab_banner(host, p)} for p in open_ports]
    if JSON_OUT:
        return jout(rows)
    if not rows:
        return out("没有开放端口（扫了 %d 个）" % len(ports))
    for r in rows:
        out("%5d/tcp  %s" % (r["port"], r["banner"]))
    out("共 %d 个开放" % len(rows))


def cmd_dns(args):
    if len(args) < 2:
        die("用法: bb dns <domain> [-t A|TXT|NS...]")
    name = args[1]
    types = opt_all(args, "-t") or ["A", "AAAA", "NS", "MX", "TXT", "CNAME", "SOA", "CAA"]
    res = {}
    for t in types:
        res[t.upper()] = dns(name, t.upper())
    if JSON_OUT:
        return jout(res)
    for t, recs in res.items():
        vals = [r for r in recs if r.get("value")]
        if not vals:
            continue
        out("[%s]" % t)
        for r in vals:
            out("  %-45s ttl=%s" % (r["value"], r["ttl"]))


def cmd_axfr(args):
    if len(args) < 2:
        die("用法: bb axfr <domain>")
    domain = args[1]
    ns_list = [r["value"].rstrip(".") for r in dns(domain, "NS") if r.get("value")]
    if not ns_list:
        return out("没有 NS 记录，跳过")
    for ns in ns_list:
        try:
            q = struct.pack("!HHHHHH", 0, 0x0100, 1, 0, 0, 0) + _enc_name(domain) + struct.pack("!HH", 252, 1)
            s = socket.create_connection((ns, 53), TIMEOUT)
            s.sendall(struct.pack("!H", len(q)) + q)
            total = []
            for _ in range(50):
                head = s.recv(2)
                if len(head) < 2:
                    break
                ln = struct.unpack("!H", head)[0]
                buf = b""
                while len(buf) < ln:
                    c = s.recv(ln - len(buf))
                    if not c:
                        break
                    buf += c
                ans, _, _ = dns_parse(buf)
                if not ans:
                    break
                total.extend(ans)
            s.close()
            uniq = {(a["name"], a["type"], a["value"]) for a in total}
            if JSON_OUT:
                jout([{"name": n, "type": t, "value": v} for n, t, v in sorted(uniq)])
            else:
                out("%s: AXFR 成功，%d 条记录" % (ns, len(uniq)))
                for n, t, v in sorted(uniq)[:200]:
                    out("  %-40s %-6s %s" % (n, t, v))
        except Exception as e:
            out("%s: %s" % (ns, e))


WORDS = ("www mail ftp localhost webmail smtp pop ns1 ns2 webdisk cpanel whm autodiscover autoconfig "
         "m mobile imap test blog dev staging stage uat pre prod production demo admin portal api app "
         "apps gateway gw vpn vps remote rdp ssh ftp2 sftp files file static static1 img images image "
         "cdn media video upload downloads download docs doc wiki git gitlab github jenkins ci build "
         "sonar nexus repo registry docker k8s kube rancher grafana kibana prometheus zabbix nagios "
         "monitor status health db mysql postgres redis mongo elastic search solr rabbit mq kafka "
         "cache session sso auth login oauth id account accounts user users member members pay payment "
         "order orders shop store mall cart checkout erp crm oa hr hrm finance report reports bi dw "
         "data bigdata hadoop spark jupyter notebook zeppelin airflow superset metabase analytics "
         "log logs logger trace jaeger sentry backup bak old new v1 v2 v3 beta alpha release edge "
         "intra internal extranet corp office branch hq sz sh bj gz cd hz wh xa cq tj nj su admin1 "
         "web1 web2 app1 app2 db1 db2 node1 node2 proxy lb vip ha mail2 mx mx1 mx2 smtp2 pop3 imap2 "
         "ns3 ns4 dns dns1 dns2 time ntp ldap ad dc exchange owa rpc sip voip pbx call center help "
         "support service services kf cs ticket cms ecshop ucenter bbs forum tieba blog2 news press "
         "m2m iot device devices gps map maps location lbs push msg sms mailer newsletter edm ad ads "
         "open api2 api3 openapi graphql ws wss socket chat im live stream rtmp hls vod play player "
         "video2 audio music pic pics photo photos album gallery cloud drive pan sync share shared "
         "transfer send mailgun sendgrid spf dkim dmarc autodiscover2 lync meet zoom webinar conf "
         "room booking book hotel flight train travel tour ticket2 movie game games arcade h5 m1 m2 "
         "sandbox lab labs research rd qa qc test1 test2 test3 dev1 dev2 dev3 stag stg preprod")


def cmd_sub(args):
    if len(args) < 2:
        die("用法: bb sub <domain> [-w wordlist] [--threads 40]")
    domain = args[1].strip(".")
    wl = opt(args, "-w")
    words = _load_words(wl)
    wildcard = set()
    for _ in range(2):
        probe = "%s.%s" % ("".join(random.choice("abcdefghijklmnopqrstuvwxyz") for _ in range(10)), domain)
        wildcard |= {r["value"] for r in dns(probe, "A") if r.get("value")}
    found = []

    def one(w):
        fq = "%s.%s" % (w, domain)
        ips = [r["value"] for r in dns(fq, "A") if r.get("value")]
        ips = [i for i in ips if i not in wildcard]
        if not ips:
            cn = [r["value"] for r in dns(fq, "CNAME") if r.get("value")]
            if cn and cn[0].rstrip(".") not in wildcard:
                return {"host": fq, "cname": cn[0].rstrip("."), "ip": ""}
            return None
        return {"host": fq, "ip": ",".join(ips[:3]), "cname": ""}

    with cf.ThreadPoolExecutor(max_workers=int(opt(args, "--threads", "40"))) as ex:
        for r in ex.map(one, words):
            if r:
                found.append(r)
    found.sort(key=lambda x: x["host"])
    if JSON_OUT:
        return jout({"wildcard": sorted(wildcard), "found": found})
    if wildcard:
        out("泛解析 IP: " + ", ".join(sorted(wildcard)))
    for r in found:
        out("%-45s %s" % (r["host"], r["ip"] or r["cname"]))
    out("共 %d 个" % len(found))


def cmd_ct(args):
    if len(args) < 2:
        die("用法: bb ct <domain>")
    domain = args[1]
    names = set()

    def api(url, pick):
        r = fetch(url, timeout=max(TIMEOUT, 25))
        if r.get("status") != 200:
            return None
        try:
            return pick(json.loads(text_of(r)))
        except Exception:
            return None

    got = api("https://api.certspotter.com/v1/issuances?domain=%s&include_subdomains=true&expand=dns_names" % domain,
              lambda d: [n for item in d for n in item.get("dns_names", [])])
    if got is None:
        got = api("https://crt.sh/?q=%%25.%s&output=json" % domain,
                  lambda d: [n for item in d for n in str(item.get("name_value", "")).split("\n")])
    for n in got or []:
        n = n.strip().lower().lstrip("*.").rstrip(".")
        if n.endswith(domain) and "*" not in n:
            names.add(n)
    rows = sorted(names)
    if JSON_OUT:
        return jout(rows)
    for n in rows:
        out(n)
    out("共 %d 个" % len(rows))


DIRWORDS = ("admin administrator login manage manager console dashboard panel api api/v1 api/v2 api/v3 "
            "v1 v2 v3 v4 graphql swagger swagger-ui swagger-ui.html api-docs v2/api-docs v3/api-docs "
            "openapi.json docs doc help about contact upload uploads download downloads file files "
            "static assets js css images img fonts media video backup backups bak old new test tests "
            "dev staging stage uat demo temp tmp data db database sql dump export import config conf "
            "conf/config .git/HEAD .git/config .svn/entries .env .env.bak .env.local config.json "
            "config.php config.yaml application.yml application.properties web.config robots.txt "
            "sitemap.xml crossdomain.xml security.txt .well-known/security.txt phpinfo.php info.php "
            "test.php shell.php admin.php login.php index.php index.html index.jsp index.action "
            "health healthz status ping metrics actuator actuator/health actuator/env actuator/heapdump "
            "monitor monitoring debug trace logs log error errors server-status server-info nginx_status "
            "wp-admin wp-login.php wp-content uploads/ phpmyadmin pma adminer mysql redis jenkins "
            "jenkins/login sonar nexus artifactory harbor registry docker kubernetes k8s console/login "
            "portainer rancher grafana kibana zabbix nagios prometheus alertmanager api/health "
            "user users account accounts member members order orders pay payment cart shop store "
            "admin/login admin/index admin/home backend manage/login system sys oa crm erp mail webmail "
            "cgi-bin cgi bin includes include src app apps public private internal secure hidden "
            "api/keys api/token token oauth authorize callback redirect proxy gateway ws wss socket")

STATUS_BAD = {0, 400, 401, 403, 404, 405, 500, 502, 503}


def _load_words(wl, fallback=None):
    if wl:
        path = wl
        if wl.startswith("dict:"):
            path = os.path.join(os.environ.get("MINIS_DICT_DIR", "/var/minis/dicts"),
                                wl[5:] + ".txt")
        if os.path.exists(path):
            return [w.strip() for w in open(path, encoding="utf-8", errors="replace") if w.strip()]
        err("! 字典不存在: " + path)
    return list(fallback) if fallback else WORDS.split()






def _bypass_403(url):
    """对 403 的路径试几种常见绕过写法，返回可用的那个。"""
    u = urllib.parse.urlsplit(url)
    path = u.path
    cands = [
        ("slash", path + "/", {}),
        ("dot", path + "/.", {}),
        ("encdot", path.replace("/", "/%2e/", 1), {}),
        ("semidot", path + "/..;/", {}),
        ("double", path.replace("/", "//", 1), {}),
        ("case", path.upper(), {}),
        ("xff", path, {"X-Forwarded-For": "127.0.0.1"}),
        ("origurl", path, {"X-Original-URL": path}),
        ("rewrite", path, {"X-Rewrite-URL": path}),
    ]
    for name, p, h in cands:
        nu = urllib.parse.urlunsplit((u.scheme, u.netloc, p, u.query, ""))
        r = fetch(nu, headers=h, timeout=min(TIMEOUT, 8))
        if r.get("status") in (200, 201, 204, 301, 302, 307):
            return {"variant": name, "url": nu, "status": r.get("status"),
                    "len": len(r.get("body") or b"")}
    return None


def _dir_pass(base, words, allowed, prog=None, done=None, lock=None):
    r0 = fetch(base + "/" + "minis-not-exist-%d" % random.randint(1000, 9999))
    base_len = len(r0.get("body") or b"")
    base_status = r0.get("status")
    found = []
    fhash = hashlib.md5((r0.get("body") or b"")).hexdigest()

    def one(w):
        if done is not None and w in done:
            return None
        if prog is not None:
            with lock:
                try:
                    with open(prog, "a", encoding="utf-8") as f:
                        f.write(w + "\n")
                except Exception:
                    pass
        url = base + "/" + w.lstrip("/")
        r = fetch(url, timeout=min(TIMEOUT, 10))
        st = r.get("status")
        ln = len(r.get("body") or b"")
        if st == 0:
            return None
        if allowed:
            if st in allowed:
                return {"path": "/" + w, "status": st, "len": ln, "title": title_of(text_of(r))}
            return None
        if st in STATUS_BAD:
            if st in (401, 403):
                return {"path": "/" + w, "status": st, "len": ln, "title": ""}
            return None
        if st == base_status and hashlib.md5((r.get("body") or b"")).hexdigest() == fhash and ln < 2000:
            return None
        if st == base_status and abs(ln - base_len) < 32 and ln < 2000:
            return None
        return {"path": "/" + w, "status": st, "len": ln, "title": title_of(text_of(r))}

    with cf.ThreadPoolExecutor(max_workers=24) as ex:
        for r in ex.map(one, words):
            if r:
                found.append(r)
    return found, base_status, base_len


def cmd_dir(args):
    if len(args) < 2:
        die("用法: bb dir <url> [-w 字典] [-s 200,302] [--ext php,zip] [--depth 2] [--bypass] [--resume]")
    base = args[1].rstrip("/")
    wl = opt(args, "-w")
    words = _load_words(wl, DIRWORDS.split())
    want = opt(args, "-s")
    allowed = {int(x) for x in want.split(",")} if want else None
    exts = [e.strip().lstrip(".") for e in (opt(args, "--ext") or "").split(",") if e.strip()]
    depth = int(opt(args, "--depth", "1"))
    do_bypass = "--bypass" in args
    resume = "--resume" in args
    prog = os.path.join(os.environ.get("MINIS_RUNS", "/var/minis/offloads"),
                        "dir-" + hashlib.md5(base.encode()).hexdigest() + ".done")
    done = set()
    lock = threading.Lock()
    if resume:
        os.makedirs(os.path.dirname(prog), exist_ok=True)
        if os.path.exists(prog):
            try:
                done = {l.strip() for l in open(prog, encoding="utf-8", errors="replace") if l.strip()}
            except Exception:
                done = set()

    queue = [(base, 1)]
    seen = {base}
    found_all = []
    while queue:
        cur, level = queue.pop(0)
        words_here = list(words)
        if exts:
            extra = []
            for w in words:
                if "." in w.split("/")[-1]:
                    continue
                for e in exts:
                    extra.append("%s.%s" % (w.rstrip("/"), e))
            words_here = words + extra
        res, bst, blen = _dir_pass(cur, words_here, allowed,
                                   prog if resume else None, done if resume else None, lock)
        for r in res:
            r["dir"] = cur
            found_all.append(r)
        if level < depth:
            subdirs = [r for r in res if r["status"] in (200, 301, 302)
                       and (r["path"].endswith("/") or "index of" in (r["title"] or "").lower())]
            for r in subdirs[:10]:
                nu = cur + r["path"].rstrip("/")
                if nu not in seen:
                    seen.add(nu)
                    queue.append((nu, level + 1))

    if do_bypass:
        for r in found_all:
            if r["status"] in (401, 403):
                b = _bypass_403(r["dir"] + r["path"])
                if b:
                    r["bypass"] = b

    if resume:
        try:
            if os.path.exists(prog):
                os.unlink(prog)
        except Exception:
            pass
    found_all.sort(key=lambda x: (x["status"], x["path"]))
    if JSON_OUT:
        return jout({"found": found_all})
    for r in found_all:
        b = r.get("bypass")
        extra = ("  → 绕过: %s %s" % (b["variant"], b["status"])) if b else ""
        out("%-4s %8d  %-46s %s%s" % (r["status"], r["len"], (r.get("dir", "") + r["path"])[:46],
                                      (r["title"] or "")[:30], extra))
    out("共 %d 条" % len(found_all))


TECH_SIGS = {
    "nginx": ["server:nginx"], "apache": ["server:apache"], "tomcat": ["server:apache-coyote", "jsessionid"],
    "iis": ["server:microsoft-iis"], "openresty": ["server:openresty"], "caddy": ["server:caddy"],
    "php": ["x-powered-by:php"], "asp.net": ["x-powered-by:asp.net", "x-aspnet-version"],
    "java": ["jsessionid", "x-powered-by:servlet"], "node": ["x-powered-by:express"],
    "spring": ["whitelabel error page", "/actuator"], "shiro": ["rememberme=deleteme"],
    "thinkphp": ["thinkphp"], "laravel": ["laravel_session"], "django": ["csrftoken", "django"],
    "flask": ["werkzeug"], "wordpress": ["wp-content", "wp-includes"], "joomla": ["/media/system/js/"],
    "drupal": ["drupal"], "discuz": ["discuz"], "dedecms": ["dedecms"], "帝国cms": ["e/data/"],
    "weblogic": ["server:weblogic"], "jboss": ["jboss"], "websphere": ["websphere"],
    "zabbix": ["zabbix"], "grafana": ["grafana"], "kibana": ["kibana"], "jenkins": ["x-jenkins", "jenkins"],
    "gitlab": ["gitlab"], "gitea": ["gitea"], "harbor": ["harbor"], "nexus": ["nexus"],
    "宝塔": ["bt-panel", "宝塔"], "cloudflare": ["server:cloudflare", "cf-ray"],
    "akamai": ["x-akamai"], "fastly": ["x-fastly"], "varnish": ["x-varnish"],
    "vue": ["vue.js", "__vue__", "data-v-"], "react": ["react", "_reactroot"],
    "jquery": ["jquery"], "bootstrap": ["bootstrap"], "element-ui": ["element-ui"],
    "swagger": ["swagger-ui", "swagger-resources"], "graphql": ["graphql"],
}

TECH_SIGS.update({
    "nacos": ["nacos"], "eureka": ["eureka"], "dubbo-admin": ["dubbo-admin", "dubbo admin"],
    "sentinel": ["sentinel dashboard"], "seata": ["seata"], "xxl-job": ["xxl-job", "xxl_job"],
    "apollo": ["apollo config", "apolloconfig"], "spring cloud gateway": ["spring cloud gateway"],
    "druid-monitor": ["druid stat index", "druid monitor"], "actuator": ["\"_links\"", "whitelabel error page"],
    "zipkin": ["zipkin"], "skywalking": ["skywalking"], "jaeger": ["jaeger"], "pinpoint": ["pinpoint"],
    "argocd": ["argocd"], "tekton": ["tekton"], "drone": ["drone ci"], "teamcity": ["teamcity"],
    "sonarqube": ["sonarqube", "sonar"], "nexus": ["nexus repository"], "artifactory": ["artifactory"],
    "harbor": ["harbor"], "registry": ["docker-registry", "docker registry"],
    "rancher": ["rancher"], "portainer": ["portainer"], "k8s-dashboard": ["kubernetes dashboard"],
    "minio": ["minio"], "ceph": ["ceph"], "etcd": ["etcd"], "consul": ["consul"], "vault": ["vault"],
    "zabbix": ["zabbix"], "prometheus": ["prometheus"], "alertmanager": ["alertmanager"],
    "grafana": ["grafana"], "kibana": ["kibana"], "elasticsearch": ["you know, for search"],
    "rabbitmq": ["rabbitmq"], "rocketmq": ["rocketmq"], "kafka": ["kafka-manager", "kafka manager"],
    "clickhouse": ["clickhouse"], "starrocks": ["starrocks"], "tdengine": ["tdengine"],
    "influxdb": ["influxdb"], "neo4j": ["neo4j"], "memcached": ["memcached"],
    "jumpserver": ["jumpserver"], "guacamole": ["guacamole"], "webmin": ["webmin"],
    "cpanel": ["cpanel"], "plesk": ["plesk"], "directadmin": ["directadmin"],
    "宝塔": ["bt-panel", "宝塔面板", "bt default"], "wdcp": ["wdcp"], "kangle": ["kangle"],
    "phpstudy": ["phpstudy"], "amh": ["amh"],
    "泛微": ["weaver", "ecology", "泛微"], "致远": ["seeyon", "致远"], "通达": ["tongda", "通达oa"],
    "蓝凌": ["landray", "蓝凌"], "用友": ["yonyou", "用友", "nc cloud"], "金蝶": ["kingdee", "金蝶", "apusic"],
    "帆软": ["finereport", "帆软", "finebi"], "smartbi": ["smartbi"],
    "禅道": ["zentao", "禅道"], "jira": ["jira"], "confluence": ["confluence"],
    "gitlab": ["gitlab"], "gitea": ["gitea"], "gogs": ["gogs"], "svn": ["subversion"],
    "jenkins": ["x-jenkins", "jenkins"],
    "dedecms": ["dedecms", "dede"], "phpcms": ["phpcms"], "ecshop": ["ecshop"],
    "discuz": ["discuz"], "wordpress": ["wp-content", "wordpress"], "typecho": ["typecho"],
    "thinkphp": ["thinkphp"], "laravel": ["laravel_session"], "yii": ["yii"], "codeigniter": ["codeigniter"],
    "微擎": ["we7", "微擎"], "onethink": ["onethink"],
    "shiro": ["rememberme=deleteme", "shiro"], "struts2": ["struts"], "weblogic": ["weblogic"],
    "jboss": ["jboss"], "tongweb": ["tongweb"], "apusic": ["apusic"],
    "hikvision": ["hikvision", "dvrdvs"], "dahua": ["dahua", "webs"], "uniview": ["uniview"],
    "sangfor": ["sangfor", "深信服"], "fortinet": ["fortinet", "fortigate"],
    "cisco": ["cisco"], "huawei": ["huawei"], "h3c": ["h3c"], "ruijie": ["ruijie"],
    "f5": ["bigip", "f5 networks"], "citrix": ["citrix", "netscaler"],
})



def cmd_tech(args):
    if len(args) < 2:
        die("用法: bb tech <url>")
    url = args[1] if "://" in args[1] else "https://" + args[1]
    r = fetch(url)
    html = text_of(r).lower()
    blob = " ".join("%s:%s" % (k.lower(), v) for k, v in (r.get("headers") or {}).items()).lower() + " " + html
    hits = [name for name, sigs in TECH_SIGS.items() if any(s in blob for s in sigs)]
    gen = re.search(r'<meta[^>]+name=["\']generator["\'][^>]+content=["\']([^"\']+)', html)
    fav = re.search(r'<link[^>]+rel=["\'](?:shortcut )?icon["\'][^>]+href=["\']([^"\']+)', html)
    res = {"url": url, "status": r.get("status"), "title": title_of(html),
           "server": r.get("headers", {}).get("Server", ""),
           "generator": gen.group(1) if gen else "",
           "headers": {k: v for k, v in (r.get("headers") or {}).items()},
           "tech": hits,
           "favicon": urllib.parse.urljoin(r.get("url") or url, fav.group(1)) if fav else ""}
    if res["favicon"]:
        fr = fetch(res["favicon"], timeout=8)
        if fr.get("body"):
            res["favicon_md5"] = hashlib.md5(fr["body"]).hexdigest()
            res["favicon_len"] = len(fr["body"])
    if JSON_OUT:
        return jout(res)
    out("%s  [%s] %s" % (url, res["status"], res["title"]))
    out("技术: " + (", ".join(hits) if hits else "未识别"))
    if res["server"]:
        out("服务器: " + res["server"])
    if res["generator"]:
        out("Generator: " + res["generator"])
    if res.get("favicon_md5"):
        out("Favicon: md5=%s len=%d" % (res["favicon_md5"], res["favicon_len"]))


def cmd_crawl(args):
    if len(args) < 2:
        die("用法: bb crawl <url> [-d 2]")
    start = args[1] if "://" in args[1] else "https://" + args[1]
    depth = int(opt(args, "-d", "2"))
    seen, queue = set(), [(start, 0)]
    links, forms, scripts, comments, emails, params = [], [], [], [], [], set()
    base_host = host_of(start)
    while queue and len(seen) < 60:
        url, d = queue.pop(0)
        if url in seen or d > depth:
            continue
        seen.add(url)
        r = fetch(url, timeout=min(TIMEOUT, 12))
        html = text_of(r)
        if not html:
            continue
        for m in re.finditer(r'href=["\']([^"\'#]+)', html, re.I):
            u = urllib.parse.urljoin(url, m.group(1))
            if u.startswith("http") and host_of(u) == base_host and u not in seen:
                links.append(u)
                queue.append((u, d + 1))
        for m in re.finditer(r'<form\b([^>]*)>(.*?)</form>', html, re.I | re.S):
            attrs, inner = m.group(1), m.group(2)
            act = re.search(r'action=["\']([^"\']*)', attrs, re.I)
            meth = re.search(r'method=["\']([^"\']*)', attrs, re.I)
            inputs = re.findall(r'<input\b[^>]*name=["\']([^"\']+)["\'][^>]*>', inner, re.I)
            forms.append({"page": url, "action": urllib.parse.urljoin(url, act.group(1)) if act else url,
                          "method": (meth.group(1) if meth else "GET").upper(), "fields": inputs})
        for m in re.finditer(r'<script\b[^>]*src=["\']([^"\']+)', html, re.I):
            scripts.append(urllib.parse.urljoin(url, m.group(1)))
        for m in re.finditer(r'<!--(.*?)-->', html, re.S):
            c = m.group(1).strip()
            if 3 < len(c) < 300 and not c.startswith("["):
                comments.append(c)
        emails += re.findall(r'[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}', html)
        for m in re.finditer(r'[?&]([A-Za-z0-9_\[\]-]{1,24})=', html):
            params.add(m.group(1))
    res = {"start": start, "pages": sorted(seen), "links": sorted(set(links)),
           "forms": forms, "scripts": sorted(set(scripts)),
           "comments": comments[:20], "emails": sorted(set(emails))[:20],
           "params": sorted(params)}
    if JSON_OUT:
        return jout(res)
    out("页面 %d，链接 %d，表单 %d，脚本 %d" % (len(seen), len(res["links"]), len(forms), len(res["scripts"])))
    for f in forms:
        out("表单 %s %s  字段: %s" % (f["method"], f["action"], ",".join(f["fields"]) or "-"))
    if res["params"]:
        out("参数: " + ", ".join(res["params"][:40]))
    if res["comments"]:
        out("注释: " + " | ".join(res["comments"][:5])[:300])
    if res["emails"]:
        out("邮箱: " + ", ".join(res["emails"]))
    for s in res["scripts"][:20]:
        out("脚本 " + s)


JS_PATTERNS = {
    "path": r'["\'](/(?:api|v\d|rest|graphql|admin|internal|service|user|order|upload)[A-Za-z0-9_\-/\.]*)["\']',
    "url": r'https?://[A-Za-z0-9\.\-_]+(?::\d+)?[A-Za-z0-9_\-/\.\?=&%]*',
    "aws_key": r'AKIA[0-9A-Z]{16}',
    "google_key": r'AIza[0-9A-Za-z_\-]{35}',
    "stripe": r'sk_live_[0-9A-Za-z]{10,}',
    "jwt": r'eyJ[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]{8,}\.[A-Za-z0-9_\-]{8,}',
    "token_field": r'["\'](?:token|secret|apiKey|apikey|accessKey|password)["\']\s*[:=]\s*["\'][^"\']{6,}["\']',
    "sourcemap": r'//# sourceMappingURL=([^\s]+)',
    "param": r'[?&]([A-Za-z_][A-Za-z0-9_]{1,30})=',
}


def cmd_js(args):
    if len(args) < 2:
        die("用法: bb js <url|file> [--max 20]")
    target = args[1]
    if os.path.exists(target):
        content = open(target, encoding="utf-8", errors="replace").read()
        srcs = [target]
    elif re.search(r"\.js(\?|$)", target):
        url = target if "://" in target else "https://" + target
        r = fetch(url, timeout=min(TIMEOUT, 20))
        content = text_of(r)
        srcs = [url]
    else:
        url = target if "://" in target else "https://" + target
        page = fetch(url)
        html = text_of(page)
        srcs = re.findall(r'<script\b[^>]*src=["\']([^"\']+)', html, re.I)
        srcs = [urllib.parse.urljoin(url, s) for s in srcs]
        chunks = []
        for s in srcs[: int(opt(args, "--max", "20"))]:
            r = fetch(s, timeout=min(TIMEOUT, 15))
            if r.get("body"):
                chunks.append(text_of(r))
        inline = re.findall(r"<script\b(?![^>]*src)[^>]*>(.*?)</script>", html, re.I | re.S)
        content = "\n".join(chunks + inline)
    res = {}
    for name, pat in JS_PATTERNS.items():
        vals = sorted(set(re.findall(pat, content)))
        if vals:
            res[name] = vals[:80]
    if JSON_OUT:
        return jout({"sources": srcs, "matches": res})
    out("脚本 %d 个，内容 %d 字节" % (len(srcs), len(content)))
    for k, v in res.items():
        out("[%s] %d 条" % (k, len(v)))
        for x in v[:25]:
            out("  " + str(x)[:200])


def cmd_cors(args):
    if len(args) < 2:
        die("用法: bb cors <url>")
    url = args[1] if "://" in args[1] else "https://" + args[1]
    evil = "https://minis-oob-test.example"
    r = fetch(url, headers={"Origin": evil, "Accept": "*/*"})
    h = {k.lower(): v for k, v in (r.get("headers") or {}).items()}
    acao = h.get("access-control-allow-origin", "")
    acac = h.get("access-control-allow-credentials", "")
    verdict = []
    if acao == evil:
        verdict.append("反射任意 Origin")
    if acao == "*" and acac.lower() == "true":
        verdict.append("通配 + 凭证（浏览器会拒绝，但说明配置错误）")
    if acao == evil and acac.lower() == "true":
        verdict.append("高危：任意站点可带凭证读取响应")
    if h.get("access-control-allow-origin") == "null":
        verdict.append("信任 null Origin")
    res = {"url": url, "status": r.get("status"), "acao": acao, "acac": acac,
           "allow_methods": h.get("access-control-allow-methods", ""),
           "allow_headers": h.get("access-control-allow-headers", ""),
           "verdict": verdict}
    if JSON_OUT:
        return jout(res)
    out("ACAO: %s   ACAC: %s" % (acao or "-", acac or "-"))
    out("判定: " + ("; ".join(verdict) if verdict else "未发现明显宽松配置"))


def tls_info(host, port=443):
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    with socket.create_connection((host, port), TIMEOUT) as s:
        with ctx.wrap_socket(s, server_hostname=host) as ss:
            cert = ss.getpeercert()
            der = ss.getpeercert(binary_form=True)
            return {
                "host": host, "version": ss.version(), "cipher": ss.cipher()[0] if ss.cipher() else "",
                "subject": dict(x[0] for x in cert.get("subject", [])),
                "issuer": dict(x[0] for x in cert.get("issuer", [])),
                "not_before": cert.get("notBefore"), "not_after": cert.get("notAfter"),
                "san": [v for k, v in cert.get("subjectAltName", [])],
                "sha256": hashlib.sha256(der).hexdigest(),
            }


def cmd_tls(args):
    if len(args) < 2:
        die("用法: bb tls <host>[:port]")
    host = args[1]
    port = 443
    if ":" in host:
        host, p = host.rsplit(":", 1)
        port = int(p)
    try:
        info = tls_info(host, port)
    except Exception as e:
        return die("TLS 失败: %s" % e)
    if JSON_OUT:
        return jout(info)
    out("%s  %s  %s" % (info["host"], info["version"], info["cipher"]))
    out("签发: %s" % info["issuer"].get("commonName", ""))
    out("有效期: %s -> %s" % (info["not_before"], info["not_after"]))
    out("SAN: " + ", ".join(info["san"][:30]))


TAKEOVER = {
    "github.io": "There isn't a GitHub Pages site here",
    "herokuapp.com": "No such app",
    "herokudns.com": "No such app",
    "azurewebsites.net": "404 Web Site not found",
    "cloudapp.azure.com": "404 Web Site not found",
    "trafficmanager.net": "404 Web Site not found",
    "blob.core.windows.net": "BlobNotFound",
    "cloudfront.net": "Bad request",
    "s3.amazonaws.com": "NoSuchBucket",
    "elasticbeanstalk.com": "404 Not Found",
    "fastly.net": "Fastly error: unknown domain",
    "shopify.com": "Sorry, this shop is currently unavailable",
    "myshopify.com": "Sorry, this shop is currently unavailable",
    "tumblr.com": "There's nothing here",
    "wordpress.com": "Do you want to register",
    "zendesk.com": "Help Center Closed",
    "statuspage.io": "Better Status Page",
    "surge.sh": "project not found",
    "netlify.app": "Not Found - Request ID",
    "netlify.com": "Not Found - Request ID",
    "readthedocs.io": "unknown to Read the Docs",
    "readme.io": "Project doesnt exist",
    "ghost.io": "Domain error",
    "desk.com": "This page is reserved",
    "uservoice.com": "This UserVoice subdomain is currently available",
    "helpscoutdocs.com": "No settings were found for this company",
    "agilecrm.com": "Sorry, this domain is not configured",
    "apigee.net": "No organization found for this hostname",
    "bitbucket.io": "Repository not found",
    "cargocollective.com": "404 Not Found",
    "feedpress.me": "The feed you are looking for is unavailable",
    "fly.io": "404 Not Found",
    "hatenablog.com": "404 Blog Not Found",
    "jetbrains.space": "Workspace not found",
    "leadpages.net": "404",
    "mashery.com": "Unrecognized domain",
    "pantheonsite.io": "The gods are wise",
    "pingdom.com": "This page is reserved",
    "tilda.ws": "Please renew your subscription",
    "unbounce.com": "The requested URL was not found",
    "vapid.io": "404",
    "webflow.io": "The page you are looking for doesn't exist",
    "wixsite.com": "Looks like this domain isn't connected",
    "squarespace.com": "No Such Domain",
    "teamwork.com": "Oops - We didn't find your site",
    "thinkific.com": "You may have mistyped the address",
    "smartjob.com": "Job not found",
    "ngrok.io": "Tunnel not found",
    "ngrok-free.app": "Tunnel not found",
    "vercel.app": "The deployment could not be found",
    "onrender.com": "Not Found",
}


def cmd_takeover(args):
    if len(args) < 2:
        die("用法: bb takeover <domain|file>")
    raw = args[1]
    domains = [raw]
    if os.path.exists(raw):
        domains = [l.strip() for l in open(raw) if l.strip()]
    hits = []
    for d in domains:
        chain = resolve_chain(d)
        cnames = chain + [r["value"].rstrip(".") for r in dns(d, "CNAME") if r.get("value")]
        target = cnames[-1] if cnames else ""
        fp = ""
        body = ""
        if target:
            r = fetch("http://" + target, timeout=8)
            body = text_of(r)[:4000]
        for svc, sig in TAKEOVER.items():
            if svc in target and sig.lower() in body.lower():
                hits.append({"domain": d, "cname": target, "service": svc, "fingerprint": sig,
                             "status": "疑似可接管"})
                break
        else:
            if target:
                hits.append({"domain": d, "cname": target, "service": "", "fingerprint": "",
                             "status": "仅 CNAME，未匹配指纹"})
    if JSON_OUT:
        return jout(hits)
    for h in hits:
        out("%-40s -> %-35s %s" % (h["domain"], h["cname"], h["status"]))
    if not hits:
        out("没有 CNAME 记录")


def cmd_geo(args):
    ips = [a for a in args[1:] if not a.startswith("-")]
    if not ips:
        die("用法: bb geo <ip...>")
    rows = []
    for ip in ips:
        r = fetch("https://ipwho.is/%s" % ip, timeout=10)
        try:
            d = json.loads(text_of(r))
        except Exception:
            d = {"ip": ip, "error": "查询失败"}
        rows.append({"ip": ip, "country": d.get("country"), "code": d.get("country_code"),
                     "city": d.get("city"), "isp": (d.get("connection") or {}).get("isp"),
                     "asn": (d.get("connection") or {}).get("asn"),
                     "proxy": (d.get("security") or {}).get("proxy"),
                     "hosting": (d.get("security") or {}).get("hosting")})
    if JSON_OUT:
        return jout(rows)
    for r in rows:
        out("%-16s %-6s %-12s %-28s asn=%s proxy=%s hosting=%s" % (
            r["ip"], r["code"] or "-", r["city"] or "-", (r["isp"] or "-")[:28],
            r["asn"] or "-", r["proxy"], r["hosting"]))


def cmd_digest(args):
    if len(args) < 2:
        die("用法: bb digest <file> [--lines 40]")
    path = args[1]
    if not os.path.exists(path):
        die("文件不存在: " + path)
    n = int(opt(args, "--lines", "40"))
    size = os.path.getsize(path)
    text = open(path, encoding="utf-8", errors="replace")
    lines = []
    total = 0
    from collections import Counter
    ipc, urlc, errc = Counter(), Counter(), Counter()
    for line in text:
        total += 1
        if len(lines) < n:
            lines.append(line.rstrip())
        for m in re.findall(r'\b(?:\d{1,3}\.){3}\d{1,3}\b', line):
            ipc[m] += 1
        for m in re.findall(r'https?://[^\s"\'<>]+', line):
            urlc[m[:120]] += 1
        if re.search(r'error|fail|denied|refused|timeout', line, re.I):
            errc[line.strip()[:100]] += 1
    tail = []
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            tail = f.readlines()[-n:]
        tail = [l.rstrip() for l in tail]
    except Exception:
        pass
    res = {"file": path, "bytes": size, "lines": total, "head": lines, "tail": tail,
           "top_ips": ipc.most_common(10), "top_urls": urlc.most_common(10),
           "top_errors": errc.most_common(8)}
    if JSON_OUT:
        return jout(res)
    out("%s  %d 行 / %.1f KB" % (path, total, size / 1024.0))
    out("--- 开头 ---")
    for l in lines:
        out(l[:220])
    out("--- 结尾 ---")
    for l in tail:
        out(l[:220])
    if ipc:
        out("高频 IP: " + ", ".join("%s(%d)" % (k, v) for k, v in ipc.most_common(6)))
    if urlc:
        out("高频 URL: " + ", ".join("%s(%d)" % (k[:60], v) for k, v in urlc.most_common(4)))
    if errc:
        out("错误行: " + " | ".join("%s(%d)" % (k[:60], v) for k, v in errc.most_common(4)))




WAF_SIGS = {
    "Cloudflare": ["cf-ray", "cloudflare"],
    "AWS WAF/CloudFront": ["x-amz-cf-id", "awselb", "cloudfront"],
    "Akamai": ["akamai", "x-akamai"],
    "Imperva/Incapsula": ["x-iinfo", "incap_ses", "visid_incap"],
    "F5 BIG-IP": ["bigip", "tscookie"],
    "Sucuri": ["x-sucuri", "sucuri"],
    "Fastly": ["x-fastly", "fastly"],
    "360 网站卫士": ["360wzws", "wangzhan.360"],
    "安全狗": ["safedog", "waf"],
    "云锁": ["yunsuo"],
    "Wallarm": ["wallarm"],
    "阿里云盾": ["aliyun", "yundun"],
}


def cmd_waf(args):
    if len(args) < 2:
        die("用法: bb waf <url>")
    url = args[1] if "://" in args[1] else "https://" + args[1]
    normal = fetch(url)
    hb = " ".join("%s:%s" % (k.lower(), v) for k, v in (normal.get("headers") or {}).items()).lower()
    hits = [name for name, sigs in WAF_SIGS.items() if any(s in hb for s in sigs)]
    attack = fetch(url + ("&" if "?" in url else "?") + "minis=<script>alert(1)</script>")
    blocked = attack.get("status") in (403, 406, 429, 501) or attack.get("status") != normal.get("status")
    body = text_of(attack).lower()
    blockwords = [w for w in ("blocked", "forbidden", "拦截", "拒绝", "security policy", "waf") if w in body]
    res = {"url": url, "waf": hits, "baseline_status": normal.get("status"),
           "attack_status": attack.get("status"), "blocked": blocked, "block_words": blockwords[:3]}
    if JSON_OUT:
        return jout(res)
    out("WAF: " + (", ".join(hits) if hits else "未识别"))
    out("正常请求 %s / 攻击载荷 %s%s" % (normal.get("status"), attack.get("status"),
                                    "（疑似拦截）" if blocked else ""))
    if blockwords:
        out("拦截特征: " + ", ".join(blockwords))


SWAGGER_PATHS = ("/swagger-ui.html", "/swagger-ui/", "/swagger-ui/index.html", "/v2/api-docs",
                 "/v3/api-docs", "/openapi.json", "/swagger-resources", "/api-docs",
                 "/api/swagger.json", "/docs")


def cmd_swagger(args):
    if len(args) < 2:
        die("用法: bb swagger <url>")
    base = args[1].rstrip("/")
    if "://" not in base:
        base = "https://" + base
    found = []
    for p in SWAGGER_PATHS:
        r = fetch(base + p, timeout=min(TIMEOUT, 10))
        if r.get("status") != 200:
            continue
        body = text_of(r)
        try:
            d = json.loads(body)
        except Exception:
            if "swagger" in body.lower()[:2000]:
                found.append({"path": p, "type": "html", "endpoints": []})
            continue
        paths = list((d.get("paths") or {}).keys())
        found.append({"path": p, "type": "json", "title": (d.get("info") or {}).get("title", ""),
                      "count": len(paths), "endpoints": paths[:80]})
        break
    if JSON_OUT:
        return jout(found)
    if not found:
        return out("没找到 Swagger/OpenAPI")
    for f in found:
        out("%s (%s) %s" % (f["path"], f["type"], f.get("title", "")))
        for ep in f.get("endpoints", [])[:40]:
            out("  " + ep)
        if f.get("count"):
            out("  共 %d 个接口" % f["count"])


def cmd_graphql(args):
    if len(args) < 2:
        die("用法: bb graphql <url>")
    url = args[1]
    if not url.endswith("graphql") and "graphql" not in url:
        url = url.rstrip("/") + "/graphql"
    if "://" not in url:
        url = "https://" + url
    q = {"query": "{__schema{queryType{name} types{name kind}}}"}
    r = fetch(url, method="POST", data=json.dumps(q),
              headers={"Content-Type": "application/json"})
    body = text_of(r)
    try:
        d = json.loads(body)
    except Exception:
        d = {}
    types = ((d.get("data") or {}).get("__schema") or {}).get("types") or []
    names = [t.get("name") for t in types if t.get("name") and not t["name"].startswith("__")][:60]
    res = {"url": url, "status": r.get("status"), "introspection": bool(types),
           "type_count": len(types), "types": names}
    if JSON_OUT:
        return jout(res)
    if types:
        out("introspection 开启，%d 个类型" % len(types))
        out(", ".join(names[:30]))
    else:
        out("introspection 关闭或不是 GraphQL（状态 %s）" % r.get("status"))


def cmd_asn(args):
    ips = [a for a in args[1:] if not a.startswith("-")]
    if not ips:
        die("用法: bb asn <ip...>")
    rows = []
    for ip in ips:
        r = fetch("https://ipwho.is/%s" % ip, timeout=10)
        try:
            d = json.loads(text_of(r))
        except Exception:
            d = {}
        conn = d.get("connection") or {}
        rows.append({"ip": ip, "asn": conn.get("asn"), "org": conn.get("org") or conn.get("isp"),
                     "domain": conn.get("domain")})
    if JSON_OUT:
        return jout(rows)
    for x in rows:
        out("%-16s %-10s %s" % (x["ip"], x["asn"] or "-", x["org"] or "-"))


def cmd_buckets(args):
    names = [a for a in args[1:] if not a.startswith("-")]
    if not names:
        die("用法: bb buckets <名字...>")
    hits = []
    for n in names:
        for url, sig in (("https://%s.s3.amazonaws.com/?list-type=2" % n, "<ListBucketResult"),
                         ("https://storage.googleapis.com/%s" % n, "\"items\""),
                         ("https://%s.blob.core.windows.net/?comp=list" % n, "<EnumerationResults")):
            r = fetch(url, timeout=8)
            if r.get("status") == 200 and sig in text_of(r):
                hits.append({"bucket": n, "url": url})
                break
    if JSON_OUT:
        return jout(hits)
    for h in hits:
        out("可列出: %s" % h["url"])
    if not hits:
        out("没有可公开列出的桶")


# ---------------------------------------------------------------- 变形 / 绕过

BLOCK_STATUS = (403, 406, 418, 429, 501, 503)
BLOCK_WORDS = ("blocked", "forbidden", "not acceptable", "access denied", "拦截", "拒绝访问",
               "security policy", "waf", "challenge", "just a moment")


def _looks_blocked(resp, baseline):
    st = resp.get("status")
    if st in BLOCK_STATUS:
        return True
    if st == 0:
        return False
    body = text_of(resp)[:4000].lower()
    if any(w in body for w in BLOCK_WORDS) and len(body) < 6000:
        return True
    if baseline and st != baseline and st in (400, 404) and len(body) < 800:
        return False
    return False


def cmd_evade(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb evade <url> [-p 参数] [-v 载荷] [--kinds raw,url,...] [--header-fuzz] [--method] [--path] [--chunked] [--all]")
    url = vals[0] if "://" in vals[0] else "https://" + vals[0]
    param = opt(args, "-p") or opt(args, "--param") or "q"
    payload = opt(args, "-v") or opt(args, "--payload") or "<script>alert(1)</script>"
    kinds = (opt(args, "--kinds") or "").split(",") if opt(args, "--kinds") else None
    show_all = "--all" in args

    if "--learn" in args:
        return _evade_learn(url, param)
    base = fetch(url)
    bst = base.get("status")
    up = urllib.parse.urlsplit(url)
    rows = []

    def record(name, u, r, used):
        body = text_of(r)
        plain = urllib.parse.unquote(used)
        reflected = (used in body) or (plain and plain in body)
        rows.append({"variant": name, "url": u, "status": r.get("status"),
                     "len": len(r.get("body") or b""), "reflected": reflected,
                     "blocked": _looks_blocked(r, bst),
                     "elapsed": r.get("elapsed"), "error": r.get("error")})

    direct_url = EV.set_param(url, param, payload)
    direct = fetch(direct_url)
    record("direct", direct_url, direct, payload)

    for name, v in EV.mutate(payload, kinds):
        if v == payload:
            continue
        record(name, EV.set_param(url, param, v), fetch(EV.set_param(url, param, v)), v)

    if "--header-fuzz" in args:
        for name, h in EV.header_sets():
            record("hdr-" + name, direct_url, fetch(direct_url, headers=h), payload)

    if "--method" in args:
        data = urllib.parse.urlencode({param: payload})
        record("post-form", url, fetch(url, method="POST", data=data,
                                       headers={"Content-Type": "application/x-www-form-urlencoded"}), payload)

    if "--path" in args:
        for name, p in EV.path_variants(up.path or "/"):
            nu = urllib.parse.urlunsplit((up.scheme, up.netloc, p, up.query, up.fragment))
            record("path-" + name, nu, fetch(nu), payload)

    if "--chunked" in args and up.scheme == "http":
        host, port = up.hostname, up.port or 80
        hdrs = {"Host": up.netloc, "Content-Type": "application/x-www-form-urlencoded"}
        raw = EV.raw_request(host, up.path or "/", "POST", hdrs,
                             ("%s=%s" % (param, urllib.parse.quote(payload))).encode(),
                             chunked=True, port=port, timeout=min(TIMEOUT, 10))
        rows.append({"variant": "chunked", "url": url, "status": raw[0], "len": len(raw[2]),
                     "reflected": payload in raw[2].decode("utf-8", "replace"),
                     "blocked": raw[0] in BLOCK_STATUS, "elapsed": None, "error": None})

    direct_blocked = rows[0]["blocked"]
    if "--auto" in args:
        _evolve(payload, url, param, rows, bst)
    for r in rows:
        r["bypass"] = bool(direct_blocked and not r["blocked"] and r["status"])

    if JSON_OUT:
        return jout({"url": url, "param": param, "baseline": bst,
                     "direct_blocked": direct_blocked, "rows": rows})
    out("%s  参数 %s  基线 %s" % (url, param, bst))
    out("直打: %s%s" % (rows[0]["status"], "（被拦）" if direct_blocked else "（未被拦，可能本来就不拦这类）"))
    out("")
    shown = [r for r in rows if r["bypass"] or r["reflected"] or show_all]
    if not shown:
        return out("所有变形结果与直打一致，没有更优的写法" if not direct_blocked else "全部被拦，逐条见 --all")
    out("%-14s %-5s %-8s %-6s %s" % ("变形", "状态", "长度", "反射", "判定"))
    for r in sorted(rows, key=lambda x: (not x["bypass"], x["status"])):
        if not (r["bypass"] or r["reflected"] or show_all):
            continue
        tag = "可能绕过" if r["bypass"] else ("被拦" if r["blocked"] else "")
        out("%-14s %-5s %-8s %-6s %s" % (r["variant"], r["status"], r["len"],
                                         "是" if r["reflected"] else "", tag))
    ok = [r for r in rows if r["bypass"]]
    if ok:
        out("")
        out("可用写法: " + ", ".join(r["variant"] for r in ok))
        out("首个可用 URL: " + ok[0]["url"])


# ---------------------------------------------------------------- 批量存活

UA_POOL = [
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0 Safari/537.36",
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15",
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:127.0) Gecko/20100101 Firefox/127.0",
    "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1",
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0 Mobile Safari/537.36",
    "curl/8.4.0",
]


def cmd_alive(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb alive <文件|url...> [--threads 16] [--save] [--code 200,301]")
    targets = []
    for v in vals:
        if os.path.exists(v):
            with open(v, encoding="utf-8", errors="replace") as f:
                targets += [l.strip() for l in f if l.strip() and not l.startswith("#")]
        else:
            targets.append(v)
    targets = list(dict.fromkeys(targets))
    want = opt(args, "--code")
    allowed = {int(x) for x in want.split(",")} if want else None
    threads = int(opt(args, "--threads", "16"))

    def one(u):
        tried = []
        if "://" in u:
            r = fetch(u, timeout=min(TIMEOUT, 10))
            tried.append((u, r))
        else:
            for scheme in ("https", "http"):
                r = fetch(scheme + "://" + u, timeout=min(TIMEOUT, 10))
                tried.append((scheme + "://" + u, r))
                if r.get("status"):
                    break
        for url, r in tried:
            st = r.get("status") or 0
            if st and (allowed is None or st in allowed):
                return {"url": url, "status": st, "len": len(r.get("body") or b""),
                        "title": title_of(text_of(r)),
                        "server": (r.get("headers") or {}).get("Server", "")}
        return None

    hits = []
    with cf.ThreadPoolExecutor(max_workers=threads) as ex:
        for r in ex.map(one, targets):
            if r:
                hits.append(r)
    hits.sort(key=lambda x: x["url"])
    if "--save" in args and hits:
        import subprocess
        for h in hits[:300]:
            try:
                subprocess.run(["minis-assets", "add", h["url"], "-k", "url", "--source", "bb alive"],
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=15)
            except Exception:
                pass
    if JSON_OUT:
        return jout({"tested": len(targets), "alive": hits})
    for h in hits:
        out("%-4s %-8d %-46s %s" % (h["status"], h["len"], h["url"][:46], h["title"][:40]))
    out("存活 %d / 输入 %d" % (len(hits), len(targets)))


def _asn_of_ip(ip):
    """Team Cymru DNS：8.8.8.8.origin.asn.cymru.com TXT -> "15169 | 8.8.8.0/24 | US | arin | ..." """
    try:
        ans = dns(ip + ".origin.asn.cymru.com", "TXT")
        for rec in ans or []:
            txt = rec if isinstance(rec, str) else str(rec)
            m = re.match(r"\s*(\d+)", txt)
            if m:
                return m.group(1)
    except Exception:
        pass
    return None


def _prefixes_of_asn(asn):
    out = []
    r = fetch("https://stat.ripe.net/data/announced-prefixes/data.json?resource=AS%s" % asn, timeout=25)
    try:
        d = json.loads(text_of(r)).get("data") or {}
        for p in d.get("prefixes") or []:
            if p.get("prefix"):
                out.append(p["prefix"])
    except Exception:
        pass
    return out


def cmd_cidr(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb cidr <ip|AS12345> [--max 80]")
    t = vals[0].strip()
    mx = int(opt(args, "--max", "80"))
    low = t.lower()
    asn = None
    if low.startswith("as"):
        asn = low[2:]
    elif low.isdigit():
        asn = low
    if asn:
        pre = _prefixes_of_asn(asn)
    else:
        asn = _asn_of_ip(t)
        pre = _prefixes_of_asn(asn) if asn else []
        if not pre:
            r = fetch("https://stat.ripe.net/data/prefix-overview/data.json?resource=%s" % t, timeout=25)
            try:
                d = json.loads(text_of(r)).get("data") or {}
                asns = [a.get("asn") for a in (d.get("asns") or []) if a.get("asn")]
                if asns:
                    asn = str(asns[0])
                    pre = _prefixes_of_asn(asn)
            except Exception:
                pass
    pre = sorted(dict.fromkeys(pre))[:mx]
    if JSON_OUT:
        return jout({"target": t, "asn": asn, "count": len(pre), "prefixes": pre})
    out("ASN: %s" % (asn or "未识别"))
    for p in pre:
        out("  " + p)
    out("共 %d 个网段（RIPE Stat 数据，用 bb ports / bb alive 展开）" % len(pre))


# ---------------------------------------------------------------- 子域总攻

PERM_PREFIX = ("dev", "test", "staging", "uat", "pre", "prod", "beta", "demo", "m", "api",
               "admin", "vpn", "git", "jenkins", "monitor", "internal", "oa", "mail", "ftp",
               "db", "cache", "static", "img", "pay", "open", "gateway", "auth", "sso", "log")
PERM_SUFFIX = ("-dev", "-test", "-uat", "-prod", "-old", "-new", "-bak", "-2", "1", "2", "-app", "-api")


def _wildcard_ips(domain):
    try:
        return {ai[4][0] for ai in socket.getaddrinfo("minis-wildcard-%d.%s" % (random.randint(1, 999999), domain),
                                                     None)}
    except Exception:
        return set()


def cmd_suball(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb suball <domain> [--brute] [-w dict:subs] [--perm] [--http] [--save] [-j]")
    domain = vals[0].lower().lstrip("*.").strip(".")
    use_brute = "--brute" in args
    use_perm = "--perm" in args
    probe_http = "--http" in args
    wild = _wildcard_ips(domain)
    if wild:
        err("! 检测到泛解析，将按 IP 过滤：%s" % ", ".join(sorted(wild)[:3]))

    found = {}

    def add(name, source):
        name = name.strip().lower().lstrip("*.")
        if not name.endswith(domain):
            return
        if name == domain:
            return
        found.setdefault(name, set()).add(source)

    # 1) 被动六源
    for src, fn in PASSIVE_SRC:
        try:
            for n in fn(domain):
                add(n, src)
        except Exception:
            pass
    # 2) 字典爆破（DNS）
    if use_brute or not found:
        words = _load_words(opt(args, "-w"), WORDS)
        words = words[: int(opt(args, "--max", "3000"))]

        def brute(w):
            name = w + "." + domain
            try:
                ips = {ai[4][0] for ai in socket.getaddrinfo(name, None)}
            except Exception:
                return
            if not ips:
                return
            if wild and ips <= wild:
                return
            add(name, "brute")

        with cf.ThreadPoolExecutor(max_workers=30) as ex:
            list(ex.map(brute, words))
    # 3) 排列组合
    if use_perm:
        base = sorted({n.split(".")[0] for n in found})
        cands = set()
        for b in base[:60]:
            for p in PERM_PREFIX:
                cands.add("%s-%s" % (p, b))
                cands.add("%s%s" % (p, b))
            for s in PERM_SUFFIX:
                cands.add(b + s)
        for name in sorted(cands)[:2000]:
            full = name + "." + domain
            try:
                ips = {ai[4][0] for ai in socket.getaddrinfo(full, None)}
            except Exception:
                continue
            if wild and ips <= wild:
                continue
            add(full, "perm")
    rows = [{"host": h, "sources": sorted(s)} for h, s in sorted(found.items())]
    if probe_http and rows:
        def probe(row):
            r = fetch("https://" + row["host"], timeout=6)
            if not r.get("status"):
                r = fetch("http://" + row["host"], timeout=6)
            row["status"] = r.get("status")
            row["title"] = title_of(text_of(r))
            return row

        with cf.ThreadPoolExecutor(max_workers=16) as ex:
            rows = list(ex.map(probe, rows))
    if "--save" in args:
        import subprocess
        for r in rows:
            try:
                subprocess.run(["minis-assets", "add", r["host"], "-k", "domain", "--source",
                                "bb suball:" + ",".join(r["sources"])],
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=15)
            except Exception:
                pass
    if JSON_OUT:
        return jout({"domain": domain, "wildcard": sorted(wild), "count": len(rows), "hosts": rows})
    for r in rows:
        extra = ""
        if probe_http:
            extra = "%s %s" % (r.get("status") or "-", (r.get("title") or "")[:36])
        out("%-46s %-22s %s" % (r["host"], ",".join(r["sources"])[:22], extra))
    out("唯一子域 %d（泛解析 %d 个 IP）" % (len(rows), len(wild)))


# ---------------------------------------------------------------- 表单抽取

FORM_RE = re.compile(r"<form\b([^>]*)>(.*?)</form>", re.I | re.S)
INPUT_RE = re.compile(r"<(input|textarea|select)\b([^>]*)>", re.I)


def _attrs(s):
    return {k.lower(): (v or "") for k, v in re.findall(r'([\w\-:]+)\s*=\s*["\']([^"\']*)["\']', s)}


def cmd_forms(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb forms <url> [-j]")
    url = vals[0] if "://" in vals[0] else "https://" + vals[0]
    r = fetch(url)
    html = text_of(r)
    forms = []
    for m in FORM_RE.finditer(html):
        attrs = _attrs(m.group(1))
        action = urllib.parse.urljoin(r.get("url") or url, attrs.get("action") or url)
        method = (attrs.get("method") or "GET").upper()
        fields = []
        for im in INPUT_RE.finditer(m.group(2)):
            a = _attrs(im.group(2))
            name = a.get("name")
            if not name or (a.get("type") or "").lower() in ("submit", "button", "reset", "image"):
                continue
            fields.append({"name": name, "type": (a.get("type") or im.group(1)).lower(),
                           "value": a.get("value", "")})
        forms.append({"action": action, "method": method, "enctype": attrs.get("enctype", ""),
                      "fields": fields, "csrf": [f["name"] for f in fields
                                                 if "csrf" in f["name"].lower() or "token" in f["name"].lower()]})
    if JSON_OUT:
        return jout({"page": url, "status": r.get("status"), "forms": forms})
    for i, f in enumerate(forms, 1):
        out("[%d] %s %s  (%d 个字段%s)" % (i, f["method"], f["action"], len(f["fields"]),
                                          "，含 token" if f["csrf"] else ""))
        for x in f["fields"]:
            out("    %-20s %-8s %s" % (x["name"], x["type"], x["value"][:30]))
    if not forms:
        out("页面上没有 form")


# ---------------------------------------------------------------- 隐藏参数

PARAM_WORDS = ("id uid user userid username name account email phone mobile token key apikey api_key "
               "secret password passwd pwd auth sid session lang language locale theme template view "
               "page p pagesize limit offset size count num start end from to date time year month day "
               "type kind category cat tag tags status state action mode op cmd command exec run url "
               "uri path file filename dir folder pathname host domain ip port server target src dest "
               "redirect redirect_uri return_url callback next continue goto ref referer referrer source "
               "format format_type output debug test admin role group org company dept project app "
               "version ver v debug_token access_token refresh_token client_id client_secret scope "
               "code verify vcode captcha otp nonce sign signature timestamp ts sort order by desc asc "
               "json callback jsonp pretty indent wsdl data body content text message msg title").split()


SQL_SIG = ("sql syntax", "mysql_fetch", "ora-0", "postgresql", "sqlite error",
           "unclosed quotation", "quoted string not properly terminated",
           "microsoft ole db", "odbc sql server", "syntax error at or near", "pg_query")


def _discover(url, words, threads=8):
    base = fetch(url)
    bst = base.get("status")
    bbody = base.get("body") or b""
    bh = hashlib.md5(bbody).hexdigest()
    blen = len(bbody)

    def one(name):
        canary = "%s%d" % (name, random.randint(1000, 9999))
        r = fetch(EV.set_param(url, name, canary), timeout=min(TIMEOUT, 10))
        if r.get("status") == 0:
            return None
        body = r.get("body") or b""
        if r.get("status") == bst and hashlib.md5(body).hexdigest() == bh:
            return None
        if abs(len(body) - blen) < 24 and r.get("status") == bst:
            return None
        canary2 = "%s%d" % (name, random.randint(100000, 999999))
        r2 = fetch(EV.set_param(url, name, canary2), timeout=min(TIMEOUT, 10))
        b2 = r2.get("body") or b""
        if (body.replace(canary.encode(), b"X") == b2.replace(canary2.encode(), b"X")
                and r2.get("status") == r.get("status")):
            return None
        return {"param": name, "status": r.get("status"), "len": len(body),
                "diff": len(body) - blen, "title": title_of(text_of(r))}

    hits = []
    with cf.ThreadPoolExecutor(max_workers=threads) as ex:
        for r in ex.map(one, words):
            if r:
                hits.append(r)
    hits.sort(key=lambda x: -abs(x["diff"]))
    return {"status": bst, "len": blen, "tested": len(words), "found": hits}


def cmd_param(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb param <url> [-w 字典] [--max 200]")
    url = vals[0] if "://" in vals[0] else "https://" + vals[0]
    words = _load_words(opt(args, "-w"), PARAM_WORDS)[: int(opt(args, "--max", "200"))]
    d = _discover(url, words)
    if JSON_OUT:
        return jout({"baseline": {"status": d["status"], "len": d["len"]},
                     "tested": d["tested"], "found": d["found"]})
    for r in d["found"]:
        out("%-18s %-4s %-8d %+d  %s" % (r["param"], r["status"], r["len"], r["diff"], r["title"]))
    out("试了 %d 个名字，有差异 %d 个（基线 %s/%d）" % (d["tested"], len(d["found"]), d["status"], d["len"]))


def _probe_param(url, param, method="GET"):
    hits = []

    def send(v):
        return fetch(EV.set_param(url, param, v), timeout=min(TIMEOUT, 10))

    marker = "m1n1sx"
    r = send(marker + "<svg/onload=alert(1)>")
    b = text_of(r)
    if marker in b and ("<svg" in b or "onload" in b):
        hits.append(("xss", "raw", r.get("status")))
    r = send("'")
    low = text_of(r).lower()
    sig = next((s for s in SQL_SIG if s in low), None)
    if sig:
        hits.append(("sqli", "error:" + sig, r.get("status")))
    t = send("1' AND '1'='1")
    f = send("1' AND '1'='2")
    if t.get("status") and f.get("status"):
        if t.get("status") != f.get("status") or abs(len(t.get("body") or b"") - len(f.get("body") or b"")) > 60:
            hits.append(("sqli", "boolean", t.get("status")))
    r = send("../../../../etc/passwd")
    if "root:x:0:0" in text_of(r):
        hits.append(("traversal", "etc/passwd", r.get("status")))
    r = send("{{7*7}}")
    tb = text_of(r)
    if "49" in tb and "{{7*7}}" not in tb:
        hits.append(("ssti", "49", r.get("status")))
    r = send("//minis-canary.example/x")
    loc = ""
    for k, v in (r.get("headers") or {}).items():
        if k.lower() == "location":
            loc = v
    if "minis-canary" in loc:
        hits.append(("redirect", "Location 反射", r.get("status")))
    r = send("%0d%0aMinis-Inject: 1")
    if any(k.lower() == "minis-inject" for k in (r.get("headers") or {})):
        hits.append(("crlf", "header injected", r.get("status")))
    return hits


def _save(title, sev, conf, asset, evidence):
    try:
        import subprocess
        subprocess.run(["minis-assets", "finding", "--title", title, "--sev", sev, "--conf", conf,
                        "--asset", asset, "--evidence", evidence],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=20)
    except Exception:
        pass


def cmd_fuzz(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb fuzz <url> [--params a,b,c] [-w 字典] [--max 30] [--save]")
    url = vals[0] if "://" in vals[0] else "https://" + vals[0]
    names = []
    given = opt(args, "--params")
    if given:
        names = [x.strip() for x in given.split(",") if x.strip()]
    else:
        words = _load_words(opt(args, "-w"), PARAM_WORDS)[: int(opt(args, "--max", "30"))]
        err("! 先做参数发现（%d 个候选）" % len(words))
        d = _discover(url, words)
        names = [x["param"] for x in d["found"]]
        if not names:
            return out("没发现可用参数；用 --params 指定已知参数再试")
        err("! 发现 %d 个参数，开始探测" % len(names))

    state_file = opt(args, "--state") or os.path.join(
        os.environ.get("MINIS_RUNS", "/var/minis/offloads/runs"), "fuzz-%s.json" % hashlib.md5(url.encode()).hexdigest()[:10])
    done = []
    if "--resume" in args and os.path.exists(state_file):
        try:
            done = json.load(open(state_file, encoding="utf-8")).get("done") or []
            err("! 断点续跑：已完成 %d 个参数" % len(done))
        except Exception:
            done = []
    todo = [n for n in names if n not in done]
    results = []

    def one(name):
        try:
            hits = _probe_param(url, name)
        except Exception:
            hits = []
        return {"param": name, "hits": hits}

    with cf.ThreadPoolExecutor(max_workers=int(opt(args, "-c", "4"))) as ex:
        for r in ex.map(one, todo):
            results.append(r)
            done.append(r["param"])
            try:
                os.makedirs(os.path.dirname(state_file), exist_ok=True)
                json.dump({"url": url, "done": done}, open(state_file, "w", encoding="utf-8"))
            except Exception:
                pass
    total = sum(len(r["hits"]) for r in results)
    if JSON_OUT:
        return jout({"url": url, "params": names, "results": results})
    for r in results:
        if not r["hits"]:
            continue
        for cls, ev, st in r["hits"]:
            out("%-16s %-10s %-6s %s" % (r["param"], cls, st, ev))
    out("参数 %d 个，命中 %d 处" % (len(names), total))
    if "--save" in args and total:
        host = host_of(url)
        for r in results:
            for cls, ev, st in r["hits"]:
                sev = "high" if cls in ("sqli", "traversal", "crlf") else "medium"
                _save("%s 疑似（%s）" % (cls, r["param"]), sev, "suspected", host,
                      "%s %s=%s -> %s" % (url, r["param"], ev, st))
        out("已按 suspected 写入资产库（用 minis-verify 逐条证实）")


# ---------------------------------------------------------------- 接口提取

API_PATTERNS = [
    (r'axios\.(get|post|put|delete|patch)\s*\(\s*["\']([^"\']{2,200})["\']', 2),
    (r'fetch\s*\(\s*["\']([^"\']{2,200})["\']', 1),
    (r'\$\.(get|post|ajax)\s*\(\s*["\']([^"\']{2,200})["\']', 2),
    (r'\.(?:open|send)\s*\(\s*["\'](?:GET|POST|PUT|DELETE)["\']\s*,\s*["\']([^"\']{2,200})["\']', 1),
    (r'["\']((?:/api|/v\d|/rest|/graphql|/admin|/internal|/service)[A-Za-z0-9_\-/\.]{1,120})["\']', 1),
]


def cmd_api(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb api <url|js> [--max 20] [--save]")
    target = vals[0]
    if target.startswith("http") and re.search(r"\.js(\?|$)", target):
        r = fetch(target)
        content = text_of(r)
        base = target
    else:
        base = target if "://" in target else "https://" + target
        page = fetch(base)
        html = text_of(page)
        srcs = [urllib.parse.urljoin(base, s) for s in
                re.findall(r'<script\b[^>]*src=["\']([^"\']+)', html, re.I)]
        chunks = [html]
        for s in srcs[: int(opt(args, "--max", "20"))]:
            rr = fetch(s, timeout=min(TIMEOUT, 15))
            if rr.get("body"):
                chunks.append(text_of(rr))
        content = "\n".join(chunks)
    found = {}
    for pat, gi in API_PATTERNS:
        for m in re.finditer(pat, content):
            if gi == 2:
                method, path = m.group(1).upper(), m.group(2)
            else:
                method, path = "GET", m.group(1)
            if not path.startswith(("/", "http")):
                continue
            u = path if path.startswith("http") else urllib.parse.urljoin(base, path)
            found.setdefault(u, set()).add(method)
    rows = [{"url": u, "methods": sorted(v)} for u, v in found.items()]
    rows.sort(key=lambda x: x["url"])
    if "--save" in args:
        import subprocess
        for r in rows[:200]:
            try:
                subprocess.run(["minis-assets", "add", r["url"], "-k", "url", "--source", "bb api"],
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=15)
            except Exception:
                pass
    if JSON_OUT:
        return jout({"base": base, "count": len(rows), "endpoints": rows})
    for r in rows[:150]:
        out("%-8s %s" % (",".join(r["methods"]), r["url"]))
    out("接口 %d 个" % len(rows))


LEARN_TOKENS = [
    ("尖括号 <>", "<x>"), ("单引号 '", "'"), ("双引号 \"", '"'), ("圆括号 ()", "(1)"),
    ("分号 ;", ";"), ("竖线 |", "|"), ("和号 &", "&"), ("等号 =", "="),
    ("斜杠 /", "/"), ("点点 ..", ".."), ("空字节 %00", "%00"), ("反引号 `", "`"),
    ("select", "select 1"), ("union", "union select"), ("sleep", "sleep(1)"),
    ("script", "<script>"), ("alert", "alert(1)"), ("onerror", "onerror=alert(1)"),
    ("passwd", "etc/passwd"), ("模板 {{}}", "{{7*7}}"), ("JNDI", "${jndi:ldap://x/a}"),
    ("cmd ;id", ";id"), ("换行", "%0a"),
]


def _evade_learn(url, param):
    """逐字符/逐关键字探测：哪些能过、哪些被拦，给一张可用字符表。"""
    base = fetch(url)
    bst = base.get("status")
    rows = []
    for name, tok in LEARN_TOKENS:
        r = fetch(EV.set_param(url, param, "mini" + tok + "mini"))
        blocked = _looks_blocked(r, bst)
        rows.append({"token": name, "blocked": blocked, "status": r.get("status"),
                     "len": len(r.get("body") or b"")})
    ok = [x["token"] for x in rows if not x["blocked"]]
    bad = [x["token"] for x in rows if x["blocked"]]
    if JSON_OUT:
        return jout({"url": url, "param": param, "baseline": bst, "rows": rows,
                     "allowed": ok, "blocked": bad})
    out("%s  参数 %s  基线 %s" % (url, param, bst))
    out("")
    out("%-14s %-6s %-5s %s" % ("字符/关键字", "状态", "长度", "判定"))
    for x in rows:
        out("%-14s %-6s %-5s %s" % (x["token"], x["status"], x["len"],
                                    "被拦" if x["blocked"] else "可过"))
    out("")
    out("可过 %d / 被拦 %d" % (len(ok), len(bad)))
    if bad:
        out("被拦: " + ", ".join(bad))
        out("建议：对这些字符改用双重编码/实体/全角后再打（见 bb evade --auto）")
    else:
        out("没有触发拦截，直接打即可")


# ---------------------------------------------------------------- 变形收敛

STACK_CHAINS = [
    ("url+case", ["url", "case"]),
    ("url2+case", ["url2", "case"]),
    ("url+sqlcomment", ["url", "sqlcomment"]),
    ("sqlcomment+tab", ["sqlcomment", "tab"]),
    ("entity+case", ["entity", "case"]),
    ("fullwidth+url", ["fullwidth", "url"]),
    ("nul+url", ["nul", "url"]),
    ("url+entity+case", ["url", "entity", "case"]),
    ("sqlcomment+tab+case", ["sqlcomment", "tab", "case"]),
    ("url2+sqlcomment+tab", ["url2", "sqlcomment", "tab"]),
    ("case+entity+fullwidth", ["case", "entity", "fullwidth"]),
    ("newline+url+case", ["newline", "url", "case"]),
]


def _apply_chain(payload, names):
    fns = dict(EV.MUTATORS)
    v = payload
    for n in names:
        fn = fns.get(n)
        if not fn:
            continue
        v = fn(v)
    return v


# ---------------------------------------------------------------- 虚拟主机

VHOST_WORDS = ("www mail webmail smtp pop imap vpn ns1 ns2 dev test staging uat pre prod "
               "admin portal api gateway git gitlab jenkins ci cd build deploy monitor "
               "grafana kibana status internal intranet oa crm erp hr finance app m mobile "
               "static cdn img image upload file files db mysql redis cache proxy").split()


def cmd_vhost(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb vhost <url|ip> -d 域名 [-w 字典] [--port 80]")
    url = vals[0]
    if "://" not in url:
        url = "https://" + url
    domain = opt(args, "-d") or opt(args, "--domain")
    if not domain:
        die("需要 -d 指定要枚举的域名（Host 头用 名字.域名）")
    words = _load_words(opt(args, "-w"), VHOST_WORDS)
    rnd = "minis-%d.%s" % (random.randint(10000, 99999), domain)
    base = fetch(url, headers={"Host": rnd})
    bst, bbody = base.get("status"), base.get("body") or b""
    bh = hashlib.md5(bbody).hexdigest()
    bl = len(bbody)

    def one(w):
        host = "%s.%s" % (w, domain)
        r = fetch(url, headers={"Host": host}, timeout=min(TIMEOUT, 10))
        body = r.get("body") or b""
        h = hashlib.md5(body).hexdigest()
        if r.get("status") == 0:
            return None
        if h == bh and r.get("status") == bst:
            return None
        if abs(len(body) - bl) < 64 and r.get("status") == bst:
            return None
        return {"host": host, "status": r.get("status"), "len": len(body),
                "title": title_of(text_of(r))}

    found = []
    with cf.ThreadPoolExecutor(max_workers=16) as ex:
        for r in ex.map(one, words):
            if r:
                found.append(r)
    if JSON_OUT:
        return jout({"baseline": {"status": bst, "len": bl}, "found": found})
    for r in sorted(found, key=lambda x: x["host"]):
        out("%-40s %-4s %-8s %s" % (r["host"], r["status"], r["len"], r["title"]))
    out("共 %d 个虚拟主机（基线 %s/%d）" % (len(found), bst, bl))


def _evolve(payload, url, param, rows, bst, rounds=1):
    """在单点变形都没绕过的前提下，叠加组合再试。"""
    tried = {r["variant"] for r in rows}
    for name, chain in STACK_CHAINS:
        if name in tried:
            continue
        v = _apply_chain(payload, chain)
        if v == payload:
            continue
        r = fetch(EV.set_param(url, param, v))
        row = {"variant": name, "url": EV.set_param(url, param, v), "status": r.get("status"),
               "len": len(r.get("body") or b""), "reflected": v in text_of(r),
               "blocked": _looks_blocked(r, bst), "elapsed": r.get("elapsed"), "error": r.get("error")}
        rows.append(row)
        if not row["blocked"] and row["status"]:
            break
    return rows


# ---------------------------------------------------------------- 被动收集

def _src_crtsh(d):
    r = fetch("https://crt.sh/?q=%25.%s&output=json" % d, timeout=30)
    names = set()
    try:
        for x in json.loads(text_of(r) or "[]"):
            for n in str(x.get("name_value") or "").split("\n"):
                names.add(n.strip().lstrip("*.").lower())
    except Exception:
        pass
    return names


def _src_certspotter(d):
    r = fetch("https://api.certspotter.com/v1/issuances?domain=%s&include_subdomains=true&expand=dns_names" % d, timeout=20)
    names = set()
    try:
        for x in json.loads(text_of(r) or "[]"):
            for n in (x.get("dns_names") or []):
                names.add(str(n).strip().lstrip("*.").lower())
    except Exception:
        pass
    return names


def _src_hackertarget(d):
    r = fetch("https://api.hackertarget.com/hostsearch/?q=%s" % d, timeout=20)
    names = set()
    for line in text_of(r).splitlines():
        if "," in line:
            names.add(line.split(",")[0].strip().lower())
    return names


def _src_rapiddns(d):
    r = fetch("https://rapiddns.io/subdomain/%s?full=1" % d, timeout=25)
    txt = text_of(r).lower()
    return set(re.findall(r"([a-z0-9_\-\.]+\.%s)" % re.escape(d), txt))


def _src_otx(d):
    r = fetch("https://otx.alienvault.com/api/v1/indicators/domain/%s/passive_dns" % d, timeout=20)
    names = set()
    try:
        for x in (json.loads(text_of(r)) or {}).get("passive_dns") or []:
            names.add(str(x.get("hostname") or "").strip().lower())
    except Exception:
        pass
    return names


def _src_urlscan(d):
    r = fetch("https://urlscan.io/api/v1/search/?q=domain:%s&size=200" % d, timeout=20)
    names = set()
    try:
        for x in (json.loads(text_of(r)) or {}).get("results") or []:
            names.add(str((x.get("page") or {}).get("domain") or "").strip().lower())
    except Exception:
        pass
    return names


PASSIVE_SRC = [("crt.sh", _src_crtsh), ("certspotter", _src_certspotter),
               ("hackertarget", _src_hackertarget), ("rapiddns", _src_rapiddns),
               ("otx", _src_otx), ("urlscan", _src_urlscan)]


def cmd_passive(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb passive <domain> [--only crt.sh,otx] [-j]")
    d = vals[0].lower().lstrip("*.").strip(".")
    only = (opt(args, "--only") or "").split(",") if opt(args, "--only") else None
    per = {}
    with cf.ThreadPoolExecutor(max_workers=6) as ex:
        futs = {}
        for name, fn in PASSIVE_SRC:
            if only and name not in only:
                continue
            futs[ex.submit(fn, d)] = name
        for f in cf.as_completed(futs):
            name = futs[f]
            try:
                per[name] = sorted({x for x in f.result() if x and x.endswith(d)})
            except Exception:
                per[name] = []
    allnames = sorted({x for v in per.values() for x in v})
    if JSON_OUT:
        return jout({"domain": d, "total": len(allnames), "by_source": {k: len(v) for k, v in per.items()},
                     "hosts": allnames})
    for k, v in per.items():
        out("%-14s %d" % (k, len(v)))
    out("唯一主机 %d" % len(allnames))
    for n in allnames[:200]:
        out("  " + n)
    if len(allnames) > 200:
        out("  ... 其余 %d 条用 -j 取" % (len(allnames) - 200))


# ---------------------------------------------------------------- sourcemap

def cmd_sourcemap(args):
    vals = [a for a in args[1:] if not a.startswith("-")]
    if not vals:
        die("用法: bb sourcemap <js-url> [--save 目录] [-j]")
    url = vals[0] if "://" in vals[0] else "https://" + vals[0]
    save = opt(args, "--save")
    r = fetch(url)
    if r.get("status") != 200:
        return die("取不到 JS（状态 %s）" % r.get("status"))
    txt = text_of(r)
    m = re.search(r"sourceMappingURL=([^\s'\"]+)", txt)
    data = None
    if not m:
        return out("没有 sourceMappingURL（可能已剥离）")
    ref = m.group(1)
    if ref.startswith("data:"):
        try:
            data = json.loads(base64.b64decode(ref.split(",", 1)[1]))
        except Exception as e:
            return die("内联 map 解析失败: %s" % e)
        mapurl = "data:inline"
    else:
        mapurl = urllib.parse.urljoin(r.get("url") or url, ref)
        mr = fetch(mapurl)
        if mr.get("status") != 200:
            return die("map 取不到（状态 %s）: %s" % (mr.get("status"), mapurl))
        try:
            data = json.loads(text_of(mr))
        except Exception as e:
            return die("map 不是合法 JSON: %s" % e)
    sources = data.get("sources") or []
    contents = data.get("sourcesContent") or []
    res = {"js": url, "map": mapurl, "sources": len(sources), "with_content": len(contents),
           "file": data.get("file"), "root": data.get("sourceRoot"), "list": sources[:200]}
    if save:
        os.makedirs(save, exist_ok=True)
        n = 0
        for i, s in enumerate(sources):
            rel = re.sub(r"^(\.\./)+|^webpack://|^/", "", str(s)).replace(":", "_")
            rel = os.path.normpath(rel).lstrip("./")
            p = os.path.join(save, rel)
            os.makedirs(os.path.dirname(p) or save, exist_ok=True)
            body = contents[i] if i < len(contents) and contents[i] else ""
            if not body:
                continue
            try:
                with open(p, "w", encoding="utf-8", errors="replace") as f:
                    f.write(body)
                n += 1
            except Exception:
                pass
        res["saved"] = n
    if JSON_OUT:
        return jout(res)
    out("map: %s" % mapurl)
    out("sources %d（含内容 %d）" % (len(sources), len(contents)))
    for s in sources[:60]:
        out("  " + str(s))
    if len(sources) > 60:
        out("  ... 其余 %d 条用 -j 取" % (len(sources) - 60))
    if save:
        out("已落盘 %d 个源文件到 %s" % (res.get("saved", 0), save))


def cmd_pool(args):
    """把一份目标清单拆成队列任务，交给 minis-pool 多进程/多设备跑。
    用法: bb pool <清单文件> -- <命令模板，用 {} 代表目标>
    例:   bb pool hosts.txt -- bb dir {} --depth 1 --ext
    """
    vals = [a for a in args[1:] if not a.startswith("-")]
    if "--" not in args:
        die("用法: bb pool <清单文件> -- <命令模板，{} 代表目标>")
    i = args.index("--")
    path = next((a for a in args[1:i] if not a.startswith("-")), "")
    tpl = args[i + 1:]
    if not path or not tpl:
        die("用法: bb pool <清单文件> -- <命令模板，{} 代表目标>")
    if not os.path.exists(path):
        die("清单不存在: " + path)
    targets = [x.strip() for x in open(path, encoding="utf-8", errors="replace")
               if x.strip() and not x.strip().startswith("#")]
    if not targets:
        return out("清单是空的")
    if shutil.which("minis-pool"):
        base = [shutil.which("minis-pool")]
    else:
        base = [sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "pool.py")]
    shards = 0
    for j, a in enumerate(args[1:i]):
        if a == "--shards" and j + 2 <= i:
            try:
                shards = int(args[1 + j + 1])
            except Exception:
                shards = 0
    n = 0
    for t in targets:
        cmd = [x.replace("{}", t) for x in tpl]
        label = "%s %s" % (os.path.basename(cmd[0]), t)
        sarg = []
        if shards > 0:
            hh = int(hashlib.md5(host_of(t).encode()).hexdigest()[:8], 16)
            sarg = ["--shard", str(hh % shards)]
        r = subprocess.run(base + ["add", label, "--"] + sarg + cmd, capture_output=True, text=True)
        if r.returncode == 0:
            n += 1
        else:
            err("! 入队失败 %s: %s" % (t, (r.stderr or "").strip()[:80]))
    out("已入队 %d / %d 个目标%s" % (n, len(targets), ("，分 %d 片" % shards) if shards else ""))
    if shards:
        out("开跑: minis-pool run -w %d --shards %d   （每进程只吃自己那片，多设备同样加 --shard i）" % (shards, shards))
    else:
        out("开跑: minis-pool run -w 4       看进度: minis-pool status")
    out("按域限速: 任意命令加环境变量 MINIS_RATE=2 表示每域每秒 2 个请求")

CMDS = {
    "http": cmd_http, "ports": cmd_ports, "dns": cmd_dns, "axfr": cmd_axfr, "sub": cmd_sub,
    "ct": cmd_ct, "dir": cmd_dir, "tech": cmd_tech, "crawl": cmd_crawl, "js": cmd_js,
    "cors": cmd_cors, "tls": cmd_tls, "takeover": cmd_takeover, "geo": cmd_geo, "digest": cmd_digest,
    "waf": cmd_waf, "swagger": cmd_swagger, "graphql": cmd_graphql, "asn": cmd_asn, "buckets": cmd_buckets,
    "evade": cmd_evade, "passive": cmd_passive, "sourcemap": cmd_sourcemap, "vhost": cmd_vhost,
    "param": cmd_param, "fuzz": cmd_fuzz, "api": cmd_api,
    "alive": cmd_alive, "cidr": cmd_cidr, "suball": cmd_suball, "forms": cmd_forms,
    "pool": cmd_pool,
}


def _in_scope(target, d):
    def host(t):
        if "://" in t:
            return (urllib.parse.urlparse(t).hostname or "").lower()
        return t.split("/")[0].split(":")[0].lower()

    h = host(target)
    for rule in d.get("deny") or []:
        r = rule.lower().lstrip("*.")
        if h == r or h.endswith("." + r):
            return False
    for rule in d.get("allow") or []:
        r = rule.lower().lstrip("*.")
        try:
            if ipaddress.ip_address(h) in ipaddress.ip_network(r, strict=False):
                return True
        except Exception:
            pass
        if h == r or h.endswith("." + r):
            return True
    return False


def scope_guard(argv):
    if os.environ.get("MINIS_SCOPE") == "off":
        return
    try:
        with open("/etc/minis/scope/scope.json", encoding="utf-8") as f:
            d = json.load(f)
    except Exception:
        return
    if not d.get("allow") or d.get("disabled"):
        return
    for a in argv[1:]:
        if a.startswith("-") or a.startswith("/") or a.startswith("dict:") or os.path.exists(a):
            continue
        if "://" in a or re.match(r"^[\w.\-]+\.[A-Za-z]{2,}", a):
            if not _in_scope(a, d):
                err("x 越界：%s 不在授权范围（%s）。minis-scope add 后重试" % (a, d.get("project") or "?"))
                sys.exit(3)


def main():
    argv = parse_global(sys.argv[1:])
    if not argv or argv[0] in ("help", "-h", "--help"):
        print(__doc__)
        return
    fn = CMDS.get(argv[0])
    if not fn:
        die("未知子命令: %s（bb help 看列表）" % argv[0])
    scope_guard(argv)
    fn(argv)


if __name__ == "__main__":
    main()
