#!/usr/bin/env bash
# Installs an app file on the connected phone and lets Android turn it into fast machine code at once,
# instead of days later while the phone charges. Keeps the set-up. Needs ANDROID_SERIAL: bash tools/install.sh file.apk
set -euo pipefail
source "$HOME/android-dev/env.sh"
: "${ANDROID_SERIAL:?set ANDROID_SERIAL to the phone}"
adb install -r "$1"
adb shell cmd package compile -m speed -f org.retrolauncher
