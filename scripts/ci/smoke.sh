#!/usr/bin/env bash
# Installs the release APK on the running emulator and checks access, indexing and live updates.
# Usage: smoke.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
album=/sdcard/Pictures/Smoke
sdk="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
work="$(mktemp -d)"
mkdir -p "$out/screenshots"

fail() { echo "::error::API $sdk: $*"; exit 1; }

save_state() {
    adb logcat -d > "$out/logcat.txt" || true
    adb exec-out screencap -p > "$out/screenshots/last.png" || true
}
trap save_state EXIT

dump_ui() {
    adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1 || return 1
    adb exec-out cat /data/local/tmp/ui.xml
}

wait_for_text() {
    for _ in $(seq 1 30); do
        if dump_ui > "$out/ui.xml" && grep -qF "\"$1\"" "$out/ui.xml"; then return 0; fi
        sleep 1
    done
    fail "Text not found on screen: $1"
}

tap_text() {
    wait_for_text "$1"
    local point
    point="$(python3 - "$out/ui.xml" "$1" <<'PY'
import re, sys
import xml.etree.ElementTree as tree
for node in tree.parse(sys.argv[1]).iter("node"):
    if node.get("text") == sys.argv[2]:
        left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
        print((left + right) // 2, (top + bottom) // 2)
        break
PY
)"
    # shellcheck disable=SC2086
    adb shell input tap $point
}

wait_for_activity() {
    for _ in $(seq 1 20); do
        if adb shell dumpsys activity activities | grep -E "ResumedActivity" | grep -q "$1"; then return 0; fi
        sleep 1
    done
    fail "Activity not in front: $1"
}

check_alive() {
    adb shell pidof "$app" > /dev/null || fail "$app is not running"
    adb logcat -d > "$out/logcat.txt"
    # Other apps on the emulator crash too. Native crash lines show the last 15 characters only.
    if grep -F -e "Process: $app," -e "ANR in $app" -e ">>> $app <<<" -e "(${app: -15})" "$out/logcat.txt"; then
        fail "Crash found in logcat"
    fi
    if grep -E "MediaRepository: Sync failed|MediaStoreSync: Could not scan" "$out/logcat.txt"; then
        fail "Sync error found in logcat"
    fi
}

start_app() {
    adb shell am force-stop "$app"
    adb shell am start -W -n "$app/.MainActivity"
}

screenshot() {
    adb exec-out screencap -p > "$out/screenshots/$1.png"
}

scan() {
    if [ "$sdk" -ge 30 ]; then
        adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null
    else
        for file in "$@"; do
            adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
                -d "file:///storage/emulated/0${file#/sdcard}" > /dev/null
        done
    fi
}

count_media() {
    adb shell "content query --uri content://media/external/file --projection _id \
        --where 'media_type=1 OR media_type=3'" | grep -c '^Row:' || true
}

wait_for_media() {
    local count=
    for _ in $(seq 1 30); do
        count="$(count_media)"
        [ "$count" = "$1" ] && return 0
        sleep 1
    done
    fail "MediaStore has $count items instead of $1"
}

echo "== Access screen"
adb install -r "$apk"
adb logcat -G 16M
adb logcat -c
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
before="$(count_media)"
for mode in no yes; do
    if [ "$sdk" -ge 29 ]; then adb shell cmd uimode night "$mode"; fi
    start_app
    wait_for_text "Allow file access"
    screenshot "access-night-$mode"
done
if [ "$sdk" -ge 30 ]; then
    tap_text "Allow file access"
    wait_for_activity com.android.settings
    screenshot access-settings
fi
check_alive

echo "== Indexing"
python3 scripts/ci/make_media.py "$work/media" 6
adb shell mkdir -p "$album"
files=()
for at in 1 2 3 4 5; do
    adb push "$work/media/IMG_$at.png" "$album/IMG_$at.png" > /dev/null
    files+=("$album/IMG_$at.png")
done
scan "${files[@]}"
total=$((before + 5))
wait_for_media "$total"

if [ "$sdk" -ge 30 ]; then
    if [ "$sdk" -ge 33 ]; then
        adb shell pm grant "$app" android.permission.READ_MEDIA_IMAGES
        adb shell pm grant "$app" android.permission.READ_MEDIA_VIDEO
    else
        adb shell pm grant "$app" android.permission.READ_EXTERNAL_STORAGE
    fi
    start_app
    wait_for_text "$total items"
    wait_for_text "You can view your media. Allow file access to copy, move or delete it."
    screenshot library-view-only
    adb shell appops set --uid "$app" MANAGE_EXTERNAL_STORAGE allow
else
    adb shell pm grant "$app" android.permission.READ_EXTERNAL_STORAGE
    adb shell pm grant "$app" android.permission.WRITE_EXTERNAL_STORAGE
fi
start_app
wait_for_text "$total items"
if grep -qF "Allow file access" "$out/ui.xml"; then fail "Notice shown despite full access"; fi
screenshot library

echo "== Live updates"
adb push "$work/media/IMG_6.png" "$album/IMG_6.png" > /dev/null
scan "$album/IMG_6.png"
wait_for_media $((total + 1))
wait_for_text "$((total + 1)) items"
adb shell "content delete --uri content://media/external/file --where \"_data LIKE '%/Smoke/IMG_1.png'\""
wait_for_media "$total"
wait_for_text "$total items"
check_alive

echo "== Restart with cached index"
start_app
wait_for_text "$total items"
check_alive
echo "Smoke test passed on API $sdk"
