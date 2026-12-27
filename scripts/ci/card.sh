#!/usr/bin/env bash
# Copies and moves media to and from a memory card with the release APK and compares checksums: new folder, permission
# for the card on Android 8 to 10, taken names, renaming, and a card that is removed in the middle of a copy.
# The emulator needs a virtual card. Only the app writes to it, because the shell may not on every version.
# Usage: card.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
pictures=/sdcard/Pictures
work="$(mktemp -d)"
# shellcheck source=scripts/ci/device.sh
source "$(dirname "$0")/device.sh"

# The folder may have wildcards.
sums() { adb shell "cd $1 && sha256sum *" | tr -d '\r' | sort; }

local_sums() { (cd "$work/media" && sha256sum -- * | sort); }

# expect_files <folder> <checksums> <what happened>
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
    found="$(adb shell ls -A "$1" | tr -d '\r')"
    [ -z "$found" ] || fail "Files left in $1: $found"
}

open_albums() {
    start_app
    tap_text "Albums"
}

# choose_all <description of the album> <Copy|Move>
choose_all() {
    tap_text "$1"
    tap_text "Select"
    tap_text "Select all"
    tap_text "$2"
    wait_for_text "$2 to"
}

# Taps what matches a regular expression. System dialogs use capitals on some versions.
tap_match() {
    local found
    found="$(find_text "$1")"
    tap_node "$found"
}

allow_card() {
    wait_for_text "Allow changes on $label"
    screenshot permission
    tap_text "Continue"
    sleep 2
    if [ "$sdk" -ge 29 ]; then
        screenshot picker
        tap_match '(A(llow|LLOW) (access|ACCESS)|U(se|SE) (this|THIS))[^"]*'
        sleep 1
    fi
    screenshot system-question
    tap_match 'A(llow|LLOW)'
}

find_card() { adb shell sm list-volumes public | tr -d '\r' | awk '$2 == "mounted" { print $1, $3; exit }'; }

echo "== Media"
read -r volume id <<< "$(find_card)"
[ -n "${id:-}" ] || fail "No memory card: $(adb shell sm list-volumes all)"
card="/storage/$id"
adb shell mount | grep "$id" || true
install_app
adb shell rm -rf "$pictures/Inside" "$pictures/Back" "$pictures/Huge"
adb shell mkdir -p "$pictures/Inside" "$pictures/Huge"
python3 scripts/ci/make_media.py "$work/media" 4
python3 scripts/ci/make_photo.py "$work/media/large.jpg"
adb push "$work/media/." "$pictures/Inside/" > /dev/null
# An old date shows whether copies keep it.
adb shell touch -t 201501021200 "$pictures/Inside/large.jpg"
for at in 1 2; do
    adb shell "dd if=/dev/urandom of=$pictures/Huge/huge_$at.mp4 bs=1048576 count=150" > /dev/null 2>&1
done
scan "$pictures/Inside/large.jpg" "$pictures"/Inside/IMG_{1,2,3,4}.png "$pictures"/Huge/huge_{1,2}.mp4
allow_all_files
if [ "$sdk" -ge 33 ]; then adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS; fi
if [ "$sdk" -ge 29 ]; then adb shell settings put secure accessibility_interactive_ui_timeout_ms 30000; fi
original="$(local_sums)"

echo "== Copy to a new folder on the card"
open_albums
choose_all "Inside, 5 items" Copy
tap_text "New folder"
wait_for_text "Folder name"
sleep 1
label="$(find_text '[^"]*SD[^"]*')"
echo "The card is called $label"
tap_node "$label"
tap_text "Folder name"
adb shell input text OnCard
sleep 1
screenshot new-folder
tap_text "Create"
if [ "$sdk" -lt 30 ]; then allow_card; fi
sleep 2
tap_text "Copy 5 items to OnCard"
wait_for_text "5 items copied to OnCard"
screenshot copied
expect_files "$pictures/Inside" "$original" "originals after a copy"
expect_files "$card/Pictures/OnCard" "$original" "copies on the card"
echo "Dates of the original and the copy:"
adb shell stat -c "'%Y %n'" "$pictures/Inside/large.jpg" "$card/Pictures/OnCard/large.jpg"
check_alive

echo "== Replace files on the card"
cp "$work/media/IMG_2.png" "$work/media/IMG_1.png"
adb push "$work/media/IMG_1.png" "$pictures/Inside/IMG_1.png" > /dev/null
# The row may be gone after writing to the file from outside.
scan "$pictures/Inside/IMG_1.png"
changed="$(local_sums)"
open_albums
scroll_to "OnCard, 5 items"
screenshot albums
open_albums
choose_all "Inside, 5 items" Copy
scroll_to "OnCard"
tap_text "OnCard"
tap_text "Copy 5 items to OnCard"
tap_text "Replace the file that is there"
tap_text "Do this for all 5 files"
tap_text "Continue"
wait_for_text "Replace 5 files?"
sleep 1
tap_text "Replace"
wait_for_text "5 items copied to OnCard"
expect_files "$card/Pictures/OnCard" "$changed" "after replacing"
expect_files "$pictures/Inside" "$changed" "originals after replacing"
check_alive

echo "== Move from the card and back"
open_albums
scroll_to "OnCard, 5 items"
choose_all "OnCard, 5 items" Move
tap_text "New folder"
tap_text "Folder name"
adb shell input text Back
sleep 1
tap_text "Create"
sleep 2
tap_text "Move 5 items to Back"
wait_for_text "5 items moved to Back"
expect_files "$pictures/Back" "$changed" "after a move from the card"
expect_empty "$card/Pictures/OnCard"
open_albums
choose_all "Back, 5 items" Move
scroll_to "OnCard"
tap_text "OnCard"
tap_text "Move 5 items to OnCard"
wait_for_text "5 items moved to OnCard"
expect_files "$card/Pictures/OnCard" "$changed" "after a move to the card"
expect_empty "$pictures/Back"
check_alive

echo "== Rename a folder on the card"
open_albums
scroll_to "OnCard, 5 items"
tap_text "OnCard, 5 items"
tap_text "More options"
tap_text "Rename"
wait_for_text "Folder name"
sleep 1
adb shell input text Renamed
sleep 1
tap_text "Rename"
for _ in $(seq 1 20); do
    if adb shell ls "$card/Pictures" | grep -q Renamed; then break; fi
    sleep 1
done
expect_files "$card/Pictures/Renamed" "$changed" "after renaming the folder"
open_albums
scroll_to "Renamed, 5 items"
check_alive

echo "== Trash on the card"
delete_renamed() {
    open_albums
    scroll_to "Renamed, 5 items"
    tap_text "Renamed, 5 items"
    tap_text "Select"
    tap_text "Select all"
    tap_text "Delete"
    wait_for_text "5 items moved to the trash"
    expect_empty "$card/Pictures/Renamed"
    expect_files "$card/.zetilace-trash/*-*" "$changed" "in the trash of the card"
}
delete_renamed
tap_node "Undo"
wait_for_text "5 items restored"
expect_files "$card/Pictures/Renamed" "$changed" "after undoing on the card"
delete_renamed
open_albums
# Fails if MediaStore followed the files into the trash.
scroll_to "Renamed, 0 items"
open_albums
tap_text "More options"
tap_text "Trash"
screenshot trash
tap_text "Select all"
tap_text "Restore"
wait_for_text "5 items restored"
expect_files "$card/Pictures/Renamed" "$changed" "after restoring on the card"
check_alive

echo "== Card removed while copying"
huge="$(sums "$pictures/Huge")"
open_albums
choose_all "Huge, 2 items" Copy
scroll_to "Renamed"
tap_text "Renamed"
wait_for_text "Copy 2 items to Renamed"
read -r left top right bottom <<< "$(bounds_of "Copy 2 items to Renamed")"
adb shell "input tap $(((left + right) / 2)) $(((top + bottom) / 2))
    end=\$((SECONDS + 20))
    while [ \$SECONDS -lt \$end ]; do
        set -- $card/Pictures/Renamed/.zg-*
        if [ -e \"\$1\" ]; then break; fi
    done
    sm unmount $volume"
sleep 3
if adb shell ls "$card/Pictures" > /dev/null 2>&1; then fail "The card is still there"; fi
screenshot removed
expect_files "$pictures/Huge" "$huge" "originals after removing the card"
adb shell sm mount "$volume"
for _ in $(seq 1 30); do
    if adb shell ls "$card/Pictures/Renamed" > /dev/null 2>&1; then break; fi
    sleep 1
done
left_behind="$(adb shell ls -A "$card/Pictures/Renamed" | tr -d '\r')"
echo "Left behind:" $left_behind
if ! grep -q '^\.zg-' <<< "$left_behind"; then echo "::warning::API $sdk: The card was not removed in the middle"; fi
start_app
for _ in $(seq 1 30); do
    left_behind="$(adb shell ls -A "$card/Pictures/Renamed" | tr -d '\r')"
    if ! grep -q '^\.zg-' <<< "$left_behind"; then break; fi
    sleep 1
done
if grep -q '^\.zg-' <<< "$left_behind"; then fail "Not cleaned up: $left_behind"; fi
found="$(sums "$card/Pictures/Renamed")"
expected="$(printf '%s\n%s\n' "$changed" "$huge" | sort)"
[ "$(comm -12 <(echo "$found") <(echo "$expected"))" = "$found" ] || fail "Damaged files on the card: $found"
[ "$(comm -12 <(echo "$found") <(echo "$changed"))" = "$changed" ] || fail "Files are missing on the card: $found"
expect_files "$pictures/Huge" "$huge" "originals after putting the card back"
check_alive

# The tests that follow expect no other media.
adb shell rm -rf "$pictures/Inside" "$pictures/Back" "$pictures/Huge"
adb shell sm unmount "$volume"
echo "Card test passed on API $sdk"
