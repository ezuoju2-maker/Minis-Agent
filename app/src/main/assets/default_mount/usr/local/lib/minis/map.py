#!/usr/bin/env python3
"""minis-map — a cheap, dependency-free code map for the agent.

Why: re-grepping a repository on every question burns context and still misses
structure. This builds a symbol + import graph once, then answers "where is X",
"who imports Y" and "what is the shortest path between A and B" without reading
whole files.

No tree-sitter, no LLM: language-agnostic regex extraction. That is a deliberate
trade — it never fails to install, and it is good enough for navigation. When a
language parses badly, fall back to reading the file.

Layout: ~/.minis/map.json
    {"root": "...", "built": 1764..., "files": {
        "app/a.py": {"size": 123, "lang": "py",
                     "symbols": [["Foo", "class", 12]],
                     "imports": ["app/b"]}}}
"""

from __future__ import annotations

import json
import os
import re
import sys
import time
from collections import defaultdict, deque

HOME = os.path.expanduser("~")
MAP_PATH = os.path.join(HOME, ".minis", "map.json")

SKIP_DIRS = {
    ".git", ".hg", ".svn", "node_modules", "__pycache__", ".venv", "venv",
    "env", "dist", "build", "target", ".gradle", ".idea", ".next",
    ".pytest_cache", ".mypy_cache", ".ruff_cache", "site-packages",
    ".minis", "graphify-out", ".cache", "Pods", ".dart_tool",
}
MAX_FILES = 6000
MAX_BYTES = 400_000

LANG = {
    ".py": "py", ".pyi": "py",
    ".js": "js", ".jsx": "js", ".mjs": "js", ".cjs": "js",
    ".ts": "ts", ".tsx": "ts",
    ".go": "go", ".rs": "rs",
    ".kt": "kt", ".kts": "kt", ".java": "java", ".scala": "java",
    ".swift": "swift", ".m": "objc", ".mm": "objc",
    ".c": "c", ".h": "c", ".cc": "c", ".cpp": "c", ".hpp": "c",
    ".rb": "rb", ".php": "php", ".cs": "cs", ".sh": "sh", ".bash": "sh",
    ".lua": "lua", ".dart": "dart",
}

PATTERNS = {
    "py": [
        ("class", re.compile(r"^\s*class\s+(\w+)")),
        ("def", re.compile(r"^\s*(?:async\s+)?def\s+(\w+)")),
    ],
    "js": [
        ("class", re.compile(r"^\s*(?:export\s+)?(?:default\s+)?class\s+(\w+)")),
        ("def", re.compile(r"^\s*(?:export\s+)?(?:async\s+)?function\s+(\w+)")),
        ("def", re.compile(r"^\s*(?:export\s+)?const\s+(\w+)\s*=\s*(?:async\s*)?\(")),
        ("def", re.compile(r"^\s*(?:export\s+)?(?:const|let)\s+(\w+)\s*=\s*(?:async\s*)?\w+\s*=>")),
    ],
    "go": [
        ("type", re.compile(r"^type\s+(\w+)\s+")),
        ("def", re.compile(r"^func\s+(?:\([^)]*\)\s*)?(\w+)\s*\(")),
    ],
    "rs": [
        ("def", re.compile(r"^\s*(?:pub(?:\([^)]*\))?\s+)?(?:async\s+)?fn\s+(\w+)")),
        ("type", re.compile(r"^\s*(?:pub(?:\([^)]*\))?\s+)?(?:struct|enum|trait|type)\s+(\w+)")),
        ("impl", re.compile(r"^\s*impl(?:<[^>]*>)?\s+(?:\w+\s+for\s+)?(\w+)")),
    ],
    "kt": [
        ("class", re.compile(r"^\s*(?:public\s+|internal\s+|private\s+|abstract\s+|open\s+|sealed\s+|data\s+)*class\s+(\w+)")),
        ("type", re.compile(r"^\s*(?:public\s+|internal\s+|sealed\s+)*interface\s+(\w+)")),
        ("def", re.compile(r"^\s*(?:public\s+|internal\s+|private\s+|override\s+|suspend\s+|inline\s+)*fun\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(\w+)\s*\(")),
    ],
    "swift": [
        ("class", re.compile(r"^\s*(?:public\s+|private\s+|internal\s+|final\s+)*(?:class|struct|enum|actor)\s+(\w+)")),
        ("def", re.compile(r"^\s*(?:public\s+|private\s+|internal\s+|static\s+|override\s+|@\w+\s+)*func\s+(\w+)")),
    ],
    "c": [
        ("type", re.compile(r"^\s*(?:typedef\s+)?(?:struct|class|union|enum)\s+(\w+)")),
        ("def", re.compile(r"^[\w:<>\*&\[\]\s]+\s(\w+)\s*\([^;]*$")),
    ],
    "rb": [
        ("class", re.compile(r"^\s*(?:class|module)\s+([\w:]+)")),
        ("def", re.compile(r"^\s*def\s+(?:self\.)?(\w+)")),
    ],
}
PATTERNS["java"] = PATTERNS["kt"]
PATTERNS["cs"] = PATTERNS["java"]
PATTERNS["dart"] = PATTERNS["kt"]
PATTERNS["php"] = PATTERNS["js"]
PATTERNS["objc"] = PATTERNS["c"]
PATTERNS["lua"] = [("def", re.compile(r"^\s*(?:local\s+)?function\s+([\w.:]+)"))]
PATTERNS["sh"] = [("def", re.compile(r"^\s*(?:function\s+)?(\w+)\s*\(\)\s*\{"))]

IMPORT_RE = {
    "py": [re.compile(r"^\s*from\s+([\w.]+)\s+import"), re.compile(r"^\s*import\s+([\w.]+)")],
    "js": [re.compile(r"""from\s+['"]([^'"]+)['"]"""), re.compile(r"""require\(\s*['"]([^'"]+)['"]""")],
    "go": [re.compile(r'"([\w./-]+)"')],
    "rs": [re.compile(r"^\s*use\s+([\w:]+)")],
    "kt": [re.compile(r"^\s*import\s+([\w.]+)")],
    "java": [re.compile(r"^\s*import\s+([\w.]+)")],
    "swift": [re.compile(r"^\s*import\s+(\w+)")],
    "dart": [re.compile(r"""^\s*import\s+['"]([^'"]+)['"]""")],
}


def lang_of(path: str) -> str | None:
    _, ext = os.path.splitext(path)
    return LANG.get(ext.lower())


def iter_files(root: str, with_docs: bool = False):
    count = 0
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS and not d.startswith(".")]
        for name in filenames:
            if name.startswith("."):
                continue
            full = os.path.join(dirpath, name)
            if lang_of(full) is None and not (with_docs and name.lower().endswith(".md")):
                continue
            count += 1
            if count > MAX_FILES:
                return
            yield full


def extract(root: str, full: str):
    rel = os.path.relpath(full, root)
    lang = lang_of(full)
    try:
        if os.path.getsize(full) > MAX_BYTES:
            return rel, None
        with open(full, "r", encoding="utf-8", errors="replace") as fh:
            lines = fh.readlines()
    except OSError:
        return rel, None

    symbols = []
    for idx, line in enumerate(lines, 1):
        for kind, pat in PATTERNS.get(lang, []):
            m = pat.match(line)
            if m:
                name = m.group(1)
                if len(name) > 80 or not name.strip():
                    continue
                symbols.append([name, kind, idx])
                break
        if len(symbols) > 800:
            break

    imports = []
    for rex in IMPORT_RE.get(lang, []):
        for line in lines:
            m = rex.search(line)
            if m:
                imports.append(m.group(1))
    return rel, {"size": len(lines), "lang": lang, "symbols": symbols,
                 "imports": sorted(set(imports))[:500]}


def extract_doc(root: str, full: str):
    rel = os.path.relpath(full, root)
    try:
        if os.path.getsize(full) > MAX_BYTES:
            return rel, None
        with open(full, "r", encoding="utf-8", errors="replace") as fh:
            lines = fh.readlines()
    except OSError:
        return rel, None
    symbols = []
    for idx, line in enumerate(lines, 1):
        m = re.match(r"^(#{1,4})\s+(.{1,80})$", line.strip())
        if m:
            symbols.append([m.group(2).strip(), "h%d" % len(m.group(1)), idx])
        if len(symbols) > 400:
            break
    return rel, {"size": len(lines), "lang": "md", "symbols": symbols, "imports": []}


def build(root: str, with_docs: bool = False) -> dict:
    files = {}
    for full in iter_files(root, with_docs=with_docs):
        rel, data = extract(root, full) if lang_of(full) else extract_doc(root, full)
        if data:
            files[rel] = data
    graph = {"root": os.path.abspath(root), "built": int(time.time()), "files": files}
    os.makedirs(os.path.dirname(MAP_PATH), exist_ok=True)
    with open(MAP_PATH, "w", encoding="utf-8") as fh:
        json.dump(graph, fh)
    return graph


def load() -> dict:
    if not os.path.exists(MAP_PATH):
        sys.exit("no map yet — run: minis-map build .")
    with open(MAP_PATH, encoding="utf-8") as fh:
        return json.load(fh)


def norm_import(ref: str, src: str) -> str | None:
    """Best-effort: map an import string onto a path present in the map."""
    ref = ref.strip()
    if not ref or ref.startswith(("http:", "https:", "android.", "androidx.", "java.", "kotlin.")):
        return None
    ref = ref.replace("::", "/").replace(".", "/")
    return ref.strip("/")


def cmd_build(args):
    root = "."
    with_docs = False
    for a in args:
        if a == "--with-docs":
            with_docs = True
        else:
            root = a
    t0 = time.time()
    g = build(root, with_docs=with_docs)
    n = len(g["files"])
    syms = sum(len(f["symbols"]) for f in g["files"].values())
    print(f"mapped {n} files, {syms} symbols in {int(time.time() - t0)}s -> {MAP_PATH}")
    print(f"root: {g['root']}")


def cmd_query(args):
    if not args:
        sys.exit("usage: minis-map query <symbol|path fragment>")
    needle = args[0].lower()
    g = load()
    hits = 0
    for path, info in sorted(g["files"].items()):
        for name, kind, line in info["symbols"]:
            if needle in name.lower():
                print(f"{path}:{line}  {kind} {name}")
                hits += 1
                if hits >= 80:
                    print("… (truncated; narrow the query)")
                    return
        if needle in path.lower():
            print(f"{path}  [{info['lang']}, {len(info['symbols'])} symbols]")
            hits += 1
            if hits >= 80:
                return
    if not hits:
        print("no match")


def resolve(g: dict, token: str) -> str | None:
    files = g["files"]
    if token in files:
        return token
    tail = token.rstrip("/").split("/")[-1]
    for path in files:
        if path.endswith(token) or os.path.splitext(os.path.basename(path))[0] == tail:
            return path
    for path, info in files.items():
        for name, _kind, _line in info["symbols"]:
            if name == tail:
                return path
    return None


def edges(g: dict):
    """file -> files it likely imports, using suffix matching on import strings."""
    by_stem = defaultdict(list)
    for path in g["files"]:
        by_stem[os.path.splitext(os.path.basename(path))[0]].append(path)
    out = defaultdict(set)
    for path, info in g["files"].items():
        for ref in info["imports"]:
            key = norm_import(ref, path)
            if not key:
                continue
            stem = key.split("/")[-1]
            for cand in by_stem.get(stem, []):
                if cand != path:
                    out[path].add(cand)
    return out


def cmd_path(args):
    if len(args) < 2:
        sys.exit("usage: minis-map path <fileA> <fileB>")
    g = load()
    a, b = resolve(g, args[0]), resolve(g, args[1])
    if not a or not b:
        sys.exit(f"unknown endpoint(s): {args[0]} {args[1]}")
    adj = edges(g)
    prev = {a: None}
    q = deque([a])
    while q:
        cur = q.popleft()
        if cur == b:
            break
        for nxt in adj.get(cur, ()):
            if nxt not in prev:
                prev[nxt] = cur
                q.append(nxt)
    if b not in prev:
        print(f"no import path {a} -> {b} (symbols may still reference each other)")
        return
    chain = []
    node = b
    while node:
        chain.append(node)
        node = prev[node]
    for step in reversed(chain):
        print(step)


def cmd_show(args):
    g = load()
    budget = 400
    char_budget = 0
    i = 0
    while i < len(args):
        if args[i] == "--budget" and i + 1 < len(args):
            char_budget = int(args[i + 1])
            i += 2
        elif args[i].isdigit():
            budget = int(args[i])
            i += 1
        else:
            i += 1
    used = 0
    adj = edges(g)
    indeg = defaultdict(int)
    for _src, dsts in adj.items():
        for d in dsts:
            indeg[d] += 1
    ranked = sorted(
        g["files"].items(),
        key=lambda kv: (-indeg[kv[0]], -len(kv[1]["symbols"]), kv[0]),
    )
    printed = 0
    for path, info in ranked:
        if printed >= budget:
            print(f"… ({len(ranked) - printed} more files; raise budget or query)")
            return
        names = ", ".join(s[0] for s in info["symbols"][:12])
        head = f"{path} ({info['lang']}, {len(info['symbols'])} sym{'s' if len(info['symbols']) != 1 else ''})"
        block = head + ("\n    " + names if names else "")
        if char_budget and used + len(block) > char_budget:
            print(f"… (char budget {char_budget} reached; narrow with query/imports)")
            return
        print(block)
        used += len(block) + 1
        printed += 2 if names else 1


def cmd_imports(args):
    if not args:
        sys.exit("usage: minis-map imports <file>   # who imports it, and what it imports")
    g = load()
    target = resolve(g, args[0])
    if not target:
        sys.exit(f"unknown file: {args[0]}")
    adj = edges(g)
    rev = defaultdict(list)
    for src, dsts in adj.items():
        for d in dsts:
            rev[d].append(src)
    print(f"{target}")
    print("  imports:")
    for d in sorted(adj.get(target, ())):
        print(f"    -> {d}")
    print("  imported by:")
    for s in sorted(rev.get(target, ())):
        print(f"    <- {s}")
    if not adj.get(target) and not rev.get(target):
        print("    (no local edges found)")


def main(argv):
    if len(argv) < 2:
        print(__doc__.strip().splitlines()[0])
        print("usage: minis-map build [dir] | query <sym> | path <A> <B> | imports <file> | show [n]")
        return 1
    cmd, rest = argv[1], argv[2:]
    if cmd == "build":
        cmd_build(rest)
    elif cmd == "query":
        cmd_query(rest)
    elif cmd == "path":
        cmd_path(rest)
    elif cmd == "imports":
        cmd_imports(rest)
    elif cmd in ("show", "outline"):
        cmd_show(rest)
    else:
        print(f"unknown command: {cmd}")
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
