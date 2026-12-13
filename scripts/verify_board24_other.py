#!/usr/bin/env python3
"""Board 24 (final board) full-rewalk surface verifier.

The step-one research required a fail-closed gate with a mutation
self-test, not a tautological "all files exist" report. `--strict` is the
CI gate; `--mutation SELFTEST` injects four file-level regressions into a
temporary copy of the tree and requires all four to turn strict RED, plus
one no-op comment injection that must stay PASS as a control.

Usage:
    python3 scripts/verify_board24_other.py            # report only
    python3 scripts/verify_board24_other.py --strict   # CI gate
    python3 scripts/verify_board24_other.py --mutation SELFTEST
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
BOARD24 = MAIN / "com/openminis/app/board24/contract"
SECURITY = MAIN / "com/openminis/app/security/contract/SecuritySurfaceContract.kt"
VM = MAIN / "com/openminis/app/ui/chat/ChatViewModel.kt"
ACCEPTANCE = ROOT / "evals/board24-other-acceptance.md"
RESEARCH = ROOT / "docs/research/board24-other-2026-12-full-recheck.md"
POLICY_VERSION = "board24-2"
SHIPPED_VERSION = "board24-1"
EXPECTED_OBJECTS = 17
EXPECTED_LOOP_LINES = 17
BANNED = ("UpdateChecker", "UpdatePolicy", "RELEASE_REPO",
          "PackageInstaller.Session", "updates.channel")

OBJECTS = [
    "Board24SurfaceContract.kt", "Board24Scorecard.kt",
    "Board24TruthSnapshot.kt", "Board24DocsTruth.kt",
    "Board24CapabilityProbe.kt", "Board24AuditBridge.kt",
    "SpeechCapabilityNegotiator.kt", "DataAssetRetentionPolicy.kt",
    "OffloadDegradePolicy.kt", "DebugSurfaceGate.kt",
    "TrustOriginPolicy.kt", "UrlMarkerPolicy.kt",
    "CleanupCandidateLedger.kt", "ReplayVerifier.kt",
    "CacheGovernanceGate.kt", "OutputCodec.kt",
    "ResourceBudgetLedger.kt",
]

LOOP_CALLS = [
    "com.openminis.app.board24.contract.Board24SurfaceContract.line()",
    "com.openminis.app.board24.contract.Board24Scorecard.line()",
    "com.openminis.app.board24.contract.Board24TruthSnapshot.line()",
    "com.openminis.app.board24.contract.Board24DocsTruth.line()",
    "com.openminis.app.board24.contract.Board24CapabilityProbe.line()",
    "com.openminis.app.board24.contract.Board24AuditBridge.line()",
    "com.openminis.app.board24.contract.SpeechCapabilityNegotiator.line()",
    "com.openminis.app.board24.contract.DataAssetRetentionPolicy.line()",
    "com.openminis.app.board24.contract.OffloadDegradePolicy.line()",
    "com.openminis.app.board24.contract.DebugSurfaceGate.line()",
    "com.openminis.app.board24.contract.TrustOriginPolicy.line()",
    "com.openminis.app.board24.contract.UrlMarkerPolicy.line()",
    "com.openminis.app.board24.contract.CleanupCandidateLedger.line()",
    "com.openminis.app.board24.contract.ReplayVerifier.line()",
    "com.openminis.app.board24.contract.CacheGovernanceGate.line()",
    "com.openminis.app.board24.contract.OutputCodec.line()",
    "com.openminis.app.board24.contract.ResourceBudgetLedger.line()",
]


def collect(main: Path = MAIN, vm: Path = VM,
            security: Path = SECURITY,
            acceptance: Path = ACCEPTANCE,
            research: Path = RESEARCH) -> dict:
    board = main / "com/openminis/app/board24/contract"
    return {
        "objects": sorted(p.name for p in board.glob("*.kt")) if board.is_dir() else [],
        "object_src": {p.name: p.read_text(encoding="utf-8")
                       for p in board.glob("*.kt")} if board.is_dir() else {},
        "vm": vm.read_text(encoding="utf-8") if vm.is_file() else "",
        "security": security.read_text(encoding="utf-8") if security.is_file() else "",
        "acceptance": acceptance.read_text(encoding="utf-8") if acceptance.is_file() else "",
        "research": research.read_text(encoding="utf-8") if research.is_file() else "",
    }


def checks_for(d: dict) -> list[tuple[str, bool]]:
    objs, src = d["objects"], d["object_src"]
    vm, security = d["vm"], d["security"]
    anchor = vm.find("// Board 24 (final board):")
    boundary = vm.find("val fallbackProviders = buildFallbackProviders", anchor)
    board23 = vm.find("// Board 23: the share surface now has an ingress verdict")
    share_bridge = vm.find(
        "com.openminis.app.share.contract.ShareAuditBridge.line()")
    calls_ok = (anchor > 0 and boundary > anchor and
                all(vm.find(c) > anchor and vm.find(c) < boundary
                    for c in LOOP_CALLS))
    frozen = ('POLICY_VERSION = "board24-1"' in security and
              "const val BOARD_COUNT = 24" in security and
              "const val PROVIDED_COUNT = 25" in security)
    banned_clean = all(b not in s for s in src.values() for b in BANNED)
    return [
        ("board24 objects present", len(objs) == len(OBJECTS)),
        ("all 17 objects versioned board24-2",
         all('POLICY_VERSION = "board24-2"' in src.get(o, "")
             for o in OBJECTS)),
        ("no Android imports in new objects",
         all("import android." not in src.get(o, "") and
             "import androidx." not in src.get(o, "") for o in OBJECTS)),
        ("loop emits all 17 board24 evidence lines", calls_ok),
        ("board 24 loop segment precedes fallbackProviders",
         anchor > 0 and boundary > anchor),
        ("board 23 segment and bridge still present",
         board23 > 0 and share_bridge > 0 and share_bridge < anchor),
        ("shipped security contract frozen", frozen),
        ("no banned updater identifier in new objects", banned_clean),
        ("acceptance document exists", bool(d["acceptance"])),
        ("research document exists", bool(d["research"])),
    ]


def errors_for(d: dict) -> list[str]:
    return [n for n, ok in checks_for(d) if not ok]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--strict", action="store_true")
    args = ap.parse_args()
    d = collect()
    checks = checks_for(d)
    print(f"BOARD24 OTHER VERIFIER  policy={POLICY_VERSION}")
    print(f"board24 objects        : {len(d['objects'])} (expected {len(OBJECTS)})")
    print(f"loop evidence calls    : {sum(1 for c in LOOP_CALLS if c in d['vm'])}"
          f" (expected {EXPECTED_LOOP_LINES})")
    print("---")
    for name, ok in checks:
        print(f"  [{'PASS' if ok else 'FAIL'}] {name}")
    payload = {
        "event": "board24-other-verifier",
        "policy_version": POLICY_VERSION,
        "objects": len(d["objects"]),
        "loop_calls": sum(1 for c in LOOP_CALLS if c in d["vm"]),
        "shipped_version": SHIPPED_VERSION,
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
    results: list[tuple[str, bool]] = []
    control = ("", False)

    def run(name: str, mutate, expect_red: bool = True) -> None:
        nonlocal control
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            main = root / "app/src/main/java"
            board = main / "com/openminis/app/board24/contract"
            shutil.copytree(BOARD24, board)
            secdir = main / "com/openminis/app/security/contract"
            secdir.mkdir(parents=True, exist_ok=True)
            shutil.copy2(SECURITY, secdir / "SecuritySurfaceContract.kt")
            uidir = main / "com/openminis/app/ui/chat"
            uidir.mkdir(parents=True, exist_ok=True)
            shutil.copy2(VM, uidir / "ChatViewModel.kt")
            evals = root / "evals"; evals.mkdir(parents=True, exist_ok=True)
            if ACCEPTANCE.is_file():
                shutil.copy2(ACCEPTANCE, evals / "board24-other-acceptance.md")
            research = root / "docs/research"
            research.mkdir(parents=True, exist_ok=True)
            if RESEARCH.is_file():
                shutil.copy2(RESEARCH, research / "board24-other-2026-12-full-recheck.md")
            mutate(board, secdir, uidir, evals)
            red = bool(errors_for(collect(
                main=main, vm=uidir / "ChatViewModel.kt",
                security=secdir / "SecuritySurfaceContract.kt",
                acceptance=evals / "board24-other-acceptance.md",
                research=research / "board24-other-2026-12-full-recheck.md")))
            if expect_red:
                results.append((name, red))
            else:
                control = (name, not red)

    def missing_object(board: Path, sec: Path, ui: Path, ev: Path) -> None:
        (board / "ReplayVerifier.kt").unlink()

    def frozen_contract_tampered(board: Path, sec: Path, ui: Path, ev: Path) -> None:
        p = sec / "SecuritySurfaceContract.kt"
        p.write_text(p.read_text(encoding="utf-8").replace(
            'POLICY_VERSION = "board24-1"', 'POLICY_VERSION = "board24-9"'),
            encoding="utf-8")

    def loop_line_removed(board: Path, sec: Path, ui: Path, ev: Path) -> None:
        p = ui / "ChatViewModel.kt"
        line = "                AppLogger.info(TAG, " \
               "com.openminis.app.board24.contract.ReplayVerifier.line())\n"
        t = p.read_text(encoding="utf-8")
        assert line in t, "loop injection target missing"
        p.write_text(t.replace(line, "", 1), encoding="utf-8")

    def acceptance_removed(board: Path, sec: Path, ui: Path, ev: Path) -> None:
        (ev / "board24-other-acceptance.md").unlink()

    def comment_only_control(board: Path, sec: Path, ui: Path, ev: Path) -> None:
        p = board / "Board24Scorecard.kt"
        p.write_text(p.read_text(encoding="utf-8") +
                     "\n// board24 control: comment only, no semantic change\n",
                     encoding="utf-8")

    run("MISSING_DECISION_OBJECT", missing_object)
    run("FROZEN_CONTRACT_TAMPERED", frozen_contract_tampered)
    run("LOOP_EVIDENCE_LINE_REMOVED", loop_line_removed)
    run("ACCEPTANCE_DOC_REMOVED", acceptance_removed)
    run("COMMENT_ONLY_CONTROL", comment_only_control, expect_red=False)

    red = sum(1 for _, ok in results if ok)
    for name, ok in results:
        print(f"  {name:<34} {'RED' if ok else 'TAUTOLOGICAL_PASS'}")
    print(f"  {control[0]:<34} {'CONTROL_PASS' if control[1] else 'CONTROL_RED'}")
    print(f"MUTATION SELFTEST      mutation_red={red}/{len(results)}"
          f"  comment_control_pass={str(control[1]).lower()}")
    print(f"RESULT {'PASS' if red == len(results) and control[1] else 'FAIL'}"
          f" (selftest, {len(results)} mutation(s) + 1 control)")
    return 0 if red == len(results) and control[1] else 1


if __name__ == "__main__":
    if "--mutation" in sys.argv and "SELFTEST" in sys.argv:
        sys.exit(mutation_selftest())
    sys.exit(main())
