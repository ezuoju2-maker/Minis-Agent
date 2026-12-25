#!/usr/bin/env python3
"""minis-dict — 字典管理。在线拉公开字典，缓存到 /var/minis/dicts，bb 直接引用。

  minis-dict get common|dirs|subs|api|params|small|big
  minis-dict ls
  minis-dict rm <名字>
  minis-dict url <名字> <URL>        加自己的字典源

bb 用法：minis-bb dir https://x -w dict:dirs   /  minis-bb sub x.com -w dict:subs
"""
import json
import os
import sys
import urllib.request

DIR = os.environ.get("MINIS_DICT_DIR", "/var/minis/dicts")
CONF = os.path.join(DIR, "sources.json")
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/134.0 Safari/537.36"
SEC = "https://raw.githubusercontent.com/danielmiessler/SecLists/master/"

BUILTIN = {
    "common": SEC + "Discovery/Web-Content/common.txt",
    "dirs": SEC + "Discovery/Web-Content/raft-small-words.txt",
    "subs": SEC + "Discovery/DNS/subdomains-top1million-5000.txt",
    "api": SEC + "Discovery/Web-Content/api/api-endpoints.txt",
    "params": SEC + "Discovery/Web-Content/burp-parameter-names.txt",
    "small": SEC + "Discovery/Web-Content/directory-list-2.3-small.txt",
    "big": SEC + "Discovery/Web-Content/directory-list-2.3-medium.txt",
}


def die(m):
    print("x " + m, file=sys.stderr)
    sys.exit(1)


def sources():
    try:
        with open(CONF, encoding="utf-8") as f:
            d = json.load(f)
    except Exception:
        d = {}
    base = dict(BUILTIN)
    base.update(d)
    return base


def path_of(name):
    return os.path.join(DIR, name + ".txt")


def cmd_get(names):
    os.makedirs(DIR, exist_ok=True)
    src = sources()
    for name in names:
        if name not in src:
            die("没有这个字典: %s（可选 %s）" % (name, ", ".join(sorted(src))))
        url = src[name]
        dst = path_of(name)
        print("拉取 %s …" % name)
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=90) as r, open(dst + ".tmp", "wb") as f:
                f.write(r.read())
            os.replace(dst + ".tmp", dst)
            n = sum(1 for _ in open(dst, encoding="utf-8", errors="replace"))
            print("  %s：%d 行 → %s" % (name, n, dst))
        except Exception as e:
            print("  失败: %s" % e, file=sys.stderr)


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("help", "-h", "--help"):
        print(__doc__)
        return
    cmd, rest = args[0], args[1:]
    if cmd == "get":
        if not rest:
            rest = ["common", "dirs", "subs"]
        return cmd_get(rest)
    if cmd == "ls":
        if not os.path.isdir(DIR):
            print("还没有字典，先 minis-dict get dirs")
            return
        for f in sorted(os.listdir(DIR)):
            if f.endswith(".txt"):
                p = os.path.join(DIR, f)
                try:
                    n = sum(1 for _ in open(p, encoding="utf-8", errors="replace"))
                except Exception:
                    n = 0
                print("%-14s %7d 行  %.1f KB" % (f[:-4], n, os.path.getsize(p) / 1024.0))
        return
    if cmd == "rm":
        p = path_of(rest[0]) if rest else ""
        if p and os.path.exists(p):
            os.remove(p)
            print("已删除")
        return
    if cmd == "url":
        if len(rest) < 2:
            die("用法: minis-dict url <名字> <URL>")
        os.makedirs(DIR, exist_ok=True)
        try:
            d = json.load(open(CONF, encoding="utf-8"))
        except Exception:
            d = {}
        d[rest[0]] = rest[1]
        with open(CONF, "w", encoding="utf-8") as f:
            json.dump(d, f, ensure_ascii=False, indent=1)
        print("已添加源 " + rest[0])
        return
    die("未知子命令: " + cmd)


if __name__ == "__main__":
    main()
