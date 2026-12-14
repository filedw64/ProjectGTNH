#!/usr/bin/env python3
"""Strip fenced code blocks from a markdown file, leaving a one-line citation note in their place.

Usage: python tools/strip_doc_code.py <file.md> [--dry]

Why this exists: docs/align-pattern/REF-*.md were written while reading third-party mod sources.
The behavioural tables are facts (a method's name and line number is a citation); verbatim code is
someone else's expression. For GPL-3.0 sources the repo keeps the citations and drops the quoted
code, so nothing copyleft-licensed is reproduced here.

Blocks are replaced, not deleted, so the surrounding prose keeps making sense and every claim
still points at its file:line source.
"""

import io
import re
import sys

NOTE = "> （此处原有一段转载的源码片段，已移除：来源项目为 copyleft 许可，本仓库只保留 `文件:行号` 引用。）"


def strip(text: str) -> str:
    out = []
    fence = None
    skipped = 0
    for line in text.splitlines():
        stripped = line.strip()
        if fence is None and stripped.startswith("```"):
            fence = stripped[:3]
            out.append(NOTE)
            skipped += 1
            continue
        if fence is not None:
            if stripped.startswith(fence):
                fence = None
            continue
        out.append(line)
    return "\n".join(out) + "\n", skipped


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    path = sys.argv[1]
    dry = "--dry" in sys.argv[2:]
    with io.open(path, "r", encoding="utf-8") as handle:
        original = handle.read()
    result, blocks = strip(original)
    print("%s: %d code block(s) stripped" % (path, blocks))
    if dry or blocks == 0:
        return 0
    with io.open(path, "w", encoding="utf-8", newline="\n") as handle:
        handle.write(result)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
