#!/usr/bin/env python3
"""minis-oob — 带外通道客户端（HTTP / DNS 多来源，可自动切换）。

一个 OOB 服务不够用是常态：Cloudflare Worker 只覆盖 HTTP(S)，DNS 盲注必须走
权威 DNS 或公共 DNS 日志。这里把来源做成可插拔，缺哪个补哪个，不写死一家：

  minis-oob init http <worker地址> <口令> <通配域名>   自建 CF Worker（HTTP+HTTPS）
  minis-oob init dnslog                                公共 DNS 日志（零注册，仅 DNS）
  minis-oob init api <URL模板>                         任意自建/第三方的 JSON 接口
  minis-oob providers                                  看已配来源
  minis-oob new <标签> [--via http|dnslog|api]         发一个专属域名
  minis-oob wait <token> [秒]                          阻塞等命中（默认 120s）
  minis-oob poll <token>                               只查一次
  minis-oob ls / status / test
  minis-oob dns-serve [--port 53]                      自带权威 DNS 小服务（需公网 IP）

token 记录在 /etc/minis/oob/tokens.json，命中追加到 hits.jsonl。
wait 命中退出码 0，超时退出码 2，未配置退出码 1 —— 便于脚本判断。
"""
import http.cookiejar
import json
import os
import random
import re
import socket
import struct
import sys
import time
import urllib.parse
import urllib.request

DIR = os.environ.get("MINIS_OOB_DIR", "/etc/minis/oob")
CONF = os.path.join(DIR, "config.json")
TOKENS = os.path.join(DIR, "tokens.json")
HITS = os.path.join(DIR, "hits.jsonl")
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/134.0 Safari/537.36"


def die(msg, code=1):
    print("x " + msg, file=sys.stderr)
    sys.exit(code)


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
    c.setdefault("providers", {})
    if c.get("base") and "http" not in c["providers"]:
        c["providers"]["http"] = {"base": c["base"], "secret": c.get("secret", ""),
                                  "domain": c.get("domain", "")}
    c.setdefault("default", "http" if "http" in c["providers"] else
                 ("dnslog" if "dnslog" in c["providers"] else "api"))
    return c


def http_get(url, timeout=15, cookie=None):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    if cookie:
        req.add_header("Cookie", cookie)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read().decode("utf-8", "replace"), r.headers.get("Set-Cookie", "")


# ---------------------------------------------------------------- 各来源

def dnslog_init():
    jar = http.cookiejar.CookieJar()
    op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
    req = urllib.request.Request("http://www.dnslog.cn/getdomain.php?getdomain=1",
                                 headers={"User-Agent": UA})
    with op.open(req, timeout=15) as r:
        domain = r.read().decode().strip()
    cookie = "; ".join("%s=%s" % (c.name, c.value) for c in jar)
    if not domain or "." not in domain:
        die("dnslog.cn 没有返回域名，可能被网络拦截；换 http 来源或稍后再试")
    return {"domain": domain, "cookie": cookie, "updated": int(time.time())}


def dnslog_records(cfg):
    url = "http://www.dnslog.cn/getrecords.php?domain=%s" % urllib.parse.quote(cfg["domain"])
    body, _ = http_get(url, timeout=15, cookie=cfg.get("cookie", ""))
    try:
        data = json.loads(body)
    except Exception:
        return []
    hits = []
    for item in data:
        if not isinstance(item, (list, tuple)) or len(item) < 2:
            continue
        hits.append({"time": str(item[2]) if len(item) > 2 else "",
                     "host": str(item[0]), "ip": str(item[1]), "kind": "dns"})
    return hits


def http_provider_logs(cfg, token, since=0):
    base = cfg["base"].rstrip("/")
    q = urllib.parse.urlencode({"token": token, "since": since})
    req = urllib.request.Request(base + "/__logs?" + q,
                                 headers={"User-Agent": UA, "x-oob-secret": cfg.get("secret", "")})
    with urllib.request.urlopen(req, timeout=20) as r:
        data = json.loads(r.read().decode("utf-8", "replace"))
    hits = data.get("hits", data if isinstance(data, list) else [])
    for h in hits:
        h["kind"] = "http"
    return hits


def api_provider_logs(cfg, token, since=0):
    url = cfg["template"].replace("{token}", urllib.parse.quote(token)).replace("{since}", str(since))
    body, _ = http_get(url, timeout=20)
    data = json.loads(body)
    rows = data if isinstance(data, list) else data.get("hits", [])
    hits = []
    for r in rows:
        if isinstance(r, dict):
            hits.append({"time": str(r.get("time") or r.get("timestamp") or ""),
                         "host": str(r.get("host") or r.get("domain") or ""),
                         "ip": str(r.get("ip") or r.get("remote") or ""),
                         "kind": "api", "raw": r})
    return hits


def provider_hits(cfg, name, token, since=0):
    if name == "http":
        return http_provider_logs(cfg, token, since)
    if name == "dnslog":
        return dnslog_records(cfg)
    if name == "api":
        return api_provider_logs(cfg, token, since)
    return []


# ---------------------------------------------------------------- 命令

def cmd_init(args):
    c = conf()
    if not args:
        die("用法: minis-oob init http <worker地址> <口令> <通配域名> | init dnslog | init api <URL模板>")
    kind = args[0]
    if kind == "http":
        if len(args) < 3:
            die("用法: minis-oob init http <worker地址> <口令> [通配域名，例如 oob.example.com]")
        base, secret = args[1], args[2]
        domain = args[3] if len(args) > 3 else ""
        if not domain:
            die("还差通配域名：例如子域是 <token>.oob.example.com，这里填 oob.example.com")
        c["providers"]["http"] = {"base": base, "secret": secret, "domain": domain,
                                  "updated": int(time.time())}
        c["default"] = "http"
    elif kind == "dnslog":
        c["providers"]["dnslog"] = dnslog_init()
        c["default"] = "dnslog"
        print("DNS 域名: " + c["providers"]["dnslog"]["domain"])
    elif kind == "api":
        if len(args) < 2:
            die("用法: minis-oob init api <URL模板，含 {token} 与可选 {since}>")
        c["providers"]["api"] = {"template": args[1], "updated": int(time.time())}
        c["default"] = "api"
    else:
        die("未知来源: " + kind)
    save(CONF, c)
    print("已配置来源 %s（默认用它）" % c["default"])


def cmd_providers(args):
    c = conf()
    if not c["providers"]:
        print("还没配置任何来源")
        return
    for name, cfg in c["providers"].items():
        mark = "*" if name == c.get("default") else " "
        extra = cfg.get("domain") or cfg.get("template", "")[:50] or ""
        print("%s %-8s %s" % (mark, name, extra))


def cmd_new(args):
    c = conf()
    if not c["providers"]:
        die("还没配置 OOB 来源：minis-oob init dnslog 或 init http …")
    label = args[0] if args else "t"
    via = c.get("default")
    if "--via" in args:
        via = args[args.index("--via") + 1]
    if via not in c["providers"]:
        die("来源 %s 未配置" % via)
    token = "%08x" % random.getrandbits(32)
    label = re.sub(r"[^a-z0-9-]", "", label.lower())[:16] or "t"
    cfg = c["providers"][via]
    host = "%s.%s.%s" % (token, label, cfg.get("domain", "")) if via != "api" else token
    tokens = load(TOKENS, {})
    tokens[token] = {"provider": via, "host": host, "label": label, "created": int(time.time())}
    save(TOKENS, tokens)
    print(host)
    print("token=" + token)


def gather(token, since=0):
    tokens = load(TOKENS, {})
    t = tokens.get(token)
    if not t:
        die("没有这个 token: " + token)
    c = conf()
    cfg = c["providers"].get(t["provider"])
    if not cfg:
        die("token 用的来源 %s 已被删除" % t["provider"])
    hits = provider_hits(cfg, t["provider"], token, since)
    return t, [h for h in hits if token in h.get("host", "")]


def print_hits(t, hits):
    for h in hits:
        print("[%s] %s  %s  ip=%s" % (h.get("kind", "?"), h.get("time", ""), h.get("host", ""),
                                      h.get("ip", "")))
        if h.get("path"):
            print("     %s %s" % (h.get("method", ""), h.get("path")))
        if h.get("ua"):
            print("     UA: " + str(h["ua"])[:150])
        if h.get("body"):
            print("     body: " + str(h["body"])[:300])
    with open(HITS, "a", encoding="utf-8") as f:
        for h in hits:
            row = dict(h)
            row["token"] = t["host"]
            row["ts"] = int(time.time())
            f.write(json.dumps(row, ensure_ascii=False) + "\n")


def cmd_poll(args):
    if not args:
        die("用法: minis-oob poll <token>")
    t, hits = gather(args[0])
    if not hits:
        print("无命中")
        return 2
    print_hits(t, hits)
    return 0


def cmd_wait(args):
    if not args:
        die("用法: minis-oob wait <token> [秒]")
    token = args[0]
    total = int(args[1]) if len(args) > 1 and args[1].isdigit() else 120
    interval = 4
    started = time.time()
    seen = set()
    while time.time() - started < total:
        try:
            t, hits = gather(token)
        except SystemExit:
            raise
        except Exception as e:
            print(".. 查询失败: %s" % e, file=sys.stderr)
            time.sleep(interval)
            continue
        fresh = [h for h in hits if (h.get("host"), h.get("time")) not in seen]
        if fresh:
            for h in fresh:
                seen.add((h.get("host"), h.get("time")))
            print_hits(t, fresh)
            return 0
        time.sleep(interval)
    print("超时无命中（%ds）" % total, file=sys.stderr)
    return 2


def cmd_ls(args):
    tokens = load(TOKENS, {})
    for tok, t in sorted(tokens.items(), key=lambda kv: -kv[1].get("created", 0))[:30]:
        print("%s  %-8s %-50s %s" % (tok, t["provider"], t["host"],
                                     time.strftime("%m-%d %H:%M", time.localtime(t["created"]))))


def cmd_status(args):
    c = conf()
    print("默认来源: " + str(c.get("default")))
    for name in c["providers"]:
        cfg = c["providers"][name]
        try:
            if name == "dnslog":
                ok = "健康（%d 条历史记录）" % len(dnslog_records(cfg))
            elif name == "http":
                ok = "已配置 " + cfg.get("domain", "")
            else:
                ok = "已配置"
        except Exception as e:
            ok = "异常: " + str(e)[:40]
        print("  %-8s %s" % (name, ok))
    if os.path.exists(HITS):
        print("历史命中: %d 条" % sum(1 for _ in open(HITS, encoding="utf-8")))


def cmd_test(args):
    c = conf()
    if not c["providers"]:
        die("先配置来源")
    token = "%08x" % random.getrandbits(32)
    label = "selftest"
    via = c["default"]
    cfg = c["providers"][via]
    host = "%s.%s.%s" % (token, label, cfg.get("domain", "")) if via != "api" else token
    tokens = load(TOKENS, {})
    tokens[token] = {"provider": via, "host": host, "label": label, "created": int(time.time())}
    save(TOKENS, tokens)
    print("测试域名: " + host)
    if via == "dnslog":
        try:
            socket.getaddrinfo(host, 80)
        except Exception:
            pass
    else:
        print("请手动访问 https://%s/selftest 然后等 5 秒" % host)
    time.sleep(6)
    t, hits = gather(token)
    if hits:
        print("链路正常，命中 %d 条" % len(hits))
        print_hits(t, hits)
        return 0
    print("没有收到回调：检查域名解析 / Worker 路由 / 口令")
    return 2


# ---------------------------------------------------------------- 自带 DNS 服务

def dns_serve(port=53, log=os.path.join(DIR, "dns.log")):
    """极简权威 DNS：任何查询都回 A 127.0.0.1 并记日志。需要公网 IP + 53/UDP。"""
    ensure()
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(("0.0.0.0", port))
    print("DNS 监听 0.0.0.0:%d，日志 %s" % (port, log))
    while True:
        data, addr = s.recvfrom(4096)
        try:
            qid = data[:2]
            off = 12
            labels = []
            while data[off]:
                ln = data[off]
                labels.append(data[off + 1:off + 1 + ln].decode("utf-8", "replace"))
                off += 1 + ln
            qname = ".".join(labels)
            qtype = struct.unpack("!H", data[off + 1:off + 3])[0]
            with open(log, "a", encoding="utf-8") as f:
                f.write("%s %s type=%d from=%s\n" % (time.strftime("%Y-%m-%d %H:%M:%S"),
                                                     qname, qtype, addr[0]))
            question = data[12:off + 5]
            ans = b"\xc0\x0c" + struct.pack("!HHIH", 1, 1, 30, 4) + socket.inet_aton("127.0.0.1")
            resp = qid + struct.pack("!HHHHH", 0x8180, 1, 1, 0, 0) + question + ans
            s.sendto(resp, addr)
        except Exception:
            continue


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("help", "-h", "--help"):
        print(__doc__)
        return 0
    cmd, rest = args[0], args[1:]
    if cmd == "init":
        return cmd_init(rest) or 0
    if cmd == "providers":
        return cmd_providers(rest) or 0
    if cmd == "new":
        return cmd_new(rest) or 0
    if cmd == "poll":
        return cmd_poll(rest)
    if cmd == "wait":
        return cmd_wait(rest)
    if cmd == "ls":
        return cmd_ls(rest) or 0
    if cmd == "status":
        return cmd_status(rest) or 0
    if cmd == "test":
        return cmd_test(rest)
    if cmd == "dns-serve":
        port = 53
        if "--port" in rest:
            port = int(rest[rest.index("--port") + 1])
        return dns_serve(port)
    die("未知子命令: " + cmd)


if __name__ == "__main__":
    sys.exit(main())
