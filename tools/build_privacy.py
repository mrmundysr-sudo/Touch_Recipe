#!/usr/bin/env python3
"""Writes docs/store/privacy-policy.html, the page for the website, from the text both apps show (app/src/main/assets/privacy.json).

    python3 tools/build_privacy.py           write it, and copy the text to www/privacy.json
    python3 tools/build_privacy.py --check   fail when a copy is behind
"""
import html
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TEXT, PHONE, PAGE = ROOT / "app/src/main/assets/privacy.json", ROOT / "www/privacy.json", ROOT / "docs/store/privacy-policy.html"


def page(t):
    e = html.escape
    parts = "\n".join(f"<h2>{e(s['title'])}</h2>\n" + "\n".join(f"<p>{e(x)}</p>" for x in s["text"]) for s in t["sections"])
    return f"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Touch Recipe: {e(t['title'])}</title>
<style>
:root {{ color-scheme: light dark; --page: #f6efe0; --card: #fdf6e8; --ink: #2b2620; --heading: #17452f; --lead: #b3321c; --line: #dccba6; }}
@media (prefers-color-scheme: dark) {{ :root {{ --page: #17261f; --card: #1f332a; --ink: #f1e9d8; --heading: #f6edd9; --lead: #f0937c; --line: #41574a; }} }}
body {{ margin: 0; background: var(--page); color: var(--ink); font: 18px/1.6 Georgia, "Times New Roman", serif; }}
main {{ max-width: 42rem; margin: 0 auto; padding: 2.5rem 1.25rem 4rem; }}
h1 {{ color: var(--heading); font-size: 2.1rem; line-height: 1.2; margin: 0 0 .25rem; }}
h2 {{ color: var(--heading); font-size: 1.25rem; line-height: 1.3; margin: 2rem 0 .5rem; padding-top: 1.5rem; border-top: 1px solid var(--line); }}
p {{ margin: 0 0 .8rem; }}
.lead {{ color: var(--lead); font-size: 1.35rem; font-style: italic; margin-top: 1.5rem; }}
.of {{ opacity: .8; }}
</style>
</head>
<body>
<main>
<h1>{e(t['title'])}</h1>
<p class="of">{e(t['of'])}. {e(t['date'])}.</p>
<p class="lead">{e(t['lead'])}</p>
<p>{e(t['short'])}</p>
{parts}
</main>
</body>
</html>
"""


text = TEXT.read_text(encoding="utf-8")
wanted = {PHONE: text, PAGE: page(json.loads(text))}
if "--check" in sys.argv:
    behind = [str(p.relative_to(ROOT)) for p, t in wanted.items() if not p.exists() or p.read_text(encoding="utf-8") != t]
    sys.exit(f"Run tools/build_privacy.py: {', '.join(behind)} is behind." if behind else 0)
for p, t in wanted.items():
    p.write_text(t, encoding="utf-8")
