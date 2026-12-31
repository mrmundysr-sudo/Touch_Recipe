#!/usr/bin/env python3
"""The road a family takes while both versions stand side by side on the phone: 1.5.1 saves its backup through its own page and Android's own window,
this version, new on the phone, brings that file in, saves one of its own, and the two files are compared value by value and picture by picture.
    move.py <package of 1.5.1> <package of this version> <folder for pictures> <folder for the two files>        1.5.1 must have a kitchen already"""
import glob, os, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from phone import SLOW, adb, sh
from same import compare
from walk import Walk

old, new, shots, files = sys.argv[1:5]; os.makedirs(files, exist_ok=True)
a = Walk(old, shots, "old-"); b = None; name = ""


def downloads():
    return {x.strip() for x in sh("ls /sdcard/Download").splitlines() if x.strip()}


def put_away(w, button, said):
    """Android's Save window: the name is already there, so all it takes is Save. Says which file is new in Downloads."""
    before = downloads(); w.tap(button); time.sleep(3 * SLOW); w.shot("save-window"); w.tap("SAVE") if w.sees("SAVE") else w.tap("Save"); w.wait(*said, seconds=120)
    w.shot("saved"); fresh = sorted(downloads() - before); assert len(fresh) == 1, f"new in Downloads: {fresh}"
    adb("pull", f"/sdcard/Download/{fresh[0]}", os.path.join(files, fresh[0])); return fresh[0]


def old_saves():
    global name
    a.stop(); a.start(); a.wait("Recipe Rolodex", seconds=60); time.sleep(6 * SLOW); a.tap("Kitchen junk drawer"); a.tap("Backup and Export notebook"); a.wait("Back up everything"); a.shot("backup")
    name = put_away(a, "Back up everything", ["~Backup saved:"]); return f"{name}: {a.text_of('~Backup saved:')}"


def new_brings_it_in():
    b.start(); b.wait("#welcome-done", seconds=60); b.tap("#welcome-restore"); b.wait("#move-in"); b.reach("#backup-restore"); b.tap("#backup-restore"); b.pick_file(name)
    b.wait("#restore-go", "#restore-inside", seconds=60); b.shot("inside"); b.reach("#restore-go"); b.tap("#restore-go"); b.wait("#restore-see", seconds=120)
    said = b.text_of("#backup-message") or b.text_of("~Done."); b.shot("done"); b.tap("#restore-see"); time.sleep(2 * SLOW); b.shot("recipes"); return said[:200]


def new_saves():
    b.hub("drawer", "#art:backup"); b.tap("#art:backup"); b.wait("#backup-export"); return put_away(b, "#backup-export", ["~Saved and checked", "~Saved:"])


def nothing_is_lost():
    mine = [f for f in glob.glob(os.path.join(files, "*")) if os.path.basename(f) != name]; assert len(mine) == 1, mine
    what, wrong = compare(os.path.join(files, name), mine[0]); assert not wrong, f"{len(wrong)} differences in {what}: " + " | ".join(wrong[:12]); return what


a.step("1.5.1 saves its backup", old_saves)
if name:
    b = Walk(new, shots, "new-"); b.step("This version, new on the phone, brings it in", new_brings_it_in) and b.step("It saves a backup of its own", new_saves) and b.step("Everything 1.5.1 had is there, unchanged", nothing_is_lost)
steps = a.steps + (b.steps if b else []); print(f"MOVED {len(steps)} steps, {sum(not s[1] for s in steps)} failed"); sys.exit(0 if len(steps) == 4 and all(s[1] for s in steps) else 1)
