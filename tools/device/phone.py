"""Uses a phone the way a person does: looks at what is on the screen, taps it with a finger, types, swipes and takes pictures.

Needs adb and eyes.apk (tools/device/eyes/build.sh) on the phone. Names are the ones the app's own tests use (builds for trying out show them to Android as resource ids),
or the words and descriptions on the screen, which every version has.
"""
import html, os, re, socket, subprocess, time

ADB = os.environ.get("ADB", "adb")
SLOW = float(os.environ.get("SLOW", "1"))          # a virtual phone without hardware support needs more patience


def adb(*a, timeout=60, binary=False, check=False):
    r = subprocess.run([ADB, *a], capture_output=True, timeout=timeout)
    if check and r.returncode:
        raise RuntimeError(r.stderr.decode("utf8", "replace")[:400])
    return r.stdout if binary else r.stdout.decode("utf8", "replace")


def sh(cmd, **k):
    return adb("shell", cmd, **k)


class Eyes:
    """The helper on the phone that looks and touches; see eyes/Eyes.java."""
    PORT = 7912

    def __init__(self):
        self.job = None

    def start(self):
        if self.job:
            self.job.kill()
        sh("am force-stop com.mundymorning.eyes")
        self.job = subprocess.Popen([ADB, "shell", "am instrument --no-hidden-api-checks -w com.mundymorning.eyes/.Eyes"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        adb("forward", f"tcp:{self.PORT}", "localabstract:eyes")
        end = time.time() + 40 * SLOW
        while time.time() < end:
            if "<hierarchy" in self.once("look"):
                return
            time.sleep(0.5)
        raise RuntimeError("the helper on the phone does not answer; is eyes.apk installed?")

    def once(self, line):
        try:
            with socket.create_connection(("127.0.0.1", self.PORT), timeout=40) as s:
                s.sendall((line + "\n").encode()); out = b""
                while True:
                    part = s.recv(1 << 16)
                    if not part:
                        return out.decode("utf8", "replace")
                    out += part
        except OSError:
            return ""

    def ask(self, line):
        out = self.once(line)
        if not out:
            self.start(); out = self.once(line)
        if out.startswith("ERROR"):
            raise RuntimeError(out)
        return out


class Node(dict):
    @property
    def box(self):
        return tuple(int(x) for x in re.findall(r"-?\d+", self["bounds"]))

    @property
    def words(self):
        return html.unescape(self.get("text") or self.get("content-desc") or "")


class Phone:
    def __init__(self, package, shots, prefix=""):
        self.p, self.shots, self.prefix, self.steps = package, shots, prefix, []
        os.makedirs(shots, exist_ok=True)
        m = re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1]
        self.w, self.h = int(m[0]), int(m[1]); self.dp = int(re.findall(r"density: (\d+)", sh("wm density"))[-1]) / 160; self.access = {}
        self.eyes = Eyes(); self.eyes.start()

    # ---- looking
    def nodes(self):
        out = self.eyes.ask("look")
        return [Node(re.findall(r'([\w-]+)="([^"]*)"', m)) for m in re.findall(r"<node ([^>]*)/>", out)]

    def find(self, what, nodes=None):
        """`#tag`, a tag that starts so with `#tag*`, words that are exactly so, or `~part of the words`."""
        out = []
        for n in nodes if nodes is not None else self.nodes():
            l, t, r, b = n.box
            if r - l < 6 or b - t < 6 or t >= self.h or b <= 0:          # composed, but not to be seen yet
                continue
            if what.startswith("#"):
                tag = n.get("resource-id", "")
                hit = tag.startswith(what[1:-1]) if what.endswith("*") else tag == what[1:]
            elif what.startswith("~"):
                hit = what[1:].lower() in (html.unescape(n.get("text", "")) + "\n" + html.unescape(n.get("content-desc", ""))).lower()
            else:
                hit = what in (html.unescape(n.get("text", "")), html.unescape(n.get("content-desc", "")))
            if hit:
                out.append(n)
        return out

    def sees(self, *what):
        nodes = self.nodes()
        return next((w for w in what if self.find(w, nodes)), None)

    def wait(self, *what, seconds=25, quiet=False):
        """Waits until one of these can be seen and says which."""
        end = time.time() + seconds * SLOW
        while True:
            seen = self.sees(*what)
            if seen:
                return seen
            if time.time() > end:
                if quiet:
                    return None
                self.shot("missing")
                raise AssertionError(f"not on the screen: {' / '.join(what)}; there is: " + "; ".join(n.words[:40] for n in self.nodes() if n.words)[:900])
            time.sleep(0.4 * SLOW)

    # ---- touching
    def at(self, x, y, how="tap"):
        self.eyes.ask(f"{how} {int(x)} {int(y)}")
        time.sleep(0.5 * SLOW)

    def press(self, x, y):
        """The way a screen reader presses the thing at this place."""
        self.eyes.ask(f"press {int(x)} {int(y)}")
        time.sleep(0.5 * SLOW)

    def floor(self, nodes, node):
        """Where the page ends for this thing: above the bar with the buttons, unless it is one of them. What lies wholly behind the bar is out of sight, although Android 9 lists it."""
        bar = [n.box for n in nodes if n.get("resource-id") == "pinned-bar"]
        return bar[0][1] if bar and node.get("bar") != "true" else self.h

    def twice(self, what):
        """The way many people tap: twice, quickly, wherever that second tap may land."""
        return self.tap(what, how="twice")

    def onward(self, what):
        """Taps it and scrolls on from there in one go."""
        return self.tap(what, how="onward")

    def tap(self, what, seconds=25, nth=0, how="tap"):
        end = time.time() + seconds * SLOW
        while True:
            nodes = self.nodes(); found = self.find(what, nodes)
            if len(found) > nth:
                l, t, r, b = found[nth].box
                t, b = max(t, 0), min(b, self.floor(nodes, found[nth]))
                if b - t >= 8 and t < self.h - 12:
                    self.at((l + r) / 2, (t + b) / 2, how)
                    return found[nth]
            if time.time() > end:
                self.shot("missing")
                raise AssertionError(f"cannot tap {what} {[(n.box, n.get('bar', '')) for n in found]} on {self.w}x{self.h}; there is: " + "; ".join(n.words[:40] for n in self.nodes() if n.words)[:900])
            time.sleep(0.4 * SLOW)

    def swipe(self, x1, y1, x2, y2, ms=350):
        self.eyes.ask(f"swipe {int(x1)} {int(y1)} {int(x2)} {int(y2)} {ms}")
        time.sleep(0.6 * SLOW)

    def down(self, part=0.45, at=0.72):
        self.swipe(self.w * 0.5, self.h * at, self.w * 0.5, self.h * (at - part), 500)

    def up(self, part=0.45, at=0.3):
        self.swipe(self.w * 0.5, self.h * at, self.w * 0.5, self.h * (at + part), 500)

    def reach(self, what, tries=16, at=0.72):
        """Scrolls down until it can be seen clear of the bottom edge. What is pinned there, or stands at the end of the page, counts as soon as scrolling no longer moves it."""
        was = None
        for _ in range(tries):
            nodes = self.nodes(); found = self.find(what, nodes); box = found[0].box if found else None; floor = self.floor(nodes, found[0]) if box else self.h
            if box and self.h * 0.05 < box[1] and box[3] < min(self.h * 0.9, floor):
                return found[0]
            if box and box == was and box[1] >= 0 and box[1] < floor - 20 and box[3] <= self.h:
                return found[0]
            was = box
            # on a low sheet the finger has to start on the sheet (a swipe beside it closes it), but never on the bar with the buttons, which does not scroll
            low = min((box[1] + box[3]) / 2, floor - 40) / self.h if box else 0
            self.up(0.25) if box and box[1] <= self.h * 0.05 else self.down(0.3, max(at, min(low, 0.93)))
        self.shot("missing")
        raise AssertionError(f"scrolled, but {what} never came")

    def write(self, words):
        """Types on the keyboard, once it is there: keys that arrive before it are written twice, by it and by the app."""
        end = time.time() + 12 * SLOW
        while not any("inputmethod" in n.get("package", "") for n in self.nodes()) and time.time() < end:
            time.sleep(0.4 * SLOW)
        for i, part in enumerate(words.split("\n")):
            if i:
                self.key(66)
            if part:
                time.sleep(0.7 * SLOW)
                self.eyes.ask("type " + part)
        time.sleep(0.5 * SLOW)
        if len(words) < 2 or "\n" in words:
            return
        # the keyboard can be on the screen and still not be listening; then the first keys reach the field on their own and once more through the keyboard.
        # On a slow machine the letters are still arriving at the first look, so it looks until nothing changes any more
        got = was = None
        for _ in range(10):
            got = next((html.unescape(n.get("text", "")).lower() for n in self.nodes() if n.get("focused") == "true" and "EditText" in n.get("class", "")), "")
            if got == was and got.endswith(words.lower()):
                break
            was = got; time.sleep(0.5 * SLOW)
        more = got[:-len(words)] if got.endswith(words.lower()) else ""
        if not got.endswith(words.lower()) and got:
            print(f"      note: “{got[-300:]}” stands there instead of “{words[:300]}”; put right", flush=True); self.eyes.ask("put " + words); time.sleep(0.5 * SLOW)
        if more and words.lower().startswith(more):
            print(f"      note: the keyboard wrote “{more[:40]}” twice; put right", flush=True); self.eyes.ask("put " + words); time.sleep(0.5 * SLOW)

    def key(self, code):
        self.eyes.ask(f"key {code}")

    def back(self):
        self.key(4)
        time.sleep(0.6 * SLOW)

    def front(self):
        """Which page of which app is in front."""
        return sh("dumpsys activity activities | grep -m1 -E 'mResumedActivity|topResumedActivity'").strip()

    def back_swipe(self):
        """The gesture from the left edge."""
        self.swipe(2, self.h * 0.5, self.w * 0.55, self.h * 0.5, 160)

    def hide_keyboard(self):
        if "mInputShown=true" in sh("dumpsys input_method | grep mInputShown"):
            self.back()

    # ---- the app
    def start(self, *extra):
        return sh(f"am start -W -n {self.p}/com.mundymorning.touchrecipe.MainActivity " + " ".join(extra))

    def stop(self):
        sh(f"am force-stop {self.p}")

    def shot(self, name):
        path = os.path.join(self.shots, f"{self.prefix}{name}.png")
        with open(path, "wb") as f:
            f.write(adb("exec-out", "screencap", "-p", binary=True))
        try:
            self.look_over(name)
        except Exception as e:                                                   # noqa: BLE001  looking closer must never end the walk
            print(f"      note: {name} was not looked over: {e}"[:200], flush=True)
        return path

    def covered(self, what, picture):
        """Does something lie over this thing in the picture? Then there is nothing but one colour where it stands. None when nobody is told about it: a window of the phone itself lies over it."""
        from PIL import Image
        there = self.find(what)
        if not there:
            return None
        dark, light = Image.open(picture).convert("L").crop(tuple(int(x) for x in there[0].box)).getextrema(); return light - dark < 16

    def look_over(self, page):
        """What can be touched needs a name a screen reader can say, and room for a finger: 48 dp is what Android asks for, 44 what is let pass here. Things cut off by the edge of the screen or a bar are only judged by their whole side."""
        nodes = [n for n in self.nodes() if self.p in n.get("package", "")]
        for n in nodes:
            if n.get("clickable") != "true":
                continue
            l, t, r, b = n.box; w, h = (r - l) / self.dp, (b - t) / self.dp; tag = n.get("resource-id", "").split(":id/")[-1]
            words = n.words or " ".join(o.words for o in nodes if o is not n and o.words and o.box[0] >= l and o.box[1] >= t and o.box[2] <= r and o.box[3] <= b)
            # a card that is only half on the page has its words on the other half
            cut = b >= self.h - 2 or any(s.get("scrollable") == "true" and s.box[0] <= l and s.box[2] >= r and (abs(s.box[3] - b) <= 2 or abs(s.box[1] - t) <= 2) for s in nodes)
            if not words.strip() and w > 8 and h > 8 and not cut:
                self.access.setdefault(f"no name: {re.sub(':.*', ':*', tag) or n.get('class', '?')} {w:.0f}x{h:.0f} dp", []).append(page)
            elif min(w, h) < 43.5 and t > 0 and not cut and l >= 0 and r <= self.w:
                self.access.setdefault(f"small: {re.sub(':.*', ':*', tag) or '-'} “{words[:30]}” {w:.0f}x{h:.0f} dp", []).append(page)

    def crashes(self):
        log = adb("logcat", "-d", "-b", "crash")
        return [l for l in log.splitlines() if "FATAL EXCEPTION" in l or l.strip().startswith("AndroidRuntime:") and self.p in l] if self.p in log else []

    def step(self, name, work):
        """One thing a person would do. A step that fails is written down with a picture, and the walk goes on from the kitchen."""
        began = time.time()
        try:
            said = work()
            self.steps.append((name, True, said or ""))
            print(f"ok    {name}{': ' + said if said else ''} ({time.time() - began:.0f} s)", flush=True)
            return True
        except Exception as e:                                                   # noqa: BLE001  every kind of failure is a finding
            self.steps.append((name, False, str(e)))
            print(f"FAIL  {name}: {e}"[:1400], flush=True)
            try:
                print(f"      in front: {self.front()[-110:]}", flush=True)
                gone = adb("get-state", timeout=20).strip() != "device"
            except subprocess.TimeoutExpired:
                gone = True
            if gone:
                print("GONE  the virtual phone is no longer there", flush=True); raise SystemExit(75)
            try:                                                                 # what a screen reader is told at this moment, and where it is
                print("      told: " + "; ".join(f"{(n.get('resource-id') or n.words)[:30]} {','.join(map(str, n.box))}" for n in self.nodes() if self.p in n.get("package", "") and (n.get("resource-id") or n.words))[:3800], flush=True)
            except Exception:                                                    # noqa: BLE001  looking closer must never end the walk
                pass
            try:
                os.replace(os.path.join(self.shots, f"{self.prefix}missing.png"), os.path.join(self.shots, f"{self.prefix}FAIL-{re.sub('[^a-z0-9]+', '-', name.lower())}.png"))
            except OSError:
                pass
            return False
