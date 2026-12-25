#!/usr/bin/env python3
"""minis-auth — 身份/会话配置。把一套 Header + Cookie 存成档案，工具自动带上。

  minis-auth save <名字> [--header "Authorization: Bearer x"] [--cookie "sid=abc; uid=1"]
  minis-auth save <名字> --curl "curl 'https://x' -H 'Cookie: a=b' -H 'X-Token: y'"
  minis-auth ls
  minis-auth use <名字>      导出 MINIS_AUTH_PROFILE，配 eval "$(minis-auth use <名字>)"
  minis-auth show <名字>
  minis-auth rm <名字>
  minis-auth off

档案在 /etc/minis/auth/<名字>.json。minis-bb / minis-verify 读 MINIS_AUTH_PROFILE 自动加头。
"""
import json
import os
import re
import shlex
import sys

DIR = os.environ.get("MINIS_AUTH_DIR", "/etc/minis/auth")


def die(m):
    print("x " + m, file=sys.stderr)
    sys.exit(1)


def load(name):
    try:
        with open(os.path.join(DIR, name + ".json"), encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return None


def save(name, data):
    os.makedirs(DIR, exist_ok=True)
    path = os.path.join(DIR, name + ".json")
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
    os.chmod(path, 0o600)


def cmd_save(args):
    if len(args) < 2:
        die("用法: minis-auth save <名字> [--header \"K: V\"] [--cookie \"a=b\"] | --curl \"...\"")
    name = args[1]
    data = load(name) or {"headers": {}, "cookies": {}}
    if "--curl" in args:
        raw = args[args.index("--curl") + 1]
        try:
            toks = shlex.split(raw)
        except Exception:
            toks = raw.split()
        for i, t in enumerate(toks):
            if t in ("-H", "--header") and i + 1 < len(toks):
                k, _, v = toks[i + 1].partition(":")
                if k.strip().lower() == "cookie":
                    for part in v.split(";"):
                        ck, _, cv = part.strip().partition("=")
                        if ck:
                            data["cookies"][ck] = cv
                else:
                    data["headers"][k.strip()] = v.strip()
            if t == "-b" and i + 1 < len(toks):
                for part in toks[i + 1].split(";"):
                    ck, _, cv = part.strip().partition("=")
                    if ck:
                        data["cookies"][ck] = cv
    i = 0
    while i < len(args):
        if args[i] == "--header" and i + 1 < len(args):
            k, _, v = args[i + 1].partition(":")
            data["headers"][k.strip()] = v.strip()
            i += 1
        elif args[i] == "--cookie" and i + 1 < len(args):
            for part in args[i + 1].split(";"):
                ck, _, cv = part.strip().partition("=")
                if ck:
                    data["cookies"][ck] = cv
            i += 1
        i += 1
    save(name, data)
    print("已保存 %s：%d 个 Header，%d 个 Cookie" % (name, len(data["headers"]), len(data["cookies"])))


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("help", "-h", "--help"):
        print(__doc__)
        return
    cmd, rest = args[0], args[1:]
    if cmd == "save":
        return cmd_save(args)
    if cmd == "ls":
        try:
            names = sorted(n[:-5] for n in os.listdir(DIR) if n.endswith(".json"))
        except Exception:
            names = []
        if not names:
            print("还没有档案")
        for n in names:
            d = load(n) or {}
            print("%-20s %d headers, %d cookies" % (n, len(d.get("headers") or {}),
                                                    len(d.get("cookies") or {})))
        return
    if cmd == "use":
        if not rest:
            die("用法: minis-auth use <名字>")
        if not load(rest[0]):
            die("没有这个档案")
        print('export MINIS_AUTH_PROFILE="%s"' % rest[0])
        return
    if cmd == "off":
        print("unset MINIS_AUTH_PROFILE")
        return
    if cmd == "show":
        d = load(rest[0]) if rest else None
        if not d:
            die("没有这个档案")
        print(json.dumps(d, ensure_ascii=False, indent=1))
        return
    if cmd == "rm":
        p = os.path.join(DIR, rest[0] + ".json")
        if os.path.exists(p):
            os.remove(p)
            print("已删除")
        return
    die("未知子命令: " + cmd)


if __name__ == "__main__":
    main()
