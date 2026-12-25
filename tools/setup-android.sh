#!/usr/bin/env bash
# Installs the build tools for this project into the home folder (no admin rights needed).
# Every download is checked against its published checksum before it is unpacked.
set -euo pipefail
DEV="$HOME/android-dev"; SDK="$HOME/Android/Sdk"; DL="$DEV/downloads"
mkdir -p "$DL" "$SDK/cmdline-tools" "$HOME/.local/bin"
get() { [ -f "$DL/$2" ] || curl -fL --retry 3 -o "$DL/$2.part" "$1" && { [ -f "$DL/$2" ] || mv "$DL/$2.part" "$DL/$2"; }; }

# Java 21 (Eclipse Temurin)
JDK_URL='https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_linux_hotspot_21.0.13.1_2.tar.gz'
JDK_SHA=bb8a93f9ae6e7a693b2b721e85dbeff26ae1a77447985a8d7afcdd9c7cf6222e
if [ ! -x "$DEV/jdk-21/bin/java" ]; then
  get "$JDK_URL" jdk21.tar.gz
  echo "$JDK_SHA  $DL/jdk21.tar.gz" | sha256sum -c -
  mkdir -p "$DEV/jdk-21" && tar -xzf "$DL/jdk21.tar.gz" -C "$DEV/jdk-21" --strip-components=1
fi

# GitHub command-line tool
GH=2.108.0
if [ ! -x "$HOME/.local/bin/gh" ]; then
  get "https://github.com/cli/cli/releases/download/v$GH/gh_${GH}_linux_amd64.tar.gz" "gh_${GH}_linux_amd64.tar.gz"
  get "https://github.com/cli/cli/releases/download/v$GH/gh_${GH}_checksums.txt" gh_checksums.txt
  (cd "$DL" && grep " gh_${GH}_linux_amd64.tar.gz\$" gh_checksums.txt | sha256sum -c -)
  mkdir -p "$DEV/gh" && tar -xzf "$DL/gh_${GH}_linux_amd64.tar.gz" -C "$DEV/gh" --strip-components=1
  ln -sf "$DEV/gh/bin/gh" "$HOME/.local/bin/gh"
fi

# Android command-line tools (checksum from Google's own package index)
CLT=commandlinetools-linux-17093898_latest.zip
if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  get "https://dl.google.com/android/repository/$CLT" "$CLT"
  get "https://dl.google.com/android/repository/repository2-3.xml" repository2-3.xml
  SUM=$(sha1sum "$DL/$CLT" | cut -d' ' -f1)
  grep -q "$SUM" "$DL/repository2-3.xml" || { echo "command-line tools checksum not in Google's index"; exit 1; }
  rm -rf "$DL/clt" && mkdir "$DL/clt" && unzip -q "$DL/$CLT" -d "$DL/clt"
  mv "$DL/clt/cmdline-tools" "$SDK/cmdline-tools/latest" && rm -rf "$DL/clt"
fi

export JAVA_HOME="$DEV/jdk-21" ANDROID_HOME="$SDK"
SM="$SDK/cmdline-tools/latest/bin/sdkmanager"
yes | "$SM" --licenses >/dev/null || true
"$SM" --install "platform-tools" "platforms;android-37.0" "build-tools;36.0.0" | grep -v '^\[' || true
ln -sf "$SDK/platform-tools/adb" "$HOME/.local/bin/adb"

cat > "$DEV/env.sh" <<ENV
export JAVA_HOME="$DEV/jdk-21"
export ANDROID_HOME="$SDK"
export GRADLE_USER_HOME="$DEV/gradle-home"
export PATH="\$JAVA_HOME/bin:\$ANDROID_HOME/platform-tools:\$ANDROID_HOME/cmdline-tools/latest/bin:\$ANDROID_HOME/emulator:\$PATH"
ENV
echo "== installed"; "$DEV/jdk-21/bin/java" -version 2>&1 | head -1; "$HOME/.local/bin/gh" --version | head -1; "$SDK/platform-tools/adb" version | head -1; ls "$SDK/platforms" "$SDK/build-tools"
