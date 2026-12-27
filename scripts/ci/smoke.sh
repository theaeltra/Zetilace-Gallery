#!/usr/bin/env bash
# Installs the release APK on the running emulator and checks that it starts.
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
mkdir -p "$out/screenshots"

fail() { echo "::error::$*"; exit 1; }

save_state() {
    adb logcat -d > "$out/logcat.txt" || true
    adb exec-out screencap -p > "$out/screenshots/last.png" || true
}
trap save_state EXIT

dump_ui() {
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || return 1
    adb exec-out cat /sdcard/ui.xml
}

wait_for_text() {
    for _ in $(seq 1 30); do
        if dump_ui | tee "$out/ui.xml" | grep -qF "$1"; then return 0; fi
        sleep 1
    done
    fail "Text not found on screen: $1"
}

check_alive() {
    adb shell pidof "$app" > /dev/null || fail "$app is not running"
    adb logcat -d > "$out/logcat.txt"
    if grep -E "FATAL EXCEPTION|ANR in $app|Fatal signal" "$out/logcat.txt"; then
        fail "Crash found in logcat"
    fi
}

version="$(sed -n 's/^version = "\(.*\)"/\1/p' rust/Cargo.toml | head -1)"

adb install -r "$apk"
adb logcat -c
for mode in no yes; do
    adb shell cmd uimode night "$mode"
    adb shell am force-stop "$app"
    adb shell am start -W -n "$app/.MainActivity"
    wait_for_text "$version"
    check_alive
    adb exec-out screencap -p > "$out/screenshots/start-night-$mode.png"
done
echo "Smoke test passed"
