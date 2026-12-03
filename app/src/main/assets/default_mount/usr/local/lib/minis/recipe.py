#!/usr/bin/env python3
"""minis-recipe — reusable multi-step task recipes.

File format (~/.minis/recipes/<name>.recipe):
  # name: build-apk
  # desc: 构建并校验
  arg: target=.
  step: 建图 | minis-map build {{target}}
  check: minis-map query main
"""
import os
import re
import subprocess
import sys

DIR = os.environ.get("MINIS_RECIPE_DIR") or os.path.join(os.path.expanduser("~"), ".minis", "recipes")
ARG_RE = re.compile(r"\{\{\s*([A-Za-z0-9_\-]+)\s*\}\}")


def load(path):
    name = os.path.splitext(os.path.basename(path))[0]
    desc = ""
    args = {}
    steps = []
    with open(path, encoding="utf-8", errors="replace") as fh:
        for raw in fh:
            line = raw.rstrip("\n").strip()
            if not line or line.startswith("##"):
                continue
            if line.startswith("#"):
                body = line.lstrip("# ").strip()
                if body.lower().startswith("name:"):
                    name = body.split(":", 1)[1].strip()
                elif body.lower().startswith("desc:"):
                    desc = body.split(":", 1)[1].strip()
                continue
            low = line.lower()
            if low.startswith("arg:"):
                spec = line.split(":", 1)[1].strip()
                if "=" in spec:
                    k, v = spec.split("=", 1)
                    args[k.strip()] = v.strip()
                elif spec:
                    args[spec] = ""
                continue
            kind = None
            for prefix in ("step:", "check:"):
                if low.startswith(prefix):
                    kind, spec = prefix[:-1], line[len(prefix):].strip()
                    break
            if kind is None:
                continue
            if "|" in spec:
                title, cmd = spec.split("|", 1)
            else:
                title, cmd = spec[:40], spec
            steps.append({"kind": kind, "title": title.strip(), "cmd": cmd.strip()})
    return {"name": name, "desc": desc, "args": args, "steps": steps, "path": path}


def all_recipes():
    out = []
    if not os.path.isdir(DIR):
        return out
    for fn in sorted(os.listdir(DIR)):
        if fn.endswith((".recipe", ".yaml", ".yml")):
            try:
                out.append(load(os.path.join(DIR, fn)))
            except OSError:
                pass
    return out


def find(name):
    for r in all_recipes():
        if r["name"] == name or os.path.splitext(os.path.basename(r["path"]))[0] == name:
            return r
    return None


def subst(cmd, values):
    missing = []

    def repl(m):
        key = m.group(1)
        if key not in values:
            missing.append(key)
            return m.group(0)
        return values[key]

    out = ARG_RE.sub(repl, cmd)
    if missing:
        sys.exit("missing args: " + ", ".join(sorted(set(missing))))
    return out


def cmd_list(_args):
    rs = all_recipes()
    if not rs:
        print(f"no recipes in {DIR}")
        print("add one: mkdir -p ~/.minis/recipes && cat > ~/.minis/recipes/hello.recipe")
        return 0
    for r in rs:
        a = ", ".join(f"{k}={v}" for k, v in r["args"].items()) or "-"
        print(f"{r['name']:24} {len(r['steps'])} steps  args[{a}]  {r['desc']}")
    return 0


def cmd_show(args):
    if not args:
        sys.exit("usage: minis-recipe show <name>")
    r = find(args[0])
    if not r:
        sys.exit(f"unknown recipe: {args[0]}")
    print(f"{r['name']} — {r['desc']}")
    for k, v in r["args"].items():
        print(f"  arg {k} = {v or '(required)'}")
    for i, s in enumerate(r["steps"], 1):
        print(f"  {i}. [{s['kind']}] {s['title']}: {s['cmd']}")
    return 0


def cmd_run(args):
    if not args:
        sys.exit("usage: minis-recipe run <name> [key=value ...]")
    r = find(args[0])
    if not r:
        sys.exit(f"unknown recipe: {args[0]}")
    values = dict(r["args"])
    for pair in args[1:]:
        if pair.startswith("--"):
            pair = pair[2:]
        if "=" in pair:
            k, v = pair.split("=", 1)
            values[k.strip()] = v
    required = [k for k, v in r["args"].items() if not v]
    missing = [k for k in required if not values.get(k)]
    if missing:
        sys.exit("missing args: " + ", ".join(missing) + f" (usage: minis-recipe run {r['name']} " + " ".join(f"{k}=..." for k in missing) + ")")
    print(f"▶ {r['name']} — {r['desc']}")
    failed = 0
    for i, s in enumerate(r["steps"], 1):
        cmd = subst(s["cmd"], values)
        print(f"[{i}/{len(r['steps'])}] {s['title']}")
        p = subprocess.run(cmd, shell=True, capture_output=True, text=True)
        tail = (p.stdout + p.stderr).strip().splitlines()
        for line in tail[-20:]:
            print("    " + line)
        if p.returncode != 0:
            if s["kind"] == "check":
                failed += 1
                print(f"    ✗ check failed (exit {p.returncode})")
            else:
                print(f"    ✗ step failed (exit {p.returncode}); stop here")
                return p.returncode
    if failed:
        print(f"✗ {failed} check(s) failed")
        return 1
    print("✓ recipe done")
    return 0


def main(argv):
    if len(argv) < 2:
        print("usage: minis-recipe list | show <name> | run <name> [k=v ...]")
        print(f"recipes dir: {DIR}")
        return 1
    cmd, rest = argv[1], argv[2:]
    if cmd in ("list", "ls"):
        return cmd_list(rest)
    if cmd in ("show", "cat"):
        return cmd_show(rest)
    if cmd == "run":
        return cmd_run(rest)
    print(f"unknown command: {cmd}")
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
