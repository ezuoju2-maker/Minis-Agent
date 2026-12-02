#!/usr/bin/env python3
"""minis-nodes — 订阅解析 + 节点选择 + sing-box 生命周期。

支持四种订阅格式（自动识别，可混用）：
  · Clash / Clash.Meta YAML（proxies: …）
  · V2RayN 订阅（整段 base64，解出 vmess:// vless:// trojan:// ss:// hysteria2://）
  · 明文 URI 列表（一行一个链接）
  · sing-box / SIP008 JSON

设计原则：订阅只是数据，选哪个节点由 Agent 决定（`auto` 按延迟选）。
"""
import base64
import json
import os
import re
import socket
import subprocess
import sys
import time
import urllib.parse
import urllib.request

DIR = os.environ.get("MINIS_NODES_DIR", "/etc/minis/nodes")
STATE = os.path.join(DIR, "state.json")
CONFIG = os.path.join(DIR, "config.json")
PID = os.path.join(DIR, "singbox.pid")
LOG = os.path.join(DIR, "singbox.log")
BIN = os.environ.get("MINIS_SINGBOX", "/usr/local/bin/sing-box")
MIXED_PORT = int(os.environ.get("MINIS_NODES_PORT", "7890"))
SOCKS_PORT = MIXED_PORT  # mixed inbound 同时支持 socks5 与 http

UA = "minis-nodes/1.0"


def die(msg):
    print("x " + msg, file=sys.stderr)
    sys.exit(1)


def load():
    if not os.path.exists(STATE):
        return {"subs": [], "nodes": [], "current": None, "best": None}
    try:
        with open(STATE, encoding="utf-8") as f:
            data = json.load(f)
    except Exception:
        return {"subs": [], "nodes": [], "current": None, "best": None}
    data.setdefault("subs", [])
    data.setdefault("nodes", [])
    data.setdefault("current", None)
    data.setdefault("best", None)
    return data


def save(data):
    os.makedirs(DIR, exist_ok=True)
    tmp = STATE + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
    os.replace(tmp, STATE)


# ── 抓订阅 ────────────────────────────────────────────────────────────────
def fetch(url, timeout=25):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "*/*"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read().decode("utf-8", "replace")


def maybe_b64(text):
    """V2RayN 订阅：整段 base64，可能没有 padding。"""
    s = re.sub(r"\s+", "", text)
    if "://" in text:
        return text
    if not re.fullmatch(r"[A-Za-z0-9+/=_\-]+", s or ""):
        return text
    s = s.replace("-", "+").replace("_", "/")
    s += "=" * (-len(s) % 4)
    try:
        out = base64.b64decode(s).decode("utf-8", "replace")
        return out if "://" in out else text
    except Exception:
        return text


# ── URI 解析 ──────────────────────────────────────────────────────────────
def qs(parsed):
    return {k: v[0] for k, v in urllib.parse.parse_qs(parsed.query).items()}


def transport_from(query):
    net = (query.get("type") or query.get("net") or "").lower()
    if net in ("ws", "websocket"):
        t = {"type": "ws", "path": query.get("path") or "/"}
        host = query.get("host") or (query.get("headers") or {}).get("Host")
        if host:
            t["headers"] = {"Host": host}
        return t
    if net in ("grpc",):
        return {"type": "grpc", "service_name": query.get("serviceName") or ""}
    if net in ("http", "h2"):
        return {"type": "http", "path": query.get("path") or "/"}
    return None


def tls_from(query):
    sec = (query.get("security") or "").lower()
    if sec in ("tls", "xtls"):
        tls = {"enabled": True, "server_name": query.get("sni") or query.get("host") or ""}
        if query.get("allowInsecure") in ("1", "true"):
            tls["insecure"] = True
        return tls
    if sec == "reality":
        tls = {
            "enabled": True,
            "server_name": query.get("sni") or "",
            "reality": {
                "enabled": True,
                "public_key": query.get("pbk") or "",
                "short_id": query.get("sid") or "",
            },
        }
        if query.get("fp"):
            tls["utls"] = {"enabled": True, "fingerprint": query.get("fp")}
        return tls
    return None


def node_from_uri(uri):
    uri = uri.strip()
    scheme = uri.split("://", 1)[0].lower()

    if scheme == "vmess":
        b = uri.split("://", 1)[1]
        b += "=" * (-len(b) % 4)
        j = json.loads(base64.b64decode(b.replace("-", "+").replace("_", "/")).decode("utf-8", "replace"))
        q = {
            "sni": j.get("sni") or j.get("host") or "",
            "host": j.get("host") or "",
            "path": j.get("path") or "/",
            "type": j.get("net") or "",
        }
        out = {
            "type": "vmess",
            "tag": j.get("ps") or f"vmess-{j.get('add')}",
            "server": j.get("add"),
            "server_port": int(j.get("port") or 443),
            "uuid": j.get("id"),
            "alter_id": int(j.get("aid") or 0),
            "security": j.get("scy") or "auto",
        }
        tr = transport_from(q)
        if tr:
            out["transport"] = tr
        if (j.get("tls") or "") != "":
            out["tls"] = {"enabled": True, "server_name": q["sni"] or q["host"] or "",
                          "insecure": True}
        return out

    p = urllib.parse.urlparse(uri)
    q = qs(p)
    host = p.hostname
    port = p.port or 443
    name = urllib.parse.unquote(p.fragment) if p.fragment else f"{scheme}-{host}"

    if scheme == "vless":
        out = {"type": "vless", "tag": name, "server": host, "server_port": port,
               "uuid": p.username}
        if q.get("flow"):
            out["flow"] = q["flow"]
        tr = transport_from(q)
        if tr:
            out["transport"] = tr
        tls = tls_from(q)
        if tls:
            out["tls"] = tls
        return out

    if scheme == "trojan":
        out = {"type": "trojan", "tag": name, "server": host, "server_port": port,
               "password": urllib.parse.unquote(p.username or "")}
        tr = transport_from(q)
        if tr:
            out["transport"] = tr
        out["tls"] = tls_from(q) or {"enabled": True, "server_name": q.get("sni") or host or ""}
        return out

    if scheme in ("ss", "shadowsocks"):
        body = uri.split("://", 1)[1].split("#", 1)[0]
        if "@" not in body:
            raw = body.split("?", 1)[0]
            raw += "=" * (-len(raw) % 4)
            dec = base64.urlsafe_b64decode(raw).decode("utf-8", "replace")
            method, _, password = dec.partition(":")
            hostport = body.split("?", 1)[0]
            hostport = base64.urlsafe_b64decode(hostport + "=" * (-len(hostport) % 4)).decode().split("@")[-1] \
                if "@" not in hostport else hostport
            m = re.search(r"@?([^:@]+):(\d+)$", hostport)
            host, port = (m.group(1), int(m.group(2))) if m else (host, port)
        else:
            userinfo, hostport = body.rsplit("@", 1)
            userinfo += "=" * (-len(userinfo) % 4)
            try:
                dec = base64.urlsafe_b64decode(userinfo).decode("utf-8", "replace")
            except Exception:
                dec = urllib.parse.unquote(userinfo)
            method, _, password = dec.partition(":")
            m = re.match(r"^\[?([^\]]+)\]?:(\d+)$", hostport.split("?", 1)[0].split("/", 1)[0])
            host, port = (m.group(1), int(m.group(2))) if m else (host, port)
        return {"type": "shadowsocks", "tag": name, "server": host, "server_port": port,
                "method": method.strip(), "password": password.strip()}

    if scheme in ("hysteria2", "hy2"):
        return {"type": "hysteria2", "tag": name, "server": host, "server_port": port,
                "password": urllib.parse.unquote(p.username or ""),
                "tls": {"enabled": True, "server_name": q.get("sni") or "",
                        "insecure": q.get("insecure") in ("1", "true")}}

    return None


# ── Clash YAML ────────────────────────────────────────────────────────────
def node_from_clash(px):
    t = (px.get("type") or "").lower()
    name = px.get("name") or f"{t}-{px.get('server')}"
    base = {"tag": name, "server": px.get("server"), "server_port": int(px.get("port") or 443)}
    tls = None
    sni = px.get("servername") or px.get("sni") or px.get("server-name") or ""
    if px.get("tls") or t in ("trojan", "hysteria2"):
        tls = {"enabled": True, "server_name": sni or px.get("server") or ""}
        if px.get("skip-cert-verify"):
            tls["insecure"] = True
    tr = None
    if (px.get("network") or "") in ("ws", "grpc", "http", "h2"):
        opts = px.get("ws-opts") or {}
        if px.get("network") == "ws":
            tr = {"type": "ws", "path": opts.get("path") or "/"}
            hdrs = opts.get("headers") or {}
            if hdrs:
                tr["headers"] = {k: str(v) for k, v in hdrs.items()}
        elif px.get("network") == "grpc":
            tr = {"type": "grpc", "service_name": (px.get("grpc-opts") or {}).get("grpc-service-name") or ""}
        else:
            tr = {"type": "http", "path": (px.get("h2-opts") or {}).get("path") or "/"}

    if t == "vmess":
        out = dict(base, type="vmess", uuid=px.get("uuid"), alter_id=int(px.get("alterId") or 0),
                   security=px.get("cipher") or "auto")
    elif t == "vless":
        out = dict(base, type="vless", uuid=px.get("uuid"))
        if px.get("flow"):
            out["flow"] = px["flow"]
        if (px.get("reality-opts") or {}).get("public-key"):
            tls = {"enabled": True, "server_name": sni or base["server"],
                   "reality": {"enabled": True,
                               "public_key": px["reality-opts"]["public-key"],
                               "short_id": px["reality-opts"].get("short-id") or ""}}
    elif t == "trojan":
        out = dict(base, type="trojan", password=px.get("password"))
    elif t in ("ss", "shadowsocks"):
        out = dict(base, type="shadowsocks", method=px.get("cipher"),
                   password=px.get("password"))
    elif t in ("hysteria2", "hy2"):
        out = dict(base, type="hysteria2", password=px.get("password") or px.get("auth"))
    else:
        return None
    if tr:
        out["transport"] = tr
    if tls:
        out["tls"] = tls
    return out


def parse_clash(text):
    try:
        import yaml  # type: ignore
    except ImportError:
        subprocess.run(["apt-get", "install", "-y", "-qq", "--no-install-recommends", "python3-yaml"],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        try:
            import yaml  # type: ignore
        except ImportError:
            die("解析 Clash 订阅需要 PyYAML，装不上。可以先跑 minis-sandbox install python")
    doc = yaml.safe_load(text)
    if not isinstance(doc, dict):
        return []
    out = []
    for px in doc.get("proxies") or []:
        try:
            n = node_from_clash(px)
            if n:
                out.append(n)
        except Exception:
            continue
    return out


def parse_singbox(text):
    doc = json.loads(text)
    out = []
    for ob in doc.get("outbounds") or []:
        if ob.get("type") in ("vmess", "vless", "trojan", "shadowsocks", "hysteria2"):
            ob = dict(ob)
            ob.setdefault("tag", f"{ob['type']}-{ob.get('server')}")
            out.append(ob)
    for s in doc.get("servers") or []:  # SIP008
        out.append({"type": "shadowsocks", "tag": s.get("remarks") or s.get("id", "ss"),
                    "server": s.get("server"), "server_port": int(s.get("server_port") or 8388),
                    "method": s.get("method"), "password": s.get("password")})
    return out


def parse_any(text):
    t = text.lstrip("\ufeff \r\n\t")
    if t.startswith("{") and '"outbounds"' in t[:2000] or t.startswith("{") and '"servers"' in t[:2000]:
        try:
            return parse_singbox(t), "sing-box/SIP008"
        except Exception:
            pass
    if "proxies:" in t or "proxy-groups:" in t:
        return parse_clash(t), "Clash YAML"
    decoded = maybe_b64(t)
    nodes, seen = [], set()
    for line in decoded.splitlines():
        line = line.strip()
        if "://" not in line:
            continue
        try:
            n = node_from_uri(line)
        except Exception:
            n = None
        if n and n.get("server"):
            key = (n["type"], n["server"], n["server_port"], n.get("tag"))
            if key not in seen:
                seen.add(key)
                nodes.append(n)
    return nodes, "URI 列表"


# ── sing-box ─────────────────────────────────────────────────────────────
def clean(node):
    """去掉内部字段，sing-box 不认识它们。"""
    return {k: v for k, v in node.items() if k not in ("sub", "latency")}


def write_config(node, data):
    node = clean(node)
    cfg = {
        "log": {"level": "warn", "timestamp": True},
        "inbounds": [{
            "type": "mixed", "tag": "mixed-in",
            "listen": "127.0.0.1", "listen_port": MIXED_PORT,
        }],
        "outbounds": [node, {"type": "direct", "tag": "direct"}],
        "route": {"final": node["tag"]},
    }
    os.makedirs(DIR, exist_ok=True)
    with open(CONFIG, "w", encoding="utf-8") as f:
        json.dump(cfg, f, ensure_ascii=False, indent=1)


def running():
    if not os.path.exists(PID):
        return False
    try:
        pid = int(open(PID).read().strip())
        os.kill(pid, 0)
        return True
    except Exception:
        return False


def stop():
    if running():
        pid = int(open(PID).read().strip())
        try:
            os.kill(pid, 15)
            time.sleep(0.6)
            if running():
                os.kill(pid, 9)
        except Exception:
            pass
    try:
        os.remove(PID)
    except OSError:
        pass


def start(node, data):
    if not os.path.exists(BIN):
        die("还没装 sing-box：先跑 minis-nodes install")
    stop()
    write_config(node, data)
    with open(LOG, "ab") as log:
        p = subprocess.Popen([BIN, "run", "-c", CONFIG], stdout=log, stderr=log,
                             start_new_session=True)
    time.sleep(1.2)
    if p.poll() is not None:
        tail = ""
        try:
            tail = open(LOG, "rb").read()[-500:].decode("utf-8", "replace")
        except Exception:
            pass
        die("sing-box 启动失败：\n" + tail)
    with open(PID, "w") as f:
        f.write(str(p.pid))
    data["current"] = node["tag"]
    save(data)


def latency(server, port, timeout=3.0):
    t0 = time.time()
    try:
        with socket.create_connection((server, int(port)), timeout=timeout):
            return int((time.time() - t0) * 1000)
    except Exception:
        return None


# ── 命令 ─────────────────────────────────────────────────────────────────
def cmd_add(args):
    if len(args) < 2:
        die("用法：minis-nodes add <订阅名> <订阅链接|文件路径>")
    name, src = args[0], args[1]
    if re.match(r"^https?://", src):
        print(f"· 拉取 {src}")
        text = fetch(src)
    else:
        text = open(src, encoding="utf-8", errors="replace").read()
    nodes, fmt = parse_any(text)
    if not nodes:
        die("这个订阅里没解析出可用节点（支持 Clash YAML / V2Ray base64 / URI 列表 / sing-box JSON）")
    data = load()
    data["subs"] = [s for s in data["subs"] if s.get("name") != name]
    data["subs"].append({"name": name, "url": src, "format": fmt, "count": len(nodes)})
    data["nodes"] = [n for n in data["nodes"] if n.get("sub") != name]
    for n in nodes:
        n["sub"] = name
    data["nodes"].extend(nodes)
    save(data)
    print(f"✓ {name}：{len(nodes)} 个节点（{fmt}）")
    for i, n in enumerate(nodes, 1):
        print(f"  {i:>2}. {n['tag']}  [{n['type']}] {n['server']}:{n['server_port']}")


def pad(text, width):
    """按显示宽度补空格：中文算两格。"""
    import unicodedata
    shown = sum(2 if unicodedata.east_asian_width(c) in "WF" else 1 for c in text)
    return text + " " * max(0, width - shown)


def cmd_list(args):
    data = load()
    if not data["nodes"]:
        print("还没有节点：minis-nodes add <名字> <订阅链接>")
        return
    cur = data.get("current")
    print(pad("#", 4) + pad("名称", 26) + pad("协议", 13) + pad("地址", 34) + "延迟")
    for i, n in enumerate(data["nodes"], 1):
        addr = f"{n.get('server')}:{n.get('server_port')}"
        mark = "  ← 当前" if n["tag"] == cur else ""
        lat = n.get("latency")
        lat_s = f"{lat}ms" if isinstance(lat, int) else "-"
        print(pad(str(i), 4) + pad(n["tag"][:24], 26) + pad(n["type"], 13) + pad(addr, 34) + lat_s + mark)


def cmd_test(args):
    data = load()
    if not data["nodes"]:
        die("没有节点")
    print("· 逐个测 TCP 握手延迟…")
    best = None
    for n in data["nodes"]:
        lat = latency(n["server"], n["server_port"])
        n["latency"] = lat
        print("  " + pad(n["tag"][:28], 30) + ("timeout" if lat is None else f"{lat}ms"))
        if lat is not None and (best is None or lat < best[1]):
            best = (n["tag"], lat)
    data["best"] = best[0] if best else None
    save(data)
    if best:
        print(f"✓ 最快：{best[0]}（{best[1]}ms）")


def pick(data, key):
    if not data["nodes"]:
        die("没有节点，先 add")
    if key.isdigit():
        idx = int(key) - 1
        if not 0 <= idx < len(data["nodes"]):
            die(f"序号越界：1–{len(data['nodes'])}")
        return data["nodes"][idx]
    for n in data["nodes"]:
        if n["tag"] == key:
            return n
    for n in data["nodes"]:
        if key.lower() in n["tag"].lower():
            return n
    die(f"找不到节点：{key}")


def cmd_use(args):
    if not args:
        die("用法：minis-nodes use <序号|名称>")
    data = load()
    node = pick(data, args[0])
    start(node, data)
    print(f"✓ 已切换：{node['tag']}  [{node['type']}] {node['server']}:{node['server_port']}")
    print_env()


def cmd_auto(args):
    data = load()
    if not data["nodes"]:
        die("没有节点")
    best = None
    for n in data["nodes"]:
        lat = latency(n["server"], n["server_port"])
        n["latency"] = lat
        if lat is not None and (best is None or lat < best[1]):
            best = (n, lat)
    if not best:
        die("所有节点都连不上（订阅失效 / 网络不通 / 需要先经代理拉取）")
    data["best"] = best[0]["tag"]
    start(best[0], data)
    print(f"✓ 自动选中最快节点：{best[0]['tag']}（{best[1]}ms）")
    print_env()


def print_env():
    print()
    print("给 shell 用（当前会话生效）：")
    print(f"  export ALL_PROXY=socks5h://127.0.0.1:{SOCKS_PORT}")
    print(f"  export HTTPS_PROXY=http://127.0.0.1:{MIXED_PORT}")
    print(f"  export HTTP_PROXY=http://127.0.0.1:{MIXED_PORT}")
    print("写入长期环境：minis-nodes env >> ~/.bashrc")


def cmd_env(args):
    print(f"export ALL_PROXY=socks5h://127.0.0.1:{SOCKS_PORT}")
    print(f"export HTTPS_PROXY=http://127.0.0.1:{MIXED_PORT}")
    print(f"export HTTP_PROXY=http://127.0.0.1:{MIXED_PORT}")
    print(f"export NO_PROXY=localhost,127.0.0.1,::1,10.0.0.0/8,192.168.0.0/16,172.16.0.0/12")


def cmd_status(args):
    data = load()
    st = "运行中" if running() else "未运行"
    print(f"sing-box：{st}")
    print(f"混合入口：127.0.0.1:{MIXED_PORT}（SOCKS5 + HTTP）")
    print(f"当前节点：{data.get('current') or '无'}")
    print(f"订阅：{len(data['subs'])} 个，节点：{len(data['nodes'])} 个")
    if os.path.exists(BIN):
        try:
            v = subprocess.run([BIN, "version"], capture_output=True, text=True).stdout.splitlines()
            print("内核：" + (v[0] if v else "?"))
        except Exception:
            pass


def cmd_install(args):
    os.makedirs(DIR, exist_ok=True)
    arch = os.uname().machine
    ver = "1.11.15"
    name = f"sing-box-{ver}-linux-{'arm64' if arch in ('aarch64', 'arm64') else 'amd64'}"
    urls = [
        f"https://github.com/SagerNet/sing-box/releases/download/v{ver}/{name}.tar.gz",
        f"https://ghfast.top/https://github.com/SagerNet/sing-box/releases/download/v{ver}/{name}.tar.gz",
        f"https://gh-proxy.com/https://github.com/SagerNet/sing-box/releases/download/v{ver}/{name}.tar.gz",
    ]
    tmp = "/tmp/sing-box.tar.gz"
    ok = False
    for u in urls:
        print(f"· 尝试 {u}")
        try:
            data = urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": UA}), timeout=60).read()
            if len(data) > 1_000_000:
                open(tmp, "wb").write(data)
                ok = True
                break
        except Exception as e:
            print("  失败：" + str(e)[:80])
    if not ok:
        die("下载失败。可以先在有网的机器上下载 sing-box 放到 /usr/local/bin/")
    subprocess.run(["tar", "-xzf", tmp, "-C", "/tmp"], check=True)
    src = f"/tmp/{name}/sing-box"
    subprocess.run(["install", "-m", "0755", src, BIN], check=True)
    print("✓ sing-box 已安装：" + subprocess.run([BIN, "version"], capture_output=True, text=True).stdout.splitlines()[0])


def cmd_off(args):
    stop()
    data = load()
    data["current"] = None
    save(data)
    print("✓ 已停止，流量恢复直连")


def cmd_del(args):
    if not args:
        die("用法：minis-nodes del <订阅名|序号>")
    data = load()
    key = args[0]
    if key.isdigit():
        idx = int(key) - 1
        if 0 <= idx < len(data["nodes"]):
            n = data["nodes"].pop(idx)
            print("✓ 已删除节点：" + n["tag"])
            save(data)
            return
    data["subs"] = [s for s in data["subs"] if s["name"] != key]
    data["nodes"] = [n for n in data["nodes"] if n.get("sub") != key]
    if data.get("current") and not any(n["tag"] == data["current"] for n in data["nodes"]):
        stop()
        data["current"] = None
    save(data)
    print("✓ 已删除订阅：" + key)


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        print("""命令：
  install                     下载并安装 sing-box 内核
  add <名字> <订阅链接|文件>   添加订阅（自动识别格式）
  list                        列出节点
  test                        测延迟，标出最快
  auto                        自动选最快并启动
  use <序号|名称>              手动指定节点并启动
  status                      运行状态 / 入口端口
  env                         输出代理环境变量
  off                         停止，恢复直连
  del <订阅名|序号>            删除订阅或单个节点""")
        return 0
    cmd, args = argv[1], argv[2:]
    table = {
        "install": cmd_install, "add": cmd_add, "list": cmd_list, "test": cmd_test,
        "auto": cmd_auto, "use": cmd_use, "status": cmd_status, "env": cmd_env,
        "off": cmd_off, "del": cmd_del,
    }
    fn = table.get(cmd)
    if not fn:
        die(f"未知命令：{cmd}（minis-nodes 看帮助）")
    return fn(args) or 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
