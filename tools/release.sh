#!/usr/bin/env bash
# Builds the small release version for our own phone, signed with this computer's test key,
# so it installs over the test version and keeps the set-up. Not for public release.
set -euo pipefail
exec bash "$(dirname "$(readlink -f "$0")")/g.sh" --console=plain -q assembleRelease \
  -Pandroid.injected.signing.store.file="$HOME/.android/debug.keystore" -Pandroid.injected.signing.store.password=android \
  -Pandroid.injected.signing.key.alias=androiddebugkey -Pandroid.injected.signing.key.password=android
