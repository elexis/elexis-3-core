#!/usr/bin/env python3
"""Prune timestamped SNAPSHOT builds in a static Maven repository.

For every <artifactId>/<version>-SNAPSHOT/ directory this script keeps the
newest N timestamped snapshot builds (default: the latest build plus the
5 previous ones) and deletes the files of all older builds. The corresponding
maven-metadata.xml is rewritten so that it only references the retained
builds, otherwise consumers would try to download deleted files.

Release versions, non-timestamped files and artifact-level metadata are left
untouched. Used by .github/workflows/deploy-maven-repo.yaml before the rsync
to download.elexis.info.

Usage:
    python3 prune-maven-repo.py <repo-root> [--keep-newest N] [--dry-run]
"""

import argparse
import os
import re
import sys
import xml.etree.ElementTree as ET
from datetime import datetime, timezone

BUILD_RE = re.compile(r"-(?P<ts>\d{8}\.\d{6})-(?P<bn>\d+)(?=-|\.)")
VALUE_RE = re.compile(r"^(?P<base>.+)-(?P<ts>\d{8}\.\d{6})-(?P<bn>\d+)$")


def localname(tag):
    """Strip an optional XML namespace from a tag."""
    return tag.rsplit("}", 1)[-1]


def build_key_of_value(value):
    m = VALUE_RE.match(value or "")
    if not m:
        return None
    return m.group("ts"), int(m.group("bn"))


def build_key_of_filename(filename):
    m = BUILD_RE.search(filename)
    if not m:
        return None
    return m.group("ts"), int(m.group("bn"))


def prune_snapshot_dir(meta_path, keep_newest, dry_run):
    """Prune one <version>-SNAPSHOT directory. Returns (deleted_files, deleted_bytes)."""
    directory = os.path.dirname(meta_path)
    tree = ET.parse(meta_path)
    root = tree.getroot()

    def find(parent, name):
        for child in parent:
            if localname(child.tag) == name:
                return child
        return None

    versioning = find(root, "versioning")
    snapshot_versions = find(versioning, "snapshotVersions") if versioning is not None else None
    if snapshot_versions is None:
        print("skip %s: no snapshotVersions in metadata" % directory)
        return 0, 0

    entries = []  # (element, build_key)
    for sv in list(snapshot_versions):
        if localname(sv.tag) != "snapshotVersion":
            continue
        value = find(sv, "value")
        key = build_key_of_value(value.text if value is not None else None)
        if key is None:
            print("skip unparseable snapshotVersion value in %s: %r"
                  % (directory, value.text if value is not None else None))
            continue
        entries.append((sv, key))

    if not entries:
        print("skip %s: no timestamped snapshot versions" % directory)
        return 0, 0

    builds = sorted({key for _, key in entries}, reverse=True)
    kept = set(builds[:keep_newest])
    dropped = set(builds[keep_newest:])
    if not dropped:
        return 0, 0

    deleted_files, deleted_bytes = 0, 0
    for filename in sorted(os.listdir(directory)):
        if filename == "maven-metadata.xml":
            continue
        key = build_key_of_filename(filename)
        if key is not None and key in dropped:
            path = os.path.join(directory, filename)
            size = os.path.getsize(path)
            print("%s %s" % ("would delete" if dry_run else "delete", path))
            if not dry_run:
                os.remove(path)
            deleted_files += 1
            deleted_bytes += size

    if not dry_run:
        for sv, key in entries:
            if key in dropped:
                snapshot_versions.remove(sv)
        newest = builds[0]
        snapshot = find(versioning, "snapshot")
        if snapshot is not None:
            ts_el, bn_el = find(snapshot, "timestamp"), find(snapshot, "buildNumber")
            if ts_el is not None:
                ts_el.text = newest[0]
            if bn_el is not None:
                bn_el.text = str(newest[1])
        last_updated = find(versioning, "lastUpdated")
        if last_updated is not None:
            last_updated.text = datetime.now(timezone.utc).strftime("%Y%m%d%H%M%S")
        tree.write(meta_path, encoding="UTF-8", xml_declaration=True)
        print("rewrote %s (kept %d of %d builds)" % (meta_path, len(kept), len(builds)))

    return deleted_files, deleted_bytes


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("repo", help="root of the static maven repository")
    parser.add_argument("--keep-newest", type=int, default=6,
                        help="number of newest timestamped builds to keep per "
                             "SNAPSHOT version (default 6 = latest + 5 previous)")
    parser.add_argument("--dry-run", action="store_true", help="only print what would be deleted")
    args = parser.parse_args()

    if not os.path.isdir(args.repo):
        sys.exit("not a directory: %s" % args.repo)

    total_files, total_bytes = 0, 0
    for dirpath, _dirnames, filenames in os.walk(args.repo):
        if "maven-metadata.xml" in filenames and dirpath.endswith("-SNAPSHOT"):
            files, bytes_ = prune_snapshot_dir(os.path.join(dirpath, "maven-metadata.xml"),
                                               args.keep_newest, args.dry_run)
            total_files += files
            total_bytes += bytes_

    print("%s: %d file(s), %.1f KiB" % ("would prune" if args.dry_run else "pruned",
                                        total_files, total_bytes / 1024.0))


if __name__ == "__main__":
    main()
