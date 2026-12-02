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
  minis-proxy test [--all]           复测
  minis-proxy off                    关掉
  minis-proxy status

每次 refresh 自动更新，不写死任何一家；某来源挂了只跳过它。
"""
import json
import os
import random
import re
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

BUILTIN_SOURCES = {
    "speedx-http": {"url": "https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/http.txt", "type": "http"},
    "speedx-socks5": {"url": "https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt", "type": "socks5"},
    "monosans-http": {"url": "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/http.txt", "type": "http"},
    "monosans-socks5": {"url": "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt", "type": "socks5"},
    "vpei-http": {"url": "https://raw.githubusercontent.com/vpei/Free-Proxy/main/http.txt", "type": "http"},
    "proxyscrape-http": {"url": "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&protocol=http&proxy_format=ipport&format=text", "type": "http"},
}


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


def fetch_source(name, spec):
    try:
        if "url" in spec and spec["url"]:
            body = http(spec["url"], timeout=25)
        else:
            body = open(spec["file"], encoding="utf-8", errors="replace").read()
    except Exception as e:
        return name, [], str(e)
    out = []
    for line in body.splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("http://") or line.startswith("https://"):
            u = urllib.parse.urlparse(line)
            # 支持 http://user:pass@host:port
            auth = ""
            if u.username:
                auth = u.username + ":" + (u.password or "")
            addr = (u.hostname or "") + ":" + str(u.port or 80)
            out.append({"addr": addr, "type": spec.get("type", "http"), "auth": auth})
            continue
        m = re.match(r"^([\d\.]+|\[[0-9a-fA-F:]+\]):(\d{2,5})$", line)
        if m:
            out.append({"addr": line, "type": spec.get("type", "http"), "auth": ""})
    return name, out, None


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
        sample = entries[:600]
        print("校验 %d 个（并发 60，约 1-2 分钟）…" % len(sample))
        with cf.ThreadPoolExecutor(max_workers=60) as ex:
            for r in ex.map(check, sample):
                pass
        entries = sample
    # 排序：活 + 延迟低优先
    entries.sort(key=lambda e: (0 if e.get("alive") else 1, e.get("latency") or 99999))
    for i, e in enumerate(entries):
        e["id"] = i + 1
    pool = {"entries": entries, "updated": int(time.time())}
    save(POOL, pool)
    alive = sum(1 for e in entries if e.get("alive"))
    print("已更新：%d 个，可用 %d 个" % (len(entries), alive))


def cmd_ls(args, c):
    pool = load(POOL, {"entries": []})
    entries = pool["entries"]
    country = ""
    if "--country" in args:
        country = args[args.index("--country") + 1].upper()
    alive_only = "--alive" in args
    limit = 30
    if "--limit" in args:
        limit = int(args[args.index("--limit") + 1])
    shown = 0
    for e in entries:
        if alive_only and not e.get("alive"):
            continue
        if country and e.get("country") != country:
            continue
        print("%-4d %-22s %-7s %-6s %-5s %-24s %s" % (
            e.get("id", 0), e["addr"], e.get("country") or "-", e.get("type", "http"),
            ("%dms" % e["latency"]) if e.get("latency") else "-",
            (e.get("isp") or "")[:24], e.get("source", "")))
        shown += 1
        if shown >= limit:
            break
    if not shown:
        print("没有匹配的代理，先 minis-proxy refresh")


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


def cmd_use(args, c, idx=None):
    pool = load(POOL, {"entries": []})
    target = None
    if idx is not None:
        target = next((e for e in pool["entries"] if e.get("id") == idx and e.get("alive")), None)
    if not target:
        die("没有这个可用代理")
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
            die("用法: minis-proxy use <id>")
        return cmd_use(rest, c, int(rest[0]))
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
