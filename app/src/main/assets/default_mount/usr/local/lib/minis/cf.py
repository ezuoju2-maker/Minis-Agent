#!/usr/bin/env python3
"""minis-cf — Cloudflare 全能力命令行（用你自己的 API Token，权限=Token 权限）。

  minis-cf whoami                       验证 Token、列出可见账号/区域
  minis-cf zones                        所有域名
  minis-cf dns ls <域名>
  minis-cf dns add <域名> <记录名> <类型> <内容> [--proxied] [--ttl 1]
  minis-cf dns rm <域名> <记录ID>
  minis-cf dns export <域名> [文件]     导出 BIND 风格区域文件
  minis-cf workers ls
  minis-cf workers deploy <脚本名> <文件.js> [--module]
  minis-cf workers rm <脚本名>
  minis-cf kv ls
  minis-cf kv ns <命名空间名>            查命名空间 ID
  minis-cf kv put <命名空间ID> <键> <值> [--ttl 秒]
  minis-cf kv get <命名空间ID> <键>
  minis-cf r2 ls / pages ls / tunnels ls
  minis-cf purge <域名> [url...]         清缓存
  minis-cf api <GET|POST|PUT|PATCH|DELETE> <路径> [--data JSON]   任意接口
  minis-cf ui                            打印控制台深链

Token 来源：环境变量 CLOUDFLARE_API_TOKEN，或 /etc/minis/cf/config.json {"token": "..."}。
建议只给需要的权限：Zone.DNS、Workers Scripts、Account Settings 读、KV、R2、Pages。
"""
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

BASE = "https://api.cloudflare.com/client/v4"
DIR = os.environ.get("MINIS_CF_DIR", "/etc/minis/cf")
CONF = os.path.join(DIR, "config.json")


def die(m):
    print("x " + m, file=sys.stderr)
    sys.exit(1)


def token():
    t = os.environ.get("CLOUDFLARE_API_TOKEN", "").strip()
    if t:
        return t
    try:
        with open(CONF, encoding="utf-8") as f:
            t = json.load(f).get("token", "").strip()
    except Exception:
        t = ""
    if not t:
        die("没有 Token：设置 CLOUDFLARE_API_TOKEN，或在 App 设置 → Cloudflare 里填一次")
    return t


def call(method, path, data=None, raw_body=None, content_type=None, query=None):
    url = BASE + path
    if query:
        url += ("&" if "?" in url else "?") + urllib.parse.urlencode(query)
    headers = {"Authorization": "Bearer " + token()}
    body = None
    if data is not None:
        body = json.dumps(data).encode()
        headers["Content-Type"] = "application/json"
    elif raw_body is not None:
        body = raw_body
        headers["Content-Type"] = content_type or "application/javascript"
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=45) as r:
            return json.loads(r.read().decode("utf-8", "replace"))
    except urllib.error.HTTPError as e:
        txt = e.read().decode("utf-8", "replace")
        try:
            return json.loads(txt)
        except Exception:
            return {"success": False, "errors": [{"message": txt[:400]}], "status": e.code}


def ok(res):
    if not res.get("success", False):
        errs = "; ".join(str(e.get("message", e)) for e in res.get("errors", []))
        print("x " + (errs or "请求失败"), file=sys.stderr)
        sys.exit(1)
    return res.get("result")


def first_account():
    accs = ok(call("GET", "/accounts?per_page=50"))
    if not accs:
        die("这个 Token 看不到任何账号")
    return accs[0]["id"]


def zone_id(name):
    zs = ok(call("GET", "/zones", query={"name": name}))
    if not zs:
        die("找不到域名: " + name)
    return zs[0]["id"], zs[0].get("account", {}).get("id") or first_account()


def opt(args, name, default=None):
    if name in args:
        i = args.index(name)
        if i + 1 < len(args):
            return args[i + 1]
    return default


def positional(args):
    out = []
    skip = False
    for a in args:
        if skip:
            skip = False
            continue
        if a.startswith("--"):
            if a in ("--data", "--ttl", "--module", "--port"):
                skip = True
            continue
        out.append(a)
    return out


def cmd_whoami(args):
    v = call("GET", "/user/tokens/verify")
    print("Token: " + ("有效" if v.get("success") else "无效"))
    if not v.get("success"):
        print(json.dumps(v.get("errors"), ensure_ascii=False))
        return
    print("状态: " + str((v.get("result") or {}).get("status")))
    accs = call("GET", "/accounts?per_page=50")
    for a in (accs.get("result") or []):
        print("账号: %s  %s" % (a.get("name"), a.get("id")))
    zs = call("GET", "/zones?per_page=50")
    for z in (zs.get("result") or [])[:50]:
        print("域名: %-30s %s  %s" % (z.get("name"), z.get("status"), z.get("id")))


def cmd_zones(args):
    zs = ok(call("GET", "/zones?per_page=50"))
    for z in zs:
        print("%-32s %-10s %s" % (z["name"], z.get("status"), z["id"]))


def cmd_dns(args):
    if not args:
        die("用法: minis-cf dns ls|add|rm|export …")
    sub = args[0]
    if sub == "ls":
        zid, _ = zone_id(args[1])
        rows = ok(call("GET", "/zones/%s/dns_records?per_page=100" % zid))
        for r in rows:
            print("%-40s %-6s %-45s %s %s" % (r["name"], r["type"], r["content"],
                                              "橙云" if r.get("proxied") else "灰云", r["id"]))
    elif sub == "add":
        if len(args) < 5:
            die("用法: minis-cf dns add <域名> <记录名> <类型> <内容> [--proxied] [--ttl 1]")
        zid, _ = zone_id(args[1])
        payload = {"type": args[3].upper(), "name": args[2], "content": args[4],
                   "ttl": int(opt(args, "--ttl", "1") or 1)}
        if "--proxied" in args:
            payload["proxied"] = True
        r = ok(call("POST", "/zones/%s/dns_records" % zid, data=payload))
        print("已添加 %s %s -> %s  id=%s" % (r["type"], r["name"], r["content"], r["id"]))
    elif sub == "rm":
        zid, _ = zone_id(args[1])
        ok(call("DELETE", "/zones/%s/dns_records/%s" % (zid, args[2])))
        print("已删除")
    elif sub == "export":
        zid, _ = zone_id(args[1])
        rows = ok(call("GET", "/zones/%s/dns_records?per_page=100" % zid))
        lines = ["; %s" % args[1]]
        for r in rows:
            lines.append("%-40s %-6s %-45s" % (r["name"], r["type"], r["content"]))
        data = "\n".join(lines) + "\n"
        path = args[2] if len(args) > 2 else ""
        if path:
            open(path, "w").write(data)
            print("已导出 " + path)
        else:
            print(data)
    else:
        die("未知 dns 子命令")


def cmd_workers(args):
    if not args:
        die("用法: minis-cf workers ls|deploy|rm")
    sub = args[0]
    acc = first_account()
    if sub == "ls":
        rows = ok(call("GET", "/accounts/%s/workers/scripts" % acc))
        for r in rows:
            print("%-32s %s" % (r.get("id"), r.get("modified_on", "")))
    elif sub == "deploy":
        if len(args) < 3:
            die("用法: minis-cf workers deploy <脚本名> <文件.js> [--module]")
        name, path = args[1], args[2]
        body = open(path, "rb").read()
        ctype = "application/javascript+module" if "--module" in args else "application/javascript"
        r = ok(call("PUT", "/accounts/%s/workers/scripts/%s" % (acc, name),
                    raw_body=body, content_type=ctype))
        print("已部署 %s (%s)" % (name, r.get("id", "")))
    elif sub == "rm":
        ok(call("DELETE", "/accounts/%s/workers/scripts/%s" % (acc, args[1])))
        print("已删除 " + args[1])
    else:
        die("未知 workers 子命令")


def cmd_kv(args):
    acc = first_account()
    if not args:
        die("用法: minis-cf kv ls|ns|put|get|del")
    sub = args[0]
    if sub == "ls":
        rows = ok(call("GET", "/accounts/%s/storage/kv/namespaces?per_page=50" % acc))
        for r in rows:
            print("%-36s %s" % (r["id"], r["title"]))
    elif sub == "ns":
        rows = ok(call("GET", "/accounts/%s/storage/kv/namespaces?per_page=100" % acc))
        hit = [r for r in rows if r["title"] == args[1]]
        if not hit:
            die("没有命名空间 " + args[1])
        print(hit[0]["id"])
    elif sub == "put":
        if len(args) < 4:
            die("用法: minis-cf kv put <命名空间ID> <键> <值> [--ttl 秒]")
        q = {}
        if opt(args, "--ttl"):
            q["expiration_ttl"] = int(opt(args, "--ttl"))
        r = ok(call("PUT", "/accounts/%s/storage/kv/namespaces/%s/values/%s" %
                    (acc, args[1], urllib.parse.quote(args[2])), raw_body=args[3].encode(),
                    content_type="text/plain", query=q))
        print("已写入 " + str(r))
    elif sub == "get":
        req = urllib.request.Request(
            BASE + "/accounts/%s/storage/kv/namespaces/%s/values/%s" % (acc, args[1], urllib.parse.quote(args[2])),
            headers={"Authorization": "Bearer " + token()})
        with urllib.request.urlopen(req, timeout=20) as r:
            print(r.read().decode("utf-8", "replace"))
    elif sub == "del":
        ok(call("DELETE", "/accounts/%s/storage/kv/namespaces/%s/values/%s" %
                (acc, args[1], urllib.parse.quote(args[2]))))
        print("已删除")
    else:
        die("未知 kv 子命令")


def generic_list(path, label):
    rows = ok(call("GET", path))
    for r in rows:
        print("%-40s %s" % (r.get("name") or r.get("id"), r.get("id", "")))


def cmd_r2(args):
    acc = first_account()
    generic_list("/accounts/%s/r2/buckets" % acc, "bucket")


def cmd_pages(args):
    acc = first_account()
    generic_list("/accounts/%s/pages/projects" % acc, "project")


def cmd_tunnels(args):
    acc = first_account()
    generic_list("/accounts/%s/cfd_tunnel?is_deleted=false" % acc, "tunnel")


def cmd_purge(args):
    if not args:
        die("用法: minis-cf purge <域名> [url...]")
    zid, _ = zone_id(args[0])
    urls = args[1:]
    payload = {"files": urls} if urls else {"purge_everything": True}
    ok(call("POST", "/zones/%s/purge_cache" % zid, data=payload))
    print("已提交刷新")


def cmd_api(args):
    if len(args) < 2:
        die("用法: minis-cf api <GET|POST|PUT|PATCH|DELETE> <路径> [--data JSON]")
    method, path = args[0].upper(), args[1]
    data = None
    raw = opt(args, "--data")
    if raw:
        try:
            data = json.loads(raw)
        except Exception:
            die("--data 不是合法 JSON")
    res = call(method, path, data=data)
    if not res.get("success"):
        print(json.dumps(res, ensure_ascii=False, indent=1))
        sys.exit(1)
    print(json.dumps(res.get("result"), ensure_ascii=False, indent=1))


def cmd_ui(args):
    acc = first_account()
    print("控制台: https://dash.cloudflare.com/%s" % acc)


CMDS = {
    "whoami": cmd_whoami, "zones": cmd_zones, "dns": cmd_dns, "workers": cmd_workers,
    "kv": cmd_kv, "r2": cmd_r2, "pages": cmd_pages, "tunnels": cmd_tunnels,
    "purge": cmd_purge, "api": cmd_api, "ui": cmd_ui,
}


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("help", "-h", "--help"):
        print(__doc__)
        return
    fn = CMDS.get(args[0])
    if not fn:
        die("未知子命令: " + args[0])
    fn(args[1:])


if __name__ == "__main__":
    main()
