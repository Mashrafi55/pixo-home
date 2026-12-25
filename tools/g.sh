#!/usr/bin/env bash
# Runs Gradle for the Android project with this computer's tools.
# Build output and caches stay on the home drive (the project drive is slow for builds).
set -euo pipefail
source "$HOME/android-dev/env.sh"
cd "$(dirname "$(readlink -f "$0")")/../android"
exec bash ./gradlew --project-cache-dir "$HOME/android-dev/build/retro-launcher/.gradle" "$@"
