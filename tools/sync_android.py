#!/usr/bin/env python3
"""Preview or apply the Android-only delta between two local robotou revisions."""

import argparse
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / "tools/upstream-revision"
FILES = {
    "README.md", ".gitignore", "settings.gradle", "gradle.properties", "gradlew",
    "gradlew.bat", "gradle/wrapper/gradle-wrapper.properties",
    "gradle/wrapper/gradle-wrapper.jar", "package.json", "package-lock.json",
    "prepare-native.py", "prepare-servers.py", "native/build.gradle", "app/build.gradle",
}
SOURCE = re.compile(
    r"(?:(?:native|app)/src/(?:main|test|androidTest)/[\w.+/-]+\."
    r"(?:java|kt|xml|js|css|html|png|txt|md)|tests/[\w.-]+\.test\.mjs)"
)


def git(repo, *args, data=None):
    return subprocess.run(["git", "-C", str(repo), *args], input=data,
                          stdout=subprocess.PIPE, check=True).stdout


def extract(source, ref, apply):
    old = BASE.read_text().strip()
    if not re.fullmatch("[0-9a-f]{40}", old):
        raise SystemExit("Invalid tools/upstream-revision")
    new = git(source, "rev-parse", "--verify", "--end-of-options", ref + "^{commit}").decode().strip()
    git(source, "merge-base", "--is-ancestor", old, new)
    trees = (old + ":android", new + ":android")
    for tree in trees:
        if git(source, "cat-file", "-t", tree).strip() != b"tree":
            raise SystemExit("Expected an android/ subtree")
    print(f"robotou/android  {old} -> {new}", flush=True)
    options = ("diff", "--no-renames", "--no-ext-diff", "--no-textconv", "--no-color")
    changes = git(source, *options, "--raw", "-z", *trees, "--").split(b"\0")
    for header, name in zip(changes[::2], changes[1::2]):
        path = name.decode()
        modes = header[1:].split()[:2]
        if not all(mode in (b"000000", b"100644", b"100755") for mode in modes):
            raise SystemExit(f"Unsupported file type: {path}")
        if path not in FILES and not SOURCE.fullmatch(path):
            raise SystemExit(f"Review new source path before including it: {path}")
    patch = git(source, *options, "--binary", "--src-prefix=a/", "--dst-prefix=b/", *trees, "--")
    if not patch:
        print("No Android changes.")
        return
    print(git(source, *options, "--stat", *trees, "--").decode(), flush=True)
    if apply and git(ROOT, "status", "--porcelain", "--untracked-files=all"):
        raise SystemExit("Commit or set aside local changes before applying.")
    git(ROOT, "apply", "--check", "-", data=patch)
    if apply:
        git(ROOT, "apply", "-", data=patch)
        BASE.write_text(new + "\n")
        print("Review git diff and git status, then test before committing.")
    else:
        print("Preview only. Use --apply to update the working tree.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("ref", help="Local robotou tag or commit containing android/")
    parser.add_argument("--source", type=Path, default=ROOT.parent / "robotou")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    try:
        extract(args.source, args.ref, args.apply)
    except subprocess.CalledProcessError as error:
        raise SystemExit("Git check failed. Check the upstream history and local conflicts.") from error
