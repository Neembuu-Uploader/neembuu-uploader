#!/usr/bin/env python3
"""Check the plugin files made by nu-small-modules-generator before they are published.

Usage: verify_plugins.py <uploaders src dir> <output dir> <expected base URL>

The generator logs errors and carries on, so a plugin that fails to compile or
to package would silently disappear from the published list. This script fails
the build instead, if:
- index.json or update.zip is missing, or has the wrong base URL;
- the published plugins are not exactly the @SmallModule classes in the source
  (minus those marked ignore = true);
- a plugin zip is missing, does not match its MD5 hash, or lacks its
  SmallModule.json or one of its exported classes.
"""
import hashlib
import json
import re
import sys
import zipfile
from pathlib import Path

ANNOTATION = re.compile(r"@SmallModule\s*\((.*?)\)\s*public\s+class", re.S)
NAME = re.compile(r'\bname\s*=\s*"([^"]+)"')
IGNORED = re.compile(r"\bignore\s*=\s*true\b")


def expected_plugins(src):
    names = set()
    for path in Path(src).rglob("*.java"):
        match = ANNOTATION.search(path.read_text(encoding="utf-8", errors="replace"))
        if not match or IGNORED.search(match.group(1)):
            continue
        name = NAME.search(match.group(1))
        if not name:
            sys.exit(f"{path}: @SmallModule without a name")
        names.add(name.group(1))
    return names


def main(src, out, base_url):
    out = Path(out)
    errors = []

    index = json.loads((out / "index.json").read_text(encoding="utf-8"))
    with zipfile.ZipFile(out / "update.zip") as update:
        if json.loads(update.read("index.json")) != index:
            errors.append("update.zip does not contain the same index.json")
        if b"<version>" not in update.read("version.xml"):
            errors.append("update.zip has no version in version.xml")
    if index.get("basepath") != base_url:
        errors.append(f"basepath is {index.get('basepath')!r}, expected {base_url!r}")
    if index.get("hashalgorithm") != "MD5":
        errors.append(f"unexpected hash algorithm {index.get('hashalgorithm')!r}")

    published = {}
    for module in index["smallmodules"]:
        published[module["name"]] = module
        zip_path = out / module["relpth"]
        if not zip_path.is_file():
            errors.append(f"{module['name']}: {module['relpth']} is missing")
            continue
        digest = hashlib.md5(zip_path.read_bytes()).hexdigest()
        if digest.lower() != module["hash"].lower():
            errors.append(f"{module['name']}: MD5 {digest} does not match the index ({module['hash']})")
        with zipfile.ZipFile(zip_path) as plugin:
            entries = set(plugin.namelist())
            if "SmallModule.json" not in entries:
                errors.append(f"{module['name']}: no SmallModule.json")
                continue
            metadata = json.loads(plugin.read("SmallModule.json"))
            for export in metadata["exports"]:
                class_file = export["implementation"].replace(".", "/") + ".class"
                if class_file not in entries:
                    errors.append(f"{module['name']}: {class_file} is not in the zip")

    expected = expected_plugins(src)
    for name in sorted(expected - published.keys()):
        errors.append(f"{name}: in the source but not published")
    for name in sorted(published.keys() - expected):
        errors.append(f"{name}: published but not in the source")

    if errors:
        print("\n".join(errors))
        sys.exit(f"{len(errors)} problem(s) with the generated plugins")
    print(f"OK: {len(published)} plugins, all hashes match")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
