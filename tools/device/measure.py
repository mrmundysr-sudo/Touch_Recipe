#!/usr/bin/env python3
"""How long an app takes until its kitchen can be used, and how much memory it holds there, for each package named.

    tools/device/measure.py <package> [<package> …] [--rounds 10]

Every round is a cold start. "first picture" is what Android itself reports; "kitchen" is the moment the stove can be tapped, seen from
outside, so it is exact to about a tenth of a second. Compare only builds of the same kind, on the same phone, in the same run.
"""
import argparse, os, re, statistics, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from phone import Phone, sh


def main():
    p = argparse.ArgumentParser(); p.add_argument("packages", nargs="+"); p.add_argument("--rounds", type=int, default=10); a = p.parse_args(); phones = [Phone(x, "shots") for x in a.packages[:1]]
    eyes = phones[0].eyes; got = {x: {"first picture": [], "kitchen": [], "memory": []} for x in a.packages}
    for package in a.packages:                                                   # the very first start, and whatever the app asks there
        sh(f"am start -W -n {package}/com.mundymorning.touchrecipe.MainActivity"); time.sleep(8); sh("input keyevent 4"); time.sleep(1); sh(f"am force-stop {package}")
    for _ in range(a.rounds):                                                    # taking turns, so a slow moment of the phone hits both
        for package in a.packages:
            sh(f"am force-stop {package}"); time.sleep(2); began = time.time()
            said = sh(f"am start -W -n {package}/com.mundymorning.touchrecipe.MainActivity"); t = re.search(r"TotalTime: (\d+)", said)
            while time.time() - began < 30:
                look = eyes.ask("look")
                if package in look and re.search(r"[Ss]tove", look):
                    got[package]["kitchen"].append((time.time() - began) * 1000); break
            if t:
                got[package]["first picture"].append(int(t.group(1)))
            time.sleep(4); m = re.search(r"TOTAL PSS:\s+(\d+)", sh(f"dumpsys meminfo {package}"))
            if m:
                got[package]["memory"].append(int(m.group(1)) / 1024)
    for package, kinds in got.items():
        for kind, l in kinds.items():
            if l:
                print(f"MEASURED {package} {kind}: median {statistics.median(l):.0f}{' MB' if kind == 'memory' else ' ms'} (from {min(l):.0f} to {max(l):.0f}, {len(l)} rounds)", flush=True)


if __name__ == "__main__":
    main()
