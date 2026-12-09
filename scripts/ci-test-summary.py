#!/usr/bin/env python3
"""Turn JUnit XML from a Gradle test run into one line for the CI job summary."""
import glob
import os
import sys
import xml.etree.ElementTree as ET


def main() -> int:
    pattern = sys.argv[1] if len(sys.argv) > 1 else "app/build/test-results/testDebugUnitTest/*.xml"
    total = failed = skipped = 0
    broken = []
    for path in glob.glob(pattern):
        root = ET.parse(path).getroot()
        total += int(root.get("tests", 0))
        failed += int(root.get("failures", 0)) + int(root.get("errors", 0))
        skipped += int(root.get("skipped", 0))
        for case in root.iter("testcase"):
            for bad in list(case.findall("failure")) + list(case.findall("error")):
                broken.append("%s.%s: %s" % (case.get("classname"), case.get("name"),
                                             (bad.get("message") or "").splitlines()[0][:200]))
    line = "unit tests: %d run, %d failed, %d skipped" % (total, failed, skipped)
    print(line)
    for b in broken[:50]:
        print("  FAIL " + b)
        # Surface as a GitHub annotation so the check-runs API exposes the
        # exact failing class/method even where job logs are not fetchable.
        print("::error::" + b.replace("|", " "))
    if len(broken) > 50:
        print("::error::... and %d more failing tests" % (len(broken) - 50))
    # GitHub caps per-step annotations; emit the COMPLETE list in one
    # line so no failing test is hidden behind that cap.
    if broken:
        print("::error::ALL_FAILING_TESTS=" + " || ".join(
            b.replace("\n", " ").replace("|", "/")[:160] for b in broken))
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as out:
            out.write("### " + line + "\n")
            for b in broken[:20]:
                out.write("- `" + b + "`\n")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
