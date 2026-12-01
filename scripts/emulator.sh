#!/bin/bash
# Headless emulator control for this VM.
#   bash scripts/emulator.sh start     boot the AVD in the background
#   bash scripts/emulator.sh wait      block until Android reports boot_completed
#   bash scripts/emulator.sh shot FILE screenshot to FILE (default .emu/screen.png)
#   bash scripts/emulator.sh stop      shut the emulator down
set -uo pipefail

export JAVA_HOME=$(ls -d "$HOME"/tools/jdk-2* | head -1)
export ANDROID_HOME=$HOME/android-sdk
export LD_LIBRARY_PATH=$ANDROID_HOME/emulator/lib64:$HOME/tools/libs/usr/lib/x86_64-linux-gnu:${LD_LIBRARY_PATH:-}
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH
# Keep the AVD's multigigabyte disk image out of the checkpointed home directory.
export ANDROID_AVD_HOME=${ANDROID_AVD_HOME:-/tmp/avd}
mkdir -p "$ANDROID_AVD_HOME"
AVD=${AVD:-gigbudget_36}
LOG=${LOG:-$HOME/emu.log}

case "${1:-start}" in
  start)
    pgrep -f "qemu-system-x86_64.*$AVD" >/dev/null && { echo "already running"; exit 0; }
    setsid nohup emulator -avd "$AVD" -no-window -no-audio -no-snapshot \
      -no-boot-anim -gpu swiftshader_indirect -memory 2048 -cores 2 -partition-size 4096 -no-metrics \
      > "$LOG" 2>&1 &
    echo "starting $AVD, log: $LOG"
    ;;
  wait)
    adb wait-for-device
    for _ in $(seq 1 60); do
      [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] \
        && { echo "booted: $(adb shell getprop ro.build.version.release) / API $(adb shell getprop ro.build.version.sdk)"; exit 0; }
      sleep 5
    done
    echo "timed out waiting for boot"; tail -20 "$LOG"; exit 1
    ;;
  shot)
    out=${2:-.emu/screen.png}; mkdir -p "$(dirname "$out")"
    adb exec-out screencap -p > "$out" && echo "wrote $out"
    ;;
  stop)
    adb emu kill >/dev/null 2>&1 || true
    sleep 2; echo "stopped"
    ;;
  *) echo "usage: $0 {start|wait|shot FILE|stop}"; exit 2 ;;
esac
