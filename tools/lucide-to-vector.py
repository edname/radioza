#!/usr/bin/env python3
"""
Lucide SVG ikonos → Android VectorDrawable XML (be bibliotekų programoje; docs/development.md).

  python3 -I tools/lucide-to-vector.py <aplankas su *.svg> <res/drawable aplankas> [--filled star ...]

Lucide: 24×24, tik kontūras (stroke 2, apvalūs galai). Elementai path/circle/rect/line/polyline/polygon/ellipse
paverčiami į pathData. Spalva – juoda, programoje dažoma setTint (dienos / nakties paletė).
--filled <vardas> papildomai sukuria ic_<vardas>_filled.xml (užpildyta, pvz. ★ mėgstamoms).
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

NS = "{http://www.w3.org/2000/svg}"


def num(v, d=0.0):
    return float(v) if v not in (None, "") else d


def fmt(x):
    s = ("%.3f" % x).rstrip("0").rstrip(".")
    return s if s not in ("-0", "") else "0"


def points(s):
    vals = [float(v) for v in s.replace(",", " ").split()]
    return list(zip(vals[0::2], vals[1::2]))


def to_path(el):
    tag = el.tag.replace(NS, "")
    a = el.attrib
    if tag == "path":
        # Lucide taškai („M6 18h.01“ – beveik nulinio ilgio linija apvaliais galais) Android'e nepiešiami
        # (emuliatoriuje 2026-12-03 kauliukai be akučių) – keičiame skrituliuku r=1 (kaip 2 px linijos galas).
        m = re.fullmatch(r"\s*M\s*(-?[\d.]+)[ ,]+(-?[\d.]+)\s*[hv]\s*\.01\s*", a["d"])
        if m:
            cx, cy = float(m.group(1)), float(m.group(2))
            return f"M{fmt(cx - 1)} {fmt(cy)}A1 1 0 1 0 {fmt(cx + 1)} {fmt(cy)}A1 1 0 1 0 {fmt(cx - 1)} {fmt(cy)}Z"
        return a["d"]
    if tag == "line":
        return f"M{fmt(num(a.get('x1')))} {fmt(num(a.get('y1')))}L{fmt(num(a.get('x2')))} {fmt(num(a.get('y2')))}"
    if tag in ("polyline", "polygon"):
        p = points(a["points"])
        d = "M" + "L".join(f"{fmt(x)} {fmt(y)}" for x, y in p)
        return d + ("Z" if tag == "polygon" else "")
    if tag in ("circle", "ellipse"):
        cx, cy = num(a.get("cx")), num(a.get("cy"))
        rx = num(a.get("r")) if tag == "circle" else num(a.get("rx"))
        ry = num(a.get("r")) if tag == "circle" else num(a.get("ry"))
        return (f"M{fmt(cx - rx)} {fmt(cy)}A{fmt(rx)} {fmt(ry)} 0 1 0 {fmt(cx + rx)} {fmt(cy)}"
                f"A{fmt(rx)} {fmt(ry)} 0 1 0 {fmt(cx - rx)} {fmt(cy)}Z")
    if tag == "rect":
        x, y, w, h = num(a.get("x")), num(a.get("y")), num(a.get("width")), num(a.get("height"))
        rx = num(a.get("rx"), None) if a.get("rx") else None
        ry = num(a.get("ry"), None) if a.get("ry") else None
        rx = rx if rx is not None else (ry or 0.0)
        ry = ry if ry is not None else rx
        rx, ry = min(rx, w / 2), min(ry, h / 2)
        if rx == 0:
            return f"M{fmt(x)} {fmt(y)}H{fmt(x + w)}V{fmt(y + h)}H{fmt(x)}Z"
        return (f"M{fmt(x + rx)} {fmt(y)}H{fmt(x + w - rx)}A{fmt(rx)} {fmt(ry)} 0 0 1 {fmt(x + w)} {fmt(y + ry)}"
                f"V{fmt(y + h - ry)}A{fmt(rx)} {fmt(ry)} 0 0 1 {fmt(x + w - rx)} {fmt(y + h)}"
                f"H{fmt(x + rx)}A{fmt(rx)} {fmt(ry)} 0 0 1 {fmt(x)} {fmt(y + h - ry)}"
                f"V{fmt(y + ry)}A{fmt(rx)} {fmt(ry)} 0 0 1 {fmt(x + rx)} {fmt(y)}Z")
    raise ValueError(f"nepalaikomas elementas <{tag}>")


def convert(svg: Path, filled: bool) -> str:
    root = ET.parse(svg).getroot()
    paths = []
    for el in root.iter():
        if el is root or el.tag.replace(NS, "") in ("title", "desc", "defs", "g"):
            continue
        d = to_path(el)
        dot = el.tag.replace(NS, "") == "path" and d != el.attrib.get("d")
        fill = "#FF000000" if filled or dot else "#00000000"
        paths.append(
            f'    <path\n        android:pathData="{d}"\n        android:fillColor="{fill}"\n'
            f'        android:strokeColor="#FF000000"\n        android:strokeWidth="2"\n'
            f'        android:strokeLineCap="round"\n        android:strokeLineJoin="round" />')
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            f"<!-- Lucide „{svg.stem}“ (ISC, android/third_party/lucide/LICENSE); sugeneruota tools/lucide-to-vector.py -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="24dp"\n    android:height="24dp"\n'
            '    android:viewportWidth="24"\n    android:viewportHeight="24">\n'
            + "\n".join(paths) + "\n</vector>\n")


def main():
    args = sys.argv[1:]
    filled = set()
    if "--filled" in args:
        i = args.index("--filled")
        filled = set(args[i + 1:])
        args = args[:i]
    src, out = Path(args[0]), Path(args[1])
    out.mkdir(parents=True, exist_ok=True)
    for svg in sorted(src.glob("*.svg")):
        name = "ic_" + svg.stem.replace("-", "_")
        (out / f"{name}.xml").write_text(convert(svg, False), encoding="utf-8")
        print(f"{svg.name} → {name}.xml")
        if svg.stem in filled:
            (out / f"{name}_filled.xml").write_text(convert(svg, True), encoding="utf-8")
            print(f"{svg.name} → {name}_filled.xml")


if __name__ == "__main__":
    main()
