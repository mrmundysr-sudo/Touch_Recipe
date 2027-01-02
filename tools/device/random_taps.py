#!/usr/bin/env python3
"""Thousands of taps, swipes and keys wherever they fall, as when a child has got hold of the phone. The app must neither crash nor hang, it must start again afterwards, and no
recipe may be lost: each one is still there or under Recently deleted, and where its words have changed, an earlier version has the old ones.
    random_taps.py <package> <folder for pictures> <events> <round> [<round> ...]      the same round always does the same
The app is on the phone already, with recipes in it. Their words are only compared in a build for testing: nobody can read the database of the others."""
import json, os, re, sqlite3, sys, tempfile
from phone import Phone, adb, sh

DB = "databases/touch_recipe.db"
# of a hundred events; Android's own "monkey" keeps to this one app
MIX = dict(touch=52, motion=22, syskeys=14, appswitch=6, rotation=2, pinchzoom=2, nav=1, majornav=1)


def words(recipe):
    """What nobody may lose of a recipe: its name, its lines and its steps."""
    return [recipe["title"], *([x.get("text", "") for x in recipe[k]] for k in ("ingredients", "directions"))]


def library(p):
    """The recipes, and everything that is kept of them, from the app's own database. None when this build does not let anybody look."""
    p.stop()
    with tempfile.TemporaryDirectory() as d:
        for end in ("", "-wal"):
            if sh(f"run-as {p.p} ls {DB}{end} 2>/dev/null").strip() == DB + end:
                with open(os.path.join(d, "x.db" + end), "wb") as f:
                    f.write(adb("exec-out", "run-as", p.p, "cat", DB + end, binary=True))
            elif not end:
                return None
        db = sqlite3.connect(os.path.join(d, "x.db"))
        try:
            here = {i: words(dict(title=t, ingredients=json.loads(a), directions=json.loads(b))) for i, t, a, b in db.execute("SELECT id, title, ingredientsJson, directionsJson FROM recipes")}
            return here, [(i, kind, words(json.loads(body))) for i, kind, body in db.execute("SELECT recipeId, kind, body FROM recipe_history")]
        finally:
            db.close()


def lost(before, now):
    """What was there before and cannot be found any more."""
    here, kept = now; out = []
    for i, old in before[0].items():
        if i not in here and (i, "DELETED") not in {(k, kind) for k, kind, _ in kept}:
            out.append(f"“{old[0]}” is gone")
        elif here.get(i) != old and not any(k == i and w == old for k, _, w in kept):
            out.append(f"the words of “{old[0]}” have changed, and no earlier version has the old ones")
    return out


def tap_around(p, events, seed):
    sh("logcat -c"); said = sh(f"monkey -p {p.p} -s {seed} --throttle 70 {' '.join(f'--pct-{k} {v}' for k, v in MIX.items())} --ignore-crashes --ignore-timeouts --monitor-native-crashes -v {events}", timeout=1200)
    sh("settings put system accelerometer_rotation 0; settings put system user_rotation 0"); p.shot(f"after-{seed}")
    bad = [said[m.start():].splitlines()[:30] for m in re.finditer(rf"^// (?:CRASH|NOT RESPONDING): {re.escape(p.p)}\b", said, re.M)]; done = re.search(r"Events injected: (\d+)", said)
    assert not bad, f"{len(bad)} times: " + " | ".join(bad[0])
    assert done and int(done[1]) >= int(events), "it ended early: " + said[-600:]
    return f"{done[1]} events"


def still_there(p, state):
    now = library(p); told = "what it holds cannot be read in this build"
    if now:
        gone = lost(state["before"], now); deleted = sum(kind == "DELETED" for _, kind, _ in now[1])
        told = f"{len(now[0])} recipes, {sum(state['before'][0].get(i) != w for i, w in now[0].items())} of them changed or new, {deleted} under Recently deleted, {len(now[1]) - deleted} earlier versions"; state["before"] = now
        assert not gone, "; ".join(gone) + f" ({told})"; told = "nothing is lost: " + told
    p.start(); p.wait("#art:rolodex", "#welcome-done", seconds=60); return told


def main():
    package, shots, events, *seeds = sys.argv[1:]; p = Phone(package, shots, package.rsplit(".", 1)[-1] + "-"); state = dict(before=library(p)); p.start()
    for seed in seeds:
        p.step(f"Random taps, swipes and keys, round {seed}", lambda: tap_around(p, events, seed))
        p.step(f"After round {seed} the app starts again", lambda: still_there(p, state))
    return 0 if all(ok for _, ok, _ in p.steps) else 1


if __name__ == "__main__":
    sys.exit(main())
