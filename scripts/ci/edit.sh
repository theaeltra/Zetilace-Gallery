#!/usr/bin/env bash
# Turns and crops a photo, and checks that the copies are right and the photo is untouched.
# Usage: edit.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
album=/sdcard/Pictures/Paint
work="$(mktemp -d)"
source "$(dirname "$0")/device.sh"

# Opens the editor for the photo that is shown.
open_editor() {
    tap_text "More options"
    tap_text "Edit"
    wait_for_text "Turn right"
}

# Compares size, orientation, date and place of a copy.
expect_photo() {
    adb pull "$album/$1" "$work/copy.jpg" > /dev/null
    python3 - "$work/copy.jpg" "$2" "$3" "$4" <<'PY'
import sys
from PIL import Image

Image.MAX_IMAGE_PIXELS = None
path, width, height, orientation = sys.argv[1], *map(int, sys.argv[2:])
photo = Image.open(path)
photo.load()
exif = photo.getexif()
found = (photo.size, exif.get(0x0112), exif.get_ifd(0x8769).get(0x9003), exif.get_ifd(0x8825).get(1))
wanted = ((width, height), orientation, "2001:01:01 12:00:00", "S")
if found != wanted:
    sys.exit(f"{path}: {found} instead of {wanted}")
PY
}

echo "== Photo to edit"
mkdir -p "$out"
install_app
python3 scripts/ci/make_photo.py "$work/large.jpg"
adb shell rm -rf "$album"
adb shell mkdir -p "$album"
adb push "$work/large.jpg" "$album/large.jpg" > /dev/null
scan "$album/large.jpg"
sum="$(adb shell sha256sum "$album/large.jpg")"
allow_all_files
if [ "$sdk" -ge 33 ]; then adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS; fi

echo "== Turn"
start_app
tap_text "Albums"
tap_text "Paint, 1 item"
tap_text "Photo, January 1, 2001"
open_editor
tap_text "Turn right"
screenshot turned
tap_text "Save a copy"
wait_for_text "1 item copied to Paint"
expect_photo large-edited.jpg 12240 9180 3
screenshot saved

echo "== Crop"
open_editor
tap_text "Square"
screenshot square
tap_text "Save a copy"
wait_for_text "Back"
for _ in $(seq 30); do
    if adb shell ls "$album" | grep -qF "large-edited (1).jpg"; then break; fi
    sleep 1
done
sleep 2
expect_photo "large-edited (1).jpg" 9180 9180 6

echo "== Discard"
open_editor
tap_text "Flip left to right"
adb shell input keyevent BACK
wait_for_text "Discard your changes?"
tap_text "Discard"
wait_for_text "More options"

[ "$(adb shell sha256sum "$album/large.jpg")" = "$sum" ] || fail "The photo itself was changed"
[ "$(adb shell ls "$album" | wc -l)" -eq 3 ] || fail "There are not exactly two copies"
check_alive

adb shell rm -rf "$album"
echo "Edit test passed on API $sdk"
