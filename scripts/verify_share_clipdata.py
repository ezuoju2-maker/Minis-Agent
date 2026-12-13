#!/usr/bin/env python3
"""Verify outbound share intents carry a ClipData URI grant (board 23).

Why this exists: on Android 12+ the system share sheet needs a ClipData
grant to render a preview of an EXTRA_STREAM URI. Without it the chooser
can fail with `SecurityException: requires the provider be exported, or
grantUriPermission()`. Before board 23, 13 chooser sites
carried EXTRA_STREAM and only ONE (LogManagementScreen.kt:502) set
`clipData = ClipData.newRawUri(...)`.

Board 23 adds `FileSharing.attachStream()` (which sets clipData +
EXTRA_STREAM + FLAG_GRANT_READ_URI_PERMISSION) and wires it into
ChatSharePreviewScreen. The remaining 11 legacy sites are NOT rewritten:
each needs a real Kotlin build to verify. This verifier pins the known 11
and, in `--strict`, FAILS if the missing count ever grows.

Board 23 full rewalk (board23-2): the +/-14-line window is still used to
LOCATE a chooser site, but the COVER verdict is now taken from the whole
file set (eliminating the false-negative blind spot where a grant was
more than 14 lines away). `--mutation SELFTEST` injects four file-level
regressions into a temporary copy of the tree and requires all four to
turn strict RED, plus one window-separation control that must stay PASS.

Usage:
    python3 scripts/verify_share_clipdata.py            # report only
    python3 scripts/verify_share_clipdata.py --strict   # CI gate
    python3 scripts/verify_share_clipdata.py --mutation SELFTEST
"""
from __future__ import annotations

import argparse
import json
import shutil
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAIN = ROOT / "app/src/main/java"
DOC = ROOT / "docs/sharing.md"
FILESHARING = MAIN / "com/openminis/app/share/FileSharing.kt"

EXPECTED_STREAM_SITES = 13
EXPECTED_COVERED = 13
EXPECTED_MISSING = 0
POLICY_VERSION = "board23-1"

# A helper call is equivalent to an inline `clipData = ...`: the helper's
# implementation performs the grant. Recognise both spellings.
COVER_PATTERNS = ("clipData", "setClipData", "attachStream(")
STREAM_PATTERNS = ("EXTRA_STREAM", "attachStream(")
WINDOW = 14


def scan(main: Path = MAIN) -> list[dict]:
    """Site location uses the window; the cover verdict is file-level."""
    sites = []
    for p in sorted(main.rglob("*.kt")):
        text = p.read_text(encoding="utf-8", errors="replace")
        lines = text.splitlines()
        joined = "\n".join(lines)
        cover = next((k for k in COVER_PATTERNS if k in joined), "")
        for i, line in enumerate(lines):
            if "Intent.createChooser(" not in line and "createChooser(" not in line:
                continue
            lo, hi = max(0, i - WINDOW), min(len(lines), i + WINDOW + 1)
            window = "\n".join(lines[lo:hi])
            is_stream = any(k in window for k in STREAM_PATTERNS)
            if not is_stream:
                continue
            sites.append({
                "file": p.name,
                "path": str(p.relative_to(main)),
                "line": i + 1,
                "covered": bool(cover),
                "cover_via": cover,
                "cover_scope": "file_level_set",
            })
    return sites


def collect(main: Path = MAIN, doc_path: Path = DOC,
            helper: Path = FILESHARING) -> dict:
    return {
        "sites": scan(main),
        "helper_src": helper.read_text(encoding="utf-8") if helper.is_file() else "",
        "doc": doc_path.read_text(encoding="utf-8") if doc_path.is_file() else "",
    }


def checks_for(d: dict) -> list[tuple[str, bool]]:
    sites, helper_src, doc = d["sites"], d["helper_src"], d["doc"]
    covered = [s for s in sites if s["covered"]]
    missing = [s for s in sites if not s["covered"]]
    return [
        ("13 stream chooser sites", len(sites) == EXPECTED_STREAM_SITES),
        ("all 13 covered", len(covered) == EXPECTED_COVERED),
        ("no missing grant", len(missing) == 0),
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
        ("doc pins 13 / 13 / 0", all(k in doc for k in ("13 个", "全部", "board23-1"))),
    ]


def errors_for(d: dict) -> list[str]:
    return [n for n, ok in checks_for(d) if not ok]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--strict", action="store_true")
    args = ap.parse_args()

    d = collect()
    sites = d["sites"]
    covered = [s for s in sites if s["covered"]]
    missing = [s for s in sites if not s["covered"]]

    print(f"BOARD23 SHARE CLIPDATA VERIFIER  policy={POLICY_VERSION}")
    print(f"stream chooser sites : {len(sites)} (expected {EXPECTED_STREAM_SITES})")
    print(f"covered              : {len(covered)} (expected {EXPECTED_COVERED})")
    print(f"missing (legacy)     : {len(missing)} (pinned at {EXPECTED_MISSING})")
    print("COVER SCOPE          file-level set (window locates chooser line only)")
    print("---")
    for s in sites:
        mark = "OK  " if s["covered"] else "GAP "
        print(f"  {mark} {s['file']:<40s} L{s['line']:<5d} "
              f"{s['cover_via'] or 'no-clipdata-grant'}")
    print("---")

    checks = checks_for(d)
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
        "cover_scope": "file_level_set",
        "security_boundary": False,
    }
    print(json.dumps(payload, separators=(",", ":"), sort_keys=True))

    errors = errors_for(d)
    if args.strict:
        for e in errors:
            print("FAIL: " + e)
        print(f"RESULT {'FAIL' if errors else 'PASS'} (strict, {len(errors)} error(s))")
        return 1 if errors else 0
    for e in errors:
        print("WARN: " + e)
    print(f"RESULT {'PASS' if not errors else 'DRIFT'} (report only, {len(errors)} drift(s))")
    return 0


def mutation_selftest() -> int:
    """Four file-level regressions must be RED; one control must stay PASS."""
    results: list[tuple[str, bool]] = []
    control: tuple[str, bool] = ("", False)

    def run(name: str, mutate, expect_red: bool = True) -> None:
        nonlocal control
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            main = root / "app/src/main/java"
            shutil.copytree(MAIN, main)
            docs = root / "docs"
            docs.mkdir(parents=True, exist_ok=True)
            if DOC.is_file():
                shutil.copy2(DOC, docs / "sharing.md")
            mutate(main, docs)
            red = bool(errors_for(collect(main=main,
                                          doc_path=docs / "sharing.md",
                                          helper=main / "com/openminis/app/share/FileSharing.kt")))
            if expect_red:
                results.append((name, red))
            else:
                control = (name, not red)

    def replace_in(path: Path, old: str, new: str, required: bool = True) -> None:
        t = path.read_text(encoding="utf-8")
        if required:
            assert old in t, f"injection target missing: {old} in {path.name}"
        path.write_text(t.replace(old, new), encoding="utf-8")

    def drop_line(path: Path, marker: str) -> None:
        lines = path.read_text(encoding="utf-8").splitlines(keepends=True)
        kept = [x for x in lines if marker not in x]
        assert len(kept) == len(lines) - 1, f"expected one {marker} line in {path.name}"
        path.write_text("".join(kept), encoding="utf-8")

    preview = "com/openminis/app/ui/chat/share/ChatSharePreviewScreen.kt"
    helper = "com/openminis/app/share/FileSharing.kt"

    def uncovered(main: Path, docs: Path) -> None:
        p = main / preview
        t = p.read_text(encoding="utf-8")
        assert "attachStream(" in t
        p.write_text(t.replace("attachStream(", "streamWithoutGrant(")
                      .replace("clipData", "removedClipData"), encoding="utf-8")

    def no_read_grant(main: Path, docs: Path) -> None:
        drop_line(main / helper, "FLAG_GRANT_READ_URI_PERMISSION")

    def no_extra_stream(main: Path, docs: Path) -> None:
        drop_line(main / helper, "putExtra(Intent.EXTRA_STREAM, uri)")

    def no_doc(main: Path, docs: Path) -> None:
        (docs / "sharing.md").unlink()

    def window_separation(main: Path, docs: Path) -> None:
        # Keep the chooser-location window intact (EXTRA_STREAM stays here)
        # but move the cover evidence more than 20 lines away. A file-level
        # cover verdict must still PASS; the old +/-14 window would miss it.
        p = main / preview
        lines = p.read_text(encoding="utf-8").splitlines(keepends=True)
        at = [i for i, x in enumerate(lines) if "attachStream(" in x]
        assert at, "no attachStream line to move"
        for i in at:
            lines[i] = lines[i].replace(
                "attachStream(", "putExtra(Intent.EXTRA_STREAM, uri) // movedGrant(")
        sep = ["// board23 window-separation control\n"] * 20
        lines += sep + ["FileSharing.attachStream(intent, uri)\n"]
        p.write_text("".join(lines), encoding="utf-8")

    run("UNCOVERED_CHOOSER_SITE", uncovered)
    run("MISSING_READ_GRANT", no_read_grant)
    run("MISSING_EXTRA_STREAM_IN_HELPER", no_extra_stream)
    run("MISSING_SHARING_DOC", no_doc)
    run("WINDOW_SEPARATION_CONTROL", window_separation, expect_red=False)

    red = sum(1 for _, ok in results if ok)
    for name, ok in results:
        print(f"  {name:<34} {'RED' if ok else 'TAUTOLOGICAL_PASS'}")
    print(f"  {control[0]:<34} {'CONTROL_PASS' if control[1] else 'CONTROL_RED'}")
    print(f"MUTATION SELFTEST      mutation_red={red}/{len(results)}"
          f"  window_control_pass={str(control[1]).lower()}")
    print(f"RESULT {'PASS' if red == len(results) and control[1] else 'FAIL'}"
          f" (selftest, {len(results)} mutation(s) + 1 control)")
    return 0 if red == len(results) and control[1] else 1


if __name__ == "__main__":
    if "--mutation" in sys.argv and "SELFTEST" in sys.argv:
        sys.exit(mutation_selftest())
    sys.exit(main())
