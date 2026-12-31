#!/usr/bin/env python3
"""Builds pdfprobe.swift: a command-line program that takes the words out of a PDF exactly the way the iPhone app does. The reading code is cut out of
tools/patch_ios.py, so the probe cannot drift from the app. With "facts" it also prints what PDFKit itself says about every letter.
python3 -I build_pdf_probe.py <out.swift>      pdfprobe <file.pdf> [facts]      pdfprobe make <out.pdf> writes a page with two columns the way a Mac does,
pdfprobe make <out.pdf> long one with four thousand letters, to see how long the reading takes"""
import sys
from pathlib import Path

SRC = (Path(__file__).resolve().parent.parent / "patch_ios.py").read_text().split("\n")


def method(name):
    """The method and its comment, up to the brace that closes it (both stand at four spaces)."""
    start = next(i for i, l in enumerate(SRC) if l.startswith(f"    private func {name}("))
    s = start
    while SRC[s - 1].startswith("    ///"):
        s -= 1
    return "\n".join(SRC[s:next(i for i in range(start, len(SRC)) if SRC[i] == "    }") + 1])


MAIN = r'''
func json(_ x: Any) -> String { String(data: (try? JSONSerialization.data(withJSONObject: x, options: [.sortedKeys, .fragmentsAllowed])) ?? Data(), encoding: .utf8) ?? "" }
let args = CommandLine.arguments
if args.count > 2, args[1] == "make" {
    var box = CGRect(x: 0, y: 0, width: 612, height: 792)
    guard let ctx = CGContext(URL(fileURLWithPath: args[2]) as CFURL, mediaBox: &box, nil) else { exit(1) }
    ctx.beginPDFPage(nil)
    func put(_ t: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat = 12, _ font: String = "Georgia") {
        let line = CTLineCreateWithAttributedString(NSAttributedString(string: t, attributes: [.init(kCTFontAttributeName as String): CTFontCreateWithName(font as CFString, size, nil)]))
        ctx.textPosition = CGPoint(x: x, y: y); CTLineDraw(line, ctx)
    }
    if args.count > 3 { for i in 0..<60 { put("Stir the flour, the sugar and \(i) more eggs together, and let the dough rest a while.", 40, CGFloat(750 - i * 12), 10) }; ctx.endPDFPage(); ctx.closePDF(); exit(0) }
    put("Lemon Bars", 60, 720, 24)
    let left = ["Ingredients", "2 cups flour", "½ cup butter", "3 eggs", "1 cup sugar", "Juice of 2 lemons"], right = ["Directions", "1. Heat the oven to 350 F.", "2. Press the crust into a pan.", "3. Bake for 25 minutes."]
    for i in 0..<left.count { let y = CGFloat(670 - i * 24); put(left[i], 60, y); if i < right.count { put(right[i], 330, y) } }
    ctx.endPDFPage(); ctx.closePDF(); exit(0)
}
guard args.count > 1, let doc = PDFDocument(url: URL(fileURLWithPath: args[1])) else { FileHandle.standardError.write("cannot open the PDF\n".data(using: .utf8)!); exit(1) }
let reader = Reader()
var pieces: [[String: Any]] = []
for n in 0..<doc.pageCount {
    guard let page = doc.page(at: n) else { continue }
    if args.count > 2 {
        let s = (page.string ?? "") as NSString
        print("FACT page \(n): string \(s.length), numberOfCharacters \(page.numberOfCharacters), text \(json(String(s)))")
        for i in 100..<min(s.length, 240) {
            let b = page.characterBounds(at: i), sel = page.selection(for: NSRange(location: i, length: 1)), sb = sel?.bounds(for: page) ?? .null
            print("FACT \(i) \(json(s.substring(with: NSRange(location: i, length: 1)))) characterBounds x \(Int(b.minX)) y \(Int(b.minY)) w \(Int(b.width)) | selection \(json(sel?.string ?? "nil")) x \(sb.isNull ? -1 : Int(sb.minX)) y \(sb.isNull ? -1 : Int(sb.minY)) w \(sb.isNull ? -1 : Int(sb.width))")
        }
        for l in page.selection(for: page.bounds(for: .mediaBox))?.selectionsByLine() ?? [] { let b = l.bounds(for: page); print("FACT line \(json(l.string ?? "")) x \(Int(b.minX)) y \(Int(b.minY)) w \(Int(b.width)) h \(Int(b.height))") }
    }
    let began = Date(); pieces += reader.pieces(page, n); let took = Date().timeIntervalSince(began)
    if args.count > 2 { print("FACT read page \(n): \((page.string ?? "").count) letters in \(Int(took * 1000)) ms") }
}
print("PIECES \(json(pieces))")
if args.count > 2 { for p in pieces { print("PIECE \(p["text"] ?? "") | left \(p["left"] ?? "") right \(p["right"] ?? "") top \(p["top"] ?? "") bottom \(p["bottom"] ?? "")") } }
// a second way: the height of a row is that of its whole line
var second: [[String: Any]] = []
for n in 0..<doc.pageCount {
    guard let page = doc.page(at: n), let all = page.string else { continue }
    let ns = all as NSString, box = page.bounds(for: .mediaBox)
    for line in page.selection(for: box)?.selectionsByLine() ?? [] {
        let row = line.bounds(for: page)
        for k in 0..<line.numberOfTextRanges(on: page) {
            let whole = line.range(at: k, on: page); var i = whole.location; var text = "", from = CGFloat.nan, to = CGFloat.nan
            func flush() { if !text.isEmpty && !from.isNaN { second.append(["text": text, "left": Double(from - box.minX), "right": Double(to - box.minX), "top": Double(box.maxY - row.maxY), "bottom": Double(box.maxY - row.minY), "page": n]) }; text = ""; from = .nan; to = .nan }
            while i < min(NSMaxRange(whole), ns.length) {
                let r = ns.rangeOfComposedCharacterSequence(at: i); i = NSMaxRange(r); let ch = ns.substring(with: r)
                if ch.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { flush(); continue }
                let b = page.selection(for: r)?.bounds(for: page) ?? .null
                if b.isNull || b.isEmpty { text += ch; continue }
                if !to.isNaN && (b.minX - to > row.height * 0.35 || b.minX - to < -row.height * 0.6) { flush() }
                text += ch; from = from.isNaN ? b.minX : min(from, b.minX); to = to.isNaN ? b.maxX : max(to, b.maxX)
            }
            flush()
        }
    }
}
print("SECOND \(json(second))")
'''

Path(sys.argv[1]).write_text("import Foundation\nimport CoreText\nimport PDFKit\n\nfinal class Reader {\n" + method("textPieces") + "\n    func pieces(_ page: PDFPage, _ index: Int) -> [[String: Any]] { textPieces(page, index: index) }\n}\n" + MAIN)
