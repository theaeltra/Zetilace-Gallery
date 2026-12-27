#!/usr/bin/env bash
# Visits the main screens on a small phone, with a large font, in landscape and on a tablet.
# Usage: screens.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
album=/sdcard/Pictures/Screens
work="$(mktemp -d)"
source "$(dirname "$0")/device.sh"

restore_screen() {
    save_state
    adb shell wm size reset || true
    adb shell wm density reset || true
    adb shell settings put system font_scale 1.0 || true
}
trap restore_screen EXIT

# Takes a screenshot, and lists buttons that TalkBack could not name or that are hard to hit.
look() {
    sleep 1
    screenshot "$1"
    dump_ui > "$out/ui.xml" || return 0
    python3 - "$out/ui.xml" "$1" "$app" <<'PY'
import re, sys
import xml.etree.ElementTree as tree

path, name, app = sys.argv[1:]
SMALLEST = 48 * 320 // 160 - 2
for node in tree.parse(path).iter("node"):
    if node.get("package") != app or node.get("clickable") != "true" or node.get("class", "").endswith("EditText"):
        continue
    label = next((n.get("text") or n.get("content-desc") for n in node.iter("node")
                  if n.get("text") or n.get("content-desc")), None)
    left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
    if label is None:
        print(f"::warning::{name}: button without a name at {node.get('bounds')}")
    elif min(right - left, bottom - top) < SMALLEST:
        # Can also be an item that is scrolled half out of view.
        print(f"{name}: '{label}' is only {right - left} x {bottom - top} pixels")
PY
}

# Every size uses 2 pixels per dp: tour <name> <width dp> <height dp> <font scale>
tour() {
    echo "== $1"
    adb shell wm size "$(($2 * 2))x$(($3 * 2))"
    adb shell wm density 320
    adb shell settings put system font_scale "$4"
    sleep 3
    start_app
    wait_for_text "Albums"
    look "$1-library"
    tap_text "Search"
    wait_for_text "Library"
    look "$1-search"

    start_app
    tap_text "Albums"
    wait_for_text "More options"
    look "$1-albums"
    tap_text "More options"
    tap_text "Settings"
    wait_for_text "Appearance"
    look "$1-settings"
    adb shell input keyevent KEYCODE_BACK
    tap_text "More options"
    tap_text "Trash"
    sleep 1
    look "$1-trash"
    adb shell input keyevent KEYCODE_BACK

    scroll_to "Screens, 3 items"
    tap_node "Screens, 3 items"
    tap_text "Select"
    tap_text "Select all"
    wait_for_text "3 selected"
    look "$1-selected"
    tap_text "Copy"
    wait_for_text "Copy to"
    look "$1-folders"

    start_app
    tap_text "Albums"
    scroll_to "Screens, 3 items"
    tap_node "Screens, 3 items"
    scroll_to "Photo, January 1, 2001"
    tap_node "Photo, January 1, 2001"
    wait_for_text "More options"
    look "$1-viewer"
    tap_text "More options"
    tap_text "Edit"
    wait_for_text "Turn right"
    look "$1-edit"
    check_alive
}

mkdir -p "$out"
install_app
python3 scripts/ci/make_media.py "$work/media" 2
python3 scripts/ci/make_photo.py "$work/media/large.jpg"
adb shell rm -rf "$album"
adb shell mkdir -p "$album"
adb push "$work/media/IMG_1.png" "$work/media/IMG_2.png" "$work/media/large.jpg" "$album/" > /dev/null
scan "$album/IMG_1.png" "$album/IMG_2.png" "$album/large.jpg"
allow_all_files
if [ "$sdk" -ge 33 ]; then adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS; fi

tour small 320 568 1.0
tour large-font 360 740 2.0
tour landscape 800 360 1.0
tour tablet 1280 800 1.0

adb shell rm -rf "$album"
scan "$album/IMG_1.png" "$album/IMG_2.png" "$album/large.jpg"
echo "Screens test passed on API $sdk"
