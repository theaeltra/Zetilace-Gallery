#!/usr/bin/env bash
# Scrolls through 50,000 test items with the debug APK, then checks other screen setups.
# Usage: scroll.sh <debug apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery.debug
album=/sdcard/Pictures/Scroll
work="$(mktemp -d)"
# shellcheck source=scripts/ci/device.sh
source "$(dirname "$0")/device.sh"

# Drags the fast scroller to a screen height. It hides soon after scrolling, so scroll first.
drag_scroller() {
    adb shell input swipe "$middle" $((height / 2)) "$middle" $((height / 2 + $2)) 400
    wait_for_text "Fast scroll"
    local left top right bottom x
    read -r left top right bottom <<< "$(bounds_of "Fast scroll")"
    x=$(((left + right) / 2))
    adb shell input swipe "$x" $(((top + bottom) / 2)) "$x" "$1" 1500
}

# Text of the bar at the top, which names the day of the first photos.
top_label() {
    dump_ui > "$out/ui.xml" || fail "Screen could not be read"
    python3 - "$out/ui.xml" <<'PY'
import re, sys
import xml.etree.ElementTree as tree
texts = [n for n in tree.parse(sys.argv[1]).iter("node") if n.get("text")]
print(min(texts, key=lambda n: int(re.findall(r"-?\d+", n.get("bounds"))[1])).get("text"))
PY
}

expect_label() {
    local label
    label="$(top_label)"
    [ "$label" = "$1" ] || fail "$2: the grid moved from '$1' to '$label'"
}

# Each event waits for the app. If the first one takes longer than the whole swipe, no movement is sent and the
# swipe becomes a tap, so it must not be too short.
fling() {
    for _ in $(seq 1 "$1"); do
        adb shell input swipe "$middle" "$2" "$middle" "$3" 300
    done
}

echo "== 50,000 items"
install_app
adb shell cmd uimode night no
python3 scripts/ci/make_media.py "$work/media" 12
adb shell mkdir -p "$album"
adb push "$work/media/." "$album/" > /dev/null
record_video "$album/video.mp4" || echo "::warning::No test video"
scan
sleep 5
adb shell appops set --uid "$app" MANAGE_EXTERNAL_STORAGE allow
adb shell run-as "$app" mkdir -p files
adb shell run-as "$app" touch files/test-items
# Keeps the fast scroller visible long enough to be found.
adb shell settings put secure accessibility_interactive_ui_timeout_ms 30000
read -r width height <<< "$(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /')"
middle=$((width / 2))

start_app
wait_for_text "Library"
wait_for_text "Change photo size"
sleep 3
screenshot top
# The very first touch is the slowest.
adb shell input swipe "$middle" $((height * 3 / 4)) "$middle" $((height / 2)) 1500
adb shell dumpsys gfxinfo "$app" reset > /dev/null
fling 60 $((height * 3 / 4)) $((height / 5))
adb shell dumpsys gfxinfo "$app" > "$out/gfxinfo.txt"
grep -E "Total frames|Janky frames:|percentile" "$out/gfxinfo.txt" || true
screenshot after-fling
check_alive

for _ in 1 2 3; do
    drag_scroller $((height - 1)) -300
    wait_for_text "50,000 items"
    drag_scroller 1 300
    wait_for_text "Change photo size"
done
drag_scroller $((height - 1)) -300
wait_for_text "50,000 items"
screenshot end
fling 10 $((height / 4)) $((height * 3 / 4))
check_alive

echo "== Rotation, dark theme, language and font size"
drag_scroller $((height / 2)) -300
sleep 2
screenshot half
portrait="$(top_label)"
echo "Day at the top: $portrait"
[ "$portrait" != "Library" ] || fail "The grid is still at the top"
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 4
screenshot half-landscape
landscape="$(top_label)"
adb shell input keyevent KEYCODE_HOME
sleep 3
adb shell am kill "$app"
sleep 1
if adb shell pidof "$app"; then fail "The app was not stopped in the background"; fi
adb shell am start -W -n "$app/com.zetilace.gallery.MainActivity"
wait_for_text "$landscape"
screenshot half-restored
expect_label "$landscape" "Restart by the system"
adb shell settings put system user_rotation 0
sleep 3
screenshot half-portrait
expect_label "$portrait" "Rotation"
adb shell cmd uimode night yes
adb shell cmd locale set-app-locales "$app" --locales in
adb shell settings put system font_scale 2.0
start_app
wait_for_text "Pustaka"
sleep 3
screenshot dark-indonesian-large-font
tap_text "Album"
sleep 1
screenshot albums
check_alive
adb shell settings put system font_scale 1.0
echo "Scroll test passed"
