"""Print the release version (X.Y.Z) from the app's version file.

The app keeps its version as one decimal number in
modules/nu-app-base/src/neembuu/uploader/version and shows it the same way:
the first digit after the point is the minor version and the rest is the
patch, so 3.6 is 3.6.0 and 3.51 is 3.5.1.

With --tag, also check that the release tag is vX.Y.Z for that version, so a
release can't ship an app that shows another version number.

Prints "version=X.Y.Z" for $GITHUB_OUTPUT.
"""
import argparse
import re
import sys
from pathlib import Path

VERSION_FILE = Path("modules/nu-app-base/src/neembuu/uploader/version")


def release_version(text):
    match = re.fullmatch(r"\s*(\d+)\.(\d)(\d*)\s*", text)
    if not match:
        raise ValueError(f"unexpected version {text.strip()!r} in {VERSION_FILE}")
    major, minor, patch = match.groups()
    patch = patch.rstrip("0") or "0"
    return f"{int(major)}.{minor}.{int(patch)}"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--tag", help="the release tag, e.g. v3.6.0")
    args = parser.parse_args()
    version = release_version(VERSION_FILE.read_text())
    if args.tag and args.tag != f"v{version}":
        sys.exit(f"::error::The release tag is {args.tag}, but {VERSION_FILE} says "
                 f"{VERSION_FILE.read_text().strip()} (v{version}). Update one of them.")
    print(f"version={version}")


if __name__ == "__main__":
    main()
