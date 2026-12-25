#!/usr/bin/env python3
"""minis-net guard — allowlist HTTP/HTTPS proxy (no deps).

Config: ~/.minis/net.json  {"policy":"open|allowlist|deny_all","allow":[...],"port":8899}
Host matching: exact, suffix (".example.com" or "example.com" matches subdomains),
wildcard ("*.example.com"), or plain IP.
"""
import json
import os
import select
import socket
import subprocess
import sys
import threading
import time

BASE = os.path.join(os.path.expanduser("~"), ".minis")
CFG = os.path.join(BASE, "net.json")
PID = os.path.join(BASE, "net.pid")
LOG = os.path.join(BASE, "net.log")
DEFAULT_PORT = 8899
BUFSIZE = 65536


def load():
    try:
        with open(CFG, encoding="utf-8") as fh:
            cfg = json.load(fh)
    except (OSError, ValueError):
        cfg = {}
    cfg.setdefault("policy", "open")
    cfg.setdefault("allow", [])
    cfg.setdefault("port", DEFAULT_PORT)
    return cfg


def save(cfg):
    os.makedirs(BASE, exist_ok=True)
    with open(CFG, "w", encoding="utf-8") as fh:
        json.dump(cfg, fh, indent=1)
    try:
        os.chmod(CFG, 0o600)
    except OSError:
        pass


def allowed(host, cfg=None):
    cfg = cfg or load()
    host = (host or "").strip().lower().rstrip(".")
    if not host:
        return False
    policy = cfg["policy"]
    if policy == "open":
        return True
    if policy == "deny_all":
        return False
    for entry in cfg["allow"]:
        e = entry.strip().lower().rstrip(".")
        if not e:
            continue
        if e.startswith("*."):
            if host == e[2:] or host.endswith("." + e[2:]):
                return True
        elif e.startswith("."):
            if host == e[1:] or host.endswith(e):
                return True
        elif host == e or host.endswith("." + e):
            return True
    return False


def log(msg):
    try:
        os.makedirs(BASE, exist_ok=True)
        with open(LOG, "a", encoding="utf-8") as fh:
            fh.write(f"{time.strftime('%H:%M:%S')} {msg}\n")
    except OSError:
        pass


def relay(a, b):
    socks = [a, b]
    while True:
        try:
            r, _, x = select.select(socks, [], socks, 60)
        except (OSError, ValueError):
            break
        if x:
            break
        if not r:
            break
        done = False
        for s in r:
            other = b if s is a else a
            try:
                data = s.recv(BUFSIZE)
            except OSError:
                done = True
                break
            if not data:
                done = True
                break
            try:
                other.sendall(data)
            except OSError:
                done = True
                break
        if done:
            break
    for s in (a, b):
        try:
            s.close()
        except OSError:
            pass


def handle(conn, cfg):
    try:
        conn.settimeout(30)
        data = conn.recv(BUFSIZE)
        if not data:
            conn.close()
            return
        head = data.split(b"\r\n", 1)[0].decode("latin-1")
        parts = head.split()
        if len(parts) < 2:
            conn.close()
            return
        method, target = parts[0].upper(), parts[1]
        if method == "CONNECT":
            hostport = target
            host, _, port = hostport.partition(":")
            port = int(port or 443)
            if not allowed(host, cfg):
                log(f"DENY  {host}:{port}")
                conn.sendall(b"HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n")
                conn.close()
                return
            log(f"PASS  {host}:{port}")
            try:
                up = socket.create_connection((host, port), timeout=30)
            except OSError as e:
                conn.sendall(b"HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n")
                conn.close()
                log(f"FAIL  {host}:{port} {e}")
                return
            conn.sendall(b"HTTP/1.1 200 Connection Established\r\n\r\n")
            relay(conn, up)
            return
        # absolute-URI http:// request
        if target.lower().startswith("http://"):
            rest = target[7:]
            host, _, path = rest.partition("/")
            hostname, _, port = host.partition(":")
            port = int(port or 80)
            if not allowed(hostname, cfg):
                log(f"DENY  {hostname}:{port}")
                conn.sendall(b"HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n")
                conn.close()
                return
            log(f"PASS  {hostname}:{port}")
            try:
                up = socket.create_connection((hostname, port), timeout=30)
            except OSError as e:
                conn.sendall(b"HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n")
                conn.close()
                log(f"FAIL  {hostname} {e}")
                return
            newhead = f"{method} /{path} {parts[2] if len(parts) > 2 else 'HTTP/1.1'}"
            body = data.split(b"\r\n", 1)[1]
            up.sendall(newhead.encode("latin-1") + b"\r\n" + body)
            relay(conn, up)
            return
        conn.sendall(b"HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n")
        conn.close()
    except (OSError, ValueError):
        try:
            conn.close()
        except OSError:
            pass


def serve(port):
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("127.0.0.1", port))
    srv.listen(64)
    cfg = load()
    while True:
        cfg = load()
        try:
            conn, _ = srv.accept()
        except OSError:
            break
        threading.Thread(target=handle, args=(conn, cfg), daemon=True).start()


def running():
    try:
        with open(PID, encoding="utf-8") as fh:
            pid = int(fh.read().strip())
        os.kill(pid, 0)
        return pid
    except (OSError, ValueError):
        return 0


def main(argv):
    if len(argv) < 2:
        print("usage: netguard.py serve|status|allow|deny|policy")
        return 1
    cmd = argv[1]
    cfg = load()
    if cmd == "serve":
        serve(int(cfg["port"]))
        return 0
    if cmd == "status":
        pid = running()
        pol = cfg["policy"]
        print(f"policy={pol} port={cfg['port']} running={'yes' if pid else 'no'} allow={len(cfg['allow'])}")
        return 0
    if cmd in ("allow", "deny"):
        if len(argv) < 3:
            return 2
        host = argv[2].strip().lower()
        allow = [h for h in cfg["allow"] if h != host]
        if cmd == "allow":
            allow.append(host)
        cfg["allow"] = allow
        save(cfg)
        print(f"{cmd}: {host} (allow={len(allow)})")
        return 0
    if cmd == "policy":
        if len(argv) < 3:
            return 2
        cfg["policy"] = argv[2]
        save(cfg)
        print(f"policy={cfg['policy']}")
        return 0
    print("unknown command")
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
