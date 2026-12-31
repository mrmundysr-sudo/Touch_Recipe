#!/usr/bin/env python3
"""Is everything one backup says also in another one? Values, order of the lines, and every picture byte by byte.
    same.py <the first backup> <the backup made after it was brought in>
The second may say more (this version keeps things 1.5.1 did not know); it may not say less, and nothing may be different."""
import json, sys, zipfile

# what a backup says about itself, and settings each app has for its own phone
OWN = {"exportedAt", "appVersion", "version", "preferences"}


def lost(a, b, way):
    """What the first says and the second does not. Nothing, an empty text, no stars and "not there" are the same."""
    if a in (None, "", 0, False, [], {}) and b in (None, "", 0, False, [], {}):
        return []
    if isinstance(a, dict) and isinstance(b, dict):
        return [x for k, v in a.items() if way or k not in OWN for x in lost(v, b.get(k), f"{way}.{k}")]
    if isinstance(a, list) and isinstance(b, list):
        key = next((k for k in ("id", "k", "date") if a and all(isinstance(x, dict) and k in x for x in a + b)), None)
        if key and way.count(".") == 1:                                                   # a table: every row by its name; it may hold more rows now
            there = {(x.get("kind"), x[key]): x for x in b}
            return [x for r in a for x in (lost(r, there[(r.get("kind"), r[key])], f"{way}[{r.get('title') or r.get('name') or r[key]}]") if (r.get("kind"), r[key]) in there else [f"{way}[{r[key]}] is not there"])]
        return [f"{way}: {len(a)} lines are now {len(b)}"] if len(a) != len(b) else [x for i, (p, q) in enumerate(zip(a, b)) for x in lost(p, q, f"{way}[{i}]")]
    if isinstance(a, str) and isinstance(b, str) and a[:1] in "{[" and a != b:            # the shopping list keeps its lines as JSON inside JSON
        try:
            return lost(json.loads(a), json.loads(b), way)
        except ValueError:
            pass
    return [] if a == b else [f"{way}: {json.dumps(a, ensure_ascii=False)[:90]} is now {json.dumps(b, ensure_ascii=False)[:90]}"]


def compare(first, second):
    """(what was compared, what is missing or different)"""
    with zipfile.ZipFile(first) as a, zipfile.ZipFile(second) as b:
        wrong, names = [], [n for n in a.namelist() if n.startswith("photos/")]; there = set(b.namelist()); said = {}
        for file in ("data.json", "shopping.json"):
            x, y = json.loads(a.read(file)), json.loads(b.read(file)); wrong += lost(x, y, ""); said.update({k: len(v) for k, v in x.items() if isinstance(v, list)})
        wrong += [f"{n} is missing or different" for n in names if n not in there or a.read(n) != b.read(n)]
        lines = sum(len(r["ingredients"]) + len(r["directions"]) for r in json.loads(a.read("data.json"))["recipes"])
        return f"{said['recipes']} recipes with {lines} lines, {len(names)} pictures, {said['mealPlan']} meals, {said['dayNotes']} notes, {said['menus']} menus, {said['categories']} categories, {said['item']} groceries, {said['coupons']} coupons", wrong


if __name__ == "__main__":
    what, wrong = compare(*sys.argv[1:3]); print(what); print("\n".join(wrong[:40]) or "everything is there, unchanged"); sys.exit(1 if wrong else 0)
