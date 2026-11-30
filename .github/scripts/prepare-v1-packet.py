"""Assemble an internal acceptance packet from one successful GitHub Actions run."""

import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import xml.etree.ElementTree as ET


ROOT = Path("build/v1-acceptance-packet")
EVIDENCE = ROOT / "evidence"
REQUIRED = (
    "erthi-amanah-debug", "test-results", "android-15-evidence",
    "installed-upgrade-api-26", "installed-upgrade-api-35",
    "android-restore-fault-lab", "debug-dependency-evidence", "lint-results",
)


def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def provenance(path):
    return dict(line.split("=", 1) for line in path.read_text().splitlines() if "=" in line)


def main():
    for name in REQUIRED:
        artifact = EVIDENCE / name
        if not artifact.is_dir() or not any(path.is_file() for path in artifact.rglob("*")):
            raise ValueError(f"Missing required artifact {name}")

    commit = os.environ["GITHUB_SHA"]
    tree = subprocess.check_output(["git", "rev-parse", "HEAD^{tree}"], text=True).strip()
    app = EVIDENCE / "erthi-amanah-debug"
    apk = app / "app-debug.apk"
    sha = digest(apk)
    signed = provenance(app / "app-debug.provenance.txt")
    assert (signed["commit"], signed["apk_sha256"]) == (commit, sha)
    assert (app / "SHA256SUMS").read_text().split()[0] == sha
    assert "APK Signature Scheme v2): true" in (app / "app-debug.signature.txt").read_text()
    for api in ("26", "35"):
        upgrade = provenance(EVIDENCE / f"installed-upgrade-api-{api}" / "provenance.txt")
        assert (upgrade["candidate_commit"], upgrade["candidate_sha256"]) == (commit, sha)
        assert upgrade["certificate_sha256"] == signed["certificate_sha256"]

    lab = EVIDENCE / "android-restore-fault-lab"
    assert (lab / "provenance.txt").read_text().splitlines()[:2] == [commit, tree]
    results = (lab / "summary.txt").read_text()
    assert results.count("RECOVERY_OK ") == 12
    assert "DESTINATION_OK ENOSPC " in results
    assert "GROUP_FAILED" not in (lab / "groups.txt").read_text()

    android = EVIDENCE / "android-15-evidence"
    suites = [ET.parse(path).getroot() for path in android.rglob("TEST-*.xml")]
    android_count = sum(int(suite.attrib["tests"]) for suite in suites)
    assert android_count and all(
        int(suite.attrib.get(key, "0")) == 0 for suite in suites for key in ("failures", "errors")
    )
    captures = {path.name: digest(path) for path in android.rglob("*.png") if "after" in path.parts}
    assert len(captures) == 15 and len(set(captures.values())) == len(captures)
    assert captures["01-onboarding-ar.png"] != captures["02-create-pin-ar.png"]

    jvm = (EVIDENCE / "test-results" / "testDebugUnitTest" / "index.html").read_text()
    counter = r'<div class="counter">(\d+)</div>\s*<p>{}</p>'
    jvm_count = int(re.search(counter.format("tests"), jvm)[1])
    assert jvm_count and re.search(counter.format("failures"), jvm)[1] == "0"

    shutil.copytree("docs", ROOT / "docs")
    for name in ("README.md", "TESTING.md", "SECURITY.md", "PRIVACY.md", "RELEASE.md", "LICENSE", "ARCHITECTURE.md"):
        shutil.copy2(name, ROOT / name)
    manifest = {
        "commit": commit,
        "tree": tree,
        "github_actions_run": os.environ["GITHUB_RUN_ID"],
        "apk": str(apk.relative_to(ROOT)),
        "apk_sha256": sha,
        "debug_certificate_sha256": signed["certificate_sha256"],
        "jvm_tests": jvm_count,
        "android_tests": android_count,
        "screenshots": captures,
        "scope": "Internal engineering acceptance with synthetic data on emulators",
        "external_acceptance": "Pending in docs/V1_RELEASE_SCOPE.md",
    }
    (ROOT / "candidate.json").write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n")
    (ROOT / "OPEN-FIRST.txt").write_text(
        "Wasiyyati 1.0 internal engineering acceptance packet\n"
        "Start with candidate.json and docs/V1_ACCEPTANCE_REPORT.md.\n"
        "Run sha256sum --check SHA256SUMS from this directory to verify the packet files.\n"
        "The authorized internal APK and signature report are under evidence/erthi-amanah-debug.\n"
        "Synthetic emulator evidence and the pending physical-device checklist have separate scopes.\n"
    )
    files = sorted(path for path in ROOT.rglob("*") if path.is_file())
    (ROOT / "SHA256SUMS").write_text("".join(
        f"{digest(path)}  {path.relative_to(ROOT)}\n" for path in files
    ))


if __name__ == "__main__":
    main()
