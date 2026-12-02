#!/usr/bin/env python3
"""minis-oob — 带外通道客户端（配合 Cloudflare Worker 使用）。

用于确认 SSRF / XXE / 盲注 / 无回显命令执行：给目标一个只属于本次测试的
hostname，目标一旦反连，Worker 记日志，这里按 token 拉回来。

配置：/etc/minis/oob.json  {"base": "https://wb.example.com", "secret": "..."}
"""
import json
import os
import random
import string
import sys
import time
import urllib.parse
import urllib.request

DIR = os.environ.get("MINIS_OOB_DIR", "/etc/minis/oob")
CONF = os.path.join(DIR, "config.json")
TOKENS = os.path.join(DIR, "tokens.json")
HITS = os.path.join(DIR, "hits.jsonl")
STATE = os.path.join(DIR, "state.json")


def die(msg):
    print("x " + msg, file=sys.stderr)
    sys.exit(1)


def ensure_dir():
    os.makedirs(DIR, exist_ok=True)


def load_json(path, default):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return default


def save_json(path, data):
    ensure_dir()
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
    os.replace(tmp, path)


def conf():
    c = load_json(CONF, None)
    if not c or not c.get("base"):
        die("还没配置：先跑 minis-oob init https://你的worker域名 口令")
    return c


def req(c, token=None, since=0):
    url = c["base"].rstrip("/") + "/__logs"
    q = {}
    if token:
        q["token"] = token
    if since:
        q["since"] = str(since)
    if q:
        url += "?" + urllib.parse.urlencode(q)
    r = urllib.request.Request(url, headers={"x-oob-secret": c["secret"],
                                            "User-Agent": "minis-oob/1.0"})
    try:
        with urllib.request.urlopen(r, timeout=25) as resp:
            data = json.loads(resp.read().decode("utf-8", "replace"))
    except Exception as e:
        die(f"拉取失败：{e}")
    if not data.get("ok"):
        die(f"服务端拒绝：{data.get('error')}")
    return data.get("hits") or []


def cmd_init(args):
    if len(args) < 2:
        die("用法：minis-oob init https://你的worker域名 口令")
    base, secret = args[0], args[1]
    if not base.startswith("http"):
        die("第一个参数要写成 https://xxx.workers.dev 这种完整地址")
    save_json(CONF, {"base": base, "secret": secret})
    print("✓ 已保存配置")
    print("  下一步：minis-oob new 生成一个测试 token")


def new_token():
    alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
    return "".join(random.choice(alphabet) for _ in range(12))


def cmd_new(args):
    c = conf()
    note = " ".join(args) if args else ""
    token = new_token()
    tokens = load_json(TOKENS, [])
    tokens.append({"token": token, "note": note, "created": int(time.time() * 1000), "hits": 0})
    save_json(TOKENS, tokens)
    base_host = urllib.parse.urlparse(c["base"]).hostname or "oob.example.com"
    host = f"{token}.{base_host}"
    print(f"✓ token：{token}" + (f"（{note}）" if note else ""))
    print()
    print("把它塞进 payload：")
    print(f"  HTTP/SSRF : https://{host}/x")
    print(f"  仅域名    : {host}")
    print(f"  盲注/命令 : {host}")
    print()
    print(f"等待命中：minis-oob wait {token} 120")
    print(f"看全部日志：minis-oob hits {token}")


def append_hits(hits, tokens):
    ensure_dir()
    known = set()
    if os.path.exists(HITS):
        with open(HITS, encoding="utf-8") as f:
            for line in f:
                try:
                    known.add(json.loads(line)["id"])
                except Exception:
                    pass
    new = []
    with open(HITS, "a", encoding="utf-8") as f:
        for h in hits:
            if h.get("id") in known:
                continue
            f.write(json.dumps(h, ensure_ascii=False) + "\n")
            new.append(h)
    if new:
        for t in tokens:
            t["hits"] = t.get("hits", 0) + sum(1 for h in new if h.get("token") == t["token"])
        save_json(TOKENS, tokens)
    return new


def fmt(h):
    ts = time.strftime("%H:%M:%S", time.localtime(h.get("t", 0) / 1000))
    line = f"[{ts}] {h.get('method')} {h.get('host')}{h.get('path')}  ← {h.get('ip')} {h.get('country')}"
    if h.get("ua"):
        line += f"\n         UA: {h['ua'][:120]}"
    if h.get("body"):
        line += f"\n         body: {h['body'][:300]}"
    return line


def cmd_poll(args):
    c = conf()
    tokens = load_json(TOKENS, [])
    hits = req(c)
    new = append_hits(hits, tokens)
    if not new:
        print("（没有新的命中）")
        return
    print(f"✓ 新增 {len(new)} 条：")
    for h in new:
        print(fmt(h))


def cmd_wait(args):
    if not args:
        die("用法：minis-oob wait <token|all> [秒数，默认 120]")
    c = conf()
    token = None if args[0] == "all" else args[0]
    limit = int(args[1]) if len(args) > 1 else 120
    tokens = load_json(TOKENS, [])
    deadline = time.time() + limit
    seen = 0
    print(f"· 等待命中（最长 {limit}s）…")
    while time.time() < deadline:
        hits = req(c, token)
        new = append_hits(hits, tokens)
        for h in new:
            print(fmt(h))
        seen += len(new)
        if seen:
            print(f"✓ 共 {seen} 条")
            return
        time.sleep(4)
    print("（超时，没有命中）")
    sys.exit(2)


def cmd_list(args):
    tokens = load_json(TOKENS, [])
    if not tokens:
        print("还没有 token：minis-oob new")
        return
    print(f"{'token':<14}{'命中':<6}{'创建时间':<20}备注")
    for t in tokens:
        ts = time.strftime("%m-%d %H:%M", time.localtime(t.get("created", 0) / 1000))
        print(f"{t['token']:<14}{str(t.get('hits', 0)):<6}{ts:<20}{t.get('note', '')}")


def cmd_hits(args):
    token = args[0] if args else None
    if not os.path.exists(HITS):
        print("还没有命中记录")
        return
    with open(HITS, encoding="utf-8") as f:
        rows = [json.loads(line) for line in f if line.strip()]
    if token:
        rows = [r for r in rows if r.get("token") == token]
    if not rows:
        print("（没有命中）")
        return
    for h in rows:
        print(fmt(h))


def cmd_status(args):
    c = load_json(CONF, None)
    if not c:
        print("未配置")
        return
    print("服务端：" + c["base"])
    print("token：" + str(len(load_json(TOKENS, []))) + " 个")
    n = 0
    if os.path.exists(HITS):
        n = sum(1 for line in open(HITS, encoding="utf-8") if line.strip())
    print("命中：" + str(n) + " 条")


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        print("""命令：
  init <worker地址> <口令>   配置服务端（口令 = Worker 里的 OOB_SECRET）
  new [备注]                 生成一个测试 token 和现成 payload
  poll                       拉一次全部新命中
  wait <token|all> [秒]      阻塞等待命中（默认 120 秒）
  list                       列出 token 和命中数
  hits [token]               看已记录的命中
  status                     配置与统计""")
        return 0
    cmd, args = argv[1], argv[2:]
    table = {"init": cmd_init, "new": cmd_new, "poll": cmd_poll, "wait": cmd_wait,
             "list": cmd_list, "hits": cmd_hits, "status": cmd_status}
    fn = table.get(cmd)
    if not fn:
        die(f"未知命令：{cmd}")
    return fn(args) or 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
