#!/usr/bin/env python3
"""Verify outbound share intents carry a ClipData URI grant (board 23).

Why this exists: on Android 12+ the system share sheet needs a ClipData
grant to render a preview of an EXTRA_STREAM URI. Without it the chooser
can fail with `SecurityException: requires the provider be exported, or
grantUriPermission()` [citation:11]. Before board 23, 13 chooser sites
carried EXTRA_STREAM and only ONE (LogManagementScreen.kt:502) set
`clipData = ClipData.newRawUri(...)`.

Board 23 adds `FileSharing.attachStream()` (which sets clipData +
EXTRA_STREAM + FLAG_GRANT_READ_URI_PERMISSION) and wires it into
ChatSharePreviewScreen. The remaining 11 legacy sites are NOT rewritten:
each needs a real Kotlin build to verify. This verifier pins the known 11
and, in `--strict`, FAILS if the missing count ever grows.

Usage:
    python3 scripts/verify_share_clipdata.py            # report only
    python3 scripts/verify_share_clipdata.py --strict   # CI gate
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAIN = ROOT / "app/src/main/java"
DOC = ROOT / "docs/sharing.md"
FILESHARING = MAIN / "com/openminis/app/share/FileSharing.kt"

EXPECTED_STREAM_SITES = 13
EXPECTED_COVERED = 2          # 1 pre-existing + 1 wired by board 23
EXPECTED_MISSING = 11         # known legacy sites, pinned
POLICY_VERSION = "board23-1"

# A helper call is equivalent to an inline `clipData = ...`: the helper's
# implementation performs the grant. Recognise both spellings.
COVER_PATTERNS = ("clipData", "setClipData", "attachStream(")
STREAM_PATTERNS = ("EXTRA_STREAM", "attachStream(")
WINDOW = 14


def scan() -> list[dict]:
    sites = []
    for p in sorted(MAIN.rglob("*.kt")):
        text = p.read_text(encoding="utf-8", errors="replace")
        lines = text.splitlines()
        for i, line in enumerate(lines):
            if "Intent.createChooser(" not in line and "createChooser(" not in line:
                continue
            lo, hi = max(0, i - WINDOW), min(len(lines), i + WINDOW + 1)
            window = "\n".join(lines[lo:hi])
            is_stream = any(k in window for k in STREAM_PATTERNS)
            if not is_stream:
                continue
            cover = next((k for k in COVER_PATTERNS if k in window), "")
            sites.append({
                "file": p.name,
                "path": str(p.relative_to(ROOT)),
                "line": i + 1,
                "covered": bool(cover),
                "cover_via": cover,
            })
    return sites


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--strict", action="store_true")
    args = ap.parse_args()

    sites = scan()
    covered = [s for s in sites if s["covered"]]
    missing = [s for s in sites if not s["covered"]]
    helper_src = FILESHARING.read_text(encoding="utf-8") if FILESHARING.is_file() else ""
    doc = DOC.read_text(encoding="utf-8") if DOC.is_file() else ""

    print(f"BOARD23 SHARE CLIPDATA VERIFIER  policy={POLICY_VERSION}")
    print(f"stream chooser sites : {len(sites)} (expected {EXPECTED_STREAM_SITES})")
    print(f"covered              : {len(covered)} (expected {EXPECTED_COVERED})")
    print(f"missing (legacy)     : {len(missing)} (pinned at {EXPECTED_MISSING})")
    print("---")
    for s in sites:
        mark = "OK  " if s["covered"] else "GAP "
        print(f"  {mark} {s['file']:<40s} L{s['line']:<5d} "
              f"{s['cover_via'] or 'no-clipdata-grant'}")
    print("---")

    checks = [
        ("13 stream chooser sites", len(sites) == EXPECTED_STREAM_SITES),
        ("at least 2 covered", len(covered) >= EXPECTED_COVERED),
        ("no NEW missing site", len(missing) <= EXPECTED_MISSING),
        ("ChatSharePreviewScreen wired", any(
            s["file"] == "ChatSharePreviewScreen.kt" and s["covered"] for s in sites)),
        ("LogManagementScreen still covered", any(
            s["file"] == "LogManagementScreen.kt" and s["covered"] for s in sites)),
        ("attachStream sets clipData", "intent.clipData = ClipData.newRawUri" in helper_src),
        ("attachStream sets EXTRA_STREAM", 'putExtra(Intent.EXTRA_STREAM, uri)' in helper_src),
        ("attachStream grants READ only",
         "FLAG_GRANT_READ_URI_PERMISSION" in helper_src
         and "FLAG_GRANT_WRITE_URI_PERMISSION" not in helper_src),
        ("docs/sharing.md exists", bool(doc)),
        ("doc pins 13 / 2 / 11", all(k in doc for k in ("13", "11 处", "board23-1"))),
    ]
    for name, ok in checks:
        print(f"  [{'PASS' if ok else 'FAIL'}] {name}")
    payload = {
        "event": "share-clipdata-verifier",
        "policy_version": POLICY_VERSION,
        "stream_sites": len(sites),
        "covered": len(covered),
        "missing": len(missing),
        "known_missing_pinned": EXPECTED_MISSING,
        "files_scanned": len(list(MAIN.rglob("*.kt"))),
        "security_boundary": False,
    }
    print(json.dumps(payload, separators=(",", ":"), sort_keys=True))

    errors = [n for n, ok in checks if not ok]
    if args.strict:
        for e in errors:
            print("FAIL: " + e)
        print(f"RESULT {'FAIL' if errors else 'PASS'} (strict, {len(errors)} error(s))")
        return 1 if errors else 0
    for e in errors:
        print("WARN: " + e)
    print(f"RESULT {'PASS' if not errors else 'DRIFT'} (report only, {len(errors)} drift(s))")
    return 0


if __name__ == "__main__":
    sys.exit(main())
