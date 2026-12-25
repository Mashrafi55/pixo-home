#!/usr/bin/env bash
# Builds the version for other people, signed with the real key in ~/.config/pixo-home (never in this project).
#   tools/release.sh          -> pixo-home.apk
#   tools/release.sh --move   -> pixo-home-move.apk, once, for a phone that still has a version with this computer's
#                                test key: it carries a proof that the new key follows the old one. Never share it.
set -euo pipefail
source "$HOME/android-dev/env.sh"
HERE="$(dirname "$(readlink -f "$0")")"
KEY="$HOME/.config/pixo-home"
[ -r "$KEY/pixo-release.p12" ] && [ -r "$KEY/password.txt" ] || { echo "The signing key is not in $KEY. Put your copy back there first." >&2; exit 1; }
bash "$HERE/g.sh" --console=plain -q assembleRelease
OUT="$HOME/android-dev/build/retro-launcher/app/outputs/apk/release"
SIGN="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/apksigner"
NEW=(--ks "$KEY/pixo-release.p12" --ks-key-alias pixo --ks-pass "file:$KEY/password.txt")
if [ "${1:-}" = --move ]; then
  APK="$OUT/pixo-home-move.apk"
  "$SIGN" sign --ks "$HOME/.android/debug.keystore" --ks-key-alias androiddebugkey --ks-pass pass:android \
    --next-signer "${NEW[@]}" --lineage "$KEY/move.lineage" --rotation-min-sdk-version 28 --out "$APK" "$OUT/app-release-unsigned.apk"
else
  APK="$OUT/pixo-home.apk"
  "$SIGN" sign "${NEW[@]}" --out "$APK" "$OUT/app-release-unsigned.apk"
fi
"$SIGN" verify "$APK"
echo "$APK"
