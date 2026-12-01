#!/bin/bash
# Shared environment for every script in this folder.
# Source it ('. scripts/env.sh'); never execute it.
#
# Works on both layouts this project gets built on:
#   Linux cloud box : SDK in $HOME/android-sdk, JDK unpacked in $HOME/tools,
#                     emulator needs X11 libs unpacked in $HOME/tools/libs
#   macOS laptop    : SDK in $HOME/Library/Android/sdk, JDKs from java_home
#
# Nothing here lands in the repo, so a checkout stays small.

# ---------------------------------------------------------------- Android SDK
# Respect an explicit ANDROID_HOME, otherwise take the first that looks real.
if [ -z "${ANDROID_HOME:-}" ] || [ ! -d "${ANDROID_HOME:-/nonexistent}/platform-tools" ]; then
  for candidate in "$HOME/Library/Android/sdk" "$HOME/android-sdk"; do
    if [ -d "$candidate/platform-tools" ]; then
      ANDROID_HOME=$candidate
      break
    fi
  done
fi
export ANDROID_HOME=${ANDROID_HOME:-$HOME/Library/Android/sdk}
export PATH=$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH

# ------------------------------------------------------------------------ JDK
# AGP 9 is happiest on 21; this Mac's default java is 26, so pick 21 when there
# is one. Only set it if the caller has not.
if [ -z "${JAVA_HOME:-}" ]; then
  if [ -x /usr/libexec/java_home ]; then
    JAVA_HOME=$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home 2>/dev/null || true)
  else
    JAVA_HOME=$(ls -d "$HOME"/tools/jdk-2* 2>/dev/null | head -1)
  fi
fi
if [ -n "${JAVA_HOME:-}" ]; then
  export JAVA_HOME
  export PATH=$JAVA_HOME/bin:$PATH
fi

# ------------------------------------------------------------- emulator glue
# The headless Linux box has no root and no X11, so the libraries the emulator
# links against are unpacked here (see fix-emulator-libs.sh). On macOS there is
# nothing to do.
if [ -d "$HOME/tools/libs/usr/lib/x86_64-linux-gnu" ]; then
  export LD_LIBRARY_PATH=$ANDROID_HOME/emulator/lib64:$HOME/tools/libs/usr/lib/x86_64-linux-gnu:${LD_LIBRARY_PATH:-}
fi

# ------------------------------------------------------------------------ AVD
# Keep the AVD's multigigabyte disk image off the checkpointed home on Linux;
# macOS keeps it in the usual place because /tmp is not a disk.
if [ "$(uname -s)" = "Darwin" ]; then
  export ANDROID_AVD_HOME=${ANDROID_AVD_HOME:-$HOME/.android/avd}
  DEFAULT_AVD=gigbudget_arm64
else
  export ANDROID_AVD_HOME=${ANDROID_AVD_HOME:-/tmp/avd}
  DEFAULT_AVD=gigbudget_36
fi
export AVD=${AVD:-$DEFAULT_AVD}

# adb refuses to act when it can see more than one device, and a restarted adb
# server can briefly list a stale emulator next to the live one. Pin the single
# attached emulator so every script talks to the same one.
if [ -z "${ANDROID_SERIAL:-}" ] && command -v adb >/dev/null 2>&1; then
  only=$(adb devices 2>/dev/null | awk '$2 == "device" { print $1 }')
  if [ -n "$only" ] && [ "$(printf '%s\n' "$only" | wc -l)" -eq 1 ]; then
    export ANDROID_SERIAL=$only
  fi
fi
