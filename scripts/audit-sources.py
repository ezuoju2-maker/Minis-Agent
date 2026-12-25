#!/usr/bin/env python3
"""Static audit of the Kotlin/Java sources.

Mechanical, deterministic, no network: it walks every source file and reports the
defect classes that have actually bitten this project (or would). It is a *report*,
not a gate for everything — `--strict` fails only on the classes that must stay at
zero, so the CI job is stable while the report keeps the rest visible.
"""
from __future__ import annotations

import argparse
import re
import sys
from dataclasses import dataclass
from pathlib import Path

ROOT = Path("app/src/main/java")

@dataclass(frozen=True)
class Rule:
    key: str
    title: str
    pattern: re.Pattern[str]
    strict: bool
    hint: str

RULES: tuple[Rule, ...] = (
    Rule(
        "zip-slip",
        "zip entry written without containment check",
        re.compile(r"File\((?:skillDir|destDir|targetDir|root)\s*,\s*(?:entry\.name|relativePath)\)"),
        True,
        "resolve against a canonical root and reject absolute/.. entries before writing",
    ),
    Rule(
        "empty-catch",
        "swallowed exception with no log",
        re.compile(r"catch\s*\((?:_|e|t)\s*:\s*(?:Exception|Throwable)\)\s*\{\s*\}"),
        False,
        "log at least once; silent death is how the offload bug survived five restarts",
    ),
    Rule(
        "blocking-main",
        "runBlocking outside a worker/test context",
        re.compile(r"^\s*(?:fun|val|var)\s.*runBlocking\s*\{"),
        False,
        "prefer suspend; if unavoidable, prove the caller is not the main thread",
    ),
    Rule(
        "raw-start",
        "ProcessBuilder.start() bypassing SpawnSignalMask",
        re.compile(r"ProcessBuilder\([^\n]*\)\.start\(\)"),
        True,
        "use SpawnSignalMask.start(pb) so the child keeps the signal mask",
    ),
    Rule(
        "clock-elapsed",
        "elapsed time measured with wall clock",
        re.compile(r"(?:elapsed|duration|took|spent)\w*\s*=\s*[^\n]*System\.currentTimeMillis\(\)\s*-"),
        False,
        "use System.nanoTime()/elapsedRealtime: the wall clock can jump",
    ),
    Rule(
        "locale-format",
        "String.format of a decimal without an explicit Locale",
        re.compile(r"String\.format\(\s*\"%\.\d+f\""),
        False,
        "pass Locale.US when the value is machine-facing",
    ),
    Rule(
        "swallowed-cursor",
        "cursor closed without try/finally",
        re.compile(r"val cursor = .*\.query\(|val cursor = .*rawQuery\("),
        False,
        "use `cursor.use {}` so a throw cannot leak the cursor",
    ),
    Rule(
        "unbounded-read",
        "whole-file read with no size cap",
        re.compile(r"\b(?:readText|readBytes)\(\)"),
        False,
        "cap the read; a 200 MB log or attachment must not become an OOM",
    ),
    Rule(
        "todo",
        "unfinished marker in shipped source",
        re.compile(r"\b(?:TODO|FIXME|XXX)\("),
        False,
        "either implement it or record it in docs/roadmap.md",
    ),
    Rule(
        "printstack",
        "stack trace printed instead of logged",
        re.compile(r"\.printStackTrace\(\)"),
        True,
        "use AppLogger/Log so it reaches the crash report",
    ),
)

SKIP_DIRS = {"build", "generated"}


def sources() -> list[Path]:
    out: list[Path] = []
    for p in ROOT.rglob("*.kt"):
        if not any(part in SKIP_DIRS for part in p.parts):
            out.append(p)
    for p in ROOT.rglob("*.java"):
        if not any(part in SKIP_DIRS for part in p.parts):
            out.append(p)
    return sorted(out)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--strict", action="store_true", help="exit 1 when a strict rule matches")
    ap.add_argument("--max-report", type=int, default=25)
    args = ap.parse_args()

    files = sources()
    hits: dict[str, list[tuple[Path, int, str]]] = {r.key: [] for r in RULES}
    for f in files:
        try:
            lines = f.read_text(encoding="utf-8", errors="replace").splitlines()
        except OSError:
            continue
        for i, line in enumerate(lines, 1):
            stripped = line.strip()
            if stripped.startswith("//") or stripped.startswith("*"):
                continue
            for rule in RULES:
                if rule.pattern.search(line):
                    hits[rule.key].append((f, i, stripped[:120]))

    total = sum(len(v) for v in hits.values())
    print(f"scanned {len(files)} source files, {total} finding(s)\n")
    failed = False
    for rule in RULES:
        found = hits[rule.key]
        mark = "FAIL" if (rule.strict and found) else "report"
        print(f"[{mark}] {rule.key}: {len(found)} — {rule.title}")
        if found:
            print(f"        hint: {rule.hint}")
            for f, i, text in found[: args.max_report]:
                print(f"        {f.relative_to(ROOT.parent.parent.parent)}:{i}: {text}")
            if len(found) > args.max_report:
                print(f"        … {len(found) - args.max_report} more")
        if rule.strict and found:
            failed = True
    print()
    print("strict rules failing:", ", ".join(r.key for r in RULES if r.strict and hits[r.key]) or "none")
    return 1 if (args.strict and failed) else 0


if __name__ == "__main__":
    sys.exit(main())
