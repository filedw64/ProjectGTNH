#!/usr/bin/env python3
"""Dump a TrueType glyph as ASCII art, so a shape can be described without a font renderer.

Pure stdlib: parses cmap (format 4/12), loca, glyf, head, maxp. Flattens quadratic
Bezier contours to polylines, then scanline-fills (nonzero winding) into a small grid.

Usage:
    python tools/glyph_ascii.py <font.ttf> <hex codepoint> [grid] [--check]

    --check   only report whether the codepoint is in the font, do not rasterize.
"""

import struct
import sys

SHADE = " .:-=+*#%@"


class Font:
    def __init__(self, path):
        with open(path, "rb") as fh:
            self.data = fh.read()
        d = self.data
        tag = d[:4]
        if tag not in (b"\x00\x01\x00\x00", b"true", b"OTTO"):
            raise ValueError("not a sfnt font: %r" % tag)
        if tag == b"OTTO":
            raise ValueError("CFF/OTF outlines are not supported (no glyf table)")
        num = struct.unpack(">H", d[4:6])[0]
        self.tables = {}
        for i in range(num):
            off = 12 + 16 * i
            t, _cs, o, ln = struct.unpack(">4sIII", d[off:off + 16])
            self.tables[t.decode("latin-1")] = (o, ln)
        head = self.tables["head"][0]
        self.units_per_em = struct.unpack(">H", d[head + 18:head + 20])[0]
        self.loc_format = struct.unpack(">h", d[head + 50:head + 52])[0]
        self.num_glyphs = struct.unpack(">H", d[self.tables["maxp"][0] + 4:self.tables["maxp"][0] + 6])[0]
        self._cmap = self._parse_cmap()

    def _parse_cmap(self):
        d = self.data
        base = self.tables["cmap"][0]
        n = struct.unpack(">H", d[base + 2:base + 4])[0]
        best = None
        for i in range(n):
            rec = base + 4 + 8 * i
            pid, eid, off = struct.unpack(">HHI", d[rec:rec + 8])
            sub = base + off
            fmt = struct.unpack(">H", d[sub:sub + 2])[0]
            if fmt == 12 and pid == 3 and eid == 10:
                best = ("12", sub)
                break
            if fmt == 4 and pid == 3 and eid == 1 and best is None:
                best = ("4", sub)
        if best is None:
            raise ValueError("no usable cmap subtable")
        return best

    def glyph_for(self, cp):
        d = self.data
        fmt, sub = self._cmap
        if fmt == "12":
            n = struct.unpack(">I", d[sub + 12:sub + 16])[0]
            for i in range(n):
                g = sub + 16 + 12 * i
                s, e, gid = struct.unpack(">III", d[g:g + 12])
                if s <= cp <= e:
                    return gid + (cp - s)
            return 0
        if cp > 0xFFFF:
            return 0
        segx2 = struct.unpack(">H", d[sub + 6:sub + 8])[0]
        seg = segx2 // 2
        ends = struct.unpack(">%dH" % seg, d[sub + 14:sub + 14 + segx2])
        start_off = sub + 16 + segx2
        starts = struct.unpack(">%dH" % seg, d[start_off:start_off + segx2])
        delta_off = start_off + segx2
        deltas = struct.unpack(">%dH" % seg, d[delta_off:delta_off + segx2])
        range_off = delta_off + segx2
        ranges = struct.unpack(">%dH" % seg, d[range_off:range_off + segx2])
        for i in range(seg):
            if starts[i] <= cp <= ends[i]:
                if ranges[i] == 0:
                    return (cp + deltas[i]) & 0xFFFF
                addr = range_off + 2 * i + ranges[i] + 2 * (cp - starts[i])
                gid = struct.unpack(">H", d[addr:addr + 2])[0]
                return (gid + deltas[i]) & 0xFFFF if gid else 0
        return 0

    def _loca(self, gid):
        o = self.tables["loca"][0]
        if self.loc_format == 0:
            a, b = struct.unpack(">HH", self.data[o + 2 * gid:o + 2 * gid + 4])
            return a * 2, b * 2
        a, b = struct.unpack(">II", self.data[o + 4 * gid:o + 4 * gid + 8])
        return a, b

    def contours(self, gid):
        """Return list of contours, each a list of (x, y) on-curve points (already flattened)."""
        d = self.data
        start, end = self._loca(gid)
        if start == end:
            return []
        g = self.tables["glyf"][0] + start
        ncont = struct.unpack(">h", d[g:g + 2])[0]
        if ncont <= 0:
            return []
        p = g + 10
        ends = struct.unpack(">%dH" % ncont, d[p:p + 2 * ncont])
        p += 2 * ncont
        ilen = struct.unpack(">H", d[p:p + 2])[0]
        p += 2 + ilen

        npts = ends[-1] + 1
        flags = []
        while len(flags) < npts:
            f = d[p]
            p += 1
            flags.append(f)
            if f & 0x08:
                rep = d[p]
                p += 1
                flags.extend([f] * rep)
        flags = flags[:npts]

        xs = []
        v = 0
        for f in flags:
            if f & 0x02:
                dx = d[p]
                p += 1
                v += dx if f & 0x10 else -dx
            elif not f & 0x10:
                v += struct.unpack(">h", d[p:p + 2])[0]
                p += 2
            xs.append(v)
        ys = []
        v = 0
        for f in flags:
            if f & 0x04:
                dy = d[p]
                p += 1
                v += dy if f & 0x20 else -dy
            elif not f & 0x20:
                v += struct.unpack(">h", d[p:p + 2])[0]
                p += 2
            ys.append(v)

        out = []
        s = 0
        for e in ends:
            pts = [(xs[i], ys[i], bool(flags[i] & 0x01)) for i in range(s, e + 1)]
            s = e + 1
            out.append(_flatten(pts))
        return out


def _flatten(pts, steps=8):
    """Flatten a TrueType contour (on/off-curve points) into a polyline."""
    n = len(pts)
    if n == 0:
        return []
    # implied on-curve midpoints between consecutive off-curve points
    seq = []
    for i in range(n):
        x, y, on = pts[i]
        seq.append((float(x), float(y), on))
    out = []
    # find a starting on-curve point
    start = next((i for i, q in enumerate(seq) if q[2]), None)
    if start is None:
        # all off-curve: treat first as control, midpoint start
        a, b = seq[0], seq[1 % n]
        start_pt = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
        seq = [(start_pt[0], start_pt[1], True)] + seq
        start = 0
    seq = seq[start:] + seq[:start]
    cur = (seq[0][0], seq[0][1])
    out.append(cur)
    i = 1
    while i <= len(seq):
        q = seq[i % len(seq)]
        if q[2]:
            out.append((q[0], q[1]))
            cur = (q[0], q[1])
            i += 1
        else:
            nxt = seq[(i + 1) % len(seq)]
            if nxt[2]:
                ctrl, endp = (q[0], q[1]), (nxt[0], nxt[1])
                i += 2
            else:
                ctrl = (q[0], q[1])
                endp = ((q[0] + nxt[0]) / 2, (q[1] + nxt[1]) / 2)
                i += 1
            for k in range(1, steps + 1):
                t = k / steps
                x = (1 - t) ** 2 * cur[0] + 2 * (1 - t) * t * ctrl[0] + t ** 2 * endp[0]
                y = (1 - t) ** 2 * cur[1] + 2 * (1 - t) * t * ctrl[1] + t ** 2 * endp[1]
                out.append((x, y))
            cur = endp
    return out


def rasterize(contours, grid=24):
    if not contours:
        return ["<empty glyph>"]
    xs = [p[0] for c in contours for p in c]
    ys = [p[1] for c in contours for p in c]
    minx, maxx, miny, maxy = min(xs), max(xs), min(ys), max(ys)
    w = maxx - minx or 1
    h = maxy - miny or 1
    scale = (grid - 1) / max(w, h)
    rows = []
    for gy in range(grid):
        # sample from top of glyph down
        yy = maxy - gy / scale
        cov = [0.0] * grid
        for sub in (0.25, 0.75):
            y = yy + sub / scale
            xs_hit = []
            for c in contours:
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
                if wind != 0:
                    a = int((xs_hit[i][0] - minx) * scale)
                    b = int((xs_hit[i + 1][0] - minx) * scale)
                    for gx in range(max(0, a), min(grid, b + 1)):
                        cov[gx] += 0.5
        line = "".join(SHADE[min(len(SHADE) - 1, int(c / 2 * (len(SHADE) - 1)))] if c > 0.05 else " " for c in cov)
        rows.append(line.rstrip() or " ")
    return rows


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 2
    path, cp_s = argv[1], argv[2]
    grid = 24
    if len(argv) > 3 and argv[3].isdigit():
        grid = int(argv[3])
    cp = int(cp_s, 16)
    try:
        f = Font(path)
    except Exception as exc:  # noqa: BLE001 - report, never crash the caller
        print("%s: %s" % (path, exc))
        return 1
    gid = f.glyph_for(cp)
    if gid == 0:
        print("U+%04X NOT PRESENT in %s" % (cp, path))
        return 1
    if "--check" in argv:
        print("U+%04X present in %s (glyph id %d)" % (cp, path, gid))
        return 0
    tcs = f.contours(gid)
    print("U+%04X  %s  glyph=%d  contours=%d  unitsPerEm=%d" % (cp, path, gid, len(tcs), f.units_per_em))
    for i, c in enumerate(tcs):
        print("  contour %d: %d points" % (i, len(c)))
    for line in rasterize(tcs, grid):
        print("|" + line)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
