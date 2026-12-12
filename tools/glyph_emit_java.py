#!/usr/bin/env python3
"""Bake real font glyphs into Java bitmask constants (no runtime font, no texture).

For each codepoint: rasterize the real outline, normalise into a square cell, threshold
to a bitmap, and emit a Java `long[]` table the renderer can blit with drawRect.

Usage:
    python tools/glyph_emit_java.py <grid> <font>:<hex>[,<hex>...] [<font>:<hex>,...]
"""

import sys

sys.path.insert(0, __file__.rsplit("/", 1)[0].rsplit("\\", 1)[0])
from glyph_ascii import Font  # noqa: E402


def bitmap(font, cp, grid):
    gid = font.glyph_for(cp)
    if gid == 0:
        return None
    cs = font.contours(gid)
    if not cs:
        return None
    xs = [p[0] for c in cs for p in c]
    ys = [p[1] for c in cs for p in c]
    minx, maxx, miny, maxy = min(xs), max(xs), min(ys), max(ys)
    w = maxx - minx or 1.0
    h = maxy - miny or 1.0
    scale = (grid - 2) / max(w, h)
    ox = (grid - w * scale) / 2.0
    oy = (grid - h * scale) / 2.0

    rows = []
    coverage = 0
    for gy in range(grid):
        bits = 0
        for gx in range(grid):
            hits = 0
            for sy in (0.25, 0.75):
                y = (grid - 1 - gy) + sy
                y = (y - oy) / scale + miny
                xs_hit = []
                for c in cs:
                    m = len(c)
                    for i in range(m):
                        x1, y1 = c[i]
                        x2, y2 = c[(i + 1) % m]
                        if (y1 <= y < y2) or (y2 <= y < y1):
                            t = (y - y1) / (y2 - y1)
                            xs_hit.append((x1 + t * (x2 - x1), 1 if y2 > y1 else -1))
                xs_hit.sort()
                wind = 0
                for i in range(len(xs_hit) - 1):
                    wind += xs_hit[i][1]
                    if wind != 0 and (gx + 0.5 - ox) / scale + minx >= xs_hit[i][0] and \
                       (gx + 0.5 - ox) / scale + minx < xs_hit[i + 1][0]:
                        hits += 1
                        break
            if hits >= 1:
                bits |= 1 << gx
                coverage += 1
        rows.append(bits)
    return rows, coverage


def main(argv):
    grid = int(argv[1])
    groups = []
    for spec in argv[2:]:
        path, cps = spec.rsplit(":", 1)
        groups.append((path, [int(c, 16) for c in cps.split(",")]))

    fonts = {}
    out = []
    names = []
    for path, cps in groups:
        if path not in fonts:
            fonts[path] = Font(path)
        for cp in cps:
            res = bitmap(fonts[path], cp, grid)
            if res is None:
                out.append(None)
                names.append("U+%04X (MISSING)" % cp)
            else:
                out.append(res[0])
                names.append("U+%04X" % cp)

    print("    /** %dx%d 点阵，每行一个低位在左的位掩码。由 tools/glyph_emit_java.py 从真实字体轮廓生成。 */" % (grid, grid))
    print("    private static final int PE_SYMBOL_GRID = %d;" % grid)
    print("    private static final int[][] PE_SYMBOLS = {")
    for i, rows in enumerate(out):
        tag = names[i]
        if rows is None:
            print("        null, // %s" % tag)
            continue
        cells = ", ".join("0x%0*X" % ((grid + 3) // 4, r) for r in rows)
        print("        { %s }, // %s" % (cells, tag))
    print("    };")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
