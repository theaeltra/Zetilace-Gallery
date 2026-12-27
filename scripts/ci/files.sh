#!/usr/bin/env bash
# Copies and moves media with the release APK and compares checksums: new folders, undo, taken names, and an app that
# is stopped in the middle of a copy.
# Usage: files.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
pictures=/sdcard/Pictures
work="$(mktemp -d)"
# shellcheck source=scripts/ci/device.sh
source "$(dirname "$0")/device.sh"

sums() { adb shell "cd '$pictures/$1' && sha256sum *" | tr -d '\r' | sort; }

local_sums() { (cd "$work/media" && sha256sum -- * | sort); }

# Checks that a folder holds exactly these files: expect_files <folder> <checksums> <what happened>
expect_files() {
    local found
    found="$(sums "$1" || true)"
    if [ "$found" != "$2" ]; then
        diff <(echo "$2") <(echo "$found") || true
        fail "Wrong files in $1: $3"
    fi
}

expect_empty() {
    local found
    found="$(adb shell ls -A "$pictures/$1" | tr -d '\r')"
    [ -z "$found" ] || fail "Files left in $1: $found"
}

open_albums() {
    start_app
    tap_text "Albums"
}

# Selects everything in an album and opens the list of folders: choose_all <description of the album> <Copy|Move>
choose_all() {
    tap_text "$1"
    tap_text "Select"
    tap_text "Select all"
    tap_text "$2"
    wait_for_text "$2 to"
}

new_folder() {
    tap_text "New folder"
    tap_text "Folder name"
    adb shell input text "$1"
    sleep 1
    tap_text "Create"
    # The keyboard moves the buttons while it closes.
    sleep 2
}

echo "== Media"
install_app
adb shell rm -rf "$pictures/Files" "$pictures/Copied" "$pictures/Moved" "$pictures/Big" "$pictures/Stopped"
adb shell mkdir -p "$pictures/Files" "$pictures/Big"
python3 scripts/ci/make_media.py "$work/media" 4
python3 scripts/ci/make_photo.py "$work/media/large.jpg"
adb push "$work/media/." "$pictures/Files/" > /dev/null
for at in 1 2 3; do
    adb shell "dd if=/dev/urandom of=$pictures/Big/big_$at.mp4 bs=1048576 count=200" > /dev/null 2>&1
done
scan "$pictures/Files/large.jpg" "$pictures"/Files/IMG_{1,2,3,4}.png "$pictures"/Big/big_{1,2,3}.mp4
allow_all_files
# The copy of a photo must keep its location even if the app may not see it.
if [ "$sdk" -ge 29 ]; then adb shell pm revoke "$app" android.permission.ACCESS_MEDIA_LOCATION; fi
if [ "$sdk" -ge 33 ]; then adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS; fi
# Keeps the result with its undo button on the screen.
if [ "$sdk" -ge 29 ]; then adb shell settings put secure accessibility_interactive_ui_timeout_ms 30000; fi
original="$(local_sums)"
expect_files Files "$original" "before the test"

echo "== Copy to a new folder"
open_albums
wait_for_text "Files, 5 items"
screenshot albums
choose_all "Files, 5 items" Copy
screenshot folders
new_folder Copied
tap_text "Copy 5 items to Copied"
wait_for_text "5 items copied to Copied"
screenshot copied
expect_files Files "$original" "originals after a copy"
expect_files Copied "$original" "copies"
check_alive

echo "== Move and undo"
open_albums
choose_all "Copied, 5 items" Move
new_folder Moved
tap_text "Move 5 items to Moved"
wait_for_text "5 items moved to Moved"
expect_files Moved "$original" "after a move"
expect_empty Copied
tap_node "Undo"
wait_for_text "5 items moved back"
expect_files Copied "$original" "after undoing a move"
expect_empty Moved
check_alive

echo "== Taken names"
open_albums
wait_for_text "Copied, 5 items"
choose_all "Files, 5 items" Copy
tap_text "Copied"
tap_text "Copy 5 items to Copied"
wait_for_text "This name is taken"
screenshot conflict
tap_text "Keep both"
tap_text "Do this for all 5 files"
tap_text "Continue"
wait_for_text "5 items copied to Copied"
both="$(sums Copied)"
[ "$(wc -l <<< "$both")" = 10 ] || fail "Keeping both files left: $both"
[ "$(cut -d' ' -f1 <<< "$both" | sort)" = "$(printf '%s\n%s\n' "$original" "$original" | cut -d' ' -f1 | sort)" ] ||
    fail "Keeping both files changed one of them: $both"
[ "$(comm -12 <(echo "$both") <(echo "$original"))" = "$original" ] || fail "Keeping both files renamed the old ones"

# Only this file differs from the one that it replaces.
cp "$work/media/IMG_2.png" "$work/media/IMG_1.png"
adb push "$work/media/IMG_1.png" "$pictures/Files/IMG_1.png" > /dev/null
# The row may be gone after writing to the file from outside.
scan "$pictures/Files/IMG_1.png"
changed="$(local_sums)"
open_albums
wait_for_text "Copied, 10 items"
choose_all "Files, 5 items" Copy
tap_text "Copied"
tap_text "Copy 5 items to Copied"
tap_text "Replace the file that is there"
tap_text "Do this for all 5 files"
tap_text "Continue"
wait_for_text "Replace 5 files?"
screenshot replace
tap_text "Replace"
wait_for_text "5 items copied to Copied"
replaced="$(sums Copied)"
[ "$(wc -l <<< "$replaced")" = 10 ] || fail "Replacing files left: $replaced"
[ "$(comm -12 <(echo "$replaced") <(echo "$changed"))" = "$changed" ] || fail "Files were not replaced: $replaced"
expect_files Files "$changed" "originals after replacing"
check_alive

echo "== Stopped while copying"
big="$(sums Big)"
open_albums
choose_all "Big, 3 items" Copy
new_folder Stopped
wait_for_text "Copy 3 items to Stopped"
read -r left top right bottom <<< "$(bounds_of "Copy 3 items to Stopped")"
adb shell "input tap $(((left + right) / 2)) $(((top + bottom) / 2))
    end=\$((SECONDS + 20))
    while [ \$SECONDS -lt \$end ]; do
        # One copy is complete, and another one is not.
        set -- $pictures/Stopped/.zg-*
        if [ ! -e \"\$1\" ]; then continue; fi
        for copy in $pictures/Stopped/big_*; do
            if [ -s \"\$copy\" ]; then break 2; fi
        done
    done
    am force-stop $app"
sleep 1
left_behind="$(adb shell ls -A "$pictures/Stopped" | tr -d '\r')"
echo "Left behind: $left_behind"
grep -q '^\.zg-' <<< "$left_behind" || fail "The copy was not stopped in the middle"
expect_files Big "$big" "originals after stopping"
start_app
for _ in $(seq 1 30); do
    left_behind="$(adb shell ls -A "$pictures/Stopped" | tr -d '\r')"
    if ! grep -q '^\.zg-' <<< "$left_behind"; then break; fi
    sleep 1
done
if grep -q '^\.zg-' <<< "$left_behind"; then fail "Not cleaned up: $left_behind"; fi
if [ -n "$left_behind" ]; then
    copies="$(sums Stopped)"
    [ "$(comm -12 <(echo "$copies") <(echo "$big"))" = "$copies" ] || fail "Incomplete copies: $copies"
    # The app was stopped before it could tell MediaStore about them.
    for _ in $(seq 1 30); do
        known="$(adb shell content query --uri content://media/external/file --projection _data |
            grep -c '/Pictures/Stopped/big_' || true)"
        if [ "$known" = "$(wc -l <<< "$copies")" ]; then break; fi
        sleep 1
    done
    [ "$known" = "$(wc -l <<< "$copies")" ] || fail "MediaStore knows $known of these copies: $copies"
fi
expect_files Big "$big" "originals after cleaning up"
check_alive

# Room for the tests that follow.
adb shell rm -rf "$pictures/Big" "$pictures/Stopped"
echo "File test passed on API $sdk"
