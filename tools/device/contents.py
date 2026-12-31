#!/usr/bin/env python3
"""What is in an APK, without its signature: size, processors, the commit it was built from, and one checksum over every file inside.

    tools/device/contents.py app.apk [other.apk]

Every computer signs a build for trying out with a throw-away key of its own, so two files are never the same byte for byte. With two of them this says whether
everything inside is: whether the file somebody is handed is the one that was tried on the virtual phones."""
import hashlib, re, sys, zipfile


def inside(path):
    with zipfile.ZipFile(path) as z:
        assert z.testzip() is None, f"{path} is damaged"
        files = {i.filename: hashlib.sha256(z.read(i)).hexdigest() for i in z.infolist() if not re.fullmatch(r"META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))", i.filename)}
        commit = next((m[1].decode() for n in files if n.endswith("version-control-info.textproto") for m in [re.search(rb'revision: "([0-9a-f]+)"', z.read(n))] if m), "not written in it")
    whole = hashlib.sha256("\n".join(f"{n} {h}" for n, h in sorted(files.items())).encode()).hexdigest()
    print(f"CONTENTS {path}: {len(files)} files, processors {sorted({n.split('/')[1] for n in files if n.startswith('lib/')})}, commit {commit}, contents {whole}")
    return files


if __name__ == "__main__":
    seen = [inside(p) for p in sys.argv[1:3]]
    if len(seen) == 2:
        a, b = seen; other = sorted(n for n in a.keys() | b.keys() if a.get(n) != b.get(n))
        print(f"SAME: all {len(a)} files inside are identical" if not other else f"DIFFERENT: {len(other)} of {len(a.keys() | b.keys())}: {', '.join(other[:20])}"); sys.exit(bool(other))
