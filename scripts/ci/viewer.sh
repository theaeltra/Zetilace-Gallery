#!/usr/bin/env bash
# Opens photos and videos with the release APK: zoom, details, 100 page changes, video and other apps.
# Usage: viewer.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
album=/sdcard/Pictures/Viewer
work="$(mktemp -d)"
# shellcheck source=scripts/ci/device.sh
source "$(dirname "$0")/device.sh"

# Finds part of a text or description, and prints all of it.
find_text() {
    for _ in $(seq 1 30); do
        if dump_ui > "$out/ui.xml" && grep -oE "\"$1\"" "$out/ui.xml" | head -1 | tr -d '"' | grep .; then return 0; fi
        sleep 1
    done
    fail "Nothing on screen matches: $1"
}

memory_kb() {
    adb shell dumpsys meminfo "$app" | awk '$1 == "TOTAL" && $2 ~ /^[0-9]+$/ { print $2; exit }'
}

# Turns pages: turn <times> <from x> <to x>
turn() {
    for _ in $(seq 1 "$1"); do
        adb shell input swipe "$2" $((height / 2)) "$3" $((height / 2)) 100
        sleep 0.3
    done
}
next_page() { turn "$1" $((width * 9 / 10)) $((width / 10)); }
previous_page() { turn "$1" $((width / 10)) $((width * 9 / 10)); }

pull_down() { adb shell input swipe "$middle" $((height * 2 / 5)) "$middle" $((height * 4 / 5)) 200; }

player_count() { adb logcat -d | grep -cE "ExoPlayerImpl: $1 " || true; }

echo "== Media"
adb shell rm -rf /sdcard/Pictures/Smoke
install_app
adb shell mkdir -p "$album"
python3 scripts/ci/make_media.py "$work/media" 10
python3 scripts/ci/make_photo.py "$work/media/large.jpg"
adb push "$work/media/." "$album/" > /dev/null
record_video "$album/video.mp4"
files=("$album/large.jpg" "$album/video.mp4")
for at in $(seq 1 10); do files+=("$album/IMG_$at.png"); done
scan "${files[@]}"
allow_all_files
read -r width height <<< "$(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /')"
middle=$((width / 2))

echo "== Large photo"
start_app
large="$(find_text "Photo, January 1, 2001")"
video="$(find_text "Video, [^\"]*Today")"
tap_text "$large"
wait_for_text "Back"
wait_for_text "January 1, 2001"
sleep 3
screenshot large
# A double tap through adb is too slow to count as one.
tap_text "More options"
tap_text "Zoom in"
tap_text "More options"
wait_for_text "Zoom out"
adb shell input keyevent KEYCODE_BACK
sleep 3
screenshot large-zoomed
check_alive
# Android does not hide the location from apps with access to all files.
if [ "$sdk" -ge 30 ]; then allow_viewing; fi
if [ "$sdk" -ge 29 ]; then adb shell pm revoke "$app" android.permission.ACCESS_MEDIA_LOCATION; fi
start_app
tap_text "$large"
tap_text "Info"
if [ "$sdk" -ge 29 ]; then
    find_text "Show location" > /dev/null
    adb shell pm grant "$app" android.permission.ACCESS_MEDIA_LOCATION
    start_app
    tap_text "$large"
    tap_text "Info"
fi
sleep 2
adb shell input swipe "$middle" $((height * 3 / 4)) "$middle" $((height / 4)) 300
find_text "[^\"]*Zetilace Test Camera[^\"]*"
find_text "[^\"]*-6.17500, 106.81667[^\"]*"
screenshot info
adb shell input keyevent KEYCODE_BACK
# The sheet is a window of its own, which takes all touches until it is gone.
wait_for_text "More options"
pull_down
wait_for_text "Change photo size"
check_alive
allow_all_files
start_app

echo "== 100 page changes"
tap_text "$video"
wait_for_text "Back"
next_page 12
wait_for_text "January 1, 2001"
previous_page 12
wait_for_text "Play"
first="$(memory_kb)"
for _ in 1 2 3; do
    next_page 12
    wait_for_text "January 1, 2001"
    previous_page 12
    wait_for_text "Play"
done
next_page 4
last="$(memory_kb)"
echo "Memory after 24 page changes: $first kB, after 100: $last kB"
[ $((last - first)) -lt 150000 ] || fail "Memory grew from $first kB to $last kB"
adb shell dumpsys meminfo "$app" > "$out/meminfo.txt"
previous_page 4
check_alive

echo "== Video"
for _ in 1 2 3; do
    tap_text "Play"
    find_text "Position in video" > /dev/null
    sleep 1
    next_page 1
    previous_page 1
    wait_for_text "Play"
done
tap_text "Play"
find_text "Position in video" > /dev/null
screenshot video
adb shell input keyevent KEYCODE_BACK
wait_for_text "Change photo size"
sleep 1
created="$(player_count Init)"
released="$(player_count Release)"
echo "Video players: $created created, $released released"
[ "$created" -ge 1 ] || fail "No video player was created"
[ "$created" = "$released" ] || fail "$created video players were created, but $released released"
check_alive

echo "== Opened by another app"
id="$(adb shell "content query --uri content://media/external/images/media --projection _id \
    --where \"_display_name='large.jpg'\"" | tr -d '\r' | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)"
adb shell am force-stop "$app"
adb shell am start -W -a android.intent.action.VIEW -d "content://media/external/images/media/$id" \
    -t image/jpeg -n "$app/com.zetilace.gallery.ViewerActivity"
wait_for_text "Back"
sleep 3
screenshot opened-by-other-app
if grep -qF "This file could not be opened." "$out/ui.xml"; then fail "The photo could not be opened"; fi
check_alive

if grep -E "OutOfMemoryError.*" "$out/logcat.txt"; then fail "Out of memory"; fi
echo "Viewer test passed on API $sdk"
