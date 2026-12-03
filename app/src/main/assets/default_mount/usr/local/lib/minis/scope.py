#!/usr/bin/env python3
"""minis-scope — 授权范围闸门。所有扫描/验证工具先过它。

范围文件 /etc/minis/scope.json：
  {"project": "客户A", "allow": ["example.com", "10.0.0.0/24"], "deny": ["admin.example.com"]}

  minis-scope set <项目名> <目标...>     设定允许范围（域名 / IP / CIDR / URL）
  minis-scope add <目标...>              追加
  minis-scope deny <目标...>             排除
  minis-scope ls                         看当前范围
  minis-scope check <目标>               判断是否在范围内（退出码 0/3）
  minis-scope off | on                   临时关闭/恢复（off 会写标记，慎用）
  minis-scope clear                      清空

没配置范围时一律放行（不干涉自由使用）；一旦配置，越界就拦。
env MINIS_SCOPE=off 也能临时关闭，用于自己搭的靶场。
"""
import ipaddress
import json
import os
import re
import sys
import urllib.parse

DIR = os.environ.get("MINIS_SCOPE_DIR", "/etc/minis/scope")
FILE = os.path.join(DIR, "scope.json")


def die(m, code=1):
    print("x " + m, file=sys.stderr)
    sys.exit(code)


def load():
    try:
        with open(FILE, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {}


def save(d):
    os.makedirs(DIR, exist_ok=True)
    tmp = FILE + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(d, f, ensure_ascii=False, indent=1)
    os.replace(tmp, FILE)


def host_of(t):
    t = t.strip()
    if "://" in t:
        t = urllib.parse.urlparse(t).hostname or ""
    else:
        t = t.split("/")[0].split(":")[0]
    return t.lower().rstrip(".")


def match(target, rule):
    """target 是否落在 rule 内。规则支持域名后缀、IP、CIDR、通配。"""
    t = host_of(target)
    r = rule.strip().lower()
    if not t or not r:
        return False
    if r.startswith("*."):
        r = r[2:]
    # CIDR / IP
    try:
        net = ipaddress.ip_network(r, strict=False)
        ip = ipaddress.ip_address(t)
        return ip in net
    except Exception:
        pass
    if t == r:
        return True
    return t.endswith("." + r)


def in_scope(target, data=None):
    data = data if data is not None else load()
    allow = data.get("allow") or []
    if not allow:
        return True
    deny = data.get("deny") or []
    if any(match(target, d) for d in deny):
        return False
    return any(match(target, a) for a in allow)


def guard(target, tool="工具"):
    """供其它脚本调用：越界直接退出 3。"""
    if os.environ.get("MINIS_SCOPE") == "off":
        return True
    data = load()
    if not data.get("allow"):
        return True
    if data.get("disabled"):
        print("! 范围校验已被手动关闭（minis-scope on 恢复）", file=sys.stderr)
        return True
    if not in_scope(target, data):
        die("%s 拒绝：%s 不在授权范围（%s）。确需测试请 minis-scope add，或 MINIS_SCOPE=off 仅用于自建靶场"
            % (tool, target, data.get("project") or "未命名项目"), 3)
    return True


HOSTLIKE = re.compile(r"^(?:https?://)?[A-Za-z0-9_.\-]+(?::\d+)?(?:/.*)?$")


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("help", "-h", "--help"):
        print(__doc__)
        return 0
    cmd, rest = args[0], args[1:]
    data = load()
    if cmd == "set":
        if len(rest) < 2:
            die("用法: minis-scope set <项目名> <目标...>")
        data = {"project": rest[0], "allow": rest[1:], "deny": []}
        save(data)
        print("范围已设定：%s（%d 条）" % (rest[0], len(rest) - 1))
    elif cmd == "add":
        if not rest:
            die("用法: minis-scope add <目标...>")
        data.setdefault("allow", []).extend(rest)
        save(data)
        print("已追加 %d 条" % len(rest))
    elif cmd == "deny":
        if not rest:
            die("用法: minis-scope deny <目标...>")
        data.setdefault("deny", []).extend(rest)
        save(data)
        print("已排除 %d 条" % len(rest))
    elif cmd == "ls":
        if not data.get("allow"):
            print("未配置范围（全部放行）")
            return 0
        print("项目: " + (data.get("project") or "未命名"))
        for a in data.get("allow", []):
            print("  允许 " + a)
        for d in data.get("deny", []):
            print("  排除 " + d)
        if data.get("disabled"):
            print("  ! 当前已关闭校验")
    elif cmd == "check":
        if not rest:
            die("用法: minis-scope check <目标>")
        ok = in_scope(rest[0], data)
        print(("在范围内: " if ok else "越界: ") + rest[0])
        return 0 if ok else 3
    elif cmd == "on":
        data["disabled"] = False
        save(data)
        print("范围校验已开启")
    elif cmd == "off":
        data["disabled"] = True
        save(data)
        print("! 范围校验已关闭，只应在自建靶场使用")
    elif cmd == "clear":
        save({})
        print("已清空")
    else:
        die("未知子命令: " + cmd)
    return 0


if __name__ == "__main__":
    sys.exit(main())
