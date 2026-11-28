#!/usr/bin/env python3
"""Run after `npx cap add ios` + `npx cap sync ios` (the portfolio TestFlight launcher does this when the file exists).
Portrait-only iPhone, hidden status bar (the artwork is full-bleed), export compliance, an OPAQUE app icon
(no alpha channel), a green launch screen, and the on-device text-recognition bridge (Apple Vision + PDFKit) that powers
Scan a Recipe and PDF import, and the screen-recording import bridge (video picker, still extraction, two reads per still). The shared www/ folder is NOT edited; only the generated copy in ios/ is patched."""
import json
import plistlib
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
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
pl["NSCameraUsageDescription"] = "Touch Recipe uses the camera to photograph a recipe or add a photo to one."
pl["NSPhotoLibraryUsageDescription"] = "Touch Recipe lets you choose a photo or scan for a recipe from your library."
pl["NSPhotoLibraryAddUsageDescription"] = "Touch Recipe can save recipe photos you take."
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
        CAPPluginMethod(name: "renderPdfPage", returnType: CAPPluginReturnPromise)
    ]

    private func recognize(_ image: CGImage) -> String {
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = true
        let handler = VNImageRequestHandler(cgImage: image, options: [:])
        do { try handler.perform([request]) } catch { return "" }
        var lines: [String] = []
        for observation in request.results ?? [] {
            if let top = observation.topCandidates(1).first { lines.append(top.string) }
        }
        return lines.joined(separator: "\n")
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
            call.resolve(["text": text])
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
            for i in 0..<count {
                guard let page = doc.page(at: i) else { continue }
                var text = forceOcr ? "" : (page.string ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if text.count < 40 {
                    // a scanned page has no text layer: render it and recognise the picture
                    let box = page.bounds(for: .mediaBox)
                    let scale = 1800.0 / max(box.width, box.height)
                    let size = CGSize(width: box.width * scale, height: box.height * scale)
                    let rendered = page.thumbnail(of: size, for: .mediaBox)
                    if let cg = rendered.cgImage { text = self.recognize(cg) }
                }
                parts.append(text)
            }
            call.resolve(["text": parts.joined(separator: "\n\n"), "pages": count])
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
    @objc func recognizeFile(_ call: CAPPluginCall) {
        guard let path = call.getString("path") else { call.reject("No picture was given."); return }
        let variant = call.getString("variant") ?? "raw"
        let clip = call.getDouble("clip") ?? 2.0
        let tiles = call.getInt("tiles") ?? 8
        DispatchQueue.global(qos: .userInitiated).async {
            guard let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil),
                  let original = CGImageSourceCreateImageAtIndex(src, 0, nil) else { call.reject("That picture could not be opened."); return }
            var image = original
            if variant == "clahe" {
                let w = original.width, h = original.height
                let enhanced = trClahe(trGray(original, w, h), w, h, clip: clip, tiles: tiles)
                guard let g = trGrayImage(enhanced, w, h) else { call.reject("The picture could not be enhanced."); return }
                image = g
            }
            let request = VNRecognizeTextRequest()
            request.recognitionLevel = .accurate
            request.usesLanguageCorrection = true
            let handler = VNImageRequestHandler(cgImage: image, options: [:])
            do { try handler.perform([request]) } catch { call.reject("Text recognition failed."); return }
            var lines: [[String: Any]] = []
            for obs in request.results ?? [] {
                guard let top = obs.topCandidates(1).first else { continue }
                let s = top.string
                var words: [[String: Any]] = []
                var i = s.startIndex
                while i < s.endIndex {
                    while i < s.endIndex, s[i].isWhitespace { i = s.index(after: i) }
                    if i >= s.endIndex { break }
                    var j = i
                    while j < s.endIndex, !s[j].isWhitespace { j = s.index(after: j) }
                    if let r = try? top.boundingBox(for: i..<j) {
                        let b = r.boundingBox
                        words.append(["text": String(s[i..<j]), "x": Double(b.minX), "y": Double(1.0 - b.maxY), "w": Double(b.width), "h": Double(b.height)])
                    }
                    i = j
                }
                let b = obs.boundingBox
                lines.append(["text": s, "conf": Double(top.confidence), "x": Double(b.minX), "y": Double(1.0 - b.maxY), "w": Double(b.width), "h": Double(b.height), "words": words])
            }
            call.resolve(["lines": lines, "width": image.width, "height": image.height, "variant": variant])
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
delegate = APP / "AppDelegate.swift"
src = delegate.read_text()
if "TouchRecipeOcrPlugin" not in src:
    if "import Vision" not in src:
        src = src.replace("import Capacitor", "import Capacitor\nimport Vision\nimport PDFKit\nimport AVFoundation\nimport PhotosUI\nimport UniformTypeIdentifiers\nimport ImageIO", 1)
    delegate.write_text(src.rstrip() + "\n" + SWIFT)
story = APP / "Base.lproj" / "Main.storyboard"
t = story.read_text()
if 'customClass="CAPBridgeViewController" customModule="Capacitor"' in t:
    t = t.replace('customClass="CAPBridgeViewController" customModule="Capacitor"', 'customClass="MainViewController" customModule="App" customModuleProvider="target"')
    story.write_text(t)
assert "MainViewController" in story.read_text(), "Main.storyboard was not pointed at MainViewController"
assert "TouchRecipeOcrPlugin" in delegate.read_text() and "TouchRecipeVideoPlugin" in delegate.read_text(), "AppDelegate.swift was not patched"

print("iOS project patched; AppIcon is opaque RGB 1024x1024; text-recognition bridge installed.")
