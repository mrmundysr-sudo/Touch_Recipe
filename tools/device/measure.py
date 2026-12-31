#!/usr/bin/env python3
"""How long an app takes until its kitchen can be seen, and how much memory it holds there, for each package named.

    tools/device/measure.py <package> [<package> …] [--rounds 10]

Every round is a cold start, and the packages take turns, so a slow moment of the phone hits all of them. The times are written by the apps
themselves (StartClock; version 1.5.1 gets the same line for this comparison), counted from the birth of the app's process: "drawn hub" is
the moment the kitchen's picture is painted. Afterwards everything is measured once more with the code compiled the way Android does it for
an app from the store, or over night. Compare only builds of the same kind, on the same phone, in the same run.
"""
import argparse, re, statistics, subprocess, time


def adb(*words):
    return subprocess.run(["adb", *words], capture_output=True, text=True, errors="replace", timeout=90).stdout


def sh(line):
    return adb("shell", line)


def main():
    p = argparse.ArgumentParser(); p.add_argument("packages", nargs="+"); p.add_argument("--rounds", type=int, default=10); a = p.parse_args()
    sh("setprop log.tag.TRSTART DEBUG")
    for package in a.packages:                                                   # the very first start, and whatever the app asks there
        sh(f"am start -W -n {package}/com.mundymorning.touchrecipe.MainActivity"); time.sleep(8); sh("input keyevent 4"); time.sleep(1); sh(f"am force-stop {package}")
    for how, rounds in (("as installed", a.rounds), ("compiled", max(4, a.rounds // 2))):
        if how == "compiled":
            for package in a.packages:
                print(package, sh(f"cmd package compile -m speed-profile -f {package}").strip()[-60:], flush=True)
        got = {x: {} for x in a.packages}
        for turn in range(rounds):
            for package in a.packages:
                sh(f"am force-stop {package}"); time.sleep(2); adb("logcat", "-c")
                said = sh(f"am start -W -n {package}/com.mundymorning.touchrecipe.MainActivity"); t = re.search(r"TotalTime: (\d+)", said)
                if t:
                    got[package].setdefault("first picture (Android)", []).append(int(t.group(1)))
                time.sleep(7); marks = {}
                for what, ms in re.findall(r"TRSTART *: (.+?) (\d+)\s*$", adb("logcat", "-d", "-s", "TRSTART"), re.M):
                    marks.setdefault(what, int(ms))
                for what, ms in marks.items():
                    got[package].setdefault(what, []).append(ms)
                info = sh(f"dumpsys meminfo {package}"); m = re.search(r"TOTAL PSS:\s+(\d+)", info)
                if m:
                    got[package].setdefault("memory", []).append(int(m.group(1)) / 1024)
                if turn == rounds - 1 and how == "as installed":
                    print(f"MEMORY {package}: " + ", ".join(f"{k.strip()} {int(v) // 1024} MB" for k, v in re.findall(r"^\s+([A-Z][A-Za-z ]+):\s+(\d+)", info[info.find("App Summary"):], re.M)[:9]), flush=True)
        for package, kinds in got.items():
            for kind, l in kinds.items():
                print(f"MEASURED {how} {package} {kind}: median {statistics.median(l):.0f}{' MB' if kind == 'memory' else ' ms'} (from {min(l):.0f} to {max(l):.0f}, {len(l)} rounds)", flush=True)


if __name__ == "__main__":
    main()
