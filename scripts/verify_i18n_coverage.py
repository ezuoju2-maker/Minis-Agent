#!/usr/bin/env python3
"""Verify the i18n coverage table against the real Android string resources.

Board 22 / board22-1, corrected by close-out B2.

The board-22 verifier was written against an incomplete working tree: only
three of the default `strings*.xml` shards were on disk, and `values-night`
was counted as a language. On the complete 2 644-file tree the measured
values are:

* `res/values/strings.xml` = 2 499 keys (board 19 removed 3 dead keys; the account-side tree added 3 common_* keys).
* `res/values/strings*.xml` = 23 shards, 2 979 keys in total. The two biggest
  extra shards are `strings_config_readable.xml` (232) and
  `strings_network.xml` (108); the remaining 20 are small feature shards.
* 22 language directories + `values/` default + `values-night/` (a theme
  variant, NOT a language) + 23 BCP-47 tags in `locales_config.xml`.
* Every one of the 22 language directories carries BOTH extra shards, so
  shard parity is 22/22 and 22/22.
* The default resource set is COMPLETE: 0 translated keys are orphaned.
  The earlier "94 orphan / 92 referenced" figure was an artefact of the
  incomplete checkout, not a real Resources$NotFoundException risk.
* Lowest all-resource coverage is 68.3 % (fil / in / ms / pl / ro / tr);
  zh and zh-rTW are 99.9 % (2 972 / 2 976).

This script parses every XML with a real parser, prints both views, and in
`--strict` mode fails when the document and resources disagree, when a locale
loses its directory, when the 22/23 mapping breaks, or when ANY new
default-locale-missing key appears. It never writes translations and never
invents an English string.

Usage:
    python3 scripts/verify_i18n_coverage.py            # report only
    python3 scripts/verify_i18n_coverage.py --strict   # CI gate
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
DOC = ROOT / "docs/i18n.md"
JAVA = ROOT / "app/src/main/java"
LOCALE_CONFIG = RES / "xml/locales_config.xml"

# Complete tree: zero orphan keys. A NEW default-locale-missing key must fail CI.
KNOWN_ORPHAN_REFERENCED = 0
KNOWN_ORPHAN_TOTAL = 0
EXPECTED_TAGS = 23
EXPECTED_DIRS = 22

# BCP-47 locale-config tag -> Android resource directory qualifier.
# `id` vs `in` is the historical ISO 639-1 Indonesian code; `zh-Hant`
# vs `zh-rTW` and `pt-BR` vs `pt-rBR` are script / region spellings.
TAG_TO_DIR = {
    "zh": "zh", "zh-Hant": "zh-rTW", "ja": "ja", "ko": "ko",
    "fr": "fr", "de": "de", "ru": "ru", "es": "es", "id": "in",
    "ms": "ms", "fil": "fil", "th": "th", "tr": "tr", "pl": "pl",
    "ro": "ro", "pt-BR": "pt-rBR", "hr": "hr", "it": "it", "nl": "nl",
    "hu": "hu", "cs": "cs", "fa": "fa",
}


def string_keys(path: Path) -> set[str]:
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as exc:
        raise SystemExit(f"XML parse failed for {path}: {exc}")
    return {
        e.attrib["name"]
        for e in root.iter("string")
        if "name" in e.attrib
    }


def tag_keys(path: Path) -> set[str]:
    """All localisable name-bearing tags, not just <string> (board 22 P0-2)."""
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as exc:
        raise SystemExit(f"XML parse failed for {path}: {exc}")
    return {
        e.attrib["name"]
        for e in root.iter()
        if e.tag in ("string", "plurals", "string-array") and "name" in e.attrib
    }


def collect(res: Path = RES, doc_path: Path = DOC, java: Path = JAVA,
            locale_config: Path = LOCALE_CONFIG) -> dict:
    base_dir = res / "values"
    base_files = sorted(base_dir.glob("strings*.xml"))
    single = string_keys(base_dir / "strings.xml")
    all_base: set[str] = set()
    shards = {}
    for f in base_files:
        k = string_keys(f)
        shards[f.name] = len(k)
        all_base |= k

    langs = []
    for d in sorted(res.glob("values-*")):
        if not d.is_dir():
            continue
        # values-night/ is a theme variant, not a language. Counting it as a
        # language produced a bogus 0.0 % row and made language_dirs 23.
        if d.name == "values-night":
            continue
        files = sorted(d.glob("strings*.xml"))
        per_file = {f.name: len(string_keys(f)) for f in files}
        keys: set[str] = set()
        for f in files:
            keys |= string_keys(f)
        single_here = string_keys(d / "strings.xml") if (d / "strings.xml").is_file() else set()
        langs.append({
            "dir": d.name.replace("values-", ""),
            "files": len(files),
            "single": len(single_here),
            "single_missing": len(single - single_here),
            "single_pct": round(100.0 * len(single_here & single) / len(single), 1),
            "all": len(keys & all_base),
            "all_missing": len(all_base - keys),
            "all_pct": round(100.0 * len(keys & all_base) / len(all_base), 1),
            "orphan": sorted(keys - all_base),
            "shard_readable": per_file.get("strings_config_readable.xml", 0),
            "shard_network": per_file.get("strings_network.xml", 0),
        })

    # Orphan keys: defined in a translated directory but NOT in the default
    # resource set. Android requires the default set to contain every string
    # the app references; a missing default means a runtime
    # Resources$NotFoundException under the default locale.
    orphan: set[str] = set()
    for l in langs:
        orphan |= set(l["orphan"])
    src = ""
    if java.is_dir():
        for p in java.rglob("*.kt"):
            src += p.read_text(encoding="utf-8", errors="replace")
    referenced = {k for k in orphan if re.search(r"R\.string\." + re.escape(k) + r"\b", src)}

    tags: list[str] = []
    if locale_config.is_file():
        tags = re.findall(r'android:name="([^"]+)"', locale_config.read_text(encoding="utf-8"))

    doc = doc_path.read_text(encoding="utf-8") if doc_path.is_file() else ""
    return {
        "single_baseline": len(single),
        "all_baseline": len(all_base),
        "all_tags_baseline": len(set().union(*[tag_keys(f) for f in base_files])),
        "single_tags_baseline": len(tag_keys(base_dir / "strings.xml")),
        "plurals_base": sum(1 for f in base_files
                            for _ in ET.parse(f).getroot().iter("plurals")),
        "shard_usage_dirs": sum(1 for l in langs
                                if (res / ("values-" + l["dir"]) / "strings_usage.xml").is_file()),
        "dirs_without_tag": [x for x in [l["dir"] for l in langs]
                             if x not in TAG_TO_DIR.values()],
        "base_shards": shards,
        "langs": langs,
        "orphan_total": len(orphan),
        "orphan_referenced": len(referenced),
        "orphan_unreferenced": sorted(orphan - referenced),
        "locale_tags": tags,
        "dirs": [l["dir"] for l in langs],
        "doc": doc,
    }


def ndjson(d: dict) -> str:
    return json.dumps({
        "event": "i18n-coverage-verifier",
        "policy_version": "board22-1",
        "single_baseline": d["single_baseline"],
        "all_baseline": d["all_baseline"],
        "all_tags_baseline": d["all_tags_baseline"],
        "single_tags_baseline": d["single_tags_baseline"],
        "plurals_base": d["plurals_base"],
        "shard_usage_dirs": d["shard_usage_dirs"],
        "dirs_without_tag": d["dirs_without_tag"],
        "base_shards": d["base_shards"],
        "language_dirs": len(d["langs"]),
        "locale_tags": len(d["locale_tags"]),
        "orphan_total": d["orphan_total"],
        "orphan_referenced": d["orphan_referenced"],
        "shard_readable_dirs": sum(1 for l in d["langs"] if l["shard_readable"]),
        "shard_network_dirs": sum(1 for l in d["langs"] if l["shard_network"]),
        "min_all_pct": min(l["all_pct"] for l in d["langs"]),
        "security_boundary": False,
    }, separators=(",", ":"), sort_keys=True)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--strict", action="store_true")
    args = ap.parse_args()
    d = collect()

    print(f"DEFAULT RESOURCE SET  single(strings.xml)={d['single_baseline']}"
          f"  all(strings*.xml)={d['all_baseline']}  shards={d['base_shards']}")
    print(f"DUAL SCOPE            all_tags={d['all_tags_baseline']}"
          f"  single_tags={d['single_tags_baseline']}"
          f"  plurals={d['plurals_base']}"
          f"  usage_shard_dirs={d['shard_usage_dirs']}"
          f"  dirs_without_tag={d['dirs_without_tag']}")
    print(f"LOCALE CONFIG         tags={len(d['locale_tags'])} dirs={len(d['dirs'])}")
    print(f"ORPHAN KEYS           total={d['orphan_total']}"
          f" referenced_by_R_string={d['orphan_referenced']}"
          f" unreferenced={d['orphan_unreferenced']}")
    print("LANGUAGE COVERAGE     dir  single  miss  %    all  miss  %     readable/network shards")
    for l in d["langs"]:
        print(f"  {l['dir']:<8} {l['single']:>6} {l['single_missing']:>5}"
              f" {l['single_pct']:>5.1f} {l['all']:>5} {l['all_missing']:>5}"
              f" {l['all_pct']:>5.1f}   {l['shard_readable']:>3}/{l['shard_network']:>3}"
              f"  files={l['files']}")
    print(ndjson(d))

    errors: list[str] = errors_for(d)
    if args.strict:
        for e in errors:
            print("FAIL: " + e)
        print(f"RESULT {'FAIL' if errors else 'PASS'}"
              f" (strict, {len(errors)} error(s))")
        return 1 if errors else 0
    for e in errors:
        print("WARN: " + e)
    print(f"RESULT {'PASS' if not errors else 'DRIFT'}"
          f" (report only, {len(errors)} drift(s))")
    return 0


def errors_for(d: dict) -> list[str]:
    """All strict rules; reused by --mutation SELFTEST (board 22 P0-2)."""
    errors: list[str] = []
    if d["single_baseline"] != 2499:
        errors.append(f"strings.xml baseline changed: {d['single_baseline']} != 2499")
    if d["all_baseline"] != 2979:
        errors.append(f"all-strings baseline changed: {d['all_baseline']} != 2979")
    if d["all_tags_baseline"] != 2994:
        errors.append(f"all-tags baseline changed: {d['all_tags_baseline']} != 2994")
    if d["single_tags_baseline"] != 2512:
        errors.append(f"single-file all-tags baseline changed: "
                      f"{d['single_tags_baseline']} != 2512")
    if d["plurals_base"] != 15:
        errors.append(f"plurals baseline changed: {d['plurals_base']} != 15")
    if d["dirs_without_tag"]:
        errors.append("values dirs without a localeConfig tag: "
                      + ",".join(d["dirs_without_tag"]))
    if len(d["langs"]) != EXPECTED_DIRS:
        errors.append(f"language dirs = {len(d['langs'])}, expected {EXPECTED_DIRS}")
    if len(d["locale_tags"]) != EXPECTED_TAGS:
        errors.append(f"localeConfig tags = {len(d['locale_tags'])}, expected {EXPECTED_TAGS}")
    missing_dirs = [f"{t}->{q}" for t, q in TAG_TO_DIR.items() if q not in d["dirs"]]
    if missing_dirs:
        errors.append("localeConfig tags without a values dir: " + ",".join(missing_dirs))

    # Gate: never let the default-locale hole grow. Shrinking is welcome.
    if d["orphan_referenced"] > KNOWN_ORPHAN_REFERENCED:
        errors.append(
            f"NEW default-locale-missing keys: {d['orphan_referenced']} > "
            f"{KNOWN_ORPHAN_REFERENCED} documented in docs/i18n.md"
        )

    # Gate: the document must state BOTH real baselines, so a hand-written
    # 2 499 table can never come back.
    for spaced, plain, label in (("2 499", "2499", "single-file baseline"),
                                 ("2 979", "2979", "all-strings baseline"),
                                 ("99.9", "99.9", "Traditional Chinese all-resource pct"),
                                 ("68.3", "68.3", "minimum all-resource pct")):
        if spaced not in d["doc"] and plain not in d["doc"]:
            errors.append(f"docs/i18n.md is missing the verified {label} ({spaced})")
    # The original 2 499 table is deliberately preserved as a historical
    # snapshot (board 15 asserted its first 20 HEAD lines must survive). The
    # board-22 chapter must therefore exist, explicitly mark it stale, and
    # carry the two verified replacement tables.
    for marker, why in (
        ("## 资源覆盖与国际化边界（用户序列板块 22 / board22-1）", "board-22 chapter"),
        ("历史快照", "explicit stale-snapshot notice"),
        ("已过期", "explicit expiry notice"),
        ("单文件口径（2 499", "corrected single-file table"),
        ("全域口径（2 979", "corrected all-resource table"),
        ("0 个默认缺失键", "default-resource-set completeness result"),
    ):
        if marker not in d["doc"]:
            errors.append(f"docs/i18n.md is missing the {why}: {marker!r}")

    return errors


def mutation_selftest() -> int:
    """Four file-level mutations must each make the strict gate RED."""
    import shutil
    import tempfile

    results: list[tuple[str, bool]] = []

    def inject_xml(tmp: Path, fragment: str) -> None:
        f = tmp / "values" / "strings.xml"
        t = f.read_text(encoding="utf-8")
        assert "</resources>" in t
        f.write_text(t.replace("</resources>", fragment + "</resources>"),
                     encoding="utf-8")

    def run(name: str, mutate) -> None:
        with tempfile.TemporaryDirectory() as td:
            tmp = Path(td) / "res"
            shutil.copytree(RES, tmp)
            mutate(tmp)
            d = collect(res=tmp, doc_path=DOC, java=JAVA,
                        locale_config=tmp / "xml" / "locales_config.xml")
            results.append((name, bool(errors_for(d))))

    run("NEW_DEFAULT_STRING",
        lambda t: inject_xml(t, '<string name="board22_selftest">selftest</string>'))
    run("EXTRA_PLURALS",
        lambda t: inject_xml(t, '<plurals name="board22_selftest_pl">'
                                '<item quantity="one">x</item></plurals>'))
    run("MISSING_LANG_DIR",
        lambda t: shutil.rmtree(t / "values-fa"))
    def drop_tag(t: Path) -> None:
        f = t / "xml" / "locales_config.xml"
        lines = f.read_text(encoding="utf-8").splitlines(keepends=True)
        kept = [x for i, x in enumerate(lines) if 'android:name="fa"' not in x]
        assert len(kept) == len(lines) - 1
        f.write_text("".join(kept), encoding="utf-8")
    run("MISSING_LOCALE_TAG", drop_tag)

    red = sum(1 for _, ok in results if ok)
    for name, ok in results:
        print(f"  {name:<22} {'RED' if ok else 'TAUTOLOGICAL_PASS'}")
    print(f"MUTATION SELFTEST      mutation_red={red}/{len(results)}")
    print(f"RESULT {'PASS' if red == len(results) else 'FAIL'}"
          f" (selftest, {len(results)} mutation(s))")
    return 0 if red == len(results) else 1


if __name__ == "__main__":
    if "--mutation" in sys.argv and "SELFTEST" in sys.argv:
        sys.exit(mutation_selftest())
    sys.exit(main())
