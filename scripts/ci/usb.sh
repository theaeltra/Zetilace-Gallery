#!/usr/bin/env bash
# Shows and copies media on a volume that MediaStore does not know, like a USB drive. The debug APK treats a folder as
# such a volume. Needs Android 11 or later, and removes all pictures of earlier tests.
# Usage: usb.sh <debug apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery.debug
pictures=/sdcard/Pictures
drive=/sdcard/UsbTest
work="$(mktemp -d)"
# shellcheck source=scripts/ci/device.sh
source "$(dirname "$0")/device.sh"

sums() { adb shell "cd '$1' && sha256sum *" | tr -d '\r' | sort; }

expect_files() {
    local found
    found="$(sums "$1" || true)"
    if [ "$found" != "$2" ]; then
        diff <(echo "$2") <(echo "$found") || true
        fail "Wrong files in $1: $3"
    fi
}

open_albums() {
    start_app
    tap_text "Albums"
}

echo "== Media on the drive"
install_app
adb shell "rm -rf $pictures/* $drive"
adb shell mkdir -p "$drive/Stick" "$drive/Private" "$drive/.hidden"
python3 scripts/ci/make_media.py "$work/media" 4
python3 scripts/ci/make_photo.py "$work/media/large.jpg"
# Keeps MediaStore away from the folder. The app looks into it anyway, because it is the root of the drive.
adb shell touch "$drive/.nomedia" "$drive/Private/.nomedia"
adb push "$work/media/." "$drive/Stick/" > /dev/null
adb push "$work/media/IMG_1.png" "$drive/Private/private.png" > /dev/null
adb push "$work/media/IMG_1.png" "$drive/.hidden/hidden.png" > /dev/null
record_video "$drive/Stick/video.mp4"
scan
original="$(sums "$drive/Stick")"
allow_all_files
if [ "$sdk" -ge 33 ]; then adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS; fi
adb shell run-as "$app" mkdir -p files
adb shell run-as "$app" touch files/test-storage

open_albums
wait_for_text "Stick, 6 items"
wait_for_text "UsbTest"
if grep -qE '"(Private|\.hidden), ' "$out/ui.xml"; then fail "Hidden folders are shown"; fi
sleep 2
screenshot albums
tap_text "Stick, 6 items"
video="$(find_text "Video, [^\"]*")"
sleep 2
screenshot grid
tap_text "$video"
tap_text "Play"
find_text "Position in video" > /dev/null
screenshot video
check_alive

echo "== Copy from the drive"
open_albums
tap_text "Stick, 6 items"
tap_text "Select"
tap_text "Select all"
tap_text "Copy"
wait_for_text "Copy to"
tap_text "New folder"
tap_text "Folder name"
adb shell input text FromStick
sleep 1
tap_text "Create"
sleep 2
tap_text "Copy 6 items to FromStick"
wait_for_text "6 items copied to FromStick"
expect_files "$pictures/FromStick" "$original" "copies from the drive"
expect_files "$drive/Stick" "$original" "originals on the drive"
check_alive

echo "== Move to the drive"
adb shell "rm $drive/Stick/*"
adb push "$work/media/IMG_1.png" "$drive/Stick/other.png" > /dev/null
open_albums
# Files that are gone are no longer listed.
wait_for_text "Stick, 1 item"
tap_text "FromStick, 6 items"
tap_text "Select"
tap_text "Select all"
tap_text "Move"
wait_for_text "Move to"
tap_text "Stick"
tap_text "Move 6 items to Stick"
wait_for_text "6 items moved to Stick"
adb shell rm "$drive/Stick/other.png"
expect_files "$drive/Stick" "$original" "moved to the drive"
left="$(adb shell ls -A "$pictures/FromStick" | tr -d '\r')"
[ -z "$left" ] || fail "Files left after moving them: $left"
open_albums
wait_for_text "Stick, 6 items"
check_alive

adb shell run-as "$app" rm files/test-storage
adb shell rm -rf "$drive"
echo "USB test passed on API $sdk"
