#!/bin/bash
# Shared environment for every script in this folder.
# Source it ('. scripts/env.sh'); never execute it.
#
# Everything heavy lives outside the repo: JDK and SDK in $HOME, the AVD's
# multigigabyte disk image in /tmp, and the unpacked X11 libraries the emulator
# needs in $HOME/tools/libs.

# JDK
JDK=$(ls -d "$HOME"/tools/jdk-2* 2>/dev/null | head -1)
if [ -n "$JDK" ]; then
  export JAVA_HOME=$JDK
  export PATH=$JAVA_HOME/bin:$PATH
fi

# Android SDK and emulator
export ANDROID_HOME=${ANDROID_HOME:-$HOME/android-sdk}
export PATH=$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH

# The emulator binary links against X11 even with -no-window; those libraries
# are unpacked here because this box has no root (see fix-emulator-libs.sh).
export LD_LIBRARY_PATH=$ANDROID_HOME/emulator/lib64:$HOME/tools/libs/usr/lib/x86_64-linux-gnu:${LD_LIBRARY_PATH:-}

# AVD home, kept off the checkpointed home directory.
export ANDROID_AVD_HOME=${ANDROID_AVD_HOME:-/tmp/avd}
export AVD=${AVD:-gigbudget_36}
