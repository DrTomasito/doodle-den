#!/usr/bin/env python3
"""The kid edition's start-up check, on an Android emulator (the Kid edition workflow's emulator job).

    python3 smoke.py <folder with the APK> <folder for the screenshots>

Installs the APK, starts it, and walks its screens as a child would, with pen taps and pen strokes
sent through adb (a pen tap that drifts a few pixels, as tools/tap.py on the laptop sends them):
home, New drawing (one stroke), home, New drawing left untouched (it should leave no card), New
flip book (Add Frame), the grown-ups' panel with Credits and licences (closed once with the system's
Back and once with its own Back button), and last a New coloring picture (a box on Outline, Color,
a scribble and Magic!, Fill and a fill tap), the heaviest for the emulator's software graphics, so
a slow moment there never keeps the other screens from being opened (B38); before each of its
steps the check waits for the engine to be quiet. A screenshot of each screen goes into the
screenshots folder, the log beside it.

The live canvas comes out black or blank in the emulator's screenshots (its software graphics),
though what is drawn is there: the home screen's cards, read from the saved drawings, show it.
Each drawing screen is given time for the engine's canvas to be made (the log says when) before
a stroke is sent: the emulator takes some 20 s over the first, and a stroke before it is lost.

Fails (exit 1) if the app crashes, shows "isn't responding", or its home screen never shows. A
screen that can't be reached is a warning: its screenshot shows what there was instead. A blank
canvas is no failure (the emulator may not draw the engine's canvas); the screenshots tell.

Prints no labels it finds on the screen: the app's name on a branch's build is private.
"""

import glob
import os
import re
import subprocess
import sys
import time

PKG = "io.github.drtomasito.doodleden"

apk_dir, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
failures: list[str] = []
warnings: list[str] = []
shots = 0


def adb(*args: str, timeout: int = 60) -> str:
    try:
        r = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        return ""
    return r.stdout.decode("utf-8", "replace") + r.stderr.decode("utf-8", "replace")


def shell(*args: str, timeout: int = 60) -> str:
    return adb("shell", *args, timeout=timeout)


def shot(name: str) -> None:
    global shots
    shots += 1
    try:
        png = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout
    except subprocess.TimeoutExpired:
        png = b""
    path = os.path.join(out, f"{shots:02d}-{name}.png")
    with open(path, "wb") as f:
        f.write(png)
    print(f"  screenshot {os.path.basename(path)} ({len(png)} bytes)", flush=True)


class Node:
    def __init__(self, text: str, desc: str, pkg: str, bounds: tuple[int, int, int, int], enabled: bool = True):
        self.text, self.desc, self.pkg, self.bounds, self.enabled = text, desc, pkg, bounds, enabled

    @property
    def label(self) -> str:
        return self.text or self.desc

    @property
    def centre(self) -> tuple[int, int]:
        x1, y1, x2, y2 = self.bounds
        return (x1 + x2) // 2, (y1 + y2) // 2


def unescape(s: str) -> str:
    return s.replace("&quot;", '"').replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")


def nodes() -> list[Node]:
    """What shows now, from uiautomator (tried a few times: it gives up while the screen changes)."""
    for _ in range(4):
        shell("rm", "-f", "/sdcard/ui.xml")
        shell("uiautomator", "dump", "/sdcard/ui.xml", timeout=40)
        xml = adb("exec-out", "cat", "/sdcard/ui.xml", timeout=30)
        if "<hierarchy" in xml:
            found = []
            for n in re.findall(r"<node [^>]*>", xml):
                t = re.search(r' text="([^"]*)"', n)
                d = re.search(r' content-desc="([^"]*)"', n)
                c = re.search(r' package="([^"]*)"', n)
                b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
                if not b:
                    continue
                x1, y1, x2, y2 = map(int, b.groups())
                if x2 > x1 and y2 > y1:
                    found.append(Node(unescape(t.group(1)) if t else "", unescape(d.group(1)) if d else "", c.group(1) if c else "", (x1, y1, x2, y2), ' enabled="false"' not in n))
            return found
        time.sleep(2)
    return []


def app_running() -> bool:
    return shell("pidof", PKG).strip() != ""


def check_not_responding(ns: list[Node]) -> bool:
    """An "isn't responding" dialog: the app's is a failure; another's (the emulator's own) is waited out."""
    dialog = [n for n in ns if "isn't responding" in n.label or "isn’t responding" in n.label]
    if not dialog:
        return False
    ours = "ANR in " + PKG in adb("logcat", "-d", "-s", "ActivityManager:E", timeout=30)
    if ours:
        failures.append("the app showed an \"isn't responding\" dialog")
        shot("not-responding")
    wait = [n for n in ns if n.label == "Wait"]
    if wait:
        tap_at(*wait[0].centre)
    return True


def find(label: str, ns: list[Node]) -> Node | None:
    hits = [n for n in ns if n.label == label]
    return hits[0] if hits else None


def wait_for(label: str, seconds: float) -> Node | None:
    """Waits for a control labelled [label] to show; none if it doesn't (or the app stops)."""
    until = time.time() + seconds
    while time.time() < until:
        ns = nodes()
        check_not_responding(ns)
        tip = find("Got it", ns)
        if tip and label != "Got it":
            tap_at(*tip.centre)
            continue
        hit = find(label, ns)
        if hit:
            return hit
        if not app_running():
            return None
        time.sleep(2)
    return None


def wait_gone(label: str, seconds: float) -> bool:
    until = time.time() + seconds
    while time.time() < until:
        if find(label, nodes()) is None:
            return True
        time.sleep(2)
    return False


def tap_at(x: int, y: int) -> None:
    # a pen tap that drifts a little, as a real one does
    shell("input", "stylus", "swipe", str(x), str(y), str(x + 3), str(y + 2), "120")
    time.sleep(1.5)


def tap(label: str, seconds: float = 30) -> bool:
    hit = wait_for(label, seconds)
    if hit is None:
        warnings.append(f"\"{label}\" didn't show")
        return False
    tap_at(*hit.centre)
    return True


def stroke(x1: int, y1: int, x2: int, y2: int) -> None:
    shell("input", "stylus", "swipe", str(x1), str(y1), str(x2), str(y2), "500")
    time.sleep(2)


def drawn_stroke(x1: int, y1: int, x2: int, y2: int, what: str) -> None:
    """A pen stroke that should make an undo step: drawn again once if Undo stays greyed (the first
    canvas after a start can take a moment on the emulator); a warning if it never does, or if Undo
    can't be read at all (uiautomator gives up on a busy screen: that is no proof of a stroke)."""
    for _ in range(2):
        stroke(x1, y1, x2, y2)
        undo = wait_for("Undo", 30)
        if undo is None:
            warnings.append(f"{what}: Undo couldn't be read after the pen stroke")
            return
        if undo.enabled:
            return
        time.sleep(5)
    warnings.append(f"{what}: the pen stroke made no undo step")


def device_seconds() -> str:
    """The emulator's clock, as logcat's -T takes it (seconds since 1970)."""
    return (shell("date", "+%s").strip() or "0") + ".000"


def canvas_shown_since(since: str) -> bool:
    """Whether the engine has said a canvas's display draws (once for each canvas opened) since then."""
    # (only the engine's own lines: adbd logs this very command, words and all)
    said = shell(f"logcat -d -T {since} -s procraft:I | grep -c \"display draws her[e]\"", timeout=30)
    return said.strip().isdigit() and int(said.strip()) > 0


def engine_busy_lines(since: str) -> int:
    """How many times since then the engine said something held its canvas or the app's thread
    (a frame held it, a thread waited 1000 ms for it, the app's thread didn't answer)."""
    # (only the app's own lines; the pattern bracketed so adbd's log of this command never matches it)
    said = shell(f"logcat -d -T {since} -s procraft:W ProCraft:W | grep -c -E \"[t]he canvas|hasn'[t] answered\"", timeout=30)
    return int(said.strip()) if said.strip().isdigit() else 0


def settle(what: str, quiet: float = 6, most: float = 75) -> bool:
    """P3 (B38): waits until the engine has said nothing of a held canvas for [quiet] seconds (at
    most [most]): what was drawn laid and shown, so the next step isn't queued behind it. On the
    emulator's software graphics a stroke's frames can hold the canvas for seconds after the pen
    lifts, and a tap then waits for all of it (Android closes an app that leaves a tap 5 s
    unanswered). A real hang still shows: the engine never goes quiet, or the app stops responding."""
    since = device_seconds()
    started = time.time()
    seen, quiet_from = -1, time.time()
    while time.time() - started < most and app_running():
        n = engine_busy_lines(since)
        if n != seen:
            seen, quiet_from = n, time.time()
        elif time.time() - quiet_from >= quiet:
            if time.time() - started > quiet + 4:
                print(f"  {what}: the engine was quiet after {time.time() - started:.0f} s", flush=True)
            return True
        time.sleep(2)
    if app_running():
        warnings.append(f"{what}: the engine was still busy after {most:.0f} s")
    return False


def screen_size() -> tuple[int, int]:
    m = re.findall(r"(\d+)x(\d+)", shell("wm", "size"))
    w, h = map(int, m[-1]) if m else (2400, 1600)
    return w, h


def step(name: str) -> None:
    print(f"::group::{name}" if os.environ.get("GITHUB_ACTIONS") else f"== {name}", flush=True)


def end_step() -> None:
    if os.environ.get("GITHUB_ACTIONS"):
        print("::endgroup::", flush=True)


def go_home() -> bool:
    if not tap("Home", 20):
        return False
    if wait_for("New drawing", 60) is None:
        warnings.append("the home screen didn't come back")
        return False
    time.sleep(2)
    return True


def open_new(label: str) -> bool:
    since = device_seconds()
    if not tap(label, 30):
        return False
    # (tapped again once if nothing opens: a tap can be lost on a busy emulator)
    if wait_for("Home", 45) is None and tap(label, 10) and wait_for("Home", 60) is None:
        warnings.append(f"\"{label}\" didn't open its drawing screen")
        shot("not-opened")
        return False
    # the engine's canvas made and drawing: the first after a start takes the emulator some 20 s
    # (its pipelines are built in software), and a stroke sent before then is lost
    until = time.time() + 90
    while not canvas_shown_since(since) and time.time() < until and app_running():
        time.sleep(2)
    if not canvas_shown_since(since):
        warnings.append(f"\"{label}\": the engine's canvas wasn't ready after 90 s")
    # the canvas fitted, the bars settled
    time.sleep(4)
    return True


def main() -> int:
    apk = sorted(glob.glob(os.path.join(apk_dir, "*.apk")))[0]
    print(f"device: {shell('getprop', 'ro.build.version.release').strip()} (API {shell('getprop', 'ro.build.version.sdk').strip()}), "
          f"ABIs {shell('getprop', 'ro.product.cpu.abilist').strip()}, native bridge {shell('getprop', 'ro.dalvik.vm.native.bridge').strip() or 'none'}", flush=True)

    step("Install and start")
    # a tablet's screen in dp (1600 x 1067 dp, lying down) at 1500 x 1000 pixels and 150 dpi: the
    # layouts are those of 2400 x 1600 at 240 dpi, with 0.4 times the pixels. The emulator draws in
    # software, and a four-layer coloring picture at 2400 x 1600 held it up for a minute at a time
    # (B38), so the screens after it were never opened.
    shell("wm", "size", "1500x1000")
    shell("wm", "density", "150")
    shell("settings", "put", "system", "accelerometer_rotation", "0")
    shell("settings", "put", "system", "user_rotation", "0")
    # Android's own "Viewing full screen" tip (shown once over a full-screen app) covers the app's window
    shell("settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
    # no "isn't responding" dialogs: the emulator's own launcher at times stops responding behind
    # the app, and its (unseen) dialog takes every tap. The app's own is still caught, in the log.
    shell("settings", "put", "global", "hide_error_dialogs", "1")
    installed = adb("install", "-r", "-g", apk, timeout=300)
    print(installed.strip().splitlines()[-1] if installed.strip() else "install: no answer", flush=True)
    if "Success" not in installed:
        failures.append("the APK didn't install: " + (installed.strip().splitlines()[-1] if installed.strip() else "no answer"))
        return finish()
    adb("logcat", "-c")
    adb("logcat", "-b", "crash", "-c")
    log = open(os.path.join(out, "logcat.txt"), "wb")
    logcat = subprocess.Popen(["adb", "logcat", "-v", "threadtime"], stdout=log, stderr=subprocess.STDOUT)
    try:
        walk()
    finally:
        logcat.terminate()
        try:
            logcat.wait(10)
        except subprocess.TimeoutExpired:
            logcat.kill()
        log.close()
        with open(os.path.join(out, "logcat-crash.txt"), "w", encoding="utf-8") as f:
            f.write(adb("logcat", "-d", "-b", "crash", timeout=60))
    return finish()


def walk() -> None:
    """Every screen in turn (see the top of this file)."""
    started = time.time()
    shell("monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
    home = wait_for("New drawing", 180)
    print(f"  home screen after {time.time() - started:.0f} s" if home else "  the home screen never showed", flush=True)
    shot("home")
    end_step()
    if home is None:
        failures.append("the home screen never showed")
        return
    w, h = screen_size()
    cx, cy = w // 2, h // 2

    step("New drawing, one stroke")
    if open_new("New drawing"):
        shot("drawing-new")
        drawn_stroke(cx - 300, cy - 100, cx + 300, cy + 120, "New drawing")
        shot("drawing-stroke")
        # M15: the Flip book button makes this drawing a flip book (its strip of pages shows), and
        # takes it back while it has one page
        if tap("Flip book"):
            if wait_for("Add Frame", 15) is None:
                warnings.append("M15: the Flip book button didn't open the flip book's strip")
            else:
                shot("drawing-flipbook")
                if tap("Flip book") and not wait_gone("Add Frame", 15):
                    warnings.append("M15: the Flip book button didn't make the flip book a drawing again")
        go_home()
        shot("home-after-drawing")
    end_step()

    step("New drawing left untouched (B14: no new card)")
    if open_new("New drawing"):
        go_home()
        shot("home-after-untouched")
    end_step()

    step("New flip book: Add Frame")
    if open_new("New flip book"):
        shot("flipbook-new")
        drawn_stroke(cx - 200, cy, cx + 200, cy, "New flip book")
        if tap("Add Frame"):
            time.sleep(2)
            shot("flipbook-added-frame")
        go_home()
        shot("home-after-flipbook")
    end_step()

    step("Grown-ups' panel and the credits")
    ns = nodes()
    first = find("New drawing", ns)
    # the app's name: the topmost text above the big buttons (held two seconds, it opens the panel)
    above = [n for n in ns if n.text and n.pkg == PKG and first and n.bounds[3] <= first.bounds[1]]
    title = min(above, key=lambda n: n.bounds[1]) if above else None
    if title is None:
        warnings.append("the app's name wasn't found on the home screen")
    else:
        x, y = title.centre
        shell("input", "stylus", "swipe", str(x), str(y), str(x), str(y), "2800")
        if wait_for("For grown-ups", 15) is None:
            warnings.append("holding the app's name didn't open the grown-ups' panel")
        else:
            shot("grown-ups")
            if tap("Credits and licences"):
                if wait_for("Back", 20) is None:
                    warnings.append("the credits screen didn't open")
                else:
                    if not wait_gone("Loading…", 30):
                        warnings.append("the licence texts were still loading after 30 s")
                    shot("credits")
                    # scrolled down a long way: the list moves smoothly through the 350 KB of text
                    for _ in range(3):
                        shell("input", "touchscreen", "swipe", str(cx), str(h - 300), str(cx), str(300), "300")
                        time.sleep(1)
                    shot("credits-scrolled")
                    # the system's Back closes it, back to the panel
                    shell("input", "keyevent", "4")
                    if wait_for("For grown-ups", 15) is None:
                        warnings.append("the system's Back didn't close the credits")
                    elif tap("Credits and licences") and wait_for("Back", 20):
                        tap("Back")
                        if wait_for("For grown-ups", 15) is None:
                            warnings.append("the credits' Back button didn't close them")
            tap("Done", 15)
            shot("home-end")
    end_step()

    # last (B38): the heaviest screen for the emulator; before each step the engine is let finish
    step("New coloring picture: a box, then Color, a scribble and Magic!, Fill and a fill tap")
    if open_new("New coloring picture"):
        shot("coloring-new")
        # a closed box on Outline (each corner overshot: an injected stroke tapers at its ends)
        x1, y1, x2, y2 = cx - 260, cy - 200, cx + 260, cy + 200
        stroke(x1 - 40, y1, x2 + 40, y1)
        stroke(x2, y1 - 40, x2, y2 + 40)
        stroke(x2 + 40, y2, x1 - 40, y2)
        stroke(x1, y2 + 40, x1, y1 - 40)
        settle("the box on Outline")
        shot("coloring-outline")
        if tap("Color"):
            settle("Color chosen")
            # M7: a scribble inside the box, then Magic! fills the box with its colour
            stroke(cx - 120, cy - 60, cx + 120, cy + 60)
            settle("the scribble")
            if tap("Magic!"):
                settle("Magic!")
                shot("coloring-magic")
            if tap("Fill"):
                shell("input", "stylus", "tap", str(cx), str(cy))
                settle("the fill")
                shot("coloring-fill")
            # M16: New layer adds "Layer 1" above Color; held a moment and dragged onto Color, it goes under it
            if tap("New layer"):
                settle("New layer")
                added, color = wait_for("Layer 1", 20), wait_for("Color", 10)
                if added is None or color is None:
                    warnings.append("M16: New layer made no \"Layer 1\" button")
                else:
                    shot("coloring-new-layer")
                    (ax, ay), (bx, by) = added.centre, color.centre
                    shell("input", "stylus", "motionevent", "DOWN", str(ax), str(ay))
                    time.sleep(1.2)
                    for i in range(1, 9):
                        shell("input", "stylus", "motionevent", "MOVE", str(ax + (bx - ax) * i // 8), str(ay + (by - ay) * i // 8))
                    shell("input", "stylus", "motionevent", "UP", str(bx), str(by))
                    settle("Layer 1 dragged")
                    added, color = wait_for("Layer 1", 10), wait_for("Color", 10)
                    moved = added is not None and color is not None and (added.centre[1] > color.centre[1] or added.centre[0] > color.centre[0])
                    if not moved:
                        warnings.append("M16: Layer 1, held and dragged onto Color, didn't move under it")
                    shot("coloring-layer-moved")
        if go_home():
            shot("home-end-coloring")
    if not app_running():
        warnings.append("the app was closed during the coloring picture (see the log: an \"isn't responding\" is counted below)")
    end_step()
    time.sleep(3)


def slowest_frame_ms(lines: list[str]) -> float:
    """The slowest frame the app's own window reported drawing (its "app_time_stats" lines), ms."""
    pid = shell("pidof", PKG).strip()
    most = 0.0
    for line in lines:
        if "app_time_stats" not in line or (pid and f" {pid} " not in line and PKG not in line):
            continue
        m = re.search(r"max=([0-9.]+)ms", line)
        if m:
            most = max(most, float(m.group(1)))
    return most


def finish() -> int:
    text = ""
    for name in ("logcat.txt", "logcat-crash.txt"):
        p = os.path.join(out, name)
        if os.path.exists(p):
            with open(p, encoding="utf-8", errors="replace") as f:
                text += f.read()
    # a crash of the app's own process (the log names the process on the line after)
    lines = text.splitlines()
    for i, line in enumerate(lines):
        if "FATAL EXCEPTION" in line and any(PKG in l for l in lines[i:i + 3]):
            failures.append("the app crashed: " + " | ".join(l.strip()[-160:] for l in lines[i:i + 4]))
            break
    if "ANR in " + PKG in text and not any("isn't responding" in f for f in failures):
        # the emulator draws in software: a single frame can take longer than Android's 5 s limit
        # for answering a touch, and the app's thread waits for the canvas meanwhile. Not counted
        # as a failure then (a crash still is); a freeze with frames drawn in time is.
        slowest = slowest_frame_ms(lines)
        if slowest >= 5000:
            warnings.append(f"the app stopped responding while the emulator took {slowest / 1000:.0f} s to draw a frame (software graphics); not counted")
        else:
            failures.append("the app stopped responding (ANR in the log)")
    # what the engine said of the graphics, for the report
    gpu = [l for l in lines if PKG in l or "wgpu" in l.lower() or "vulkan" in l.lower()]
    gpu = [l for l in gpu if re.search(r"wgpu|vulkan|gles|egl|adapter|surface", l, re.I)][:40]
    with open(os.path.join(out, "graphics.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(gpu) + "\n")
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    report = ["### Start-up check on the emulator", ""]
    report += [f"- :x: {m}" for m in failures] + [f"- :warning: {m}" for m in warnings]
    if not failures and not warnings:
        report.append("- every screen opened; no crash, no \"isn't responding\"")
    report.append(f"- {shots} screenshots in the `kid-screens` artifact")
    print("\n".join(report), flush=True)
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write("\n".join(report) + "\n")
    for m in warnings:
        print(f"::warning::{m}", flush=True)
    for m in failures:
        print(f"::error::{m}", flush=True)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
