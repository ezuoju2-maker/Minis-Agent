#!/usr/bin/env python3
"""minis-proxy — 出口代理池（自动采集 / 校验 / 打分 / 轮换）。

零成本能做到的是“公开代理池 + 免费额度商”的组合，不是真住宅。住宅代理必须付费，
任何号称免费住宅的都是拿你当节点或直接偷流量。这里把「来源」做成可插拔的：

  minis-proxy sources                看内置来源和状态
  minis-proxy add <url|文件> [--type http|socks5]   加一个自定义来源（订阅/列表）
  minis-proxy provider add webshare <token>        接免费额度商（10 个/月 1GB）
  minis-proxy refresh [--no-check]   拉全部来源 → 去重 → 校验 → 归属地打分
  minis-proxy ls [--country CN] [--alive] [--limit 30]
  minis-proxy use <id>               设为当前出口（写 /etc/minis/proxy/env.sh）
  minis-proxy env                    输出 export 行，配 eval "$(minis-proxy env)"
  minis-proxy rotate                 换下一个可用出口
  minis-proxy pick [--n 3] [--clean] [--env]   按健康度排序挑最优出口
  minis-proxy test [--all]           复测
  minis-proxy off                    关掉
  minis-proxy status

每次 refresh 自动更新，不写死任何一家；某来源挂了只跳过它。
"""
import json
import os
import random
import re
import socket
import subprocess
import sys
import threading
import time
import urllib.parse
import urllib.request
import urllib.error
import concurrent.futures as cf

DIR = os.environ.get("MINIS_PROXY_DIR", "/etc/minis/proxy")
POOL = os.path.join(DIR, "pool.json")
CONF = os.path.join(DIR, "config.json")
ENVF = os.path.join(DIR, "env.sh")
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/134.0 Safari/537.36"

def die(m):
    print("x " + m, file=sys.stderr)
    sys.exit(1)


def ensure():
    os.makedirs(DIR, exist_ok=True)


def load(path, default):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return default


def save(path, data):
    ensure()
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
    os.replace(tmp, path)


def conf():
    c = load(CONF, {})
    c.setdefault("sources", {})
    c.setdefault("providers", {})
    c.setdefault("current", None)
    return c


def http(url, timeout=15, headers=None, proxy=None):
    h = {"User-Agent": UA}
    if headers:
        h.update(headers)
    handlers = []
    if proxy:
        handlers.append(urllib.request.ProxyHandler({"http": proxy, "https": proxy}))
    else:
        handlers.append(urllib.request.ProxyHandler({}))
    op = urllib.request.build_opener(*handlers)
    req = urllib.request.Request(url, headers=h)
    with op.open(req, timeout=timeout) as r:
        return r.read(2 * 1024 * 1024).decode("utf-8", "replace")


BUILTIN_SOURCES = {
    # —— 公开列表（纯文本 / HTML 都能吃，统一按 ip:port 正则提取）——
    "speedx-http": {"url": "https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/http.txt", "type": "http"},
    "speedx-socks5": {"url": "https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt", "type": "socks5"},
    "monosans-http": {"url": "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/http.txt", "type": "http"},
    "monosans-socks5": {"url": "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt", "type": "socks5"},
    "clarketm": {"url": "https://raw.githubusercontent.com/clarketm/proxy-list/master/proxy-list-raw.txt", "type": "http"},
    "hideip-http": {"url": "https://raw.githubusercontent.com/zloi-user/hideip.me/main/http.txt", "type": "http"},
    "hideip-socks5": {"url": "https://raw.githubusercontent.com/zloi-user/hideip.me/main/socks5.txt", "type": "socks5"},
    "proxifly-http": {"url": "https://raw.githubusercontent.com/proxifly/free-proxy-list/main/proxies/protocols/http/data.txt", "type": "http"},
    "proxifly-all": {"url": "https://raw.githubusercontent.com/proxifly/free-proxy-list/main/proxies/all/data.txt", "type": "socks5"},
    "mmpx12": {"url": "https://raw.githubusercontent.com/mmpx12/proxy-list/master/http.txt", "type": "http"},
    "shiftytr": {"url": "https://raw.githubusercontent.com/ShiftyTR/Proxy-List/master/http.txt", "type": "http"},
    "aliilapro": {"url": "https://raw.githubusercontent.com/ALIILAPRO/Proxy/main/http.txt", "type": "http"},
    "sunny9577": {"url": "https://raw.githubusercontent.com/sunny9577/proxy-scraper/master/proxies.txt", "type": "http"},
    "proxyspace": {"url": "https://proxyspace.pro/http.txt", "type": "http"},
    "hookzof-socks5": {"url": "https://raw.githubusercontent.com/hookzof/socks5_list/master/proxy.txt", "type": "socks5"},
    "roosterkid": {"url": "https://raw.githubusercontent.com/roosterkid/openproxylist/main/HTTPS_RAW.txt", "type": "http"},
    "proxy-list-download-http": {"url": "https://www.proxy-list.download/api/v1/get?type=http", "type": "http"},
    "proxy-list-download-socks5": {"url": "https://www.proxy-list.download/api/v1/get?type=socks5", "type": "socks5"},
    # —— API 型（部分网络环境可能被墙，失败自动跳过）——
    "proxyscrape-http": {"url": "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&protocol=http&proxy_format=ipport&format=text", "type": "http"},
    "geonode-api": {"url": "https://openproxylist.geonode.com/api/proxy-list?limit=500&page=1&sort_by=lastChecked&sort_type=desc", "type": "http", "format": "json"},
}

IDC_HINTS = ("amazon", "aws", "google", "microsoft", "azure", "digitalocean", "akamai", "linode",
             "ovh", "hetzner", "vultr", "contabo", "oracle", "cloudflare", "alibaba", "aliyun",
             "tencent", "leaseweb", "choopa", "m247", "hostinger", "godaddy", "namecheap", "ionos",
             "scaleway", "upcloud", "racknerd", "colocrossing", "psychz", "cogent", "hurricane",
             "server", "hosting", "datacenter", "data center", "cloud", "vps")

IPPORT = re.compile(r"(?<![\d.])((?:\d{1,3}\.){3}\d{1,3}):(\d{2,5})(?![\d])")


def _parse_json_proxies(body, default_type):
    out = []
    try:
        data = json.loads(body)
    except Exception:
        return out
    rows = data.get("data") if isinstance(data, dict) else data
    if not isinstance(rows, list):
        return out
    for r in rows:
        if not isinstance(r, dict):
            continue
        ip = r.get("ip") or r.get("host") or r.get("proxy_address") or ""
        port = r.get("port") or r.get("proxy_port") or ""
        if not ip or not port:
            continue
        proto = (r.get("protocols") or r.get("protocol") or default_type)
        if isinstance(proto, list):
            proto = proto[0] if proto else default_type
        proto = "socks5" if "socks" in str(proto).lower() and "4" not in str(proto) else default_type
        out.append({"addr": "%s:%s" % (ip, port), "type": proto, "auth": "",
                    "country": r.get("country") or ""})
    return out


def fetch_source(name, spec):
    try:
        if "url" in spec and spec["url"]:
            body = http(spec["url"], timeout=25)
        else:
            body = open(spec["file"], encoding="utf-8", errors="replace").read()
    except Exception as e:
        return name, [], str(e)
    out = []
    default_type = spec.get("type", "http")
    if spec.get("format") == "json" or body.lstrip()[:1] in ("[", "{"):
        out = _parse_json_proxies(body, default_type)
        if out:
            return name, out, None
    for line in body.splitlines():
        line = line.strip().strip('",')
        if not line or line.startswith("#") or line.startswith("//"):
            continue
        if line.startswith("http://") or line.startswith("https://") or line.startswith("socks"):
            u = urllib.parse.urlparse(line)
            auth = ""
            if u.username:
                auth = u.username + ":" + (u.password or "")
            addr = (u.hostname or "") + ":" + str(u.port or 80)
            typ = "socks5" if u.scheme.startswith("socks") else default_type
            out.append({"addr": addr, "type": typ, "auth": auth})
            continue
        for m in IPPORT.finditer(line):
            ip, port = m.group(1), m.group(2)
            if not (1 <= int(port) <= 65535):
                continue
            out.append({"addr": "%s:%s" % (ip, port), "type": default_type, "auth": ""})
    return name, out, None


def dnsbl(ip):
    """两个免费 DNSBL，命中返回黑名单名。"""
    if not re.match(r"^(?:\d{1,3}\.){3}\d{1,3}$", ip or ""):
        return []
    rev = ".".join(reversed(ip.split(".")))
    hit = []
    for zone in ("zen.spamhaus.org", "bl.spamcop.net"):
        try:
            r = socket.gethostbyname(rev + "." + zone)
            if r.startswith("127.") and not r.startswith("127.255.255"):
                hit.append(zone)
        except Exception:
            pass
    return hit


def anonymity(entry, timeout=6):
    proxy_url = "http://" + (entry.get("auth") + "@" if entry.get("auth") else "") + entry["addr"]
    try:
        body = http("http://httpbin.org/headers", timeout=timeout, proxy=proxy_url)
        h = json.loads(body).get("headers", {})
        low = {k.lower(): v for k, v in h.items()}
        if "x-forwarded-for" in low or "via" in low or "proxy-connection" in low:
            return "transparent"
        return "elite"
    except Exception:
        return "unknown"


def looks_idc(isp):
    low = (isp or "").lower()
    return any(h in low for h in IDC_HINTS)


def mark(e, good):
    """EWMA 健康度：单次探测权重 0.3，长期成功率高的排前面。"""
    old = e.get("health")
    old = 0.5 if old is None else float(old)
    e["health"] = round(old * 0.7 + (1.0 if good else 0.0) * 0.3, 3)
    if good:
        e["ok_count"] = int(e.get("ok_count") or 0) + 1
        e["last_ok"] = int(time.time())
    else:
        e["fail_count"] = int(e.get("fail_count") or 0) + 1
    return e


def score(e):
    if not e.get("alive"):
        return 0
    s = 80
    lat = e.get("latency") or 99999
    s += 10 if lat < 800 else 6 if lat < 2000 else 2 if lat < 5000 else -5
    if e.get("hosting"):
        s -= 25
    if e.get("blacklist"):
        s -= 35
    if e.get("anonymity") == "transparent":
        s -= 15
    if e.get("exit_ip") and not e.get("hosting"):
        s += 5
    h = e.get("health")
    if h is not None:
        s += int(round((float(h) - 0.5) * 20))
        if int(e.get("fail_count") or 0) >= 3 and int(e.get("ok_count") or 0) == 0:
            s -= 30
    return max(0, min(100, s))


def is_clean(e):
    return bool(e.get("alive")) and not e.get("blacklist") and not e.get("hosting") \
        and e.get("anonymity") != "transparent" and (e.get("score") or 0) >= 60


def fetch_webshare(token, page_size=100):
    url = "https://proxy.webshare.io/api/v2/proxy/list/?mode=direct&page=1&page_size=%d" % page_size
    body = http(url, timeout=25, headers={"Authorization": "Token " + token})
    d = json.loads(body)
    res = []
    for p in d.get("results", []):
        res.append({"addr": "%s:%s" % (p["proxy_address"], p["port"]),
                    "type": "http", "auth": "%s:%s" % (p["username"], p["password"]),
                    "source": "webshare"})
    return res


def socks5_get(entry, timeout=8):
    """通过 SOCKS5 取 ipwho.is，返回退出 IP。"""
    import socket as _s
    import ssl as _ssl
    host, port = entry["addr"].rsplit(":", 1)
    s = _s.create_connection((host, int(port)), timeout)
    s.settimeout(timeout)
    if entry.get("auth"):
        user, pwd = entry["auth"].split(":", 1)
        s.sendall(b"\x05\x02\x00\x02")
        if s.recv(2)[1] != 0x02:
            raise RuntimeError("no auth method")
        u, p = user.encode(), pwd.encode()
        s.sendall(bytes([5, len(u)]) + u + bytes([len(p)]) + p)
        if s.recv(2)[1] != 0:
            raise RuntimeError("auth failed")
    else:
        s.sendall(b"\x05\x01\x00")
        if s.recv(2)[1] != 0x00:
            raise RuntimeError("no noauth method")
    target = b"ipwho.is"
    s.sendall(bytes([5, 1, 0, 3, len(target)]) + target + (443).to_bytes(2, "big"))
    rep = s.recv(4)
    if len(rep) < 2 or rep[1] != 0:
        raise RuntimeError("connect failed")
    atyp = rep[3]
    if atyp == 1:
        s.recv(4)
    elif atyp == 4:
        s.recv(16)
    else:
        ln = s.recv(1)[0]
        s.recv(ln)
    s.recv(2)
    ctx = _ssl.create_default_context()
    ss = ctx.wrap_socket(s, server_hostname="ipwho.is")
    ss.sendall(b"GET / HTTP/1.1\r\nHost: ipwho.is\r\nUser-Agent: minis\r\nConnection: close\r\n\r\n")
    buf = b""
    while True:
        chunk = ss.recv(4096)
        if not chunk:
            break
        buf += chunk
        if len(buf) > 65536:
            break
    ss.close()
    body = buf.split(b"\r\n\r\n", 1)[-1].decode("utf-8", "replace")
    return json.loads(body)


def check(entry, timeout=8):
    if entry.get("type") == "socks5":
        started = time.time()
        try:
            d = socks5_get(entry, timeout)
            entry.update({"alive": True, "latency": int((time.time() - started) * 1000),
                          "exit_ip": d.get("ip", ""), "country": d.get("country_code", ""),
                          "city": d.get("city", ""),
                          "isp": (d.get("connection") or {}).get("isp", ""),
                          "hosting": (d.get("security") or {}).get("hosting"),
                          "proxy_flag": (d.get("security") or {}).get("proxy")})
        except Exception:
            entry.update({"alive": False, "latency": None})
        entry["checked"] = int(time.time())
        mark(entry, bool(entry.get("alive")))
        return entry
    addr = entry["addr"]
    started = time.time()
    proxy_url = "http://" + (entry.get("auth") + "@" if entry.get("auth") else "") + addr
    try:
        ip = http("https://ipwho.is/", timeout=timeout, proxy=proxy_url)
        d = json.loads(ip)
        if not d.get("success", True):
            raise RuntimeError("bad exit")
        exit_ip = d.get("ip", "")
        entry.update({"alive": True, "latency": int((time.time() - started) * 1000),
                      "exit_ip": exit_ip, "country": d.get("country_code", ""),
                      "city": d.get("city", ""), "isp": (d.get("connection") or {}).get("isp", ""),
                      "hosting": (d.get("security") or {}).get("hosting"),
                      "proxy_flag": (d.get("security") or {}).get("proxy")})
    except Exception:
        # 很多免费代理只支持明文 HTTP，用明文目标再试一次
        try:
            ip = http("http://ifconfig.me/ip", timeout=timeout, proxy=proxy_url).strip()
            if not re.match(r"^[\d\.]+$", ip):
                raise RuntimeError("bad body")
            entry.update({"alive": True, "latency": int((time.time() - started) * 1000),
                          "exit_ip": ip, "country": "", "city": "", "isp": ""})
        except Exception:
            entry.update({"alive": False, "latency": None})
    entry["checked"] = int(time.time())
    mark(entry, bool(entry.get("alive")))
    return entry


def cmd_sources(args, c):
    if len(args) >= 2 and args[0] in ("add", "remove", "rm"):
        if args[0] == "add":
            if len(args) < 3:
                die("用法: minis-proxy add <url|文件> [--type http|socks5]")
            target = args[2]
            typ = "http"
            if "--type" in args:
                typ = args[args.index("--type") + 1]
            key = "custom-" + str(int(time.time()))[-6:]
            spec = {"type": typ}
            if target.startswith("http"):
                spec["url"] = target
            else:
                spec["file"] = target
            c["sources"][key] = spec
            save(CONF, c)
            print("已加来源 %s -> %s" % (key, target))
            return
        key = args[1] if len(args) > 1 else ""
        c["sources"].pop(key, None)
        save(CONF, c)
        print("已删 " + key)
        return
    print("内置来源:")
    for k, v in BUILTIN_SOURCES.items():
        print("  %-18s %s (%s)" % (k, v["type"], v["url"][:70]))
    if c["sources"]:
        print("自定义来源:")
        for k, v in c["sources"].items():
            print("  %-18s %s" % (k, v.get("url") or v.get("file")))
    if c["providers"]:
        print("已接服务商: " + ", ".join(c["providers"].keys()))


def cmd_provider(args, c):
    if len(args) < 3:
        die("用法: minis-proxy provider add <webshare> <token> | provider ls | provider rm <名>")
    if args[0] == "ls":
        for k in c["providers"]:
            print(k)
        return
    if args[0] == "rm":
        c["providers"].pop(args[1], None)
        save(CONF, c)
        return
    name, token = args[1], args[2]
    c["providers"][name] = token
    save(CONF, c)
    print("已接 %s，下次 refresh 会一起拉" % name)


def cmd_refresh(args, c):
    no_check = "--no-check" in args
    pool = load(POOL, {"entries": [], "updated": 0})
    known = {e["addr"]: e for e in pool["entries"]}
    raw = []
    jobs = dict(BUILTIN_SOURCES)
    jobs.update(c["sources"])
    with cf.ThreadPoolExecutor(max_workers=6) as ex:
        futs = [ex.submit(fetch_source, k, v) for k, v in jobs.items()]
        for f in cf.as_completed(futs):
            name, items, err = f.result()
            if err:
                print("跳过来源 %-18s %s" % (name, err[:60]))
                continue
            for it in items:
                it["source"] = name
                raw.append(it)
    for name, token in c["providers"].items():
        try:
            if name == "webshare":
                items = fetch_webshare(token)
            else:
                print("跳过未知服务商 " + name)
                continue
            raw.extend(items)
            print("服务商 %s: %d 个" % (name, len(items)))
        except Exception as e:
            print("服务商 %s 失败: %s" % (name, str(e)[:60]))
    uniq = {}
    for it in raw:
        if it["addr"] not in uniq:
            uniq[it["addr"]] = it
    print("去重后 %d 个（新 %d）" % (len(uniq), len(set(uniq) - set(known))))
    entries = list(uniq.values())
    for e in entries:
        old = known.get(e["addr"])
        if old:
            e.update({k: old.get(k) for k in ("alive", "latency", "exit_ip", "country", "city",
                                              "isp", "probe_fail") if old.get(k) is not None})
        e.setdefault("probe_fail", 0)
    if not no_check:
        random.shuffle(entries)
        cap = 1200
        if "--check" in args:
            try:
                cap = int(args[args.index("--check") + 1])
            except Exception:
                pass
        sample = entries[:cap]
        print("校验 %d 个（并发 60，约 2-4 分钟）…" % len(sample))
        with cf.ThreadPoolExecutor(max_workers=60) as ex:
            sample = list(ex.map(check, sample))
        alive = [e for e in sample if e.get("alive")]
        print("存活 %d，测匿名性与黑名单…" % len(alive))

        def enrich(e):
            if not e.get("alive"):
                e["score"] = 0
                return e
            e["anonymity"] = anonymity(e)
            if looks_idc(e.get("isp")):
                e["hosting"] = True
            e["blacklist"] = dnsbl(e.get("exit_ip", ""))
            e["score"] = score(e)
            return e

        with cf.ThreadPoolExecutor(max_workers=40) as ex:
            sample = list(ex.map(enrich, sample))
        entries = sample
    # 排序：纯净优先，其次分数，其次延迟
    entries.sort(key=lambda e: (0 if is_clean(e) else 1, -(e.get("score") or 0),
                                e.get("latency") or 99999))
    for i, e in enumerate(entries):
        e["id"] = i + 1
    pool = {"entries": entries, "updated": int(time.time())}
    save(POOL, pool)
    alive = sum(1 for e in entries if e.get("alive"))
    clean = sum(1 for e in entries if is_clean(e))
    print("已更新：%d 个，可用 %d 个，纯净 %d 个" % (len(entries), alive, clean))


def cmd_ls(args, c):
    pool = load(POOL, {"entries": []})
    entries = pool["entries"]
    country = ""
    if "--country" in args:
        country = args[args.index("--country") + 1].upper()
    alive_only = "--alive" in args
    clean_only = "--clean" in args
    no_bl = "--no-bl" in args
    want_idc = "--idc" in args
    no_idc = "--no-idc" in args
    anon = args[args.index("--anon") + 1].lower() if "--anon" in args else ""
    max_lat = int(args[args.index("--max-latency") + 1]) if "--max-latency" in args else 0
    min_score = int(args[args.index("--min-score") + 1]) if "--min-score" in args else -1
    as_json = "-j" in args or "--json" in args
    limit = 30
    if "--limit" in args:
        limit = int(args[args.index("--limit") + 1])
    shown = 0
    picked = []
    for e in entries:
        if alive_only and not e.get("alive"):
            continue
        if clean_only and not is_clean(e):
            continue
        if no_bl and e.get("blacklist"):
            continue
        if want_idc and not e.get("hosting"):
            continue
        if no_idc and e.get("hosting"):
            continue
        if anon and (e.get("anonymity") or "unknown") != anon:
            continue
        if max_lat and (not e.get("latency") or e["latency"] > max_lat):
            continue
        if min_score >= 0 and (e.get("score") or 0) < min_score:
            continue
        if country and e.get("country") != country:
            continue
        picked.append(e)
    if as_json:
        return print(json.dumps(picked[:limit], ensure_ascii=False, indent=1))
    for e in picked:
        tags = []
        if is_clean(e):
            tags.append("CLEAN")
        if e.get("blacklist"):
            tags.append("BL:" + ",".join(x.split(".")[0] for x in e["blacklist"]))
        if e.get("hosting"):
            tags.append("IDC")
        if e.get("anonymity") == "transparent":
            tags.append("TRANS")
        print("%-4d %-22s %-5s %-4s %-6s %-5s %-22s %-16s %s" % (
            e.get("id", 0), e["addr"], e.get("type", "http"), e.get("country") or "-",
            ("%dms" % e["latency"]) if e.get("latency") else "-",
            e.get("score", 0), (e.get("isp") or "")[:22],
            ",".join(tags) or "-", e.get("source", "")))
        shown += 1
        if shown >= limit:
            break
    if not shown:
        print("没有匹配的代理，先 minis-proxy refresh")


def cmd_show(args, c):
    if not args:
        die("用法: minis-proxy show <id>")
    pool = load(POOL, {"entries": []})
    e = next((x for x in pool["entries"] if str(x.get("id")) == str(args[0])), None)
    if not e:
        die("没有这个 id")
    print(json.dumps(e, ensure_ascii=False, indent=1))


def cmd_run(args, c):
    """用当前出口跑一条命令：minis-proxy run curl -sI https://x"""
    if not args:
        die("用法: minis-proxy run <命令...>")
    env = dict(os.environ)
    try:
        for line in open(ENVF, encoding="utf-8"):
            line = line.strip()
            if line.startswith("export "):
                k, _, v = line[7:].partition("=")
                env[k.strip()] = v.strip().strip('"')
    except Exception:
        pass
    sys.exit(subprocess.call(args, env=env))


def write_env(entry):
    ensure()
    if not entry:
        with open(ENVF, "w") as f:
            f.write("unset http_proxy https_proxy all_proxy HTTP_PROXY HTTPS_PROXY ALL_PROXY\n")
        return
    scheme = "socks5h" if entry.get("type") == "socks5" else "http"
    url = scheme + "://" + (entry.get("auth") + "@" if entry.get("auth") else "") + entry["addr"]
    with open(ENVF, "w") as f:
        f.write('export http_proxy="%s"\n' % url)
        f.write('export https_proxy="%s"\n' % url)
        f.write('export all_proxy="%s"\n' % url)
        f.write('export HTTP_PROXY="$http_proxy"\nexport HTTPS_PROXY="$https_proxy"\n')
        f.write('export MINIS_PROXY_CURRENT="%s"\n' % entry["addr"])


def cmd_pick(args, c, idx=None):
    """按健康度挑最优出口：pick [--n 3] [--clean] [--env]"""
    pool = load(POOL, {"entries": []})
    n = 1
    if "--n" in args:
        try:
            n = max(1, int(args[args.index("--n") + 1]))
        except Exception:
            n = 1
    cands = [e for e in pool["entries"] if e.get("alive")]
    if "--clean" in args:
        cands = [e for e in cands if is_clean(e)]
    cands.sort(key=lambda e: (score(e), float(e.get("health") or 0), -(e.get("latency") or 99999)),
               reverse=True)
    if not cands:
        die("没有可用代理：先 minis-proxy refresh")
    top = cands[:n]
    if "--env" in args and top:
        write_env(top[0])
    for e in top:
        print("%-22s score=%-3s 健康=%-5s 延迟=%-6s %s %s" % (
            e["addr"], score(e), e.get("health", "-"), e.get("latency") or "-",
            e.get("country") or "?", "机房" if e.get("hosting") else "住宅/未知"))
    if "--env" in args and top:
        print('已设为当前出口，生效: eval "$(minis-proxy env)"')
    return top


def cmd_use(args, c, idx=None):
    pool = load(POOL, {"entries": []})
    target = None
    if idx is None and "--clean" in args:
        target = next((e for e in pool["entries"] if is_clean(e)), None)
        if not target:
            die("池里还没有纯净代理：先 minis-proxy refresh，或放宽用 ls --alive")
    elif idx is not None:
        target = next((e for e in pool["entries"] if e.get("id") == idx and e.get("alive")), None)
    if not target:
        die("没有这个可用代理")
    if not is_clean(target):
        print("提示：这个出口 score=%s%s%s%s，仍按你的判断使用" % (
            target.get("score"),
            "，命中黑名单" if target.get("blacklist") else "",
            "，机房 IP" if target.get("hosting") else "",
            "，会透传真实 IP" if target.get("anonymity") == "transparent" else ""),
            file=sys.stderr)
    c["current"] = target["addr"]
    save(CONF, c)
    write_env(target)
    print('当前出口 %s (%s %s) — 生效: eval "$(minis-proxy env)"' %
          (target["addr"], target.get("country") or "?", target.get("latency") or "?"))


def cmd_rotate(args, c):
    pool = load(POOL, {"entries": []})
    alive = [e for e in pool["entries"] if e.get("alive")]
    if not alive:
        die("池里没有可用代理")
    cur = c.get("current")
    nxt = None
    for i, e in enumerate(alive):
        if e["addr"] == cur:
            nxt = alive[(i + 1) % len(alive)]
            break
    nxt = nxt or random.choice(alive)
    c["current"] = nxt["addr"]
    save(CONF, c)
    write_env(nxt)
    print("已换到 %s (%s)" % (nxt["addr"], nxt.get("country") or "?"))


def cmd_off(args, c):
    c["current"] = None
    save(CONF, c)
    write_env(None)
    print("已关闭代理出口")


def cmd_env(args, c):
    if os.path.exists(ENVF):
        print(open(ENVF).read().strip())
    else:
        print("unset http_proxy https_proxy all_proxy")


def cmd_test(args, c):
    pool = load(POOL, {"entries": []})
    entries = pool["entries"] if "--all" in args else [e for e in pool["entries"] if e.get("alive")][:30]
    ok = 0
    with cf.ThreadPoolExecutor(max_workers=20) as ex:
        for e in ex.map(check, entries):
            if e.get("alive"):
                ok += 1
                print("OK   %-22s %-4dms %-6s %s" % (e["addr"], e["latency"], e.get("country") or "-",
                                                     e.get("exit_ip") or ""))
            else:
                print("FAIL %s" % e["addr"])
    save(POOL, pool)
    print("可用 %d / %d" % (ok, len(entries)))


def cmd_status(args, c):
    pool = load(POOL, {"entries": [], "updated": 0})
    alive = [e for e in pool["entries"] if e.get("alive")]
    print("池: %d 个，可用 %d 个" % (len(pool["entries"]), len(alive)))
    if pool.get("updated"):
        print("上次刷新: " + time.strftime("%m-%d %H:%M", time.localtime(pool["updated"])))
    print("当前出口: " + (c.get("current") or "未设置"))
    if alive:
        from collections import Counter
        print("国家分布: " + ", ".join("%s=%d" % (k or "?", v)
                                       for k, v in Counter(e.get("country") or "?" for e in alive).most_common(8)))


def cmd_export(args, c):
    pool = load(POOL, {"entries": []})
    path = args[1] if len(args) > 1 else ""
    lines = ["%s://%s%s" % ("socks5" if e.get("type") == "socks5" else "http",
                           (e.get("auth") + "@") if e.get("auth") else "", e["addr"])
             for e in pool["entries"] if e.get("alive")]
    data = "\n".join(lines)
    if path:
        open(path, "w").write(data + "\n")
        print("已导出 %d 条 -> %s" % (len(lines), path))
    else:
        print(data)


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("help", "-h", "--help"):
        print(__doc__)
        return
    c = conf()
    cmd, rest = args[0], args[1:]
    if cmd == "sources":
        return cmd_sources(rest, c)
    if cmd == "add":
        return cmd_sources(["add"] + rest, c)
    if cmd == "provider":
        return cmd_provider(rest, c)
    if cmd == "refresh":
        return cmd_refresh(rest, c)
    if cmd == "ls":
        return cmd_ls(rest, c)
    if cmd == "use":
        if not rest:
            die("用法: minis-proxy use <id> | use --clean | use <id> --force")
        if "--clean" in rest:
            return cmd_use(rest, c, None)
        nums = [a for a in rest if a.isdigit()]
        if not nums:
            die("用法: minis-proxy use <id> | use --clean")
        return cmd_use(rest, c, int(nums[0]))
    if cmd in ("pick", "best"):
        return cmd_pick(rest, c)
    if cmd == "show":
        return cmd_show(rest, c)
    if cmd == "run":
        return cmd_run(rest, c)
    if cmd == "rotate":
        return cmd_rotate(rest, c)
    if cmd == "off":
        return cmd_off(rest, c)
    if cmd == "env":
        return cmd_env(rest, c)
    if cmd == "test":
        return cmd_test(rest, c)
    if cmd == "status":
        return cmd_status(rest, c)
    if cmd == "export":
        return cmd_export(rest, c)
    die("未知子命令: " + cmd)


if __name__ == "__main__":
    main()
