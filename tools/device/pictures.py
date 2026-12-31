#!/usr/bin/env python3
"""Prints pictures into a build log as text, small enough to read back, for places where nothing else can be fetched from.
    pictures.py print <folder> [height [quality]]      pictures.py read <log file> <folder>"""
import base64, glob, io, os, re, sys


def show(folder, height=1000, quality=62):
    from PIL import Image
    for f in sorted(glob.glob(os.path.join(folder, "*.png"))):
        im = Image.open(f).convert("RGB"); k = min(1, height / im.height); im = im.resize((round(im.width * k), round(im.height * k)), Image.LANCZOS)
        b = io.BytesIO(); im.save(b, "JPEG", quality=quality, optimize=True); t = base64.b64encode(b.getvalue()).decode()
        print("PICTURE-BEGIN", os.path.basename(f)[:-4])
        for i in range(0, len(t), 4000):
            print(t[i:i + 4000])
        print("PICTURE-END", flush=True)


def read(log, folder):
    os.makedirs(folder, exist_ok=True); name, parts, n = None, [], 0
    for line in open(log, encoding="utf8", errors="replace"):
        line = re.sub(r"^\S*\d{4}-\d\d-\d\dT[\d:.]+Z ", "", line.rstrip("\n"))
        if line.startswith("PICTURE-BEGIN "):
            name, parts = line.split(" ", 1)[1].strip(), []
        elif line.startswith("PICTURE-END") and name:
            open(os.path.join(folder, name + ".jpg"), "wb").write(base64.b64decode("".join(parts))); n += 1; name = None
        elif name:
            parts.append(line.strip())
    print(n, "pictures in", folder)


if __name__ == "__main__":
    show(sys.argv[2], *(int(x) for x in sys.argv[3:5])) if sys.argv[1] == "print" else read(sys.argv[2], sys.argv[3])
