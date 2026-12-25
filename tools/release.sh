#!/usr/bin/env bash
# Builds both editions for other people, signed with the real key in ~/.config/pixo-home (never in this project).
set -euo pipefail
source "$HOME/android-dev/env.sh"
HERE="$(dirname "$(readlink -f "$0")")"
KEY="$HOME/.config/pixo-home"
[ -r "$KEY/pixo-release.p12" ] && [ -r "$KEY/password.txt" ] || { echo "The signing key is not in $KEY. Put your copy back there first." >&2; exit 1; }
bash "$HERE/g.sh" --console=plain -q assembleRelease
OUT="$HOME/android-dev/build/retro-launcher/app/outputs/apk"
SIGN="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/apksigner"
for e in light full; do
  APK="$OUT/pixo-home-$e.apk"
  "$SIGN" sign --ks "$KEY/pixo-release.p12" --ks-key-alias pixo --ks-pass "file:$KEY/password.txt" --out "$APK" "$OUT/$e/release/app-$e-release-unsigned.apk"
  "$SIGN" verify "$APK"
  echo "$APK"
done
