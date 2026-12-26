#!/usr/bin/env python3
"""Takes every picture of the README on an emulator (never a real phone) with the full test build: screens/show/.

  tools/show.py                 all of them
  tools/show.py look cat-story  only these; the names are in CARDS, FILMS and "walls"
  tools/show.py --list          the names

A still is two or three phones side by side in one file, each with its name on a label, so a phone shows them as wide as its
screen and a PC shows more files in a row. A new wallpaper gets into the gallery by adding it to WALLS."""
import re, subprocess, sys, tempfile, time
from io import BytesIO
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
PKG, OUT, FONT = "org.retrolauncher", ROOT / "screens/show", str(ROOT / "android/app/src/main/assets/fonts/jersey15.ttf")
ADB = ["adb", "-s", "emulator-5554"]
INK = {"green": ("#C3CCAA", "#1C2416"), "paper": ("#E4E8EA", "#14181B"), "cream": ("#EDD79B", "#2B210C"),
       "pink": ("#F0BAC8", "#33101D"), "night": ("#1D211B", "#C3CCAA"), "navy": ("#111B30", "#D3DFF0")}
CITIES = {"London": (51.51, -.13), "Cape Town": (-33.92, 18.42), "New York": (40.71, -74.01), "Cairo": (30.04, 31.24), "Oslo": (59.91, 10.75),
          "Sydney": (-33.87, 151.21), "Lima": (-12.05, -77.04), "Paris": (48.85, 2.35)}
APPS = ["dialer", "apps.messaging", "camera2", "android.chrome", "youtube.music", "apps.photos", "apps.maps", "android.youtube", "deskclock"]
TASKS = "0Water the plants&#10;1Buy milk&#10;0Call a friend"
TOP = "clock,weather,"
DAY = TOP + "event,holiday,apps"


def sh(cmd, **k):
    return subprocess.run(ADB + ["shell", cmd], capture_output=True, text=True, timeout=90, **k).stdout


def grab():
    raw = subprocess.run(ADB + ["exec-out", "screencap", "-p"], capture_output=True, timeout=30).stdout
    return Image.open(BytesIO(raw)).convert("RGB")


def apps():
    if not hasattr(apps, "all"):
        apps.all = [l for l in sh("cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER").split() if "/" in l]
    return [next(l for l in apps.all if a in l.split("/")[0]) for a in APPS if any(a in l.split("/")[0] for l in apps.all)]


def home(colour, wall, clock="lcd", font="lcd", layout="dashboard", city="Paris", blocks=DAY, cat="all", wait=3.5, day=False, **more):
    """Starts the launcher with exactly this look."""
    lat, lon = CITIES[city]
    values = dict(colour=colour, homeWall=wall, clockDesign=clock, font=font, layout=layout, placeName=city, placeLat=lat, placeLon=lon, catShows=cat,
                  topBar="pixo", iconStyleAll="auto", blocks=",".join(b + ":1" for b in blocks.split(",")), favourites="&#10;".join(apps()[:8]), tasks=TASKS)
    flags = {"listIcons": "true", "matchWall": "false"}
    for k, v in more.items():
        (flags if v in ("true", "false") else values)[k] = v
    xml = "<map>" + "".join(f'<string name="{k}">{v}</string>' for k, v in values.items()) + "".join(f'<boolean name="{k}" value="{v}" />' for k, v in flags.items()) + "</map>"
    sh(f"am force-stop {PKG}")
    subprocess.run(ADB + ["shell", f"run-as {PKG} sh -c 'cat > shared_prefs/prefs.xml'"], input=xml, text=True, timeout=30)
    if "music" in blocks:
        sh(f"am start -n {PKG}/.DemoActivity --es what music; sleep .5")
    sh(f"am start -n {PKG}/.HomeActivity")
    time.sleep(wait)
    if day:
        sh(f"am start -n {PKG}/.DemoActivity --es what day")
        time.sleep(3)


def where(text, start=False, last=False):
    """The middle of the view that shows this text, or whose description begins with it."""
    for _ in range(3):
        sh("uiautomator dump /data/local/tmp/ui.xml")
        end = '[^"]*"' if start else '"'
        found = re.findall(r'(?:text|content-desc)="%s%s[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % (re.escape(text), end), sh("cat /data/local/tmp/ui.xml"))
        if found:
            a, b, c, d = map(int, found[-1 if last else 0])
            return (a + c) // 2, (b + d) // 2
        time.sleep(.5)
    raise SystemExit(f"not on the screen: {text}")


def tap(*texts):
    for t in texts:
        sh("input tap %d %d" % where(t))
        time.sleep(.9)


def scroll(up=1000):
    sh(f"input swipe 540 1900 540 {1900 - up} 400")
    time.sleep(1)


def setup(*texts, down=0):
    tap("All apps", "Setup")
    if down:
        scroll(down)
    tap(*texts)


# ---------------------------------------------------------------- stills

def label(width, height, colour, text):
    """The name under a picture, in the colours of its launcher."""
    ground, ink = INK[colour]
    im = Image.new("RGB", (width, height), ink)
    d = ImageDraw.Draw(im)
    size = height * 3 // 5
    while d.textlength(text, ImageFont.truetype(FONT, size)) > width - 24:
        size -= 1
    d.text((width / 2, height / 2), text, ground, ImageFont.truetype(FONT, size), anchor="mm")
    return im


def card(name, parts, width=540):
    """parts: (picture, colour, name). They stand side by side with round corners."""
    gap, high = width // 20, width // 5
    tall = max(p.height * width // p.width for p, _, _ in parts)
    out = Image.new("RGBA", (len(parts) * width + (len(parts) - 1) * gap, tall + high))
    for i, (im, colour, text) in enumerate(parts):
        one = Image.new("RGB", (width, tall + high), INK[colour][0])
        one.paste(im.resize((width, im.height * width // im.width), Image.LANCZOS if im.width > width else Image.NEAREST))
        one.paste(label(width, high, colour, text), (0, tall))
        mask = Image.new("L", (width * 2, one.height * 2))
        ImageDraw.Draw(mask).rounded_rectangle((0, 0, mask.width - 1, mask.height - 1), width // 9, fill=255)
        out.paste(one, (i * (width + gap), 0), mask.resize(one.size, Image.LANCZOS))
    out.quantize(160, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE).save(OUT / f"{name}.png", optimize=True)
    print(name, out.size, (OUT / f"{name}.png").stat().st_size // 1024, "KB", flush=True)


def still(colour, text, *look, act=None, **more):
    home(colour, *look, **more)
    if act:
        act()
    return grab(), colour, text


def paused_code():
    tap("Chrome")


def lock_picture():
    """The real lock screen, with the wallpaper set in the launcher."""
    setup("Wallpaper", down=1000)
    tap("Lock screen", "Lily", "Set on lock screen")
    time.sleep(2)
    sh("input keyevent SLEEP; sleep 1.5; input keyevent WAKEUP")
    time.sleep(2)


SMS = "com.google.android.apps.messaging"
QUIET = f"pm revoke {SMS} android.permission.POST_NOTIFICATIONS; am force-stop {SMS}; cmd notification disallow_listener {PKG}/{PKG}.NotifyService"


def messages():
    """Two made-up text messages, for the notifications and the number on the icon."""
    sh(f"pm grant {SMS} android.permission.POST_NOTIFICATIONS; cmd notification allow_listener {PKG}/{PKG}.NotifyService")
    for number, text in (("5550142", "See you at six!"), ("5550188", "The photos are lovely")):
        subprocess.run(ADB + ["emu", "sms", "send", number, text], capture_output=True, timeout=20)
    time.sleep(3)


def lock_card():
    try:
        return still("navy", "Lock screen", "lily", act=lock_picture)
    finally:
        sh("wm dismiss-keyguard; sleep 1; input keyevent HOME")


CARDS = {
    "look-1": lambda: [still("navy", "Navy, Lily", "lily"), still("green", "Green, Hills", "hills", clock="blocks", city="Cape Town", blocks=TOP + "event,holiday,tasks,apps")],
    "look-2": lambda: [still("pink", "Pink, Sea", "sea", clock="flip", city="London"), still("night", "Night, City", "city", clock="dots", font="pixel", city="New York")],
    "colours-1": lambda: [still(c, c.title(), "lily", city="Paris") for c in ("navy", "pink", "green")],
    "colours-2": lambda: [still(c, c.title(), "lily", city="Paris") for c in ("cream", "night", "paper")],
    "layouts": lambda: [still("paper", "Dashboard", "mountains", clock="hands", city="Oslo"), still("green", "List", "forest", clock="flip", layout="list", city="Lima", blocks=TOP + "info,apps"),
                        still("night", "Calendar", "planet", layout="calendar", city="Sydney", blocks=TOP + "month,upcoming,apps")],
    "choices": lambda: [still("cream", "Five clocks", "village", act=lambda: setup("Clock design")), still("night", "Four icon styles", "night", act=lambda: setup("Icon style", down=700)),
                        still("pink", "Setup", "sea", act=lambda: setup())],
    "fonts-1": lambda: [still("green", "Font: LCD", "hills", font="lcd", city="Cape Town"), still("green", "Font: Pixel", "hills", font="pixel", city="Cape Town")],
    "fonts-2": lambda: [still("green", "Font: Dot", "hills", font="dot", city="Cape Town"), still("green", "Font: Type", "hills", font="type", city="Cape Town")],
    "day-1": lambda: [still("navy", "Steps, distance, screen time", "planet", city="Sydney", blocks=TOP + "screen,steps,event,holiday,apps", day=True, catHome="false"),
                      still("paper", "Calendar and holidays", "mountains", layout="calendar", city="Oslo", blocks=TOP + "month,upcoming,apps")],
    "day-2": lambda: [still("cream", "Tasks", "village", clock="flip", city="Cairo", blocks=TOP + "tasks,apps"), still("pink", "All apps", "rain", act=lambda: tap("All apps"))],
    "calm": lambda: [still("green", "Pause an app", "forest", act=lambda: tap("Camera"), pausedApps=apps()[2]),
                     still("night", "Focus asks for a code", "night", act=paused_code, focusOn="true", focusApps=apps()[3])],
    "everywhere": lambda: [still("navy", "Home", "lily"), lock_card()],
    "full": lambda: messages() or [still("green", "Music and notifications", "hills", blocks=TOP + "music,alerts,apps", city="Cape Town"),
                     still("navy", "Numbers on icons", "city", clock="dots", city="New York", wait=7)],
}

WALLS = [("lily", "navy"), ("rickshaw", "cream"), ("sea", "pink"), ("rooftop", "night"), ("hills", "green"), ("mountains", "paper"),
         ("planet", "navy"), ("village", "cream"), ("rain", "pink"), ("city", "night"), ("forest", "green"), ("night", "navy")]


def walls():
    """The gallery, three in a file, as strong as on the lock screen; the app itself draws them."""
    for f in OUT.glob("walls-*.png"):
        f.unlink()
    sh(f"am force-stop {PKG}; run-as {PKG} rm -rf files/scenes; am start -W -n {PKG}/.DemoActivity --es what scenes")
    for _ in range(20):
        if "done" in sh(f"run-as {PKG} ls files/scenes"):
            break
        time.sleep(.5)
    for n in range(0, len(WALLS), 3):
        parts = []
        for wall, colour in WALLS[n:n + 3]:
            raw = subprocess.run(ADB + ["exec-out", f"run-as {PKG} cat files/scenes/{wall}-{colour}.png"], capture_output=True, timeout=30).stdout
            im = Image.open(BytesIO(raw)).convert("RGB")
            parts.append((im.crop((0, 62, im.width, im.height)), colour, wall.title()))  # the top is empty: the clock is there
        card(f"walls-{n // 3 + 1}", parts, 432)


def button(name, word, w, colour):
    """A download button: a pixel arrow and one word, with stepped corners and a shadow like a key of the old LCD games."""
    ground, ink = INK[colour]
    z, h = 6, 27  # one pixel is z dots
    im = Image.new("RGBA", (w * z, h * z))
    d = ImageDraw.Draw(im)

    def box(x, y, bw, bh, c):
        d.rectangle((x * z, y * z, (x + bw) * z - 1, (y + bh) * z - 1), fill=c)

    def key(y, c, by=0):
        box(by + 2, y + by, w - 2 * by - 4, 24 - 2 * by, c)
        box(by, y + by + 2, w - 2 * by, 20 - 2 * by, c)
        box(by + 1, y + by + 1, w - 2 * by - 2, 22 - 2 * by, c)
    key(3, "#7E8A66" if colour == "green" else "#7A8AA8")
    if colour == "navy":
        ground, ink = ink, ground
    key(0, ink)
    key(0, ground, 2)
    for y, (x, n) in enumerate([(5, 3)] * 5 + [(2, 9), (3, 7), (4, 5), (5, 3), (6, 1)]):
        box(8 + x, 5 + y, n, 1, ink)
    box(9, 17, 11, 2, ink)
    d.text(((w + 16) * z // 2, 12 * z), word, ink, ImageFont.truetype(FONT, 17 * z), anchor="mm")
    im.save(OUT / f"{name}.png", optimize=True)


# ---------------------------------------------------------------- films

def film(name, seconds, colour, text, action="", crop=(0, 0, 1080, 2400), fps=12, width=400):
    """Records the screen while [action] runs, cuts out [crop] (left, top, width, height) and saves a small GIF with its name below."""
    rec = subprocess.Popen(ADB + ["shell", f"screenrecord --time-limit {seconds} --bit-rate 20000000 /data/local/tmp/film.mp4"])
    time.sleep(.8)
    if action:
        sh(action)
    rec.wait(timeout=seconds + 30)
    x, y, w, h = crop
    tall = width * h // w // 2 * 2
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run(ADB + ["pull", "/data/local/tmp/film.mp4", tmp + "/film.mp4"], capture_output=True, timeout=30)
        label(width, 56, colour, text).save(tmp + "/label.png")
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", tmp + "/film.mp4", "-loop", "1", "-framerate", str(fps), "-i", tmp + "/label.png", "-filter_complex",
                        f"[0]fps={fps},crop={w}:{h}:{x}:{y},scale={width}:{tall}:flags=lanczos,tpad=stop_mode=clone:stop_duration=1[v];[v][1]vstack=shortest=1,split[a][b];"
                        "[a]palettegen=max_colors=24:stats_mode=full[p];[b][p]paletteuse=dither=none:diff_mode=rectangle", str(OUT / f"{name}.gif")], check=True, timeout=100)
    sh("rm /data/local/tmp/film.mp4")
    print(name, (width, tall + 56), (OUT / f"{name}.gif").stat().st_size // 1024, "KB", flush=True)


def cat_box(size=400):
    """The square around the cat."""
    x, y = where("Cat, ", start=True)
    return x, y, (min(max(x - size // 2, 0), 1080 - size), min(max(y - size * 3 // 5, 0), 2400 - size), size, size)


def drag(a, b, ms=2000):
    return "input draganddrop %d %d %d %d %d" % (*a, *b, ms)


def cat_story():
    home("navy", "lily", cat="catstory", wait=2)
    box = cat_box()[2]
    home("navy", "lily", cat="catstory", wait=1.5)
    film("cat-story", 60, "navy", "Its little story", crop=box, fps=6)


def cat_walk():
    home("green", "hills", cat="catwalk", city="Cape Town")
    film("cat-walk", 5, "green", "Walks while you walk", crop=cat_box()[2])


def cat_tap():
    home("pink", "sea", cat="catplay", city="London")
    x, y, box = cat_box()
    film("cat-tap", 7, "pink", "Tap it: hearts", f"sleep 1.2; input tap {x} {y}", box)


def cat_drag():
    home("cream", "village", cat="cathappy", city="Cairo", clock="flip")
    x, y, _ = cat_box()
    film("cat-drag", 7, "cream", "Put it anywhere", f"sleep .5; {drag((x, y), (760, 1010), 2200)}", (0, 668, 1080, 1620))


def move_apps():
    home("green", "hills", clock="blocks", city="Cape Town")
    time.sleep(2)
    a, b = where("Phone"), where("Maps")
    film("move-apps", 5, "green", "Hold an app, drag it", drag((a[0], a[1] - 60), (b[0], b[1] - 60)), (0, 668, 1080, 1620))


def move_blocks():
    home("navy", "city", city="New York", blocks=TOP + "screen,steps,event,holiday,apps", day=True)
    film("move-blocks", 5, "navy", "Blocks move the same way", drag(where("Next event"), where("Steps")), (0, 160, 1080, 1620))


FILMS = {"cat-story": cat_story, "cat-walk": cat_walk, "cat-tap": cat_tap, "cat-drag": cat_drag, "move-apps": move_apps, "move-blocks": move_blocks}


def main():
    names = sys.argv[1:]
    if "--list" in names:
        return print("button", *CARDS, "walls", *FILMS)
    if not names or "button" in names:
        button("download", "Download", 104, "green")
        button("get-light", "Light", 76, "green")
        button("get-full", "Full", 76, "navy")
    if names == ["button"]:
        return
    # A quiet phone: gestures, a normal battery, no banners, and nothing in the notifications until messages() is called.
    sh("cmd overlay enable com.android.internal.systemui.navbar.gestural; cmd notification set_dnd off; dumpsys battery unplug; dumpsys battery set level 82; "
       "settings put global heads_up_notifications_enabled 0; settings put secure lockscreen_use_double_line_clock 0; locksettings set-disabled false; pm grant %s android.permission.READ_CALENDAR; " % PKG + QUIET)
    wanted = lambda n: not names or n in names or n.rsplit("-", 1)[0] in names
    for name, make in CARDS.items():
        if wanted(name):
            try:
                card(name, make())
            except SystemExit as e:
                print("FAILED", name, e, flush=True)
            if name == "full":
                sh(QUIET)
    if wanted("walls"):
        walls()
    for name, make in FILMS.items():
        if wanted(name):
            try:
                make()
            except SystemExit as e:
                print("FAILED", name, e, flush=True)


if __name__ == "__main__":
    main()
