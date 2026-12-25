#!/usr/bin/env python3
"""Takes the README pictures on an emulator (never a real phone) with the test build: screens/show/."""
import re, subprocess, sys, time
from io import BytesIO
from pathlib import Path
from PIL import Image

PKG, OUT = "org.retrolauncher", Path(__file__).resolve().parent.parent / "screens/show"
ADB = ["adb", "-s", "emulator-5554"]
APPS = ["dialer", "apps.messaging", "camera2", "android.chrome", "youtube.music", "apps.photos", "apps.maps", "android.youtube", "deskclock"]
CITIES = {"London": (51.51, -.13), "Cape Town": (-33.92, 18.42), "New York": (40.71, -74.01), "Cairo": (30.04, 31.24), "Oslo": (59.91, 10.75),
          "Sydney": (-33.87, 151.21), "Lima": (-12.05, -77.04), "Paris": (48.85, 2.35)}
TOP = "clock,weather,"
SHOTS = [  # file, colour, wallpaper, clock, font, layout, city, blocks
    ("pink-sea", "pink", "sea", "lcd", "type", "dashboard", "London", TOP + "event,holiday,apps,month"),
    ("green-hills", "green", "hills", "blocks", "lcd", "dashboard", "Cape Town", TOP + "music,event,holiday,tasks,apps"),
    ("night-city", "night", "city", "dots", "pixel", "dashboard", "New York", TOP + "event,holiday,tasks,apps"),
    ("cream-village", "cream", "village", "flip", "dot", "dashboard", "Cairo", TOP + "event,holiday,apps"),
    ("paper-mountains", "paper", "mountains", "hands", "lcd", "dashboard", "Oslo", TOP + "event,holiday,apps"),
    ("night-planet", "night", "planet", "lcd", "lcd", "calendar", "Sydney", TOP + "month,upcoming,apps"),
    ("green-forest", "green", "forest", "flip", "pixel", "list", "Lima", TOP + "info,apps"),
    ("pink-rain", "pink", "rain", "hands", "dot", "calendar", "Paris", TOP + "month,upcoming,apps"),
]


def sh(cmd, **k):
    return subprocess.run(ADB + ["shell", cmd], capture_output=True, text=True, timeout=30, **k).stdout


def shot(name):
    raw = subprocess.run(ADB + ["exec-out", "screencap", "-p"], capture_output=True, timeout=30).stdout
    im = Image.open(BytesIO(raw)).convert("RGB")
    im.resize((540, 540 * im.height // im.width), Image.LANCZOS).quantize(64, dither=Image.Dither.NONE).save(OUT / f"{name}.png", optimize=True)


def main():
    names = sys.argv[1:]
    listed = sh("cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER").split()
    favourites = [next(l for l in listed if "/" in l and a in l.split("/")[0]) for a in APPS if any("/" in l and a in l.split("/")[0] for l in listed)]
    for name, colour, wall, clock, font, layout, city, blocks in SHOTS:
        if names and name not in names:
            continue
        lat, lon = CITIES[city]
        values = dict(colour=colour, homeWall=wall, clockDesign=clock, font=font, layout=layout, placeName=city, placeLat=lat, placeLon=lon,
                      topBar="pixo", iconStyleAll="auto", blocks=",".join(b + ":1" for b in blocks.split(",")),
                      favourites="&#10;".join(favourites[:8]), tasks=TASKS)
        xml = "<map>" + "".join(f'<string name="{k}">{v}</string>' for k, v in values.items()) + '<boolean name="listIcons" value="true" /></map>'
        sh(f"am force-stop {PKG}")
        subprocess.run(ADB + ["shell", f"run-as {PKG} sh -c 'cat > shared_prefs/prefs.xml'"], input=xml, text=True, timeout=30)
        sh(f"am start -n {PKG}/.HomeActivity")
        if "music" in blocks:
            sh(f"am start -n {PKG}/.DemoActivity --es what music")
        time.sleep(3.5)
        shot(name)


TASKS = "0Water the plants&#10;1Buy milk&#10;0Call a friend"
if __name__ == "__main__":
    main()
