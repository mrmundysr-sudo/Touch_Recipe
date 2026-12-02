#!/usr/bin/env python3
"""Builds probe.swift: a command-line program that reads one picture exactly the way the app does (plain, contrast-enhanced and evened-out reads,
same Vision settings, same word list) and prints the reads as JSON. The reading code is NOT copied by hand: it is cut out of tools/patch_ios.py,
so the probe cannot drift from the app.   python3 -I build_probe.py <out.swift>"""
import re
import sys
from pathlib import Path

SRC = (Path(__file__).resolve().parent.parent / "patch_ios.py").read_text().split("\n")
NEED = [r"private func trGray\(", r"private func trGrayImage\(", r"private let trRecipeWords", r"private func trConfigure\(", r"private func trFlatten\(", r"private func trClahe\(", r"private func trReadLines\("]

def block(pattern):
    start = next(i for i, l in enumerate(SRC) if re.match(pattern, l))
    s = start
    while s > 0 and SRC[s - 1].startswith("///"):
        s -= 1
    e = next(i for i in range(start, len(SRC)) if SRC[i] in ("}", "]"))
    return "\n".join(SRC[s:e + 1])

MAIN = r'''
let args = CommandLine.arguments
guard args.count > 1, let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: args[1]) as CFURL, nil),
      let original = CGImageSourceCreateImageAtIndex(src, 0, nil) else { FileHandle.standardError.write("cannot open the picture\n".data(using: .utf8)!); exit(1) }
let size = ((try? FileManager.default.attributesOfItem(atPath: args[1]))?[.size] as? Int) ?? 0
var result: [String: Any] = [:]
for variant in ["raw", "clahe", "flat"] {
    var image = original
    let w = original.width, h = original.height
    if variant == "clahe", let g = trGrayImage(trClahe(trGray(original, w, h), w, h, clip: 2.0, tiles: 8), w, h) { image = g }
    if variant == "flat", let g = trGrayImage(trFlatten(trGray(original, w, h), w, h), w, h) { image = g }
    guard let lines = trReadLines(image) else { continue }
    result[variant] = ["lines": lines, "width": w, "height": h, "variant": variant, "bytes": size]
}
let data = try JSONSerialization.data(withJSONObject: result, options: [.sortedKeys])
print(String(data: data, encoding: .utf8)!)
'''
out = "import Foundation\nimport Vision\nimport CoreGraphics\nimport ImageIO\n\n" + "\n\n".join(block(p) for p in NEED) + "\n" + MAIN
Path(sys.argv[1]).write_text(out)
print("wrote", sys.argv[1], len(out.split("\n")), "lines")
