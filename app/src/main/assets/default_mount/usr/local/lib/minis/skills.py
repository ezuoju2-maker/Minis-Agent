#!/usr/bin/env python3
"""minis-skill — 本地技能索引：装进来就能被检索到，不必全塞进上下文"""
import json
import os
import re
import shutil
import sys

BASE = os.path.join(os.path.expanduser("~"), ".minis")
INDEX = os.path.join(BASE, "skills.json")
ROOTS = [
    os.path.join(BASE, "skills"),
    "/var/minis/skills",
    "/usr/local/share/minis/skills",
]


def parse_skill(md):
    name, desc = "", ""
    try:
        with open(md, encoding="utf-8", errors="replace") as fh:
            text = fh.read(6000)
    except OSError:
        return None
    m = re.match(r"^---\s*\n(.*?)\n---", text, re.S)
    head = m.group(1) if m else text[:1500]
    for line in head.splitlines():
        low = line.lower()
        if low.startswith("name:") and not name:
            name = line.split(":", 1)[1].strip().strip("\"'")
        elif low.startswith("description:") and not desc:
            desc = line.split(":", 1)[1].strip().strip("\"'")
    if not name:
        h = re.search(r"^#\s+(.{1,60})$", text, re.M)
        name = h.group(1).strip() if h else os.path.basename(os.path.dirname(md))
    return {"name": name, "desc": desc[:240], "path": md, "dir": os.path.dirname(md)}


def scan():
    found = {}
    for root in ROOTS:
        if not os.path.isdir(root):
            continue
        for dirpath, _dirs, files in os.walk(root):
            for fn in files:
                if fn != "SKILL.md":
                    continue
                info = parse_skill(os.path.join(dirpath, fn))
                if not info:
                    continue
                key = info["name"] or info["dir"]
                n = 2
                base = key
                while key in found:
                    key = f"{base}-{n}"
                    n += 1
                info["name"] = key
                found[key] = info
    return found


def load():
    try:
        with open(INDEX, encoding="utf-8") as fh:
            data = json.load(fh)
            if isinstance(data, list):
                return {d["name"]: d for d in data}
    except (OSError, ValueError):
        pass
    return {}


def save(items):
    os.makedirs(BASE, exist_ok=True)
    with open(INDEX, "w", encoding="utf-8") as fh:
        json.dump(sorted(items.values(), key=lambda d: d["name"].lower()), fh, ensure_ascii=False, indent=1)


def cmd_index(_args):
    items = scan()
    save(items)
    missing = [i for i in items.values() if not os.path.isfile(i["path"])]
    print(f"indexed {len(items)} skills -> {INDEX}" + (f" ({len(missing)} stale)" if missing else ""))
    return 0


def cmd_list(_args):
    items = load() or scan()
    if not items:
        print("no skills; put one at ~/.minis/skills/<name>/SKILL.md")
        return 0
    for k in sorted(items):
        it = items[k]
        print(f"{k:28} {it['desc'][:90] or '-'}")
        print(f"{'':28} {it['dir']}")
    return 0


def cmd_search(args):
    if not args:
        sys.exit("usage: minis-skill search <关键词>")
    q = " ".join(args).lower()
    items = load() or scan()
    hits = [v for v in items.values() if q in v["name"].lower() or q in (v["desc"] or "").lower()]
    for it in sorted(hits, key=lambda d: d["name"]):
        print(f"{it['name']}\n  {it['desc'][:160] or '-'}\n  {it['path']}")
    if not hits:
        print(f"no skill matches '{q}'")
        return 1
    return 0


def cmd_show(args):
    if not args:
        sys.exit("usage: minis-skill show <名字>")
    items = load() or scan()
    it = items.get(args[0])
    if not it:
        sys.exit(f"unknown skill: {args[0]}")
    print(f"{it['name']}\n{it['desc']}\n{it['path']}")
    with open(it["path"], encoding="utf-8", errors="replace") as fh:
        print("\n" + "".join(fh.readlines()[:80]))
    return 0


def cmd_install(args):
    if not args:
        sys.exit("usage: minis-skill install <目录|SKILL.md> [--name 名字]")
    src = os.path.abspath(args[0])
    name = None
    if "--name" in args:
        i = args.index("--name")
        name = args[i + 1] if i + 1 < len(args) else None
    if os.path.isfile(src) and os.path.basename(src) == "SKILL.md":
        src_dir = os.path.dirname(src)
    elif os.path.isdir(src):
        src_dir = src
    else:
        sys.exit(f"not a skill dir: {src}")
    if not os.path.isfile(os.path.join(src_dir, "SKILL.md")):
        sys.exit(f"missing SKILL.md in {src_dir}")
    target_root = ROOTS[0]
    os.makedirs(target_root, exist_ok=True)
    dest = os.path.join(target_root, name or os.path.basename(src_dir))
    if os.path.abspath(dest) != src_dir:
        if os.path.exists(dest):
            shutil.rmtree(dest)
        shutil.copytree(src_dir, dest)
    cmd_index([])
    print(f"installed {dest}")
    return 0


def cmd_prune(_args):
    items = load()
    keep = {k: v for k, v in items.items() if os.path.isfile(v["path"])}
    dropped = len(items) - len(keep)
    save(keep)
    print(f"pruned {dropped}, kept {len(keep)}")
    return 0


def main(argv):
    if len(argv) < 2:
        print("usage: minis-skill index|list|search <词>|show <名>|install <目录>|prune")
        return 1
    cmd, rest = argv[1], argv[2:]
    table = {
        "index": cmd_index, "list": cmd_list, "ls": cmd_list,
        "search": cmd_search, "show": cmd_show,
        "install": cmd_install, "prune": cmd_prune,
    }
    fn = table.get(cmd)
    if not fn:
        print(f"unknown command: {cmd}")
        return 2
    return fn(rest)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
