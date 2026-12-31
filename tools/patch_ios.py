#!/usr/bin/env python3
"""Run after `npx cap add ios` + `npx cap sync ios` (the portfolio TestFlight launcher does this when the file exists).
Portrait-only iPhone, hidden status bar (the artwork is full-bleed), export compliance, an OPAQUE app icon
(no alpha channel), a green launch screen, and the on-device text-recognition bridge (Apple Vision + PDFKit) that powers
Scan a Recipe and PDF import, and the screen-recording import bridge (video picker, still extraction, two reads per still). The shared www/ folder is NOT edited; only the generated copy in ios/ is patched."""
import re
import json
import plistlib
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))
from livebundle import bundle as live_bundle  # noqa: E402  (the live-page word-selection script, embedded below)
APP = ROOT / "ios" / "App" / "App"
BG = (0x1F, 0x4D, 0x3A)

pl_path = APP / "Info.plist"
pl = plistlib.loads(pl_path.read_bytes())
pl["UISupportedInterfaceOrientations"] = ["UIInterfaceOrientationPortrait"]
pl.pop("UISupportedInterfaceOrientations~ipad", None)
pl["UIRequiredDeviceCapabilities"] = ["arm64"]
pl["UIRequiresFullScreen"] = True
pl["UIStatusBarHidden"] = True
pl["UIViewControllerBasedStatusBarAppearance"] = False
pl["ITSAppUsesNonExemptEncryption"] = False
pl["CFBundleDisplayName"] = "Touch Recipe"
pl["NSCameraUsageDescription"] = "Touch Recipe uses the camera to photograph a recipe or add a photo to one, and to scan barcodes, receipts and coupons for your shopping."
pl["NSPhotoLibraryUsageDescription"] = "Touch Recipe lets you choose a photo or scan for a recipe, receipt, barcode or coupon from your library."
pl["NSPhotoLibraryAddUsageDescription"] = "Touch Recipe can save recipe photos you take."
# Cook Mode voice control (optional, off by default): the microphone and Apple speech recognition, used only while Cook Mode is open and the microphone toggle is on
pl["NSMicrophoneUsageDescription"] = "Touch Recipe listens through the microphone only while Cook Mode is open and voice control is turned on, so you can say \u2018Recipe\u2019 followed by a command such as \u2018next step\u2019 with messy hands."
pl["NSPersonalVoiceUsageDescription"] = "Touch Recipe can read recipes aloud in the Personal Voice you made in Settings, if you choose it in Cook Mode. The voice stays on this iPhone."
pl["NSSpeechRecognitionUsageDescription"] = "Touch Recipe uses speech recognition to hear the wake word \u2018Recipe\u2019 and cooking commands such as \u2018next step\u2019 or \u2018repeat that\u2019 while voice control is on in Cook Mode. Recognition runs on the device when your iPhone supports it for this language."
# .touchrecipe files (recipes sent from another Touch Recipe user) open in this app: a registered file type; Capacitor delivers the opened URL as `appUrlOpen`
pl["UTExportedTypeDeclarations"] = [{"UTTypeIdentifier": "com.mundymorning.touchrecipe.share", "UTTypeDescription": "Touch Recipe shared recipes",
    "UTTypeConformsTo": ["public.data", "public.archive"], "UTTypeTagSpecification": {"public.filename-extension": ["touchrecipe"], "public.mime-type": "application/x-touchrecipe"}}]
pl["CFBundleDocumentTypes"] = [{"CFBundleTypeName": "Touch Recipe shared recipes", "CFBundleTypeRole": "Viewer", "LSHandlerRank": "Owner",
    "LSItemContentTypes": ["com.mundymorning.touchrecipe.share"]}]
pl["LSSupportsOpeningDocumentsInPlace"] = False
pl_path.write_bytes(plistlib.dumps(pl))

src = Image.open(ROOT / "tools" / "icons" / "icon-1024.png").convert("RGBA")
flat = Image.new("RGB", (1024, 1024), BG)
flat.paste(src, (0, 0), src)
iconset = APP / "Assets.xcassets" / "AppIcon.appiconset"
for f in iconset.glob("*"):
    f.unlink()
flat.save(iconset / "AppIcon-1024.png", "PNG")
(iconset / "Contents.json").write_text(json.dumps({
    "images": [{"filename": "AppIcon-1024.png", "idiom": "universal", "platform": "ios", "size": "1024x1024"}],
    "info": {"author": "xcode", "version": 1}}, indent=2))

splash = APP / "Assets.xcassets" / "Splash.imageset"
if splash.exists():
    for f in splash.glob("*.png"):
        Image.new("RGB", (2732, 2732), BG).save(f, "PNG")
for sb in APP.rglob("*.storyboard"):
    s = sb.read_text()
    s = s.replace('<color key="backgroundColor" red="1" green="1" blue="1" alpha="1" colorSpace="custom" customColorSpace="sRGB"/>',
                  '<color key="backgroundColor" red="0.122" green="0.302" blue="0.227" alpha="1" colorSpace="custom" customColorSpace="sRGB"/>')
    sb.write_text(s)

for p in iconset.glob("*.png"):
    im = Image.open(p)
    assert im.mode == "RGB" and "A" not in im.getbands(), f"{p} has alpha ({im.mode})"
    assert im.size == (1024, 1024)

# ---- native text recognition bridge (Apple Vision + PDFKit) ----
# Appended to AppDelegate.swift so the Xcode project file never needs editing (the app target already compiles that file).
SWIFT = r'''

// ===== Touch Recipe on-device text recognition (added by tools/patch_ios.py) =====
/// Bridge view controller that registers the local plugin below.
class MainViewController: CAPBridgeViewController {
    override open func capacitorDidLoad() {
        bridge?.registerPluginInstance(TouchRecipeOcrPlugin())
        bridge?.registerPluginInstance(TouchRecipeVideoPlugin())
        bridge?.registerPluginInstance(TouchRecipeBrowserPlugin())
        bridge?.registerPluginInstance(TouchRecipeSpeechPlugin())
    }
}

/// Reads text from a photo or a PDF entirely on the device. Nothing is uploaded.
@objc(TouchRecipeOcrPlugin)
public class TouchRecipeOcrPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "TouchRecipeOcrPlugin"
    public let jsName = "TouchRecipeOcr"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "recognizeImage", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "recognizePdf", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "renderPdfPage", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "extractPdfImages", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "detectBarcodes", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setBrightness", returnType: CAPPluginReturnPromise)
    ]

    /// Recognised lines with their boxes (Vision's normalised box: origin bottom-left).
    private func observations(_ image: CGImage) -> [(text: String, box: CGRect)] {
        let request = VNRecognizeTextRequest()
        trConfigure(request)
        let handler = VNImageRequestHandler(cgImage: image, options: [:])
        do { try handler.perform([request]) } catch { return [] }
        var found: [(text: String, box: CGRect)] = []
        for observation in request.results ?? [] {
            if let top = observation.topCandidates(1).first { found.append((text: top.string, box: observation.boundingBox)) }
        }
        return found
    }

    private func recognize(_ image: CGImage) -> String {
        return observations(image).map { $0.text }.joined(separator: "\n")
    }

    /// The same lines as pieces with positions in pixels, y growing downward, for the layout reader in the app.
    private func recognizedPieces(_ found: [(text: String, box: CGRect)], _ image: CGImage, page: Int) -> [[String: Any]] {
        let w = Double(image.width)
        let h = Double(image.height)
        return found.map { o -> [String: Any] in
            return ["text": o.text,
                    "left": Double(o.box.minX) * w, "right": Double(o.box.maxX) * w,
                    "top": (1.0 - Double(o.box.maxY)) * h, "bottom": (1.0 - Double(o.box.minY)) * h,
                    "page": page]
        }
    }

    /// The text layer of one PDF page as pieces with positions (points, y growing downward). A piece is a run of characters on
    /// one baseline with no gap. PDFKit's own `string` follows the order the file draws things in, which on a page with columns
    /// or a table of amounts and ingredients is not the reading order; the app puts the pieces back in order (layout.js).
    /// Where a letter stands is asked of a selection holding just that letter. `characterBounds(at:)` does not count the line breaks that
    /// `string` has, so from the second line on it answers for a later letter; tools/ocr_probe shows it.
    /// A rotated page returns nothing, and so does one whose letters cannot be placed. The app then uses the plain text.
    private func textPieces(_ page: PDFPage, index: Int) -> [[String: Any]] {
        guard page.rotation == 0, let all = page.string else { return [] }
        let ns = all as NSString
        let box = page.bounds(for: .mediaBox)
        var pieces: [[String: Any]] = []
        var text = ""
        var rect = CGRect.null
        var prev = CGRect.null
        var letters = 0, strange = 0, lost = false
        func flush() {
            if !text.isEmpty && rect.isNull { lost = true }
            if !text.isEmpty && !rect.isNull {
                pieces.append(["text": text,
                               "left": Double(rect.minX - box.minX), "right": Double(rect.maxX - box.minX),
                               "top": Double(box.maxY - rect.maxY), "bottom": Double(box.maxY - rect.minY),
                               "page": index])
            }
            text = ""
            rect = CGRect.null
            prev = CGRect.null
        }
        var i = 0
        while i < ns.length {
            let range = ns.rangeOfComposedCharacterSequence(at: i)
            i = NSMaxRange(range)
            let ch = ns.substring(with: range)
            if ch.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { flush(); continue }
            letters += 1
            let one = page.selection(for: range)
            if one?.string != ch { strange += 1 }
            let r = one?.bounds(for: page) ?? .null
            if r.isNull || r.isInfinite || r.isEmpty { text += ch; continue }
            if !prev.isNull {
                let h = max(prev.height, r.height)
                let gap = r.minX - prev.maxX
                if gap > h * 0.35 || gap < -h * 0.6 || abs(r.midY - prev.midY) > h * 0.6 { flush() }
            }
            text += ch
            rect = rect.isNull ? r : rect.union(r)
            prev = r
        }
        flush()
        return lost || strange * 10 > letters ? [] : pieces
    }

    @objc func recognizeImage(_ call: CAPPluginCall) {
        guard let b64 = call.getString("image"),
              let data = Data(base64Encoded: b64, options: .ignoreUnknownCharacters),
              let image = UIImage(data: data),
              let cg = image.cgImage else {
            call.reject("The image could not be read.")
            return
        }
        DispatchQueue.global(qos: .userInitiated).async {
            let text = self.recognize(cg)
            // where each line sits, so a receipt price can be joined back to the item printed on the same row
            let lines = (trReadLines(cg, split: false) ?? []).map { l -> [String: Any] in
                ["text": l["text"] ?? "", "x": l["x"] ?? 0, "y": l["y"] ?? 0, "w": l["w"] ?? 0, "h": l["h"] ?? 0]
            }
            call.resolve(["text": text, "lines": lines])
        }
    }

    /// Product barcodes in a picture (UPC, EAN, ITF-14), read on the device. Boxes are fractions of the picture, origin top-left.
    @objc func detectBarcodes(_ call: CAPPluginCall) {
        guard let b64 = call.getString("image"),
              let data = Data(base64Encoded: b64, options: .ignoreUnknownCharacters),
              let cg = UIImage(data: data)?.cgImage else { call.reject("The image could not be read."); return }
        DispatchQueue.global(qos: .userInitiated).async {
            let request = VNDetectBarcodesRequest()
            do { try VNImageRequestHandler(cgImage: cg, options: [:]).perform([request]) } catch { call.reject("The barcode could not be read."); return }
            let codes = (request.results ?? []).compactMap { r -> [String: Any]? in
                guard let payload = r.payloadStringValue else { return nil }
                let b = r.boundingBox
                return ["payload": payload, "left": Double(b.minX), "top": Double(1.0 - b.maxY), "width": Double(b.width), "height": Double(b.height)]
            }
            call.resolve(["codes": codes])
        }
    }

    /// Turns the screen up for showing a coupon at the till; answers with the level it had, so it can be put back.
    @objc func setBrightness(_ call: CAPPluginCall) {
        let value = min(1.0, max(0.0, call.getDouble("value") ?? 1.0))
        DispatchQueue.main.async {
            let previous = Double(UIScreen.main.brightness)
            UIScreen.main.brightness = CGFloat(value)
            call.resolve(["previous": previous])
        }
    }

    @objc func recognizePdf(_ call: CAPPluginCall) {
        guard let b64 = call.getString("pdf"),
              let data = Data(base64Encoded: b64, options: .ignoreUnknownCharacters),
              let doc = PDFDocument(data: data) else {
            call.reject("That PDF could not be opened.")
            return
        }
        let maxPages = call.getInt("maxPages") ?? 6
        let forceOcr = call.getBool("forceOcr") ?? false
        DispatchQueue.global(qos: .userInitiated).async {
            let count = min(doc.pageCount, maxPages)
            var parts: [String] = []
            var pieces: [[String: Any]] = []
            for i in 0..<count {
                guard let page = doc.page(at: i) else { continue }
                var text = forceOcr ? "" : (page.string ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                var found: [[String: Any]] = forceOcr ? [] : self.textPieces(page, index: i)
                if text.count < 40 {
                    // a scanned page has no text layer: render it and recognise the picture
                    let box = page.bounds(for: .mediaBox)
                    let scale = 1800.0 / max(box.width, box.height)
                    let size = CGSize(width: box.width * scale, height: box.height * scale)
                    let rendered = page.thumbnail(of: size, for: .mediaBox)
                    if let cg = rendered.cgImage {
                        let seen = self.observations(cg)
                        text = seen.map { $0.text }.joined(separator: "\n")
                        found = self.recognizedPieces(seen, cg, page: i)
                    }
                }
                parts.append(text)
                pieces.append(contentsOf: found)
            }
            // `text` is the plain reading (fallback); `lines` are the pieces with positions for the layout reader
            call.resolve(["text": parts.joined(separator: "\n\n"), "lines": pieces, "pages": count])
        }
    }

    /// One PDF page as a JPEG, so the app can show it, clean it and look for the dish photo on it.
    @objc func renderPdfPage(_ call: CAPPluginCall) {
        guard let b64 = call.getString("pdf"),
              let data = Data(base64Encoded: b64, options: .ignoreUnknownCharacters),
              let doc = PDFDocument(data: data) else {
            call.reject("That PDF could not be opened.")
            return
        }
        let index = call.getInt("page") ?? 0
        let edge = call.getDouble("maxEdge") ?? 2000.0
        DispatchQueue.global(qos: .userInitiated).async {
            guard index >= 0, index < doc.pageCount, let page = doc.page(at: index) else {
                call.reject("That page does not exist.")
                return
            }
            let box = page.bounds(for: .mediaBox)
            let scale = edge / max(Double(box.width), Double(box.height))
            let size = CGSize(width: Double(box.width) * scale, height: Double(box.height) * scale)
            let rendered = page.thumbnail(of: size, for: .mediaBox)
            guard let jpeg = rendered.jpegData(compressionQuality: 0.9) else {
                call.reject("The page could not be drawn.")
                return
            }
            call.resolve(["image": jpeg.base64EncodedString()])
        }
    }

    /// Extracts real pictures embedded in the PDF. The web layer decides which, if any, is the recipe photo.
    @objc func extractPdfImages(_ call: CAPPluginCall) {
        guard let b64 = call.getString("pdf"), let data = Data(base64Encoded: b64, options: .ignoreUnknownCharacters), let doc = PDFDocument(data: data) else {
            call.reject("That PDF could not be opened."); return
        }
        let maxPages = call.getInt("maxPages") ?? 6, maxImages = call.getInt("maxImages") ?? 12
        DispatchQueue.global(qos: .userInitiated).async { call.resolve(["images": touchRecipeExtractPdfImages(doc, maxPages: maxPages, maxImages: maxImages)]) }
    }
}

// ===== Touch Recipe screen-recording import (added by tools/patch_ios.py) =====
// Everything here runs on the device. A recording is copied into the app's temporary folder, cut into candidate stills, and read twice
// per chosen still: once as it is, once after contrast enhancement (CLAHE). Temporary files are deleted by the app when it is done.

private func trWorkDir() -> URL {
    let u = FileManager.default.temporaryDirectory.appendingPathComponent("touchrecipe-work", isDirectory: true)
    try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
    return u
}

private func trGray(_ cg: CGImage, _ width: Int, _ height: Int) -> [UInt8] {
    var buf = [UInt8](repeating: 0, count: width * height)
    buf.withUnsafeMutableBytes { raw in
        guard let ctx = CGContext(data: raw.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width,
                                  space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue) else { return }
        ctx.interpolationQuality = .medium
        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: width, height: height))
    }
    return buf
}

private func trGrayImage(_ px: [UInt8], _ w: Int, _ h: Int) -> CGImage? {
    var data = px
    return data.withUnsafeMutableBytes { raw -> CGImage? in
        guard let ctx = CGContext(data: raw.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w,
                                  space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue) else { return nil }
        return ctx.makeImage()
    }
}

/// Words a recipe is likely to hold. Apple's reader prefers these when it is unsure what a (hand)written word is (it only uses them with language correction on).
private let trRecipeWords: [String] = [
    "cup", "cups", "tablespoon", "tablespoons", "teaspoon", "teaspoons", "tbsp", "tsp", "Tbl", "Tbsp", "ounce", "ounces", "oz", "pound", "pounds", "lb", "lbs",
    "pinch", "dash", "quart", "pint", "gallon", "stick", "clove", "cloves", "can", "package", "pkg", "slice", "slices",
    "flour", "sugar", "brown sugar", "powdered sugar", "butter", "margarine", "shortening", "oil", "salt", "pepper", "baking powder", "baking soda", "vanilla",
    "egg", "eggs", "yolk", "yolks", "egg whites", "milk", "cream", "sour cream", "buttermilk", "cheese", "water", "yeast", "cinnamon", "nutmeg", "ginger",
    "lemon", "lemon juice", "lemon rind", "orange", "apple", "apples", "banana", "bananas", "chocolate", "cocoa", "raisins", "nuts", "walnuts", "pecans", "honey",
    "onion", "onions", "garlic", "celery", "carrots", "potatoes", "tomato", "tomatoes", "chicken", "beef", "pork", "ham", "bacon", "rice", "pasta", "noodles", "bread", "crumbs",
    "meringue", "pudding", "cake", "cookies", "pie", "crust", "frosting", "sauce", "soup", "salad", "casserole", "dressing", "filling",
    "mix", "stir", "beat", "blend", "fold", "cream", "whisk", "knead", "chop", "dice", "slice", "grate", "melt", "boil", "simmer", "fry", "saute", "roast", "grill",
    "bake", "baked", "preheat", "oven", "degrees", "minutes", "hour", "hours", "cool", "chill", "cover", "covered", "greased", "casserole", "pan", "skillet", "bowl",
    "soak", "soaked", "pour", "add", "combine", "serve", "serves", "yield", "makes", "until", "golden", "tender", "ingredients", "directions", "instructions"
]

/// The settings shared by every reading of a picture: the most accurate mode, language correction and the recipe word list.
private func trConfigure(_ request: VNRecognizeTextRequest) {
    request.recognitionLevel = .accurate
    request.usesLanguageCorrection = true
    request.customWords = trRecipeWords
    request.recognitionLanguages = ["en-US"]
}

/// Evens out the lighting and fades pale lines: every pixel is compared with the average of the area around it (a box blur made with a running-sum table).
/// Paper becomes white, pale ruled lines fade to white, pen strokes stay dark. Meant for photos of handwritten or printed cards and pages.
private func trFlatten(_ src: [UInt8], _ w: Int, _ h: Int) -> [UInt8] {
    guard w > 8, h > 8, src.count == w * h else { return src }
    let sw = w + 1
    var sum = [UInt32](repeating: 0, count: sw * (h + 1))
    for y in 0..<h {
        var row: UInt32 = 0
        for x in 0..<w {
            row += UInt32(src[y * w + x])
            sum[(y + 1) * sw + (x + 1)] = sum[y * sw + (x + 1)] &+ row
        }
    }
    let r = max(8, max(w, h) / 14)
    var out = [UInt8](repeating: 255, count: w * h)
    for y in 0..<h {
        let y0 = max(0, y - r), y1 = min(h, y + r + 1)
        for x in 0..<w {
            let x0 = max(0, x - r), x1 = min(w, x + r + 1)
            let area = UInt32((x1 - x0) * (y1 - y0))
            let total = sum[y1 * sw + x1] &- sum[y0 * sw + x1] &- sum[y1 * sw + x0] &+ sum[y0 * sw + x0]
            let bg = max(1.0, Double(total) / Double(area))
            let ratio = Double(src[y * w + x]) / bg
            let v = (ratio - 0.55) / (0.92 - 0.55)
            out[y * w + x] = UInt8(max(0.0, min(1.0, v)) * 255.0)
        }
    }
    return out
}

/// Variance of the Laplacian on a 480-wide copy: higher is sharper.
private func trSharpness(_ cg: CGImage) -> Double {
    let w = 480
    let h = max(16, Int(Double(cg.height) / Double(max(1, cg.width)) * 480.0))
    let g = trGray(cg, w, h)
    var sum = 0.0, sum2 = 0.0, n = 0.0
    for y in 1..<(h - 1) {
        for x in 1..<(w - 1) {
            let c = Int(g[y * w + x])
            let l = Int(g[(y - 1) * w + x]) + Int(g[(y + 1) * w + x]) + Int(g[y * w + x - 1]) + Int(g[y * w + x + 1]) - 4 * c
            let d = Double(l)
            sum += d; sum2 += d * d; n += 1
        }
    }
    let mean = sum / max(1, n)
    return sum2 / max(1, n) - mean * mean
}

/// A 24 x 96 grey thumbnail, base64: lets the app tell how far the page scrolled between two stills.
private func trFingerprint(_ cg: CGImage) -> String {
    return Data(trGray(cg, 24, 96)).base64EncodedString()
}

private func trWriteJpeg(_ cg: CGImage, _ url: URL, quality: Double = 0.85) -> Bool {
    guard let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.jpeg.identifier as CFString, 1, nil) else { return false }
    CGImageDestinationAddImage(dest, cg, [kCGImageDestinationLossyCompressionQuality: quality] as CFDictionary)
    return CGImageDestinationFinalize(dest)
}

/// A copy of the picture enlarged by `scale` with a plain border of `pad` pixels. Apple's reader is unstable from one view of a picture to the next
/// (a letter or a leading quantity lost on one view and present on another), so the app reads several views and takes the majority per line.
private func trPadScale(_ cg: CGImage, scale: Double, pad: Int) -> CGImage? {
    let sw = Int((Double(cg.width) * scale).rounded()), sh = Int((Double(cg.height) * scale).rounded())
    let w = sw + 2 * pad, h = sh + 2 * pad
    guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
    ctx.setFillColor(CGColor(red: 0.98, green: 0.98, blue: 0.98, alpha: 1))
    ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
    ctx.interpolationQuality = .high
    ctx.draw(cg, in: CGRect(x: pad, y: pad, width: sw, height: sh))
    return ctx.makeImage()
}

/// Boxes read from a padded/enlarged copy (0-1 of that copy, origin top-left) expressed again as 0-1 of the original picture.
private func trMapBack(_ lines: [[String: Any]], scale: Double, pad: Double, origW: Double, origH: Double, readW: Double, readH: Double) -> [[String: Any]] {
    let sx = readW / (origW * scale), sy = readH / (origH * scale)
    func mapped(_ d: [String: Any]) -> [String: Any] {
        var o = d
        o["x"] = ((d["x"] as? Double ?? 0) * readW - pad) / (origW * scale)
        o["y"] = ((d["y"] as? Double ?? 0) * readH - pad) / (origH * scale)
        o["w"] = (d["w"] as? Double ?? 0) * sx
        o["h"] = (d["h"] as? Double ?? 0) * sy
        return o
    }
    return lines.map { l in
        var m = mapped(l)
        if let ws = l["words"] as? [[String: Any]] { m["words"] = ws.map { mapped($0) } }
        return m
    }
}

/// Apple's reader sometimes returns two or three tightly stacked lines as ONE observation about twice (three times) as tall as a normal line, with the text of
/// the block garbled and words lost (seen on a phone: "2 tablespons mope unsated butter" for two ingredient lines, the second line gone). Such an observation is cut
/// back into its lines, but only where the picture really has a blank band between them (so a large single-line title is never cut through), and each line is
/// enlarged and read on its own, at three sizes, taking the text most of them agree on. Lines come back with boxes in the original picture's 0-1 coordinates.
private func trSplitTall(_ lines: [[String: Any]], _ image: CGImage) -> [[String: Any]] {
    let hs = lines.compactMap { l -> Double? in ((l["text"] as? String) ?? "").count >= 6 ? (l["h"] as? Double) : nil }.sorted()
    guard hs.count >= 4 else { return lines }
    let med = hs[hs.count / 2]
    guard med > 0 else { return lines }
    var gray: [UInt8]? = nil
    var out: [[String: Any]] = []
    for l in lines {
        let h = l["h"] as? Double ?? 0
        let n = min(6, max(2, Int((h / med).rounded())))
        guard h >= 1.75 * med else { out.append(l); continue }
        if gray == nil { gray = trGray(image, image.width, image.height) }
        guard let g = gray, let rects = trCutLines(l, n, g, image.width, image.height) else { out.append(l); continue }
        var fresh: [[String: Any]] = []
        for r in rects { fresh.append(contentsOf: trReadStrip(image, r)) }
        if fresh.count < 2 { out.append(l); continue }
        let tall = (l["text"] as? String) ?? ""
        out.append(contentsOf: fresh.map { var m = $0; m["split"] = n; m["tallText"] = tall; return m })
    }
    return out
}

/// The pixel rectangles of the n lines inside a tall observation, cut at the quietest rows near the expected places; nil unless every cut is a clear blank band.
private func trCutLines(_ l: [String: Any], _ n: Int, _ gray: [UInt8], _ w: Int, _ h: Int) -> [CGRect]? {
    let x = l["x"] as? Double ?? 0, y = l["y"] as? Double ?? 0, lw = l["w"] as? Double ?? 0, lh = l["h"] as? Double ?? 0
    let x0 = max(0, Int((x - 0.01) * Double(w))), x1 = min(w, Int((x + lw + 0.01) * Double(w)))
    let y0 = max(0, Int(y * Double(h)) - 2), y1 = min(h, Int((y + lh) * Double(h)) + 2)
    guard x1 - x0 > 8, y1 - y0 > 8 * n else { return nil }
    var sample: [UInt8] = []
    for yy in stride(from: y0, to: y1, by: 2) { for xx in stride(from: x0, to: x1, by: 3) { sample.append(gray[yy * w + xx]) } }
    guard !sample.isEmpty else { return nil }
    let bg = Int(sample.sorted()[sample.count / 2])                      // the page colour: the commonest brightness in the block
    var ink = [Double](repeating: 0, count: y1 - y0)
    for yy in y0..<y1 { var c = 0; for xx in x0..<x1 where abs(Int(gray[yy * w + xx]) - bg) > 60 { c += 1 }; ink[yy - y0] = Double(c) }
    guard let mx = ink.max(), mx > 0 else { return nil }
    let band = Double(y1 - y0) / Double(n)
    var cuts: [Int] = [0]
    for k in 1..<n {
        let expect = Int(Double(k) * band), win = max(2, Int(band * 0.3))
        var best = max(1, expect - win), bestInk = Double.greatestFiniteMagnitude
        let lo = max(1, expect - win), hi = min(y1 - y0 - 2, expect + win)
        guard lo <= hi else { return nil }
        for r in lo...hi where ink[r] < bestInk { bestInk = ink[r]; best = r }
        if bestInk > 0.12 * mx { return nil }                            // no clear gap between these lines: this is one tall line, leave it alone
        cuts.append(best)
    }
    cuts.append(y1 - y0)
    var rects: [CGRect] = []
    for i in 0..<n where cuts[i + 1] - cuts[i] > 6 { rects.append(CGRect(x: x0, y: y0 + cuts[i], width: x1 - x0, height: cuts[i + 1] - cuts[i])) }
    return rects.count == n ? rects : nil
}

/// Reads one cut-out line at three enlargements and returns the lines of the version whose text most of the three agree on (a tie goes to the longest).
private func trReadStrip(_ image: CGImage, _ rect: CGRect) -> [[String: Any]] {
    guard let crop = image.cropping(to: rect) else { return [] }
    let W = Double(image.width), H = Double(image.height)
    var tries: [(text: String, lines: [[String: Any]])] = []
    for scale in [1.5, 2.0, 3.0] {
        let pad = 40
        guard let big = trPadScale(crop, scale: scale, pad: pad), let ls = trReadLines(big, split: false), !ls.isEmpty else { continue }
        let rw = Double(big.width), rh = Double(big.height)
        func mapped(_ d: [String: Any]) -> [String: Any] {
            var o = d
            o["x"] = (Double(rect.minX) + ((d["x"] as? Double ?? 0) * rw - Double(pad)) / scale) / W
            o["y"] = (Double(rect.minY) + ((d["y"] as? Double ?? 0) * rh - Double(pad)) / scale) / H
            o["w"] = ((d["w"] as? Double ?? 0) * rw / scale) / W
            o["h"] = ((d["h"] as? Double ?? 0) * rh / scale) / H
            return o
        }
        let ml = ls.map { l -> [String: Any] in
            var m = mapped(l)
            if let ws = l["words"] as? [[String: Any]] { m["words"] = ws.map { mapped($0) } }
            return m
        }.sorted { ($0["x"] as? Double ?? 0) < ($1["x"] as? Double ?? 0) }
        tries.append((ml.compactMap { $0["text"] as? String }.joined(separator: " "), ml))
    }
    guard !tries.isEmpty else { return [] }
    var best = tries[0]; var bestVotes = 0
    for t in tries {
        let votes = tries.filter { $0.text.lowercased() == t.text.lowercased() }.count
        if votes > bestVotes || (votes == bestVotes && t.text.count > best.text.count) { best = t; bestVotes = votes }
    }
    return best.lines
}

/// One reading of a picture: every line Vision found, with its words and their boxes (0-1, origin top-left), and the other readings Vision considered
/// for the line ("alts"). A word whose position Vision cannot measure is NEVER dropped: its box is estimated from where it sits in the line and it is
/// marked "est", so a quantity or the last word of a line cannot silently disappear from the review.
private func trReadLines(_ image: CGImage, correction: Bool = true, split: Bool = true) -> [[String: Any]]? {
    let request = VNRecognizeTextRequest()
    trConfigure(request)
    if !correction { request.usesLanguageCorrection = false; request.customWords = [] }   // probe/diagnostic option; the app reads with correction on
    let handler = VNImageRequestHandler(cgImage: image, options: [:])
    do { try handler.perform([request]) } catch { return nil }
    var lines: [[String: Any]] = []
    for obs in request.results ?? [] {
        let cands = obs.topCandidates(3)
        guard let top = cands.first else { continue }
        let s = top.string
        let ob = obs.boundingBox
        let total = max(1, s.count)
        var words: [[String: Any]] = []
        var i = s.startIndex
        while i < s.endIndex {
            while i < s.endIndex, s[i].isWhitespace { i = s.index(after: i) }
            if i >= s.endIndex { break }
            var j = i
            while j < s.endIndex, !s[j].isWhitespace { j = s.index(after: j) }
            let text = String(s[i..<j])
            if let r = try? top.boundingBox(for: i..<j) {
                let b = r.boundingBox
                words.append(["text": text, "x": Double(b.minX), "y": Double(1.0 - b.maxY), "w": Double(b.width), "h": Double(b.height)])
            } else {
                let from = Double(s.distance(from: s.startIndex, to: i)) / Double(total)
                let len = Double(text.count) / Double(total)
                words.append(["text": text, "x": Double(ob.minX) + Double(ob.width) * from, "y": Double(1.0 - ob.maxY), "w": Double(ob.width) * len, "h": Double(ob.height), "est": true])
            }
            i = j
        }
        let alts: [[String: Any]] = cands.dropFirst().map { ["t": $0.string, "c": Double($0.confidence)] }
        lines.append(["text": s, "conf": Double(top.confidence), "x": Double(ob.minX), "y": Double(1.0 - ob.maxY), "w": Double(ob.width), "h": Double(ob.height), "words": words, "alts": alts])
    }
    return split ? trSplitTall(lines, image) : lines
}

/// Contrast-limited adaptive histogram equalisation on a grey image: local contrast is lifted tile by tile (so faint or white text on a
/// busy picture stands out) while the clip limit stops flat areas from turning into noise. Tiles blend smoothly (bilinear).
private func trClahe(_ src: [UInt8], _ w: Int, _ h: Int, clip: Double, tiles: Int) -> [UInt8] {
    let tx = max(1, tiles), ty = max(1, tiles)
    let tw = Double(w) / Double(tx), th = Double(h) / Double(ty)
    var luts = [UInt8](repeating: 0, count: tx * ty * 256)
    for j in 0..<ty {
        for i in 0..<tx {
            let x0 = Int(Double(i) * tw), x1 = (i == tx - 1) ? w : Int(Double(i + 1) * tw)
            let y0 = Int(Double(j) * th), y1 = (j == ty - 1) ? h : Int(Double(j + 1) * th)
            var hist = [Int](repeating: 0, count: 256)
            for y in y0..<y1 { for x in x0..<x1 { hist[Int(src[y * w + x])] += 1 } }
            let area = max(1, (x1 - x0) * (y1 - y0))
            let limit = max(1, Int(clip * Double(area) / 256.0))
            var excess = 0
            for b in 0..<256 where hist[b] > limit { excess += hist[b] - limit; hist[b] = limit }
            let add = excess / 256, rem = excess % 256
            for b in 0..<256 { hist[b] += add + (b < rem ? 1 : 0) }
            var cdf = 0
            let base = (j * tx + i) * 256
            for b in 0..<256 {
                cdf += hist[b]
                luts[base + b] = UInt8(min(255, Int(Double(cdf) * 255.0 / Double(area) + 0.5)))
            }
        }
    }
    var out = [UInt8](repeating: 0, count: w * h)
    for y in 0..<h {
        let fy = (Double(y) + 0.5) / th - 0.5
        let j0 = max(0, min(ty - 1, Int(floor(fy)))), j1 = min(ty - 1, j0 + 1)
        let wy = max(0.0, min(1.0, fy - Double(j0)))
        for x in 0..<w {
            let fx = (Double(x) + 0.5) / tw - 0.5
            let i0 = max(0, min(tx - 1, Int(floor(fx)))), i1 = min(tx - 1, i0 + 1)
            let wx = max(0.0, min(1.0, fx - Double(i0)))
            let v = Int(src[y * w + x])
            let a = Double(luts[(j0 * tx + i0) * 256 + v]), b = Double(luts[(j0 * tx + i1) * 256 + v])
            let c = Double(luts[(j1 * tx + i0) * 256 + v]), d = Double(luts[(j1 * tx + i1) * 256 + v])
            let top = a + (b - a) * wx, bot = c + (d - c) * wx
            out[y * w + x] = UInt8(max(0.0, min(255.0, top + (bot - top) * wy)))
        }
    }
    return out
}

@objc(TouchRecipeVideoPlugin)
public class TouchRecipeVideoPlugin: CAPPlugin, CAPBridgedPlugin, PHPickerViewControllerDelegate {
    public let identifier = "TouchRecipeVideoPlugin"
    public let jsName = "TouchRecipeVideo"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "pickVideo", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "extractCandidates", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "recognizeFile", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "spellCheck", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "saveImage", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "deleteFiles", returnType: CAPPluginReturnPromise)
    ]
    private var pendingPick: CAPPluginCall?

    /// Opens the system video picker (no photo-library permission is needed) and copies the chosen recording into the app's temporary folder.
    @objc func pickVideo(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            guard let host = self.bridge?.viewController else { call.reject("The picker could not be shown."); return }
            var config = PHPickerConfiguration()
            config.filter = .videos
            config.selectionLimit = 1
            let picker = PHPickerViewController(configuration: config)
            picker.delegate = self
            self.pendingPick = call
            host.present(picker, animated: true)
        }
    }

    public func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard let call = pendingPick else { return }
        pendingPick = nil
        guard let provider = results.first?.itemProvider, provider.hasItemConformingToTypeIdentifier(UTType.movie.identifier) else {
            call.resolve(["cancelled": true])
            return
        }
        provider.loadFileRepresentation(forTypeIdentifier: UTType.movie.identifier) { url, error in
            guard let url = url else { call.reject(error?.localizedDescription ?? "That video could not be opened."); return }
            let ext = url.pathExtension.isEmpty ? "mov" : url.pathExtension
            let dest = trWorkDir().appendingPathComponent("recording-\(UUID().uuidString).\(ext)")
            do {
                try FileManager.default.copyItem(at: url, to: dest)
                call.resolve(["path": dest.path])
            } catch {
                call.reject("That video could not be copied.")
            }
        }
    }

    /// Cuts the recording into candidate stills (about four a second, at most 400) saved as JPEG files, each with a sharpness score and a
    /// fingerprint. The app picks which stills to read; the rest are deleted.
    @objc func extractCandidates(_ call: CAPPluginCall) {
        guard let path = call.getString("path") else { call.reject("No recording was given."); return }
        let maxEdge = call.getDouble("maxEdge") ?? 1600.0
        let step = call.getDouble("intervalSec") ?? 0.25
        DispatchQueue.global(qos: .userInitiated).async {
            let asset = AVURLAsset(url: URL(fileURLWithPath: path))
            let duration = CMTimeGetSeconds(asset.duration)
            guard duration.isFinite, duration > 0 else { call.reject("That recording could not be read."); return }
            let gen = AVAssetImageGenerator(asset: asset)
            gen.appliesPreferredTrackTransform = true
            gen.maximumSize = CGSize(width: maxEdge, height: maxEdge)
            let interval = max(step, duration / 400.0)
            let tol = CMTime(seconds: interval / 2.0, preferredTimescale: 600)
            gen.requestedTimeToleranceBefore = tol
            gen.requestedTimeToleranceAfter = tol
            let dir = trWorkDir().appendingPathComponent("frames-\(UUID().uuidString)", isDirectory: true)
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            var out: [[String: Any]] = []
            var t = 0.0
            var idx = 0
            while t < duration {
                autoreleasepool {
                    if let cg = try? gen.copyCGImage(at: CMTime(seconds: t, preferredTimescale: 600), actualTime: nil) {
                        let file = dir.appendingPathComponent(String(format: "f%04d.jpg", idx))
                        if trWriteJpeg(cg, file) {
                            out.append(["id": "c\(idx)", "t": t, "file": file.path, "sharp": trSharpness(cg), "fp": trFingerprint(cg), "w": cg.width, "h": cg.height])
                        }
                    }
                }
                t += interval
                idx += 1
            }
            if out.isEmpty { call.reject("No pictures could be taken from that recording."); return }
            call.resolve(["frames": out, "duration": duration, "dir": dir.path])
        }
    }

    /// Reads one still. variant "raw" reads the picture as it is; "clahe" reads a contrast-enhanced grey copy. Returns lines with word boxes
    /// (0-1, origin top-left) and the reader's confidence for each line. Nothing is uploaded.
    /// Asks the phone's own dictionary (UITextChecker, on the device, nothing sent anywhere) whether each word is a word, and what it would guess instead.
    /// The app only accepts a guess that looks like an OCR slip; see engine/spellfix.js.
    @objc func spellCheck(_ call: CAPPluginCall) {
        let words = call.getArray("words", String.self) ?? []
        DispatchQueue.main.async {
            let checker = UITextChecker()
            var items: [[String: Any]] = []
            for w in words {
                let range = NSRange(location: 0, length: (w as NSString).length)
                let miss = checker.rangeOfMisspelledWord(in: w, range: range, startingAt: 0, wrap: false, language: "en_US")
                if miss.location == NSNotFound { items.append(["bad": false, "guesses": [String]()]) }
                else { items.append(["bad": true, "guesses": checker.guesses(forWordRange: miss, in: w, language: "en_US") ?? [String]()]) }
            }
            call.resolve(["items": items])
        }
    }

    @objc func recognizeFile(_ call: CAPPluginCall) {
        guard let path = call.getString("path") else { call.reject("No picture was given."); return }
        let variant = call.getString("variant") ?? "raw"
        let clip = call.getDouble("clip") ?? 2.0
        let tiles = call.getInt("tiles") ?? 8
        DispatchQueue.global(qos: .userInitiated).async {
            guard let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil),
                  let original = CGImageSourceCreateImageAtIndex(src, 0, nil) else { call.reject("That picture could not be opened."); return }
            var image = original
            var mapping: (scale: Double, pad: Double)? = nil          // set when the read picture is a padded and/or enlarged copy: boxes are mapped back to the original
            if variant == "pad" || variant == "up2pad" {
                let scale = variant == "pad" ? 1.0 : 2.0, pad = variant == "pad" ? 150 : 200
                guard let g = trPadScale(original, scale: scale, pad: pad) else { call.reject("The picture could not be prepared."); return }
                image = g; mapping = (scale, Double(pad))
            } else if variant == "flat" {
                let w = original.width, h = original.height
                guard let g = trGrayImage(trFlatten(trGray(original, w, h), w, h), w, h) else { call.reject("The picture could not be cleaned."); return }
                image = g
            } else if variant == "clahe" {
                let w = original.width, h = original.height
                let enhanced = trClahe(trGray(original, w, h), w, h, clip: clip, tiles: tiles)
                guard let g = trGrayImage(enhanced, w, h) else { call.reject("The picture could not be enhanced."); return }
                image = g
            }
            guard var lines = trReadLines(image) else { call.reject("Text recognition failed."); return }
            if let m = mapping { lines = trMapBack(lines, scale: m.scale, pad: m.pad, origW: Double(original.width), origH: Double(original.height), readW: Double(image.width), readH: Double(image.height)) }
            let bytes = ((try? FileManager.default.attributesOfItem(atPath: path))?[.size] as? Int) ?? 0
            call.resolve(["lines": lines, "width": original.width, "height": original.height, "variant": variant, "bytes": bytes])
        }
    }

    /// Writes a picture the app already has (a photo, a rendered PDF page) into the temporary folder so it can be read like a still.
    /// Deleted again with deleteFiles when the review is over.
    @objc func saveImage(_ call: CAPPluginCall) {
        guard let b64 = call.getString("image"), let data = Data(base64Encoded: b64, options: .ignoreUnknownCharacters), UIImage(data: data) != nil else {
            call.reject("The picture could not be read."); return
        }
        let ext = (call.getString("ext") ?? "jpg").lowercased() == "png" ? "png" : "jpg"
        let url = trWorkDir().appendingPathComponent("import-\(UUID().uuidString).\(ext)")
        do { try data.write(to: url); call.resolve(["path": url.path]) } catch { call.reject("The picture could not be saved.") }
    }

    /// Deletes temporary files this plugin made (stills, the copied recording). Anything outside the temporary folder is left alone.
    @objc func deleteFiles(_ call: CAPPluginCall) {
        let root = trWorkDir().standardizedFileURL.path
        var n = 0
        for p in call.getArray("paths", String.self) ?? [] {
            let real = URL(fileURLWithPath: p).standardizedFileURL.path
            if real.hasPrefix(root), FileManager.default.fileExists(atPath: real) {
                if (try? FileManager.default.removeItem(atPath: real)) != nil { n += 1 }
            }
        }
        call.resolve(["deleted": n])
    }
}
'''
# ---- in-app recipe browser: a web page with a box you drag over the recipe, captured by scrolling ----
SWIFT_BROWSER = r'''

// ===== Touch Recipe in-app browser (added by tools/patch_ios.py) =====
/// Opens a web page inside the app. The person drags a box over the whole recipe; Capture scrolls the boxed part of the page and
/// takes overlapping pictures of just that box, which the app then reads like a screen recording. Nothing is uploaded; ads and
/// trackers are blocked with WebKit's own content blocker.
@objc(TouchRecipeBrowserPlugin)
public class TouchRecipeBrowserPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "TouchRecipeBrowserPlugin"
    public let jsName = "TouchRecipeBrowser"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "open", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "openLive", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "copiedLink", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "forgetVisits", returnType: CAPPluginReturnPromise)
    ]

    /// "Delete everything" also forgets which websites were opened in the app. The app's own library lies in the same store under its own name,
    /// "localhost": cookies and stored pages go for all, everything else only for names with a dot in them, which every website has.
    @objc func forgetVisits(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            let store = WKWebsiteDataStore.default(), pages: Set<String> = [WKWebsiteDataTypeCookies, WKWebsiteDataTypeDiskCache, WKWebsiteDataTypeMemoryCache]
            store.removeData(ofTypes: pages, modifiedSince: .distantPast) {
                store.fetchDataRecords(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes()) { records in
                    store.removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(), for: records.filter { $0.displayName.contains(".") }) { call.resolve() }
                }
            }
        }
    }

    /// Was a web address copied? iOS tells that much without showing the words and without its paste notice; the words are read only when the
    /// person taps. `change` counts what was copied on this phone, so one address is offered once.
    @objc func copiedLink(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            let board = UIPasteboard.general, change = board.changeCount
            board.detectPatterns(for: [.probableWebURL]) { result in
                var link = false
                if case .success(let found) = result { link = found.contains(.probableWebURL) }
                DispatchQueue.main.async { call.resolve(["link": link, "change": change]) }
            }
        }
    }

    @objc func open(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            guard let host = self.bridge?.viewController else { call.reject("The browser could not be shown."); return }
            let vc = TRBrowserViewController(startURL: call.getString("url") ?? "", store: call.getBool("store") ?? false, whole: call.getBool("whole") ?? true)
            vc.modalPresentationStyle = .fullScreen
            vc.onFinish = { result in call.resolve(result) }
            host.present(vc, animated: true)
        }
    }

    /// Paste Recipe URL when the page has no recipe data: the same browser, but the person selects the page's own words on the live page
    /// (colour-coded by category) instead of capturing pictures. Nothing is photographed or uploaded.
    @objc func openLive(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            guard let host = self.bridge?.viewController else { call.reject("The browser could not be shown."); return }
            let vc = TRBrowserViewController(startURL: call.getString("url") ?? "", live: true, whole: call.getBool("whole") ?? true, readIt: call.getBool("readIt") ?? false, note: call.getString("note") ?? "")
            vc.modalPresentationStyle = .fullScreen
            vc.onFinish = { result in call.resolve(result) }
            host.present(vc, animated: true)
        }
    }
}

/// Receives what the live page script says (state for the toolbar, short messages for the status line). Weak, so the web view never keeps the screen alive.
final class TRLiveMessageProxy: NSObject, WKScriptMessageHandler {
    weak var owner: TRBrowserViewController?
    init(_ owner: TRBrowserViewController) { self.owner = owner }
    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) { owner?.liveMessage(message.body) }
}

/// Draws the capture box on top of the page. It only takes touches while box mode is on, so the page stays usable otherwise.
final class TRBoxOverlay: UIView {
    var boxRect: CGRect? { didSet { setNeedsDisplay() } }
    var interactive = false
    override init(frame: CGRect) { super.init(frame: frame); backgroundColor = .clear; isOpaque = false }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? { return interactive ? super.hitTest(point, with: event) : nil }
    override func draw(_ rect: CGRect) {
        guard let r = boxRect, let ctx = UIGraphicsGetCurrentContext() else { return }
        let tomato = UIColor(red: 0.81, green: 0.29, blue: 0.15, alpha: 1)
        ctx.setFillColor(tomato.withAlphaComponent(0.12).cgColor)
        ctx.fill(r)
        ctx.setStrokeColor(tomato.cgColor)
        ctx.setLineWidth(3)
        ctx.stroke(r)
        ctx.setFillColor(tomato.cgColor)
        for c in [CGPoint(x: r.minX, y: r.minY), CGPoint(x: r.maxX, y: r.minY), CGPoint(x: r.minX, y: r.maxY), CGPoint(x: r.maxX, y: r.maxY)] {
            ctx.fillEllipse(in: CGRect(x: c.x - 11, y: c.y - 11, width: 22, height: 22))
        }
    }
}

final class TRBrowserViewController: UIViewController, WKNavigationDelegate, UITextFieldDelegate {
    var onFinish: (([String: Any]) -> Void)?
    private let startURL: String
    private var webView: WKWebView!
    private let overlay = TRBoxOverlay()
    private let urlField = UITextField()
    private let boxButton = UIButton(type: .system)
    private let captureButton = UIButton(type: .system)
    private let stopButton = UIButton(type: .system)
    private let status = UILabel()
    private var boxPage: CGRect?          // the box in page coordinates (x across the page, y down the whole page)
    private var anchor = CGPoint.zero      // the corner that stays put while the other is dragged
    private var touch = CGPoint.zero
    private var autoTimer: Timer?
    private var offsetObserver: NSKeyValueObservation?
    private var boxMode = false
    private var capturing = false
    private var stopRequested = false
    private var finished = false
    private var shots: [[String: Any]] = []
    private var shotPaths: [String] = []
    private let green = UIColor(red: 0.122, green: 0.302, blue: 0.227, alpha: 1)
    private let tomato = UIColor(red: 0.81, green: 0.29, blue: 0.15, alpha: 1)

    private let live: Bool                 // live page word selection instead of picture capture
    private let store: Bool                // boxing a store's product or list for the shopping list, not a recipe
    private let undoButton = UIButton(type: .system)
    private let redoButton = UIButton(type: .system)
    private let doneButton = UIButton(type: .system)
    private var liveProxy: TRLiveMessageProxy?
    private var liveSelected = 0
    private let cream = UIColor(red: 0.98, green: 0.96, blue: 0.9, alpha: 1)

    // most recipe pages carry the whole recipe as data: then one tap brings all of it in
    private let wholeButton = UIButton(type: .system)
    private let looksForWhole: Bool
    private var readIt: Bool               // the person asked for this very page: bring it in as soon as it shows a complete recipe
    private let note: String               // what to say first, instead of the usual hint
    private let tools = UIStackView()
    private let progress = UIProgressView(progressViewStyle: .bar)
    private var progressObserver: NSKeyValueObservation?
    private var usual = ""                 // the hint for a page without a recipe of its own
    private var pageTurn = 0               // counts pages, so an answer about the one before is never used
    private var foundWhole = false
    private var atTheDoor = false            // the website is still making sure that a person is reading
    private var reading = false

    init(startURL: String, live: Bool = false, store: Bool = false, whole: Bool = true, readIt: Bool = false, note: String = "") {
        self.startURL = startURL; self.live = live; self.store = store; self.looksForWhole = whole && !store; self.readIt = readIt; self.note = note
        super.init(nibName: nil, bundle: nil)
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    override var prefersStatusBarHidden: Bool { return false }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = green
        let config = WKWebViewConfiguration()
        if live {
            // the page script runs in its own world (the page's scripts cannot see or change it) and talks to us through one message handler
            let proxy = TRLiveMessageProxy(self); liveProxy = proxy
            config.userContentController.add(proxy, contentWorld: .defaultClient, name: "trLive")
            config.userContentController.addUserScript(WKUserScript(source: trLiveScript, injectionTime: .atDocumentEnd, forMainFrameOnly: true, in: .defaultClient))
        }
        webView = WKWebView(frame: .zero, configuration: config)
        webView.navigationDelegate = self
        webView.allowsBackForwardNavigationGestures = !live        // a sideways swipe on the live page selects words; it must not go back
        webView.translatesAutoresizingMaskIntoConstraints = false
        overlay.translatesAutoresizingMaskIntoConstraints = false

        func style(_ b: UIButton, _ title: String, filled: Bool) {
            b.setTitle(title, for: .normal)
            b.titleLabel?.font = UIFont.boldSystemFont(ofSize: 17)
            b.setTitleColor(filled ? .white : green, for: .normal)
            b.backgroundColor = filled ? tomato : UIColor(red: 0.98, green: 0.96, blue: 0.9, alpha: 1)
            b.layer.cornerRadius = 12
            b.heightAnchor.constraint(equalToConstant: 48).isActive = true
            b.contentEdgeInsets = UIEdgeInsets(top: 0, left: 14, bottom: 0, right: 14)
        }
        let close = UIButton(type: .system); style(close, "Close", filled: false)
        close.addTarget(self, action: #selector(closeTapped), for: .touchUpInside)
        let back = UIButton(type: .system); style(back, "Back", filled: false)
        back.addTarget(self, action: #selector(backTapped), for: .touchUpInside)
        urlField.placeholder = "Web address or search"
        // the bar keeps its cream paper when the phone is dark, so the words on it must stay dark too
        urlField.overrideUserInterfaceStyle = .light
        urlField.textColor = UIColor(red: 0.16, green: 0.13, blue: 0.09, alpha: 1)
        urlField.tintColor = green
        urlField.backgroundColor = UIColor(red: 0.98, green: 0.96, blue: 0.9, alpha: 1)
        urlField.layer.cornerRadius = 12
        urlField.autocapitalizationType = .none
        urlField.autocorrectionType = .no
        urlField.keyboardType = .webSearch
        urlField.returnKeyType = .go
        urlField.clearButtonMode = .whileEditing
        urlField.leftView = UIView(frame: CGRect(x: 0, y: 0, width: 10, height: 10)); urlField.leftViewMode = .always
        urlField.delegate = self
        urlField.heightAnchor.constraint(equalToConstant: 48).isActive = true
        let top = UIStackView(arrangedSubviews: [close, back, urlField]); top.axis = .horizontal; top.spacing = 8
        top.translatesAutoresizingMaskIntoConstraints = false

        style(boxButton, "Box", filled: false)
        boxButton.addTarget(self, action: #selector(boxTapped), for: .touchUpInside)
        style(captureButton, "Capture", filled: true)
        captureButton.addTarget(self, action: #selector(captureTapped), for: .touchUpInside)
        captureButton.isEnabled = false; captureButton.alpha = 0.4
        style(stopButton, "Stop", filled: true)
        stopButton.addTarget(self, action: #selector(stopTapped), for: .touchUpInside)
        stopButton.isHidden = true
        status.font = UIFont.systemFont(ofSize: 15, weight: .semibold)
        status.textColor = .white
        status.textAlignment = .center
        status.numberOfLines = 2
        status.text = store ? "Open a product or list page, tap Box, then drag a box over what you want." : "Open the recipe page, tap Box, then drag a box over the whole recipe."
        var bottomButtons: [UIView] = [boxButton, captureButton, stopButton]
        if live {
            // the live toolbar: the box icon, undo, redo and Done (icons, with spoken labels)
            func icon(_ b: UIButton, _ name: String, _ fallback: String, _ label: String, filled: Bool = false) {
                style(b, fallback, filled: filled)
                if let img = UIImage(systemName: name) { b.setTitle(nil, for: .normal); b.setImage(img, for: .normal); b.tintColor = filled ? .white : green }
                b.accessibilityLabel = label
            }
            icon(boxButton, "rectangle.dashed", "Box", "Box tool")
            icon(undoButton, "arrow.uturn.backward", "Undo", "Undo")
            icon(redoButton, "arrow.uturn.forward", "Redo", "Redo")
            icon(doneButton, "checkmark", "Done", "Done: make a recipe from the selected words", filled: true)
            undoButton.addTarget(self, action: #selector(undoTapped), for: .touchUpInside)
            redoButton.addTarget(self, action: #selector(redoTapped), for: .touchUpInside)
            doneButton.addTarget(self, action: #selector(doneTapped), for: .touchUpInside)
            undoButton.isEnabled = false; undoButton.alpha = 0.4; redoButton.isEnabled = false; redoButton.alpha = 0.4
            status.text = "Tap the box icon and drag a box over the recipe, then choose what it is. Swipe right on words to add them, left to remove."
            bottomButtons = [boxButton, undoButton, redoButton, doneButton]
        }
        usual = status.text ?? ""
        if !note.isEmpty { status.text = note }
        let row = UIStackView(arrangedSubviews: bottomButtons); row.axis = .horizontal; row.spacing = 8; row.distribution = .fillEqually
        style(wholeButton, "Bring it in", filled: true)
        wholeButton.accessibilityLabel = "Bring in the recipe on this page"
        wholeButton.addTarget(self, action: #selector(wholeTapped), for: .touchUpInside)
        let bottom = tools; bottom.addArrangedSubview(row); bottom.axis = .vertical; bottom.spacing = 8       // "Bring it in" joins above the tools when there is something to bring
        bottom.translatesAutoresizingMaskIntoConstraints = false
        progress.trackTintColor = .clear; progress.progressTintColor = tomato; progress.isHidden = true
        progress.translatesAutoresizingMaskIntoConstraints = false
        status.translatesAutoresizingMaskIntoConstraints = false

        view.addSubview(top); view.addSubview(webView); view.addSubview(overlay); view.addSubview(progress); view.addSubview(status); view.addSubview(bottom)
        let g = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            top.topAnchor.constraint(equalTo: g.topAnchor, constant: 6), top.leadingAnchor.constraint(equalTo: g.leadingAnchor, constant: 8), top.trailingAnchor.constraint(equalTo: g.trailingAnchor, constant: -8),
            webView.topAnchor.constraint(equalTo: top.bottomAnchor, constant: 6), webView.leadingAnchor.constraint(equalTo: view.leadingAnchor), webView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            webView.bottomAnchor.constraint(equalTo: status.topAnchor, constant: -6),
            progress.topAnchor.constraint(equalTo: webView.topAnchor), progress.leadingAnchor.constraint(equalTo: view.leadingAnchor), progress.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            overlay.topAnchor.constraint(equalTo: webView.topAnchor), overlay.bottomAnchor.constraint(equalTo: webView.bottomAnchor), overlay.leadingAnchor.constraint(equalTo: webView.leadingAnchor), overlay.trailingAnchor.constraint(equalTo: webView.trailingAnchor),
            status.leadingAnchor.constraint(equalTo: g.leadingAnchor, constant: 12), status.trailingAnchor.constraint(equalTo: g.trailingAnchor, constant: -12), status.bottomAnchor.constraint(equalTo: bottom.topAnchor, constant: -6),
            bottom.leadingAnchor.constraint(equalTo: g.leadingAnchor, constant: 8), bottom.trailingAnchor.constraint(equalTo: g.trailingAnchor, constant: -8), bottom.bottomAnchor.constraint(equalTo: g.bottomAnchor, constant: -6)
        ])
        let pan = UIPanGestureRecognizer(target: self, action: #selector(panned(_:)))
        overlay.addGestureRecognizer(pan)
        if live { overlay.isHidden = true }       // the live page draws its own box and colours inside the page
        offsetObserver = webView.scrollView.observe(\.contentOffset, options: [.new]) { [weak self] _, _ in self?.refreshBox() }
        progressObserver = webView.observe(\.estimatedProgress, options: [.new]) { [weak self] w, _ in
            guard let self = self else { return }
            self.progress.isHidden = !w.isLoading || w.estimatedProgress >= 1
            self.progress.setProgress(Float(w.estimatedProgress), animated: false)
        }

        // ads and trackers: WebKit's content blocker, compiled once, then the first page loads
        installBlocker { [weak self] in
            guard let self = self else { return }
            if !self.startURL.isEmpty { self.go(self.startURL) } else { self.go("https://duckduckgo.com/") }
        }
    }

    private func installBlocker(_ done: @escaping () -> Void) {
        let hosts = ["doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "taboola.com", "outbrain.com", "adnxs.com", "criteo.com", "criteo.net",
                     "amazon-adsystem.com", "scorecardresearch.com", "ads-twitter.com", "pubmatic.com", "rubiconproject.com", "openx.net", "moatads.com", "adsrvr.org", "casalemedia.com",
                     "mediavine.com", "adthrive.com", "ezoic.net", "revcontent.com", "quantserve.com", "zemanta.com", "teads.tv", "smartadserver.com", "2mdn.net"]
        var rules: [[String: Any]] = []
        for h in hosts {
            let trigger: [String: Any] = ["url-filter": h.replacingOccurrences(of: ".", with: "\\."), "load-type": ["third-party"]]
            let action: [String: Any] = ["type": "block"]
            rules.append(["trigger": trigger, "action": action])
        }
        let hideTrigger: [String: Any] = ["url-filter": ".*"]
        let hideAction: [String: Any] = ["type": "css-display-none",
            "selector": "ins.adsbygoogle, .adsbygoogle, [id^='google_ads'], [id^='div-gpt-ad'], [class*='mediavine'], [aria-label='Advertisement'], .ad-slot, .advert, .advertisement"]
        rules.append(["trigger": hideTrigger, "action": hideAction])
        guard let data = try? JSONSerialization.data(withJSONObject: rules), let json = String(data: data, encoding: .utf8) else { done(); return }
        WKContentRuleListStore.default().compileContentRuleList(forIdentifier: "TouchRecipeAds", encodedContentRuleList: json) { [weak self] list, _ in
            DispatchQueue.main.async {
                if let list = list { self?.webView.configuration.userContentController.add(list) }   // a failed list just means no blocking
                done()
            }
        }
    }

    private func go(_ text: String) {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if t.isEmpty { return }
        var s = t
        if !(t.lowercased().hasPrefix("http://") || t.lowercased().hasPrefix("https://")) {
            if t.contains(" ") || !t.contains(".") {
                s = "https://duckduckgo.com/?q=" + (t.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? t)
            } else { s = "https://" + t }
        }
        if let u = URL(string: s) { webView.load(URLRequest(url: u)) }
    }

    func textFieldShouldReturn(_ textField: UITextField) -> Bool { textField.resignFirstResponder(); go(textField.text ?? ""); return true }
    func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
        if !urlField.isFirstResponder { urlField.text = webView.url?.absoluteString }
        if foundWhole || atTheDoor { status.text = usual; atTheDoor = false }
        pageTurn += 1; foundWhole = false; showWhole()
    }
    /// Many pages add their data a moment after they appear, so they are asked three times.
    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        progress.isHidden = true
        guard looksForWhole else { return }
        let turn = pageTurn
        for wait in [0.0, 1.2, 3.7] { DispatchQueue.main.asyncAfter(deadline: .now() + wait) { [weak self] in self?.askForWhole(turn) } }
    }
    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        progress.isHidden = true
        if (error as NSError).code != NSURLErrorCancelled { status.text = "This page didn’t open. Check the address and your connection, then try again." }
    }
    private func askForWhole(_ turn: Int) {
        if finished || foundWhole || turn != pageTurn { return }
        webView.evaluateJavaScript(trHasRecipeScript, in: nil, in: .defaultClient) { [weak self] result in
            guard let self = self, turn == self.pageTurn, !self.finished, !self.foundWhole, case .success(let v) = result, let said = v as? String else { return }
            if said == "wait" { self.stillAtTheDoor(turn); return }
            guard said == "yes" else { return }
            self.foundWhole = true; self.showWhole()
            if self.readIt { self.readIt = false; self.wholeTapped(); return }
            self.status.text = self.live ? "Recipe found. Bring it in, or swipe right along its words to pick them." : "Recipe found. One tap brings it in, with its picture."
            UIAccessibility.post(notification: .announcement, argument: "Recipe found")
        }
    }
    /// Some websites first make sure that a person is reading. That passes by itself or with a tap; the page that follows is asked again.
    private func stillAtTheDoor(_ turn: Int) {
        if atTheDoor { return }
        atTheDoor = true; status.text = "One moment: the website is making sure that a person is reading." + (readIt ? " Then the recipe comes in by itself." : "")
        UIAccessibility.post(notification: .announcement, argument: status.text)
        DispatchQueue.main.asyncAfter(deadline: .now() + 20) { [weak self] in
            guard let self = self, self.atTheDoor, turn == self.pageTurn, !self.finished else { return }
            self.status.text = "If the website asks you to tap a box, tap it. Otherwise open the page in Safari, copy the recipe’s words, and paste them in Touch Recipe."
        }
    }
    /// The offer steps aside while words are being picked or a box is drawn.
    private func showWhole() {
        let show = foundWhole && liveSelected == 0 && !boxMode && !capturing
        if show && wholeButton.superview == nil { tools.insertArrangedSubview(wholeButton, at: 0) }
        if !show && wholeButton.superview != nil { tools.removeArrangedSubview(wholeButton); wholeButton.removeFromSuperview() }
    }
    /// Takes the page as it is open here, so a site that shows itself only to a real browser is read just as well.
    @objc private func wholeTapped() {
        if reading || capturing || finished { return }
        reading = true; wholeButton.isEnabled = false; wholeButton.alpha = 0.6; status.text = "Reading the recipe…"
        webView.evaluateJavaScript("document.documentElement.outerHTML", in: nil, in: .defaultClient) { [weak self] result in
            guard let self = self else { return }
            self.reading = false; self.wholeButton.isEnabled = true; self.wholeButton.alpha = 1
            guard case .success(let v) = result, let html = v as? String, !html.isEmpty else { self.status.text = "This page couldn’t be read. Tap the box icon and drag a box over the recipe instead."; return }
            self.finish(["html": html, "url": self.webView.url?.absoluteString ?? "", "title": self.webView.title ?? ""], delete: true)
        }
    }

    @objc private func backTapped() { if webView.canGoBack { webView.goBack() } }
    @objc private func closeTapped() {
        if live && liveSelected > 0 {
            let a = UIAlertController(title: "Leave without making a recipe?", message: "The words you selected will be lost.", preferredStyle: .alert)
            a.addAction(UIAlertAction(title: "Keep selecting", style: .cancel))
            a.addAction(UIAlertAction(title: "Leave", style: .destructive) { [weak self] _ in self?.finish(["cancelled": true], delete: true) })
            present(a, animated: true); return
        }
        if capturing { stopRequested = true }; finish(["cancelled": true], delete: true)
    }

    // ---- live page word selection (the page script is tools/swift/livepage.js; its rules are www/js/engine/livesel.js)
    private func liveRun(_ js: String, _ done: ((Any?) -> Void)? = nil) {
        webView.evaluateJavaScript(js, in: nil, in: .defaultClient) { result in
            if case .success(let v) = result { done?(v) } else { done?(nil) }
        }
    }
    @objc private func undoTapped() { liveRun("window.__trLive && window.__trLive.undo()") }
    @objc private func redoTapped() { liveRun("window.__trLive && window.__trLive.redo()") }
    @objc private func doneTapped() {
        liveRun("JSON.stringify(window.__trLive ? window.__trLive.result() : null)") { [weak self] v in
            guard let self = self else { return }
            guard let s = v as? String, let data = s.data(using: .utf8),
                  let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
                  let lines = obj["lines"] as? [[String: Any]], !lines.isEmpty else {
                self.status.text = "Nothing is selected yet. Tap the box icon, drag over the recipe, then choose what it is."
                return
            }
            self.finish(["lines": lines, "url": obj["url"] ?? "", "title": obj["title"] ?? "", "count": obj["count"] ?? 0], delete: false)
        }
    }
    /// What the page script reports: the toolbar's state, and short messages for the status line.
    func liveMessage(_ body: Any) {
        guard let m = body as? [String: Any], let t = m["type"] as? String else { return }
        if t == "say", let text = m["text"] as? String { status.text = text }
        if t == "state" {
            let canUndo = (m["canUndo"] as? Bool) ?? false, canRedo = (m["canRedo"] as? Bool) ?? false, boxOn = (m["boxMode"] as? Bool) ?? false
            undoButton.isEnabled = canUndo; undoButton.alpha = canUndo ? 1 : 0.4
            redoButton.isEnabled = canRedo; redoButton.alpha = canRedo ? 1 : 0.4
            boxButton.backgroundColor = boxOn ? tomato : cream
            boxButton.tintColor = boxOn ? .white : green; boxButton.setTitleColor(boxOn ? .white : green, for: .normal)
            liveSelected = (m["selected"] as? Int) ?? 0
            showWhole()
        }
    }
    /// Following a link on the live page starts that page afresh, so ask first when words are selected.
    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard live, liveSelected > 0, navigationAction.navigationType == .linkActivated, navigationAction.targetFrame?.isMainFrame ?? true else { decisionHandler(.allow); return }
        let a = UIAlertController(title: "Leave this page?", message: "The words you selected on this page will be lost.", preferredStyle: .alert)
        a.addAction(UIAlertAction(title: "Stay", style: .cancel) { _ in decisionHandler(.cancel) })
        a.addAction(UIAlertAction(title: "Leave", style: .destructive) { _ in decisionHandler(.allow) })
        present(a, animated: true)
    }

    // ---- the box ----
    @objc private func boxTapped() {
        if live { liveRun("window.__trLive && window.__trLive.setBox(!window.__trLive.boxMode)"); return }
        if capturing { return }
        boxMode.toggle(); showWhole()
        overlay.interactive = boxMode
        boxButton.setTitle(boxMode ? "Done" : "Box", for: .normal)
        status.text = boxMode ? (store ? "Drag a box over the product or list. Drag a corner to adjust." : "Drag a box over the whole recipe. The page scrolls as you reach the edge. Drag a corner to adjust.") : (boxPage == nil ? "Tap Box to draw a box." : (store ? "Tap Capture when the box covers it." : "Tap Capture when the box covers the whole recipe."))
    }

    private func viewRect(_ page: CGRect) -> CGRect { return page.offsetBy(dx: 0, dy: -webView.scrollView.contentOffset.y) }
    private func refreshBox() { overlay.boxRect = boxPage.map { viewRect($0) } }

    private func nearestCorner(_ p: CGPoint) -> CGPoint? {
        guard let b = boxPage else { return nil }
        let off = webView.scrollView.contentOffset.y
        let corners = [CGPoint(x: b.minX, y: b.minY), CGPoint(x: b.maxX, y: b.minY), CGPoint(x: b.minX, y: b.maxY), CGPoint(x: b.maxX, y: b.maxY)]
        var best: CGPoint? = nil; var bestD: CGFloat = 44
        for c in corners {
            let d = hypot(c.x - p.x, (c.y - off) - p.y)
            if d < bestD { bestD = d; best = CGPoint(x: b.minX == c.x ? b.maxX : b.minX, y: b.minY == c.y ? b.maxY : b.minY) }
        }
        return best
    }

    @objc private func panned(_ g: UIPanGestureRecognizer) {
        let p = g.location(in: overlay)
        switch g.state {
        case .began:
            let off = webView.scrollView.contentOffset.y
            if let a = nearestCorner(p) { anchor = a } else { anchor = CGPoint(x: p.x, y: p.y + off) }
            touch = p
            startAutoScroll(); updateBox()
        case .changed:
            touch = p; updateBox()
        case .ended, .cancelled, .failed:
            stopAutoScroll(); updateBox()
            let ok = (boxPage?.height ?? 0) > 60 && (boxPage?.width ?? 0) > 60
            captureButton.isEnabled = ok; captureButton.alpha = ok ? 1 : 0.4
            if !ok { boxPage = nil; refreshBox() }
        default: break
        }
    }

    private func updateBox() {
        let off = webView.scrollView.contentOffset.y
        let cx = max(0, min(webView.bounds.width, touch.x)), cy = touch.y + off
        boxPage = CGRect(x: min(anchor.x, cx), y: min(anchor.y, cy), width: abs(anchor.x - cx), height: abs(anchor.y - cy))
        refreshBox()
    }

    private func startAutoScroll() {
        autoTimer?.invalidate()
        autoTimer = Timer.scheduledTimer(withTimeInterval: 1.0 / 60.0, repeats: true) { [weak self] _ in
            guard let self = self else { return }
            let sv = self.webView.scrollView
            let h = self.webView.bounds.height, edge: CGFloat = 90
            var speed: CGFloat = 0
            if self.touch.y < edge { speed = -(edge - self.touch.y) / 5 } else if self.touch.y > h - edge { speed = (self.touch.y - (h - edge)) / 5 }
            if speed == 0 { return }
            let maxOff = max(0, sv.contentSize.height - h)
            let next = max(0, min(maxOff, sv.contentOffset.y + speed))
            if next != sv.contentOffset.y { sv.setContentOffset(CGPoint(x: sv.contentOffset.x, y: next), animated: false); self.updateBox() }
        }
    }
    private func stopAutoScroll() { autoTimer?.invalidate(); autoTimer = nil }

    // ---- capture ----
    @objc private func stopTapped() { stopRequested = true; status.text = "Stopping…" }

    @objc private func captureTapped() {
        guard let box = boxPage, !capturing else { return }
        boxMode = false; overlay.interactive = false; boxButton.setTitle("Box", for: .normal)
        capturing = true; stopRequested = false; shots = []; shotPaths = []; showWhole()
        stopButton.isHidden = false; captureButton.isEnabled = false; captureButton.alpha = 0.4; boxButton.isEnabled = false
        status.text = "Capturing… the page will scroll by itself."
        // sticky headers, cookie banners and floating players would repeat in every picture, so they are hidden while capturing
        let hide = "(function(){window.__trHidden=[];document.querySelectorAll('body *').forEach(function(e){var s=getComputedStyle(e);if(s.position==='fixed'||s.position==='sticky'){window.__trHidden.push([e,e.style.visibility]);e.style.setProperty('visibility','hidden','important');}});return window.__trHidden.length;})()"
        webView.evaluateJavaScript(hide) { [weak self] _, _ in self?.captureStep(box: box, index: 0, offset: box.minY) }
    }

    private func endCapture(success: Bool) {
        webView.evaluateJavaScript("(function(){(window.__trHidden||[]).forEach(function(p){p[0].style.visibility=p[1];});window.__trHidden=[];})()", completionHandler: nil)
        capturing = false; stopButton.isHidden = true; boxButton.isEnabled = true; showWhole()
        captureButton.isEnabled = boxPage != nil; captureButton.alpha = boxPage != nil ? 1 : 0.4
        if success && !shots.isEmpty {
            finish(["files": shots, "url": webView.url?.absoluteString ?? "", "title": webView.title ?? ""], delete: false)
        } else {
            for p in shotPaths { try? FileManager.default.removeItem(atPath: p) }
            shots = []; shotPaths = []
            status.text = "Capture stopped. Nothing was kept. Adjust the box or tap Capture to try again."
        }
    }

    private func captureStep(box: CGRect, index: Int, offset: CGFloat) {
        if stopRequested || finished { endCapture(success: false); return }
        let sv = webView.scrollView
        let h = webView.bounds.height
        let maxOff = max(0, sv.contentSize.height - h)
        let target = max(0, min(maxOff, offset))
        status.text = "Capturing picture \(index + 1)…"
        sv.setContentOffset(CGPoint(x: sv.contentOffset.x, y: target), animated: true)
        // wait for the scroll to settle and lazy images to arrive, at a steady pace
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.9) { [weak self] in
            guard let self = self else { return }
            if self.stopRequested || self.finished { self.endCapture(success: false); return }
            let actual = self.webView.scrollView.contentOffset.y
            let y1 = max(0, box.minY - actual), y2 = min(h, box.maxY - actual)
            let w = box.width
            func next() {
                let reachedBottom = actual >= maxOff - 1
                let covered = actual + y2 >= box.maxY - 1
                if covered || reachedBottom || index >= 40 { self.endCapture(success: true); return }
                self.captureStep(box: box, index: index + 1, offset: actual + h * 0.72)
            }
            if y2 - y1 < 40 { next(); return }
            let cfg = WKSnapshotConfiguration()
            cfg.rect = CGRect(x: box.minX, y: y1, width: w, height: y2 - y1)
            cfg.snapshotWidth = NSNumber(value: Double(min(1600, w * UIScreen.main.scale)))
            self.webView.takeSnapshot(with: cfg) { image, _ in
                DispatchQueue.main.async {
                    if self.stopRequested || self.finished { self.endCapture(success: false); return }
                    guard let image = image, let data = image.jpegData(compressionQuality: 0.85) else { self.status.text = "A picture could not be taken."; self.endCapture(success: false); return }
                    let url = trWorkDir().appendingPathComponent("browser-\(UUID().uuidString).jpg")
                    do { try data.write(to: url) } catch { self.endCapture(success: false); return }
                    self.shotPaths.append(url.path)
                    let scale = image.scale
                    self.shots.append(["path": url.path, "width": Int(image.size.width * scale), "height": Int(image.size.height * scale)])
                    next()
                }
            }
        }
    }

    private func finish(_ result: [String: Any], delete: Bool) {
        if finished { return }
        finished = true
        stopAutoScroll(); offsetObserver = nil; progressObserver = nil
        if live { webView.configuration.userContentController.removeScriptMessageHandler(forName: "trLive", contentWorld: .defaultClient); liveProxy = nil }
        if delete { for p in shotPaths { try? FileManager.default.removeItem(atPath: p) } }
        let cb = onFinish; onFinish = nil
        dismiss(animated: true) { cb?(result) }
    }
}
'''

SWIFT_SPEECH = r'''

// ===== Touch Recipe Cook Mode read-aloud and voice control (added by tools/patch_ios.py) =====
/// Text-to-speech (AVSpeechSynthesizer, on device, best installed voice or the one the person chose, reports the word being spoken) and
/// optional voice control (SFSpeechRecognizer listening for the wake word "Recipe"). The microphone is only started by startListening() and is
/// stopped by stopListening(), when the app goes to the background, and when the recognizer keeps failing. Recognition is on the device when
/// iOS supports it for the language; if that fails twice the plugin says so and falls back to Apple's speech servers (reported in listenState).
/// Nothing is recorded or stored by Touch Recipe. Diagnostics (input level, recognizer errors) are sent to the screen only.
///
/// While listening, ONE audio engine serves both the microphone and (experimental, on by default, switchable) the voice. With echo cancellation on,
/// the voice is synthesised to audio buffers (AVSpeechSynthesizer.write) and played through that same engine with voice processing enabled, so iOS can
/// subtract the phone's own voice from the microphone. Recognition requests are swapped on the running engine, so a restart never leaves a gap.
/// A crash guard (UserDefaults flags) turns echo cancellation off by itself if a previous attempt crashed the app.
private final class TRLevelMeter {
    private var last = Date.distantPast
    private var peak: Float = 0
    func feed(_ buffer: AVAudioPCMBuffer, emit: (Double) -> Void) {
        let n = Int(buffer.frameLength)
        var m: Float = 0
        if let ch = buffer.floatChannelData?[0] { for i in 0..<n { m = max(m, abs(ch[i])) } }
        else if let ch = buffer.int16ChannelData?[0] { for i in 0..<n { m = max(m, Float(abs(Int(ch[i]))) / 32768) } }
        peak = max(peak, m)
        let now = Date()
        if now.timeIntervalSince(last) >= 0.25 { last = now; let p = peak; peak = 0; emit(Double(min(1, p * 4))) }
    }
}

private final class TRSlot {
    let id: Int
    let request: SFSpeechAudioBufferRecognitionRequest
    let onDevice: Bool
    var task: SFSpeechRecognitionTask?
    init(id: Int, request: SFSpeechAudioBufferRecognitionRequest, onDevice: Bool) { self.id = id; self.request = request; self.onDevice = onDevice }
}

@objc(TouchRecipeSpeechPlugin)
public class TouchRecipeSpeechPlugin: CAPPlugin, CAPBridgedPlugin, AVSpeechSynthesizerDelegate {
    public let identifier = "TouchRecipeSpeechPlugin"
    public let jsName = "TouchRecipeSpeech"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "speak", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "pauseSpeaking", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "resumeSpeaking", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "stopSpeaking", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "listVoices", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "personalVoiceStatus", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "requestPersonalVoice", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "voiceStatus", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "requestVoicePermissions", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "startListening", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "stopListening", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "restartListening", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "openSettings", returnType: CAPPluginReturnPromise)
    ]

    private let synth = AVSpeechSynthesizer()
    private var utterance: AVSpeechUtterance?
    private var utteranceId = 0

    // shared audio engine (microphone tap + optional voice playback)
    private var engine: AVAudioEngine?
    private var player: AVAudioPlayerNode?
    private var playerFormat: AVAudioFormat?
    private var tapInstalled = false
    private var echoWanted = true
    private var echoActive = false
    private var echoConfirmed = false
    private let routeLock = NSLock()
    private var routed: [SFSpeechAudioBufferRecognitionRequest] = []
    private let meter = TRLevelMeter()

    // recognition
    private var recognizer: SFSpeechRecognizer?
    private var active: TRSlot?
    private var slotCounter = 0
    private var wantListening = false      // the web app asked for listening and has not asked to stop
    private var suspended = false          // listening is paused by an interruption and resumes when it ends
    private var failures: [Date] = []
    private var serverFallback = false     // on-device recognition failed; Apple's speech servers are used instead (and the screen says so)
    private var onDeviceFailures = 0

    // voice played through our own engine (echo cancellation)
    private var engineSpeech: AVSpeechUtterance?
    private var pendingBuffers = 0
    private var synthDone = false
    private var framesScheduled = 0
    private var marks: [(frame: Int, loc: Int, len: Int)] = []
    private var lastMark = -1
    private var rangeTimer: Timer?
    private var audioWatchdog: DispatchWorkItem?
    private var gotAudio = false
    private var echoPlaybackBroken = false

    private let flagStart = "tr_echo_start_pending"
    private let flagPlay = "tr_echo_play_pending"
    private let flagCrashed = "tr_echo_crashed"

    public override func load() {
        synth.delegate = self
        let nc = NotificationCenter.default
        nc.addObserver(self, selector: #selector(appBackgrounded), name: UIApplication.didEnterBackgroundNotification, object: nil)
        nc.addObserver(self, selector: #selector(audioInterrupted(_:)), name: AVAudioSession.interruptionNotification, object: nil)
        nc.addObserver(self, selector: #selector(routeChanged(_:)), name: .AVAudioEngineConfigurationChange, object: nil)
    }

    deinit { NotificationCenter.default.removeObserver(self) }

    // MARK: audio session
    /// Listening needs record+play; reading alone only needs playback and ducks other audio. The default mode is kept so the
    /// voice is not run through phone-call processing unless echo cancellation (voice processing) is switched on.
    private func configureSession() {
        let s = AVAudioSession.sharedInstance()
        do {
            if wantListening {
                if s.category != .playAndRecord || s.mode != .default { try s.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker, .allowBluetoothA2DP, .duckOthers]) }
            } else {
                if s.category != .playback || s.mode != .spokenAudio { try s.setCategory(.playback, mode: .spokenAudio, options: [.duckOthers]) }
            }
            try s.setActive(true)
        } catch { }
    }

    private func releaseSessionIfIdle() {
        if wantListening { return }
        if synth.isSpeaking || engineSpeech != nil { configureSession(); return }
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    // MARK: voices
    private func rank(_ v: AVSpeechSynthesisVoice) -> Int {
        if #available(iOS 16.0, *), v.quality == .premium { return 2 }
        return v.quality == .enhanced ? 1 : 0
    }

    private func isPersonal(_ v: AVSpeechSynthesisVoice) -> Bool {
        if #available(iOS 17.0, *) { return v.voiceTraits.contains(.isPersonalVoice) }
        return false
    }

    /// Voices fit for reading a recipe: the device language (or English), without the novelty and legacy voices; plus the person's own Personal Voices (iOS 17, once allowed).
    private func usableVoices() -> [AVSpeechSynthesisVoice] {
        let all = AVSpeechSynthesisVoice.speechVoices().filter { v in
            let id = v.identifier.lowercased()
            return !id.contains("speech.synthesis.voice") && !id.contains("eloquence") && !id.contains("ttsbundle.siri_novelty")
        }
        let lang = String(AVSpeechSynthesisVoice.currentLanguageCode().prefix(2))
        let mine = all.filter { $0.language.hasPrefix(lang) }
        let base = mine.isEmpty ? all.filter { $0.language.hasPrefix("en") } : mine
        let personal = AVSpeechSynthesisVoice.speechVoices().filter { v in isPersonal(v) && !base.contains(where: { $0.identifier == v.identifier }) }
        return base + personal
    }

    private static let preferred = ["ava", "evan", "zoe", "samantha", "allison", "nicky", "joelle", "tom", "daniel", "serena", "kate", "oliver", "karen", "moira", "tessa", "lee", "fiona"]

    private func bestVoice() -> AVSpeechSynthesisVoice? {
        let current = AVSpeechSynthesisVoice.currentLanguageCode()
        func score(_ v: AVSpeechSynthesisVoice) -> Int {
            let name = v.name.lowercased()
            let pref = TouchRecipeSpeechPlugin.preferred.firstIndex(where: { name.hasPrefix($0) }).map { 40 - $0 } ?? 0
            return rank(v) * 1000 + (v.language == current ? 200 : 0) + pref
        }
        return usableVoices().filter { !isPersonal($0) }.max { score($0) < score($1) } ?? AVSpeechSynthesisVoice(language: current)   // a Personal Voice is only used when the person picks it
    }

    @objc func listVoices(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            let best = self.bestVoice()
            let voices = self.usableVoices().sorted { a, b in
                if self.isPersonal(a) != self.isPersonal(b) { return self.isPersonal(a) }
                if self.rank(a) != self.rank(b) { return self.rank(a) > self.rank(b) }
                return a.name < b.name
            }.map { v -> [String: Any] in
                let q = self.isPersonal(v) ? "personal" : (self.rank(v) == 2 ? "premium" : (self.rank(v) == 1 ? "enhanced" : "standard"))
                return ["id": v.identifier, "name": v.name, "language": v.language, "quality": q]
            }
            call.resolve(["voices": voices, "best": best?.identifier ?? "", "hasEnhanced": voices.contains { ($0["quality"] as? String) != "standard" }])
        }
    }

    @available(iOS 17.0, *)
    private func personalName(_ s: AVSpeechSynthesizer.PersonalVoiceAuthorizationStatus) -> String {
        switch s {
        case .authorized: return "authorized"
        case .denied: return "denied"
        case .notDetermined: return "notDetermined"
        default: return "unsupported"
        }
    }

    /// Personal Voice (iOS 17): the status of the app's permission to read in a voice the person made in Settings.
    @objc func personalVoiceStatus(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            if #available(iOS 17.0, *) { call.resolve(["status": self.personalName(AVSpeechSynthesizer.personalVoiceAuthorizationStatus)]) }
            else { call.resolve(["status": "unsupported"]) }
        }
    }

    @objc func requestPersonalVoice(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            if #available(iOS 17.0, *) {
                AVSpeechSynthesizer.requestPersonalVoiceAuthorization { status in DispatchQueue.main.async { call.resolve(["status": self.personalName(status)]) } }
            } else { call.resolve(["status": "unsupported"]) }
        }
    }

    private func makeUtterance(_ text: String, _ voiceId: String) -> AVSpeechUtterance {
        let u = AVSpeechUtterance(string: text)
        u.voice = (voiceId.isEmpty ? nil : AVSpeechSynthesisVoice(identifier: voiceId)) ?? bestVoice()
        u.rate = 0.48                      // a little under the default: clear and conversational for instructions
        u.pitchMultiplier = 1.0
        u.preUtteranceDelay = 0.05
        return u
    }

    // MARK: text to speech
    @objc func speak(_ call: CAPPluginCall) {
        let text = call.getString("text") ?? ""
        let id = call.getInt("id") ?? 0
        let voiceId = call.getString("voice") ?? ""
        DispatchQueue.main.async {
            self.stopSpeechNow()
            if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { call.resolve(); return }
            let u = self.makeUtterance(text, voiceId)
            self.utterance = u
            self.utteranceId = id
            if self.wantListening && self.echoActive && !self.echoPlaybackBroken, let e = self.engine, e.isRunning, self.player != nil {
                self.speakViaEngine(u)        // played by our engine, so the microphone can cancel it out
            } else {
                self.configureSession()
                self.synth.speak(u)
            }
            call.resolve()
        }
    }

    @objc func pauseSpeaking(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            if self.engineSpeech != nil { self.player?.pause(); self.notifyListeners("speechState", data: ["id": self.utteranceId, "state": "paused"]) }
            else { _ = self.synth.pauseSpeaking(at: .word) }
            call.resolve()
        }
    }

    @objc func resumeSpeaking(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            if self.engineSpeech != nil { self.player?.play(); self.notifyListeners("speechState", data: ["id": self.utteranceId, "state": "speaking"]) }
            else { _ = self.synth.continueSpeaking() }
            call.resolve()
        }
    }

    @objc func stopSpeaking(_ call: CAPPluginCall) {
        DispatchQueue.main.async { self.stopSpeechNow(); self.releaseSessionIfIdle(); call.resolve() }
    }

    private func stopSpeechNow() {
        utterance = nil
        stopEngineSpeech()
        if synth.isSpeaking || synth.isPaused { synth.stopSpeaking(at: .immediate) }
    }

    private func speechEvent(_ u: AVSpeechUtterance, _ state: String) {
        DispatchQueue.main.async {
            guard u === self.utterance, u !== self.engineSpeech else { return }   // engine-played speech reports its own state
            self.notifyListeners("speechState", data: ["id": self.utteranceId, "state": state])
            if state == "idle" { self.utterance = nil; self.releaseSessionIfIdle() }
        }
    }

    public func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didStart utterance: AVSpeechUtterance) { speechEvent(utterance, "speaking") }
    public func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didContinue utterance: AVSpeechUtterance) { speechEvent(utterance, "speaking") }
    public func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didPause utterance: AVSpeechUtterance) { speechEvent(utterance, "paused") }
    public func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) { speechEvent(utterance, "idle") }
    public func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) { speechEvent(utterance, "idle") }
    public func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, willSpeakRangeOfSpeechString characterRange: NSRange, utterance: AVSpeechUtterance) {
        DispatchQueue.main.async {
            if utterance === self.engineSpeech {
                // synthesis runs ahead of playback: remember how much audio existed when this word came up, and show it when playback reaches that point
                self.marks.append((frame: self.framesScheduled, loc: characterRange.location, len: characterRange.length))
                return
            }
            guard utterance === self.utterance else { return }
            self.notifyListeners("speechRange", data: ["id": self.utteranceId, "location": characterRange.location, "length": characterRange.length])
        }
    }

    // MARK: speech played through our own engine
    private func floatBuffer(_ b: AVAudioPCMBuffer) -> AVAudioPCMBuffer? {
        if b.format.commonFormat == .pcmFormatFloat32 && !b.format.isInterleaved { return b }
        guard let fmt = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: b.format.sampleRate, channels: b.format.channelCount, interleaved: false),
              let conv = AVAudioConverter(from: b.format, to: fmt),
              let out = AVAudioPCMBuffer(pcmFormat: fmt, frameCapacity: b.frameLength) else { return nil }
        var consumed = false
        var err: NSError?
        conv.convert(to: out, error: &err) { _, status in
            if consumed { status.pointee = .noDataNow; return nil }
            consumed = true; status.pointee = .haveData; return b
        }
        return err == nil ? out : nil
    }

    private func speakViaEngine(_ u: AVSpeechUtterance) {
        engineSpeech = u
        pendingBuffers = 0; synthDone = false; framesScheduled = 0; marks = []; lastMark = -1; gotAudio = false
        configureSession()
        UserDefaults.standard.set(true, forKey: flagPlay)       // cleared when playback completes; still set at the next start means it crashed
        let dog = DispatchWorkItem { [weak self] in
            guard let self = self, self.engineSpeech === u, !self.gotAudio else { return }
            // no audio arrived (a voice that cannot be rendered to buffers): use normal playback and stop trying
            self.echoPlaybackBroken = true
            self.notifyListeners("recognizerNote", data: ["code": 0, "domain": "Touch Recipe", "message": "Echo-cancelling playback did not start; using normal playback", "benign": false, "onDevice": true])
            self.stopEngineSpeech()
            if self.synth.isSpeaking { self.synth.stopSpeaking(at: .immediate) }
            let again = self.makeUtterance(u.speechString, "")
            again.voice = u.voice
            self.utterance = again
            self.synth.speak(again)
        }
        audioWatchdog = dog
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.5, execute: dog)
        synth.write(u) { [weak self] buffer in
            DispatchQueue.main.async { self?.engineBuffer(buffer, u) }
        }
    }

    private func engineBuffer(_ buffer: AVAudioBuffer, _ u: AVSpeechUtterance) {
        guard u === engineSpeech, let pcm = buffer as? AVAudioPCMBuffer else { return }
        if pcm.frameLength == 0 { synthDone = true; checkEngineSpeechDone(u); return }
        guard let fb = floatBuffer(pcm), let e = engine, let p = player, e.isRunning else { return }
        if !gotAudio { gotAudio = true; audioWatchdog?.cancel() }
        if playerFormat == nil || playerFormat!.sampleRate != fb.format.sampleRate || playerFormat!.channelCount != fb.format.channelCount {
            p.stop()
            e.disconnectNodeOutput(p)
            e.connect(p, to: e.mainMixerNode, format: fb.format)
            playerFormat = fb.format
        }
        framesScheduled += Int(fb.frameLength)
        pendingBuffers += 1
        p.scheduleBuffer(fb, completionCallbackType: .dataPlayedBack) { [weak self] _ in
            DispatchQueue.main.async {
                guard let self = self, self.engineSpeech === u else { return }
                self.pendingBuffers -= 1
                self.checkEngineSpeechDone(u)
            }
        }
        if !p.isPlaying {
            p.play()
            notifyListeners("speechState", data: ["id": utteranceId, "state": "speaking"])
            rangeTimer?.invalidate()
            rangeTimer = Timer.scheduledTimer(withTimeInterval: 0.04, repeats: true) { [weak self] _ in self?.tickRange() }
        }
    }

    private func tickRange() {
        guard let p = player, p.isPlaying, let fmt = playerFormat, !marks.isEmpty, let nt = p.lastRenderTime, let pt = p.playerTime(forNodeTime: nt) else { return }
        let played = Int(pt.sampleTime) + Int(fmt.sampleRate * 0.05)
        var idx = -1
        for (i, m) in marks.enumerated() { if m.frame <= played { idx = i } else { break } }
        if idx >= 0 && idx != lastMark {
            lastMark = idx
            notifyListeners("speechRange", data: ["id": utteranceId, "location": marks[idx].loc, "length": marks[idx].len])
        }
    }

    private func checkEngineSpeechDone(_ u: AVSpeechUtterance) {
        guard u === engineSpeech, synthDone, pendingBuffers <= 0 else { return }
        UserDefaults.standard.set(false, forKey: flagPlay)
        stopEngineSpeech()
        if utterance === u { utterance = nil }
        notifyListeners("speechState", data: ["id": utteranceId, "state": "idle"])
        releaseSessionIfIdle()
    }

    /// Stops speech that is being played through our engine (no event; callers send their own). Safe to call any time.
    private func stopEngineSpeech() {
        audioWatchdog?.cancel(); audioWatchdog = nil
        rangeTimer?.invalidate(); rangeTimer = nil
        guard engineSpeech != nil else { return }
        engineSpeech = nil
        player?.stop()
        if synth.isSpeaking { synth.stopSpeaking(at: .immediate) }
        marks = []
        UserDefaults.standard.set(false, forKey: flagPlay)
    }

    // MARK: permissions
    private func micState() -> String {
        if #available(iOS 17.0, *) {
            switch AVAudioApplication.shared.recordPermission {
            case .granted: return "granted"
            case .denied: return "denied"
            default: return "prompt"
            }
        }
        switch AVAudioSession.sharedInstance().recordPermission {
        case .granted: return "granted"
        case .denied: return "denied"
        default: return "prompt"
        }
    }

    private func speechState() -> String {
        switch SFSpeechRecognizer.authorizationStatus() {
        case .authorized: return "granted"
        case .denied, .restricted: return "denied"
        default: return "prompt"
        }
    }

    private func makeRecognizer() -> SFSpeechRecognizer? {
        if recognizer == nil { recognizer = SFSpeechRecognizer(locale: Locale(identifier: "en-US")) }
        return recognizer
    }

    private func statusPayload() -> [String: Any] {
        let r = makeRecognizer()
        let m = micState(), sp = speechState()
        let permission = (m == "granted" && sp == "granted") ? "granted" : ((m == "denied" || sp == "denied") ? "denied" : "prompt")
        return ["available": r != nil && (r?.isAvailable ?? false), "permission": permission, "mic": m, "speech": sp, "onDevice": r?.supportsOnDeviceRecognition ?? false,
                "echoCrashed": UserDefaults.standard.bool(forKey: flagCrashed)]
    }

    @objc func voiceStatus(_ call: CAPPluginCall) { DispatchQueue.main.async { call.resolve(self.statusPayload()) } }

    @objc func requestVoicePermissions(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            let askSpeech = {
                SFSpeechRecognizer.requestAuthorization { _ in DispatchQueue.main.async { call.resolve(self.statusPayload()) } }
            }
            if self.micState() != "prompt" { askSpeech(); return }
            let done: (Bool) -> Void = { _ in DispatchQueue.main.async { if self.micState() == "granted" { askSpeech() } else { call.resolve(self.statusPayload()) } } }
            if #available(iOS 17.0, *) { AVAudioApplication.requestRecordPermission(completionHandler: done) }
            else { AVAudioSession.sharedInstance().requestRecordPermission(done) }
        }
    }

    @objc func openSettings(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            guard let url = URL(string: UIApplication.openSettingsURLString) else { call.reject("Settings could not be opened."); return }
            UIApplication.shared.open(url) { ok in if ok { call.resolve() } else { call.reject("Settings could not be opened.") } }
        }
    }

    // MARK: the shared engine
    /// Headphones or earbuds on the output: the phone's voice cannot reach the microphone, so no echo cancellation (and its processed sound) is needed.
    /// A Bluetooth speaker looks like headphones to iOS, so only wired headphones and Bluetooth devices named like earphones count.
    private func headphonesConnected() -> Bool {
        let outs = AVAudioSession.sharedInstance().currentRoute.outputs
        return outs.contains { o in
            if o.portType == .headphones { return true }
            guard o.portType == .bluetoothA2DP || o.portType == .bluetoothHFP || o.portType == .bluetoothLE else { return false }
            let n = o.portName.lowercased()
            return ["airpods", "beats", "buds", "headphone", "headset", "earphone", "earbud", "pods"].contains { n.contains($0) }
        }
    }
    private var headphonesNow = false
    /// Feeds each microphone buffer to every live recognition request (called on the audio thread).
    private func route(_ buffer: AVAudioPCMBuffer) {
        var b = buffer
        if buffer.format.channelCount > 1, let src = buffer.floatChannelData, let fmt = AVAudioFormat(standardFormatWithSampleRate: buffer.format.sampleRate, channels: 1),
           let out = AVAudioPCMBuffer(pcmFormat: fmt, frameCapacity: buffer.frameLength), let dst = out.floatChannelData {
            out.frameLength = buffer.frameLength
            memcpy(dst[0], src[0], Int(buffer.frameLength) * MemoryLayout<Float>.size)     // voice processing can deliver several channels; recognition takes one
            b = out
        }
        routeLock.lock(); let rs = routed; routeLock.unlock()
        for r in rs { r.append(b) }
        if !echoConfirmed { echoConfirmed = true; DispatchQueue.main.async { UserDefaults.standard.set(false, forKey: self.flagStart) } }
        meter.feed(b) { [weak self] level in DispatchQueue.main.async { self?.notifyListeners("inputLevel", data: ["level": level]) } }
    }

    private func buildEngine(voiceProcessing: Bool) throws {
        let e = AVAudioEngine()
        if voiceProcessing { try e.inputNode.setVoiceProcessingEnabled(true) }      // echo cancellation: subtracts what this engine plays from the microphone
        let input = e.inputNode
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else { throw NSError(domain: "TouchRecipe", code: 2) }
        input.installTap(onBus: 0, bufferSize: 2048, format: format) { [weak self] buffer, _ in self?.route(buffer) }
        let p = AVAudioPlayerNode()
        e.attach(p)
        e.prepare()
        do { try e.start() } catch { input.removeTap(onBus: 0); throw error }
        engine = e; player = p; playerFormat = nil; tapInstalled = true; echoActive = voiceProcessing; echoConfirmed = !voiceProcessing
    }

    private func ensureEngine() throws {
        if let e = engine, e.isRunning { return }
        teardownEngine()
        configureSession()
        let ud = UserDefaults.standard
        if ud.bool(forKey: flagStart) || ud.bool(forKey: flagPlay) {           // the previous echo-cancelling attempt never finished: the app was killed or crashed
            ud.set(true, forKey: flagCrashed); ud.set(false, forKey: flagStart); ud.set(false, forKey: flagPlay)
        }
        headphonesNow = headphonesConnected()
        if echoWanted && !headphonesNow && !ud.bool(forKey: flagCrashed) {
            ud.set(true, forKey: flagStart); ud.synchronize()
            do { try buildEngine(voiceProcessing: true); return } catch { ud.set(false, forKey: flagStart); teardownEngine() }
        }
        try buildEngine(voiceProcessing: false)
    }

    private func teardownEngine() {
        stopEngineSpeech()
        if let e = engine {
            if e.isRunning { e.stop() }
            if tapInstalled { e.inputNode.removeTap(onBus: 0) }
        }
        tapInstalled = false; engine = nil; player = nil; playerFormat = nil; echoActive = false
        routeLock.lock(); routed.removeAll(); routeLock.unlock()
        UserDefaults.standard.set(false, forKey: flagStart)
    }

    // MARK: listening
    @objc func startListening(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            guard self.micState() == "granted", self.speechState() == "granted" else { call.reject("Microphone and speech recognition access are needed for voice control."); return }
            guard let r = self.makeRecognizer(), r.isAvailable else { call.reject("Speech recognition is not available right now. Check your connection and try again."); return }
            self.echoWanted = call.getBool("echoCancel") ?? true
            if call.getBool("retryEcho") == true { UserDefaults.standard.set(false, forKey: self.flagCrashed) }
            self.wantListening = true
            self.suspended = false
            self.failures.removeAll()
            self.serverFallback = false
            self.onDeviceFailures = 0
            self.echoPlaybackBroken = false
            do {
                try self.swapSlot()
                call.resolve(["onDevice": r.supportsOnDeviceRecognition, "echoCancel": self.echoActive, "headphones": self.headphonesNow, "echoCrashed": UserDefaults.standard.bool(forKey: self.flagCrashed)])
            } catch {
                self.wantListening = false
                self.dropListening()
                self.releaseSessionIfIdle()
                call.reject("The microphone could not be started. Another app or call may be using it.")
            }
        }
    }

    @objc func stopListening(_ call: CAPPluginCall) {
        DispatchQueue.main.async { self.endListening(reason: "stopped", message: nil); call.resolve() }
    }

    /// Swaps in a fresh recognition request (empty transcript) on the running engine. The new request is receiving audio before the old one
    /// is closed, so there is no moment without a listener. The web app calls this after each accepted command, every 10 seconds when quiet,
    /// when the transcript has grown long, and when the microphone looks stalled.
    @objc func restartListening(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            guard self.wantListening, !self.suspended else { call.resolve(); return }
            do { try self.swapSlot(); call.resolve() } catch {
                self.endListening(reason: "error", message: "Voice control stopped because the microphone could not restart.")
                call.reject("The microphone could not restart.")
            }
        }
    }

    private func makeSlot() throws -> TRSlot {
        guard let r = makeRecognizer() else { throw NSError(domain: "TouchRecipe", code: 1) }
        let req = SFSpeechAudioBufferRecognitionRequest()
        req.shouldReportPartialResults = true
        req.contextualStrings = ["Recipe", "next step", "previous step", "repeat that", "repeat the step", "stop"]
        if #available(iOS 16.0, *) { req.addsPunctuation = false }
        let onDevice = r.supportsOnDeviceRecognition && !serverFallback
        req.requiresOnDeviceRecognition = onDevice                  // never leaves the phone unless this failed and the screen has said so
        slotCounter += 1
        let slot = TRSlot(id: slotCounter, request: req, onDevice: onDevice)
        routeLock.lock(); routed.append(req); routeLock.unlock()
        slot.task = r.recognitionTask(with: req) { [weak self, weak slot] result, error in
            DispatchQueue.main.async { if let me = self, let s = slot { me.recognized(result, error, s) } }
        }
        return slot
    }

    private func stopSlot(_ s: TRSlot) {
        routeLock.lock(); routed.removeAll { $0 === s.request }; routeLock.unlock()
        s.request.endAudio()
        s.task?.cancel(); s.task = nil
    }

    private func swapSlot() throws {
        try ensureEngine()
        let old = active
        let new = try makeSlot()
        active = new
        if let o = old { stopSlot(o) }
        notifyListeners("listenState", data: ["listening": true, "onDevice": new.onDevice, "session": new.id, "echoCancel": echoActive, "headphones": headphonesNow])
    }

    private func recognized(_ result: SFSpeechRecognitionResult?, _ error: Error?, _ slot: TRSlot) {
        guard slot === active, wantListening else { return }
        if let result = result {
            onDeviceFailures = 0
            // segments carry each word's time in the audio, which stays put when iOS rewrites or trims the running text
            let segs: [[String: Any]] = result.bestTranscription.segments.map { ["t": $0.substring, "ts": $0.timestamp, "d": $0.duration] }
            notifyListeners("transcript", data: ["text": result.bestTranscription.formattedString, "final": result.isFinal, "session": slot.id, "segments": segs])
        }
        if error == nil && !(result?.isFinal ?? false) { return }
        // The request ended (silence timeout, the recognizer's time limit, or an error): start a new one while listening is wanted.
        if let err = error as NSError? {
            let benign = err.code == 1110 || err.code == 216 || err.code == 301     // no speech detected / request finished / cancelled
            notifyListeners("recognizerNote", data: ["code": err.code, "domain": err.domain, "message": err.localizedDescription, "benign": benign, "onDevice": slot.onDevice])
            if !benign {
                let dictationOff = err.code == 201 || err.code == 1101 || err.code == 1107
                if dictationOff {
                    endListening(reason: "error", message: "Voice control needs Dictation. Turn it on in Settings > General > Keyboard > Enable Dictation, then try again.")
                    return
                }
                failures.append(Date())
                failures = failures.filter { Date().timeIntervalSince($0) < 30 }
                if slot.onDevice {
                    onDeviceFailures += 1
                    if onDeviceFailures >= 2 { serverFallback = true }   // the next request uses Apple's speech servers; listenState says onDevice:false
                }
                if failures.count >= 4 {
                    endListening(reason: "error", message: "Voice control stopped because speech recognition keeps failing (\(err.domain) \(err.code)). Tap the microphone to try again.")
                    return
                }
            }
        }
        if suspended { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { [weak self] in
            guard let self = self, self.wantListening, !self.suspended, self.active === slot else { return }
            do { try self.swapSlot() } catch {
                self.endListening(reason: "error", message: "Voice control stopped because the microphone could not restart.")
            }
        }
    }

    /// Releases the microphone, the recognizer and the engine. Safe to call repeatedly.
    private func dropListening() {
        if let a = active { stopSlot(a); active = nil }
        teardownEngine()
    }

    private func endListening(reason: String, message: String?) {
        let was = wantListening
        wantListening = false
        suspended = false
        dropListening()
        releaseSessionIfIdle()
        if was || reason != "stopped" {
            var d: [String: Any] = ["listening": false, "reason": reason]
            if let m = message { d["message"] = m }
            notifyListeners("listenState", data: d)
        }
    }

    // MARK: lifecycle
    @objc private func appBackgrounded() {
        DispatchQueue.main.async {
            self.stopSpeechNow()
            self.notifyListeners("speechState", data: ["id": self.utteranceId, "state": "idle"])
            if self.wantListening { self.endListening(reason: "background", message: nil) } else { self.releaseSessionIfIdle() }
        }
    }

    @objc private func audioInterrupted(_ note: Notification) {
        DispatchQueue.main.async {
            guard let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt, let type = AVAudioSession.InterruptionType(rawValue: raw) else { return }
            if type == .began {
                if self.wantListening {
                    self.suspended = true
                    self.dropListening()
                    self.notifyListeners("listenState", data: ["listening": false, "reason": "interrupted"])
                }
            } else if self.wantListening && self.suspended {
                let opts = AVAudioSession.InterruptionOptions(rawValue: (note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt) ?? 0)
                guard opts.contains(.shouldResume), UIApplication.shared.applicationState == .active else { return }
                self.suspended = false
                do { try self.swapSlot() } catch { self.endListening(reason: "error", message: "Voice control stopped because the microphone could not restart.") }
            }
        }
    }

    /// Headphones plugged in or out, Bluetooth connected: the engine stops itself; rebuild it and start a fresh request on the new route.
    @objc private func routeChanged(_ note: Notification) {
        DispatchQueue.main.async {
            guard let e = self.engine, (note.object as AnyObject?) === e, self.wantListening, !self.suspended else { return }
            self.stopSpeechNow()
            self.notifyListeners("speechState", data: ["id": self.utteranceId, "state": "idle"])
            self.dropListening()
            do { try self.swapSlot() } catch { self.endListening(reason: "error", message: "Voice control stopped because the microphone changed and could not restart.") }
        }
    }
}
'''

delegate = APP / "AppDelegate.swift"
src = delegate.read_text()
if "TouchRecipeOcrPlugin" not in src:
    if "import Vision" not in src:
        src = src.replace("import Capacitor", "import Capacitor\nimport Speech\nimport Vision\nimport PDFKit\nimport AVFoundation\nimport PhotosUI\nimport UniformTypeIdentifiers\nimport ImageIO\nimport CoreGraphics\nimport WebKit", 1)
    pdf_images = "\n".join(l for l in (ROOT / "tools" / "swift" / "PdfImages.swift").read_text().split("\n") if not l.startswith("import "))
    live_js = live_bundle()
    swift_live = '\n// ===== Live page word selection script (built by tools/livebundle.py from www/js/engine/livesel.js + tools/swift/livepage.js) =====\nlet trLiveScript = #\"\"\"\n' + live_js + '\"\"\"#\n'
    has_recipe = (ROOT / "app" / "src" / "main" / "assets" / "hasrecipe.js").read_text()
    assert '"""#' not in has_recipe
    swift_live += '\n// ===== Does the open page carry a complete recipe as data? (app/src/main/assets/hasrecipe.js, shared with the Android app) =====\nlet trHasRecipeScript = #\"\"\"\n' + has_recipe + '\"\"\"#\n'
    delegate.write_text(src.rstrip() + "\n" + SWIFT + "\n" + pdf_images + "\n" + SWIFT_BROWSER + "\n" + SWIFT_SPEECH + "\n" + swift_live)

# ---- what Apple wants declared: which protected calls are used and why. Nothing is collected and nobody is tracked. ----
# File dates and sizes: the Filesystem plugin, only for files in the app's own folders. UserDefaults: the voice control's crash guard, only its own flags.
(APP / "PrivacyInfo.xcprivacy").write_bytes(plistlib.dumps({
    "NSPrivacyTracking": False, "NSPrivacyTrackingDomains": [], "NSPrivacyCollectedDataTypes": [],
    "NSPrivacyAccessedAPITypes": [
        {"NSPrivacyAccessedAPIType": "NSPrivacyAccessedAPICategoryFileTimestamp", "NSPrivacyAccessedAPITypeReasons": ["C617.1"]},
        {"NSPrivacyAccessedAPIType": "NSPrivacyAccessedAPICategoryUserDefaults", "NSPrivacyAccessedAPITypeReasons": ["CA92.1"]}]}))
project = ROOT / "ios" / "App" / "App.xcodeproj" / "project.pbxproj"
x = project.read_text()
if "PrivacyInfo.xcprivacy" not in x:
    REF, USE = "7A0C5EC2F00D00000000A001", "7A0C5EC2F00D00000000A002"
    for beside, line in [
        ("50379B222058CBB4000EE86E /* capacitor.config.json */ = {isa = PBXFileReference;", f'{REF} /* PrivacyInfo.xcprivacy */ = {{isa = PBXFileReference; lastKnownFileType = text.xml; path = PrivacyInfo.xcprivacy; sourceTree = "<group>"; }};'),
        ("50379B232058CBB4000EE86E /* capacitor.config.json in Resources */ = {isa = PBXBuildFile;", f"{USE} /* PrivacyInfo.xcprivacy in Resources */ = {{isa = PBXBuildFile; fileRef = {REF} /* PrivacyInfo.xcprivacy */; }};"),
        ("50379B222058CBB4000EE86E /* capacitor.config.json */,", f"{REF} /* PrivacyInfo.xcprivacy */,"),
        ("50379B232058CBB4000EE86E /* capacitor.config.json in Resources */,", f"{USE} /* PrivacyInfo.xcprivacy in Resources */,")]:
        assert x.count(beside) == 1, f"the Xcode project looks different than expected: {beside}"
        at = x.rindex("\n", 0, x.index(beside)) + 1
        indent = x[at:x.index(beside)]
        x = x[:at] + indent + line + "\n" + x[at:]
    project.write_text(x)
assert project.read_text().count("PrivacyInfo.xcprivacy") == 6, "the privacy file is not part of the app"

# The oldest iPhone the app can start on. Its pages read recipes with look-behind patterns, which Safari's engine only knows since iOS 16.4: on anything older the whole
# program would be refused and the screen stay empty. Capacitor's own setting says 14.0, and the App Store would offer the app there.
OLDEST = "16.4"
project.write_text(re.sub(r"IPHONEOS_DEPLOYMENT_TARGET = [0-9.]+;", f"IPHONEOS_DEPLOYMENT_TARGET = {OLDEST};", project.read_text()))
assert f"IPHONEOS_DEPLOYMENT_TARGET = {OLDEST};" in project.read_text(), "the oldest iOS version was not set"

story = APP / "Base.lproj" / "Main.storyboard"
t = story.read_text()
if 'customClass="CAPBridgeViewController" customModule="Capacitor"' in t:
    t = t.replace('customClass="CAPBridgeViewController" customModule="Capacitor"', 'customClass="MainViewController" customModule="App" customModuleProvider="target"')
    story.write_text(t)
assert "MainViewController" in story.read_text(), "Main.storyboard was not pointed at MainViewController"
assert "TouchRecipeOcrPlugin" in delegate.read_text() and "TouchRecipeVideoPlugin" in delegate.read_text() and "TouchRecipeBrowserPlugin" in delegate.read_text() and "touchRecipeExtractPdfImages" in delegate.read_text(), "AppDelegate.swift was not patched"
assert "TouchRecipeSpeechPlugin" in delegate.read_text() and "NSSpeechRecognitionUsageDescription" in pl_path.read_text(), "the read-aloud / voice control bridge was not installed"
assert "trLiveScript" in delegate.read_text() and "openLive" in delegate.read_text(), "the live page word selection was not installed"
assert "let trHasRecipeScript" in delegate.read_text(), "the in-app browser cannot tell whether a page carries a recipe"

print("iOS project patched; AppIcon is opaque RGB 1024x1024; text-recognition bridge installed.")
