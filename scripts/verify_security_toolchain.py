#!/usr/bin/env python3
"""Verify the board-24 network-security toolchain is really wired (board24-1).

Why this exists: the PRoot sandbox catalogue already declared two `offsec`
groups (12 apt packages + 3 pip libraries) and the standard bootstrap
EXCLUDED them on purpose, but no board had ever registered a single security
tool as an agent-callable name. Board 24 adds a 48-tool / 16-domain inventory,
18 first-class tool definitions, a real offline pure-JVM engine, an
authorisation gateway and the four registration/dispatch edits. This verifier
fails --strict if any of those pieces drift, if an offensive tool loses its
authorisation gate, or if a tool claims a backend it does not have.

Usage:
    python3 scripts/verify_security_toolchain.py            # report only
    python3 scripts/verify_security_toolchain.py --strict   # CI gate
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAIN = ROOT / "app/src/main/java/com/openminis/app"
CATALOG = MAIN / "security/tools/SecurityToolCatalog.kt"
ENGINE = MAIN / "security/tools/SecurityToolEngine.kt"
GATEWAY = MAIN / "security/tools/SecurityToolGateway.kt"
DEFS = MAIN / "security/tools/SecurityToolDefinitions.kt"
CONTRACT = MAIN / "security/contract/SecuritySurfaceContract.kt"
TOOLCATALOG = MAIN / "tools/ToolCatalog.kt"
AGENTTOOLS = MAIN / "tools/AgentTools.kt"
POLICY = MAIN / "tools/ToolCallPolicy.kt"
VM = MAIN / "ui/chat/ChatViewModel.kt"
SANDBOX_BIN = ROOT / "app/src/main/assets/default_mount/usr/local/bin/minis-sandbox"
DOC = ROOT / "docs/security-toolchain.md"
WORKFLOW = ROOT / ".github/workflows/android.yml"

EXPECT = {
    "tools": 48, "domains": 16, "on_device": 25, "sandbox": 15,
    "external": 8, "authorized_only": 13, "agent_tools": 18,
    "catalog_rows_before": 39, "catalog_rows_after": 57,
    "categories_before": 14, "categories_after": 15,
    "capabilities": 33, "provided": 25, "partial": 2, "absent": 6,
    "gates": 55, "offsec_apt": 12, "offsec_pip": 3,
    "deny_reasons": 6, "ioc_families": 10, "secret_families": 5,
}
POLICY_VERSION = "board24-1"


def read(p: Path) -> str:
    return p.read_text(encoding="utf-8", errors="replace") if p.is_file() else ""


def catalog_rows(s: str) -> list[dict]:
    out = []
    for m in re.finditer(r'Tool\("([^"]+)",\s*Domain\.(\w+),\s*Backend\.(\w+),\s*Tier\.(\w+),\s*(true|false),\s*(true|false)',
                         s):
        out.append(dict(name=m.group(1), domain=m.group(2), backend=m.group(3),
                        tier=m.group(4), authorized=m.group(5) == "true",
                        offline=m.group(6) == "true"))
    return out


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--strict", action="store_true")
    args = ap.parse_args()

    cat, eng, gw, defs = (read(p) for p in (CATALOG, ENGINE, GATEWAY, DEFS))
    contract, tc, at, pol, vm = (read(p) for p in (CONTRACT, TOOLCATALOG, AGENTTOOLS, POLICY, VM))
    sb, doc, wf = read(SANDBOX_BIN), read(DOC), read(WORKFLOW)

    rows = catalog_rows(cat)
    domains = sorted({r["domain"] for r in rows})
    backends = {b: sum(1 for r in rows if r["backend"] == b)
                for b in ("ON_DEVICE", "SANDBOX", "EXTERNAL")}
    authz = [r for r in rows if r["authorized"]]
    agent_names = re.findall(r'"(sec_[a-z_]+|sec_catalog|sec_offensive_run)"', cat)
    # The AGENT_TOOLS literal is the authoritative list.
    literal = re.search(r'val AGENT_TOOLS: List<String> = listOf\((.*?)\n    \)', cat, re.S)
    published = re.findall(r'"(sec_[a-z_]+)"', literal.group(1)) if literal else []
    catalog_entries = re.findall(r'Entry\("([^"]+)",\s*Category\.(\w+),\s*Risk\.(\w+),\s*(true|false)',
                                 tc)
    sec_entries = [n for n, c, _, _ in catalog_entries if c == "SECURITY"]
    names_block = re.search(r'val NAMES: List<String> = listOf\((.*?)\n    \)', defs, re.S)
    definitions = re.findall(r'"(sec_[a-z_]+)"', names_block.group(1)) if names_block else []
    cat_enum = re.search(r'enum class Category \{(.*?)\}', tc, re.S)
    categories = re.findall(r'\b([A-Z]+)\b', cat_enum.group(1)) if cat_enum else []

    print(f"BOARD24 SECURITY TOOLCHAIN VERIFIER  policy={POLICY_VERSION}")
    print(f"inventory tools : {len(rows)} (expected {EXPECT['tools']})")
    print(f"domains         : {len(domains)} (expected {EXPECT['domains']})")
    print(f"  {', '.join(domains)}")
    print(f"backends        : ON_DEVICE={backends['ON_DEVICE']} "
          f"SANDBOX={backends['SANDBOX']} EXTERNAL={backends['EXTERNAL']}")
    print(f"authorized_only : {len(authz)} (expected {EXPECT['authorized_only']})")
    print(f"published names : {len(published)} (expected {EXPECT['agent_tools']})")
    print(f"ToolCatalog SECURITY rows : {len(sec_entries)}")
    print(f"ToolCatalog total rows    : {len(catalog_entries)}")
    print("---")

    checks = [
        ("48 inventory tools", len(rows) == EXPECT["tools"]),
        ("16 domains covered", len(domains) == EXPECT["domains"]),
        ("25 ON_DEVICE", backends["ON_DEVICE"] == EXPECT["on_device"]),
        ("15 SANDBOX", backends["SANDBOX"] == EXPECT["sandbox"]),
        ("8 EXTERNAL", backends["EXTERNAL"] == EXPECT["external"]),
        ("13 authorizedOnly", len(authz) == EXPECT["authorized_only"]),
        ("all 13 authorizedOnly are REFUSE or SANDBOX/EXTERNAL",
         all(r["tier"] == "REFUSE" and r["backend"] in ("SANDBOX", "EXTERNAL")
             for r in authz)),
        ("no ON_DEVICE tool is authorizedOnly",
         not any(r["authorized"] and r["backend"] == "ON_DEVICE" for r in rows)),
        ("every ON_DEVICE tool is offline and AUTO",
         all(r["offline"] and r["tier"] == "AUTO"
             for r in rows if r["backend"] == "ON_DEVICE")),
        ("every EXTERNAL tool is non-offline",
         all(not r["offline"] for r in rows if r["backend"] == "EXTERNAL")),
        ("18 published agent names", len(published) == EXPECT["agent_tools"]),
        ("published names unique", len(set(published)) == len(published)),
        ("18 ToolCatalog SECURITY rows", len(sec_entries) == EXPECT["agent_tools"]),
        ("registered == published",
         set(sec_entries) == set(published)),
        ("ToolCatalog grows 39 -> 57",
         len(catalog_entries) == EXPECT["catalog_rows_after"]),
        ("SECURITY category declared", "SECURITY," in tc),
        ("15 ToolCatalog categories", len(categories) == EXPECT["categories_after"]),
        ("18 AgentToolDefinitions", len(definitions) == EXPECT["agent_tools"]),
        ("definitions == published", set(definitions) == set(published)),
        ("AgentTools publishes all()", "SecurityToolDefinitions.all()" in at),
        ("ToolCallPolicy has securityAudit", "fun securityAudit()" in pol),
        ("ToolCallPolicy names runtime gate", "runtime-authorisation-gate" in pol),
        ("ChatViewModel dispatches security names",
         "SecurityToolCatalog.AGENT_TOOLS" in vm and "SecurityToolGateway" in vm),
        ("ChatViewModel emits the contract line",
         "SecuritySurfaceContract.line(" in vm),
        ("Gateway fail-closed token gate",
         "DENIED_MISSING_AUTHORIZATION" in gw and "DENIED_BAD_AUTHORIZATION" in gw),
        ("Gateway fail-closed allowlist gate",
         "DENIED_TARGET_NOT_ALLOWED" in gw and "target !in allowlist" in gw),
        ("Gateway fail-closed scope gate", "DENIED_MISSING_SCOPE" in gw),
        ("Gateway EXTERNAL returns NEEDS_BACKEND", "NEEDS_BACKEND" in gw),
        ("Gateway 6 deny reasons named", "const val DENY_REASONS = 6" in gw),
        ("Gateway never logs token/target/payload",
         all(x in gw for x in ("token_logged", "target_logged",
                               "payload_logged")) and
         gw.count(":false") >= 4),
        ("Engine 10 IOC families", "const val IOC_FAMILIES = 10" in eng),
        ("Engine 5 secret families", "const val SECRET_FAMILIES = 5" in eng),
        ("Engine real CVSS v3.1 formula",
         "8.22" in eng and "6.42" in eng and "7.52" in eng),
        ("Engine pure JVM (no android/org.json imports)",
         "import android." not in eng and "import org.json" not in eng),
        ("offsec apt group unchanged", "apt|offsec|" in sb and
         all(x in sb for x in ("nmap", "sqlmap", "nikto", "hydra", "john",
                               "hashcat", "gobuster", "ffuf", "whatweb",
                               "proxychains4", "netcat-openbsd", "dnsutils"))),
        ("offsec pip group unchanged", "pip|offsec-py|" in sb and
         all(x in sb for x in ("impacket", "mitmproxy", "pycryptodome"))),
        ("standard bootstrap STILL excludes offsec",
         "grep -v '^offsec'" in sb),
        ("install command pinned in catalog",
         "minis-sandbox install offsec offsec-py" in cat),
        ("contract 33 = 25/2/6",
         all(x in contract for x in ("const val PROVIDED_COUNT = 25",
                                     "const val PARTIAL_COUNT = 2",
                                     "const val ABSENT_COUNT = 6"))),
        ("contract declares 55th gate",
         '"security_toolchain_ci_gate"' in contract),
        ("contract version", 'POLICY_VERSION = "board24-1"' in contract),
        ("docs/security-toolchain.md exists", bool(doc)),
        ("doc pins 48/16/25/15/8/13", all(x in doc for x in
         ("48", "16", "25", "15", "8", "13", "board24-1"))),
        ("workflow runs the new gate",
         "verify_security_toolchain.py --strict" in wf),
        ("workflow keeps board 22 + 23 gates",
         "verify_i18n_coverage.py --strict" in wf and
         "verify_share_clipdata.py --strict" in wf),
        ("workflow uploads the artifact", "security-toolchain.txt" in wf),
    ]
    for name, ok in checks:
        print(f"  [{'PASS' if ok else 'FAIL'}] {name}")
    print("---")
    for r in rows:
        flag = "AUTH" if r["authorized"] else "    "
        print(f"  {flag} {r['name']:<22s} {r['domain']:<14s} {r['backend']:<10s} {r['tier']}")
    print("---")

    payload = {
        "event": "security-toolchain-verifier",
        "policy_version": POLICY_VERSION,
        "tools": len(rows), "domains": len(domains),
        "on_device": backends["ON_DEVICE"], "sandbox": backends["SANDBOX"],
        "external": backends["EXTERNAL"], "authorized_only": len(authz),
        "agent_tools": len(published), "toolcatalog_rows": len(catalog_entries),
        "toolcatalog_security_rows": len(sec_entries),
        "definitions": len(definitions),
        "security_boundary": False,
    }
    print(json.dumps(payload, separators=(",", ":"), sort_keys=True))

    errors = [n for n, ok in checks if not ok]
    if args.strict:
        for e in errors: print("FAIL: " + e)
        print(f"RESULT {'FAIL' if errors else 'PASS'} (strict, {len(errors)} error(s))")
        return 1 if errors else 0
    for e in errors: print("WARN: " + e)
    print(f"RESULT {'PASS' if not errors else 'DRIFT'} (report only, {len(errors)} drift(s))")
    return 0


if __name__ == "__main__":
    sys.exit(main())
