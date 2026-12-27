#!/usr/bin/env bash
# Deletes and restores media with the release APK and compares checksums: undo, a restart in between, favorites, and
# deleting for good.
# Usage: trash.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
album=/sdcard/Pictures/Bin
trash=/sdcard/.zetilace-trash
work="$(mktemp -d)"
# shellcheck source=scripts/ci/device.sh
source "$(dirname "$0")/device.sh"

sums() { adb shell "cd '$album' && sha256sum *" | tr -d '\r' | sort; }

expect_album() {
    local found
    found="$(sums || true)"
    if [ "$found" != "$original" ]; then
        diff <(echo "$original") <(echo "$found") || true
        fail "Wrong files in the album: $1"
    fi
}

# Checks that every file is in the trash, unchanged. The names of the folders in it do not matter.
expect_trash() {
    local found
    found="$(adb shell "cd $trash && find . -type f ! -name '.*' -exec sha256sum {} +" | tr -d '\r' |
        sed 's|  .*/|  |' | sort)"
    [ "$found" = "$1" ] || fail "Wrong files in the trash: $found"
}

expect_no_files() {
    local found
    found="$(adb shell ls -A "$album" | tr -d '\r')"
    [ -z "$found" ] || fail "Files left in the album: $found"
}

open_album() {
    start_app
    tap_text "Albums"
    scroll_to "Bin, 5 items"
    tap_node "Bin, 5 items"
    tap_text "Select"
    tap_text "Select all"
}

open_trash() {
    start_app
    tap_text "Albums"
    tap_text "More options"
    tap_text "Trash"
    wait_for_text "large.jpg"
    tap_text "More options"
}

echo "== Media"
install_app
adb shell rm -rf "$album" "$trash"
adb shell mkdir -p "$album"
python3 scripts/ci/make_media.py "$work/media" 4
python3 scripts/ci/make_photo.py "$work/media/large.jpg"
adb push "$work/media/." "$album/" > /dev/null
scan "$album/large.jpg" "$album"/IMG_{1,2,3,4}.png
allow_all_files
if [ "$sdk" -ge 33 ]; then adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS; fi
if [ "$sdk" -ge 29 ]; then adb shell settings put secure accessibility_interactive_ui_timeout_ms 30000; fi
original="$(cd "$work/media" && sha256sum -- * | sort)"
expect_album "before the test"

echo "== Delete and undo"
open_album
tap_text "Add to favorites"
find_text "Photo, [^\"]*Favorite" > /dev/null
open_album
tap_text "Delete"
wait_for_text "5 items moved to the trash"
expect_no_files
expect_trash "$original"
tap_node "Undo"
wait_for_text "5 items restored"
expect_album "after undoing"
expect_trash ""
check_alive

echo "== Restore after a restart"
open_album
tap_text "Delete"
wait_for_text "5 items moved to the trash"
open_trash
screenshot trash
tap_text "Select all"
screenshot selected
tap_text "Restore"
wait_for_text "5 items restored"
expect_album "after restoring"
expect_trash ""
start_app
tap_text "Albums"
scroll_to "Bin, 5 items"
tap_node "Bin, 5 items"
find_text "Photo, [^\"]*Favorite" > /dev/null
screenshot restored
check_alive

echo "== Delete for good"
open_album
tap_text "Delete"
wait_for_text "5 items moved to the trash"
open_trash
tap_text "Empty trash"
wait_for_text "Delete 5 items forever?"
screenshot question
tap_text "Cancel"
sleep 1
expect_trash "$original"
tap_text "More options"
tap_text "Empty trash"
tap_text "Delete forever"
wait_for_text "5 items deleted forever"
expect_trash ""
left="$(adb shell ls -A "$trash" | tr -d '\r')"
[ "$left" = ".nomedia" ] || fail "Left in the trash: $left"
check_alive

adb shell rm -rf "$album" "$trash"
echo "Trash test passed on API $sdk"
