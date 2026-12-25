#!/usr/bin/env bash
# Small helpers for driving the app on the emulator: source this file.
#   tap "Text"        taps the first view showing exactly that text
#   hold "Text"       long-presses it
#   shot name         saves screens/name.png
source "$HOME/android-dev/env.sh"
SCREENS="$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/../screens"
_xy() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/ui.xml | python3 -I -c '
import re,sys
want=sys.argv[1]; nth=int(sys.argv[2])
hits=[m for m in re.finditer(r"<node[^>]*>", sys.stdin.read()) if re.search(r"(?:text|content-desc)=\"%s\"" % re.escape(want), m.group(0))]
if len(hits)<=nth: sys.exit(1)
a,b,c,d=map(int,re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",hits[nth].group(0)).groups())
print((a+c)//2,(b+d)//2)' "$1" "${2:-0}"
}
tap()  { local p; p=$(_xy "$1" "${2:-0}") || { echo "not found: $1" >&2; return 1; }; adb shell input tap $p; sleep "${WAIT:-1.3}"; }
hold() { local p; p=$(_xy "$1" "${2:-0}") || { echo "not found: $1" >&2; return 1; }; adb shell input swipe $p $p 900; sleep "${WAIT:-1.3}"; }
shot() { sleep 0.8; adb exec-out screencap -p > "$SCREENS/$1.png"; }
