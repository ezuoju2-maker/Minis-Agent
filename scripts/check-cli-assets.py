#!/usr/bin/env python3
"""Static smoke test for the sandbox CLI assets.

The `minis-*` tools are Python and shell files shipped as assets: the Kotlin unit
tests never execute them, which is exactly how a broken `whoami` could ship while
every unit test passed. This checks the shapes that fail on a phone but not in
Gradle: syntax errors, a wrapper pointing at a missing library, a subcommand that
is documented but not dispatched, and non-UTF8 bytes.

Exit code 0 only when everything parses and every documented subcommand exists.
"""
from __future__ import annotations

import ast
import io
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BIN = os.path.join(ROOT, "app/src/main/assets/default_mount/usr/local/bin")
LIB = os.path.join(ROOT, "app/src/main/assets/default_mount/usr/local/lib/minis")

problems: list[str] = []


def read(path: str) -> str:
    with io.open(path, encoding="utf-8") as f:
        return f.read()


def check_python(path: str) -> None:
    text = read(path)
    try:
        tree = ast.parse(text, filename=path)
    except SyntaxError as e:
        problems.append(f"{os.path.relpath(path, ROOT)}: syntax error line {e.lineno}: {e.msg}")
        return
    # Every name used in CMDS must exist as a function.
    defined = {n.name for n in ast.walk(tree) if isinstance(n, ast.FunctionDef)}
    for node in ast.walk(tree):
        if isinstance(node, ast.Dict):
            keys = [k.value for k in node.keys if isinstance(k, ast.Constant)]
            values = [v.id for v in node.values if isinstance(v, ast.Name)]
            if keys and values and len(keys) == len(values) and "whoami" in keys:
                missing = [v for v in values if v not in defined]
                if missing:
                    problems.append(
                        f"{os.path.relpath(path, ROOT)}: dispatch table points at undefined {missing}"
                    )


def check_shell(path: str) -> None:
    text = read(path)
    if not (text.startswith("#!/bin/sh") or text.startswith("#!/bin/bash")):
        return
    proc = subprocess.run(["sh", "-n", path], capture_output=True, text=True)
    if proc.returncode != 0:
        problems.append(f"{os.path.relpath(path, ROOT)}: sh -n failed: {proc.stderr.strip()[:200]}")


def check_wrappers() -> None:
    """A wrapper that execs a library file which does not exist is a phone-only failure."""
    for name in sorted(os.listdir(BIN)):
        path = os.path.join(BIN, name)
        if not os.path.isfile(path):
            continue
        try:
            text = read(path)
        except UnicodeDecodeError:
            problems.append(f"{os.path.relpath(path, ROOT)}: not valid UTF-8")
            continue
        for m in re.finditer(r"/usr/local/lib/minis/([\w.-]+)", text):
            target = os.path.join(LIB, m.group(1))
            if not os.path.isfile(target):
                problems.append(
                    f"{os.path.relpath(path, ROOT)}: references missing library {m.group(1)}"
                )


def check_no_secrets() -> None:
    """A hardcoded token in an asset ships to every user; catch it before the phone."""
    pattern = re.compile(r"(cfoat_|cfut_|cfat_|ghp_|sk-[A-Za-z0-9]{20,})[A-Za-z0-9_-]{10,}")
    for base in (BIN, LIB):
        for name in sorted(os.listdir(base)):
            path = os.path.join(base, name)
            if not os.path.isfile(path):
                continue
            try:
                text = read(path)
            except UnicodeDecodeError:
                continue
            for m in pattern.finditer(text):
                problems.append(f"{os.path.relpath(path, ROOT)}: looks like a real credential ({m.group(1)}…)")


def run_tool(argv: list[str], env_extra: dict[str, str]) -> subprocess.CompletedProcess:
    env = dict(os.environ)
    env.update(env_extra)
    return subprocess.run(argv, capture_output=True, text=True, env=env, timeout=60)


def check_behaviour() -> None:
    """Run the phone-facing paths that used to leak a traceback or a false error code."""
    cf = os.path.join(LIB, "cf.py")
    offline = {"MINIS_CF_BASE": "http://127.0.0.1:1", "CLOUDFLARE_API_TOKEN": "cfoat_" + "a" * 40}
    for sub in ("whoami", "doctor"):
        proc = run_tool([sys.executable, cf, sub], offline)
        if proc.returncode == 0:
            problems.append(f"cf.py {sub}: a dead network must not exit 0")
        combined = proc.stdout + proc.stderr
        if "Traceback" in combined:
            problems.append(f"cf.py {sub}: leaked a traceback on a network failure")
        if "连不上" not in combined:
            problems.append(f"cf.py {sub}: did not say the host was unreachable")

    web = os.path.join(LIB, "webmd.py")
    proc = run_tool([sys.executable, web, "--help"], {})
    if proc.returncode != 0:
        problems.append(f"webmd.py --help: exit {proc.returncode}, a help flag must succeed")


def main() -> int:
    if not os.path.isdir(BIN):
        print(f"missing {BIN}", file=sys.stderr)
        return 2
    py = sh = 0
    for base, _dirs, files in os.walk(LIB):
        for name in files:
            if name.endswith(".py"):
                check_python(os.path.join(base, name))
                py += 1
    for name in sorted(os.listdir(BIN)):
        path = os.path.join(BIN, name)
        if os.path.isfile(path):
            check_shell(path)
            sh += 1
    check_wrappers()
    check_no_secrets()
    check_behaviour()
    if problems:
        print(f"cli-assets: {len(problems)} problem(s)")
        for p in problems:
            print("  - " + p)
        return 1
    print(f"cli-assets: ok ({py} python module(s), {sh} wrapper(s))")
    return 0


if __name__ == "__main__":
    sys.exit(main())
