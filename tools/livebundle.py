#!/usr/bin/env python3
"""The script injected into the in-app browser's page for live word selection (see tools/livebundle.cjs, which builds the same text for the
browser tests; tests/livesel.test.mjs checks the two are identical). The pure rules (www/js/engine/livesel.js) and the category picker (www/js/engine/catpicker.js), `export` removed, come first,
then the page-side code (tools/swift/livepage.js), all in one function so nothing leaks into the page's own scripts."""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def bundle() -> str:
    def strip(f: str) -> str:
        return re.sub(r"^export ", "", (ROOT / f).read_text(encoding="utf-8"), flags=re.M)

    rules = strip("www/js/engine/livesel.js") + "\n" + strip("www/js/engine/catpicker.js")
    page = (ROOT / "tools/swift/livepage.js").read_text(encoding="utf-8")
    js = f'(function(){{\n"use strict";\nif (window.__trLive) return;\n{rules}\n{page}\n}})();\n'
    assert '"""' not in js, "the page script must be safe inside a Swift raw string"
    return js


if __name__ == "__main__":
    import sys
    sys.stdout.write(bundle())
