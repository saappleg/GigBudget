#!/usr/bin/env python3
"""Print the changelog row for a version as a GitHub release body.

    python3 tools/release_notes.py 11.50 > dist/release-notes.md

The row is the only place the release's contents are written down, so using it here means the
release notes and CHANGELOG.md cannot disagree.
"""
import pathlib
import sys


def main() -> int:
    if len(sys.argv) != 2:
        print("usage: release_notes.py VERSION", file=sys.stderr)
        return 2
    version = sys.argv[1]
    for line in pathlib.Path("CHANGELOG.md").read_text().splitlines():
        if line.startswith(f"| {version} |"):
            cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
            print(f"## Gig Budget {cells[0]} (build {cells[1]})\n")
            print(cells[2])
            return 0
    print(f"no changelog row for {version}", file=sys.stderr)
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
