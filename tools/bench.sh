#!/usr/bin/env bash
# Speed test on an emulator: bash tools/bench.sh "label" [verify|speed-profile|speed]. Needs ANDROID_SERIAL. It taps, so not for a phone in use.
source "$(dirname "$(readlink -f "$0")")/ui.sh"
P=org.retrolauncher; A=$P/.HomeActivity
[ -n "${2:-}" ] && adb shell cmd package compile -m "$2" -f $P >/dev/null
adb shell "input keyevent WAKEUP; wm dismiss-keyguard; cmd package set-home-activity $A" >/dev/null 2>&1
# Android starts its home app again by itself, so the start time comes from the system's own log.
C=$(adb shell "logcat -b events -c; for i in 1 2 3 4 5 6 7 8 9 10 11 12; do am force-stop $P; sleep .3; input keyevent HOME; sleep ${GAP:-1}; done; logcat -d -b events" | grep activity_launch_time | grep $P | tr -d ']\r' | awk -F, '{print $4}' | tail -n 10 | sort -n | tr '\n' ' ')
sleep 2
APPS=$(_xy "All apps") || { echo "All apps not found" >&2; exit 1; }
read -r W H < <(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+' | tr x ' ')
M=$((W/2)); LO=$((H*3/4)); HI=$((H/4))
part() { adb shell "dumpsys gfxinfo $P reset >/dev/null; $2; sleep .4; dumpsys gfxinfo $P" | awk -v n="$1" '/Total frames/{t=$4} /^Janky frames:/{j=$3} /^50th perc/{a=$3} /^90th perc/{b=$3} /^99th perc/{c=$3} END{printf "  %-10s frames %-5s late %-4s 50%% %-6s 90%% %-6s 99%% %s\n",n,t,j,a,b,c}'; }
echo "$1 ${2:-}"
echo "  cold start ms: $C| middle $(echo $C | awk '{print ($5+$6)/2}')"
part open "for i in 1 2 3 4 5 6; do input tap $APPS; sleep .5; input keyevent HOME; sleep .5; done"
part scroll "input tap $APPS; sleep .8; for i in 1 2 3 4 5; do input swipe $M $LO $M $HI 150; sleep .3; input swipe $M $HI $M $LO 150; sleep .3; done"
adb shell input keyevent HOME; sleep .6
part home "for i in 1 2 3 4 5; do input swipe $M $LO $M $HI 150; sleep .3; input swipe $M $HI $M $LO 150; sleep .3; done"
