#!/usr/bin/env python3
"""Collects the license texts of everything both apps ship, for the "Open-source notices" page.

    python3 -I tools/build_licenses.py [folder with extra texts]

Google's libraries carry the notices of the parts they are made of (third_party_licenses.txt). Those are read from the
Gradle cache, so run a release build first and run this again after changing a dependency. The other texts are kept in
the licenses folder and only listed here. Nothing is fetched.
"""
import glob, hashlib, json, os, sys, zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ANDROID = os.path.join(ROOT, "app/src/main/assets/licenses")
WEB = os.path.join(ROOT, "www/licenses")
CACHE = os.path.expanduser("~/.gradle/caches/modules-2/files-2.1")

OFL = "SIL Open Font License 1.1"


def fonts(printed):
    """The reserved names "Source" and "Playfair Display" may only be used for the unchanged files, so our smaller copies have names of their own."""
    def also(name):
        return f"; smaller copies for printing, named {name}" if printed else ""
    return [
        ("Playfair Display", "Titles" + also("Recipe Display"), OFL, "PlayfairDisplay-OFL.txt"),
        ("Source Sans 3", "Text" + also("Recipe Sans"), OFL, "SourceSans3-OFL.txt"),
        ("Source Serif 4", "Family stories and cooking steps, as smaller copies named Recipe Serif", OFL, "SourceSerif4-OFL.txt"),
        ("Caveat", "Handwriting", OFL, "Caveat-OFL.txt"),
    ]


ANDROID_PARTS = fonts(True) + [
    ("AndroidX, Jetpack Compose, Room and CameraX", "The app's foundation", "Apache License 2.0", "Apache-2.0.txt"),
    ("Kotlin and its coroutines and serialization libraries", "The app's foundation", "Apache License 2.0", "Apache-2.0.txt"),
    ("Google ML Kit text recognition and barcode scanning", "Reads pictures and barcodes on the phone", "ML Kit terms of service, with the notices below", "google-libraries.txt"),
    ("jsoup", "Reads recipe pages", "MIT License", "jsoup-MIT.txt"),
    ("PdfBox-Android", "Reads PDF files", "Apache License 2.0, with the notices of its parts", "PdfBox-Android.txt"),
    ("Bouncy Castle", "Used by PdfBox-Android", "Bouncy Castle License (MIT style)", "BouncyCastle.txt"),
    ("JSpecify, javax.inject", "Used by the libraries above", "Apache License 2.0", "Apache-2.0.txt"),
]
WEB_PARTS = fonts(False) + [("Capacitor", "The app's foundation on iPhone", "MIT License", "Capacitor-MIT.txt")]


def google():
    """Every notice once, with the names of all parts it belongs to."""
    texts, names, apache = {}, {}, None
    wanted = ("com.google.mlkit", "com.google.android.gms", "com.google.android.odml")
    for group in wanted:
        for aar in sorted(glob.glob(f"{CACHE}/{group}/**/*.aar", recursive=True)):
            with zipfile.ZipFile(aar) as z:
                if "third_party_licenses.json" not in z.namelist():
                    continue
                raw = z.read("third_party_licenses.txt")
                for name, at in json.loads(z.read("third_party_licenses.json")).items():
                    text = raw[at["start"]:at["start"] + at["length"]].decode("utf-8", "replace").strip()
                    key = hashlib.sha1(text.encode()).hexdigest()
                    texts[key] = text
                    names.setdefault(key, set()).add(name)
                    if name == "AndroidX activity library":
                        apache = text
    if not texts:
        sys.exit("No Google libraries in the Gradle cache. Build the app once, then run this again.")
    order = sorted(texts, key=lambda k: min(n.lower() for n in names[k]))
    rule = "=" * 72
    out = ["Google's libraries for reading text and barcodes, and the open-source parts they are made of.\n"
           "ML Kit is used under https://developers.google.com/ml-kit/terms\n"]
    out += [f"{rule}\n{', '.join(sorted(names[k], key=str.lower))}\n{rule}\n\n{texts[k]}\n" for k in order]
    return "\n".join(out), apache, sum(len(n) for n in names.values()), len(texts)


def write(folder, name, text):
    with open(os.path.join(folder, name), "w", encoding="utf-8") as f:
        f.write(text.rstrip() + "\n")


def main():
    notices, apache, parts, texts = google()
    write(ANDROID, "google-libraries.txt", notices)
    if apache:
        write(ANDROID, "Apache-2.0.txt", apache)
    for folder, listed in ((ANDROID, ANDROID_PARTS), (WEB, WEB_PARTS)):
        missing = sorted({f for *_, f in listed if not os.path.isfile(os.path.join(folder, f))})
        if missing:
            sys.exit(f"Missing in {folder}: {', '.join(missing)}")
        write(folder, "index.json", json.dumps([dict(zip(("name", "use", "license", "file"), p)) for p in listed], ensure_ascii=False, indent=1))
    print(f"{parts} parts of Google's libraries, {texts} different texts")


if __name__ == "__main__":
    main()
