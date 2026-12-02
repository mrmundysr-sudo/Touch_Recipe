#!/usr/bin/env python3
"""Builds probe.swift: a command-line program that reads one picture exactly the way the app does (plain, contrast-enhanced and evened-out reads,
same Vision settings, same word list) and prints the reads as JSON. The reading code is NOT copied by hand: it is cut out of tools/patch_ios.py,
so the probe cannot drift from the app.   python3 -I build_probe.py <out.swift>"""
import re
import sys
from pathlib import Path

SRC = (Path(__file__).resolve().parent.parent / "patch_ios.py").read_text().split("\n")
NEED = [r"private func trGray\(", r"private func trGrayImage\(", r"private let trRecipeWords", r"private func trConfigure\(", r"private func trFlatten\(", r"private func trClahe\(", r"private func trPadScale\(", r"private func trMapBack\(", r"private func trSplitTall\(", r"private func trCutLines\(", r"private func trReadStrip\(", r"private func trReadLines\("]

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
func resized(_ cg: CGImage, _ factor: Double) -> CGImage? {
    let w = Int(Double(cg.width) * factor), h = Int(Double(cg.height) * factor)
    guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
    ctx.interpolationQuality = .high
    ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
    return ctx.makeImage()
}
func padded(_ cg: CGImage, _ pad: Int) -> CGImage? {
    let w = cg.width + 2 * pad, h = cg.height + 2 * pad
    guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
    ctx.setFillColor(CGColor(red: 0.98, green: 0.98, blue: 0.98, alpha: 1)); ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
    ctx.draw(cg, in: CGRect(x: pad, y: pad, width: cg.width, height: cg.height))
    return ctx.makeImage()
}
var result: [String: Any] = [:]
func put(_ key: String, _ image: CGImage, correction: Bool = true) {
    guard let lines = trReadLines(image, correction: correction) else { return }
    result[key] = ["lines": lines, "width": image.width, "height": image.height, "variant": key, "bytes": size]
}
for variant in ["raw", "clahe", "flat"] {
    var image = original
    let w = original.width, h = original.height
    if variant == "clahe", let g = trGrayImage(trClahe(trGray(original, w, h), w, h, clip: 2.0, tiles: 8), w, h) { image = g }
    if variant == "flat", let g = trGrayImage(trFlatten(trGray(original, w, h), w, h), w, h) { image = g }
    put(variant, image)
}
// the two extra views the app reads, with boxes mapped back to the original picture exactly as the app does
for (key, scale, pad) in [("pad", 1.0, 150), ("up2pad", 2.0, 200)] {
    guard let g = trPadScale(original, scale: scale, pad: pad), let raw = trReadLines(g) else { continue }
    let mapped = trMapBack(raw, scale: scale, pad: Double(pad), origW: Double(original.width), origH: Double(original.height), readW: Double(g.width), readH: Double(g.height))
    result[key] = ["lines": mapped, "width": original.width, "height": original.height, "variant": key, "bytes": size]
}
// remedies tried on the plain picture (keys start with s_)
if let p = padded(original, 150) { put("s_pad", p) }
if let u = resized(original, 2.0) { put("s_up2", u); if let up = padded(u, 200) { put("s_up2_pad", up) } }
if let u = resized(original, 1.5), let up = padded(u, 150) { put("s_up15_pad", up) }
put("s_nocorrection", original)
// what the reader returns WITHOUT cutting tall observations apart (to compare with the plain read, which now does)
if let l0 = trReadLines(original, split: false) { result["s_nosplit"] = ["lines": l0, "width": original.width, "height": original.height, "variant": "s_nosplit", "bytes": size] }
// a test of the cutting itself: take two neighbouring ingredient lines from a read, replace them by ONE tall observation with garbled text, and let the splitter put them right
if var base = trReadLines(original, split: false) {
    func txt(_ d: [String: Any]) -> String { (d["text"] as? String) ?? "" }
    if let i = base.firstIndex(where: { txt($0).contains("melted unsalted") || txt($0).contains("melted salted") }), i + 1 < base.count {
        let a = base[i], b = base[i + 1]
        let ay = a["y"] as? Double ?? 0, by = b["y"] as? Double ?? 0, ah = a["h"] as? Double ?? 0, bh = b["h"] as? Double ?? 0
        let ax = min(a["x"] as? Double ?? 0, b["x"] as? Double ?? 0)
        let aw = max((a["x"] as? Double ?? 0) + (a["w"] as? Double ?? 0), (b["x"] as? Double ?? 0) + (b["w"] as? Double ?? 0)) - ax
        let merged: [String: Any] = ["text": "2 tablespons mope unsated butter", "conf": 1.0, "x": ax, "y": min(ay, by), "w": aw, "h": max(ay + ah, by + bh) - min(ay, by), "words": [[String: Any]](), "alts": [[String: Any]]()]
        base.replaceSubrange(i...(i + 1), with: [merged])
        result["s_split_test"] = ["lines": trSplitTall(base, original), "width": original.width, "height": original.height, "variant": "s_split_test", "bytes": size]
    }
}
if let u = resized(original, 2.0), let up = padded(u, 200) { put("s_nocorr_up2_pad", up, correction: false) }
let data = try JSONSerialization.data(withJSONObject: result, options: [.sortedKeys])
print(String(data: data, encoding: .utf8)!)
'''
out = "import Foundation\nimport Vision\nimport CoreGraphics\nimport ImageIO\n\n" + "\n\n".join(block(p) for p in NEED) + "\n" + MAIN
Path(sys.argv[1]).write_text(out)
print("wrote", sys.argv[1], len(out.split("\n")), "lines")
