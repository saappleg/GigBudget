#!/bin/bash
# Headless emulator control for this VM.
#   bash scripts/emulator.sh start     boot the AVD in the background
#   bash scripts/emulator.sh wait      block until Android reports boot_completed
#   bash scripts/emulator.sh shot FILE screenshot to FILE (default .emu/screen.png)
#   bash scripts/emulator.sh stop      shut the emulator down
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1
. scripts/env.sh
LOG=${LOG:-$HOME/emu.log}

case "${1:-start}" in
  start)
    mkdir -p "$ANDROID_AVD_HOME"
    if pgrep -f "qemu-system-.*$AVD" >/dev/null; then
      echo "already running"
      exit 0
    fi
    # setsid does not exist on macOS; plain nohup detaches there just as well.
    if command -v setsid >/dev/null 2>&1; then
      setsid nohup emulator -avd "$AVD" -no-window -no-audio -no-snapshot \
        -no-boot-anim -gpu swiftshader_indirect -memory 2048 -cores 2 \
        -partition-size 4096 -no-metrics > "$LOG" 2>&1 &
    else
      nohup emulator -avd "$AVD" -no-window -no-audio -no-snapshot \
        -no-boot-anim -gpu swiftshader_indirect -memory 2048 -cores 2 \
        -partition-size 4096 -no-metrics > "$LOG" 2>&1 &
    fi
    echo "starting $AVD (log: $LOG)"
    ;;
  wait)
    adb wait-for-device
    for _ in $(seq 1 60); do
      if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
        echo "booted: Android $(adb shell getprop ro.build.version.release) / API $(adb shell getprop ro.build.version.sdk)"
        exit 0
      fi
      sleep 5
    done
    echo "timed out waiting for boot"
    tail -20 "$LOG" 2>/dev/null
    exit 1
    ;;
  shot)
    out=${2:-.emu/screen.png}
    mkdir -p "$(dirname "$out")"
    adb exec-out screencap -p > "$out"
    echo "wrote $out"
    ;;
  stop)
    adb emu kill >/dev/null 2>&1 || true
    sleep 2
    echo "stopped"
    ;;
  *)
    echo "usage: $0 {start|wait|shot [FILE]|stop}"
    exit 2
    ;;
esac
