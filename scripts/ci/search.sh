#!/usr/bin/env bash
# Searches by name, folder, kind and year.
# Usage: search.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
album=/sdcard/Pictures/Holiday
work="$(mktemp -d)"
source "$(dirname "$0")/device.sh"

# Types a new search and waits for what is found.
search() {
    adb shell input text "$1"
    wait_for_text "$2"
    screenshot "search-$3"
    tap_text "Clear search"
    sleep 1
}

echo "== Media to find"
mkdir -p "$out"
install_app
python3 scripts/ci/make_media.py "$work/media" 3
python3 scripts/ci/make_photo.py "$work/media/castle.jpg"
adb shell rm -rf "$album"
adb shell mkdir -p "$album"
adb push "$work/media/IMG_1.png" "$album/beach-one.png" > /dev/null
adb push "$work/media/IMG_2.png" "$album/beach-two.png" > /dev/null
adb push "$work/media/IMG_3.png" "$album/forest.png" > /dev/null
adb push "$work/media/castle.jpg" "$album/castle.jpg" > /dev/null
scan "$album/beach-one.png" "$album/beach-two.png" "$album/forest.png" "$album/castle.jpg"
allow_all_files

echo "== Search"
start_app
tap_text "Search"
wait_for_text "Names, dates, videos…"
screenshot search
search BEACH "2 items" name
search holiday "4 items" folder
search "beach%sone" "1 item" words
search "castle%sjanuary%s2001" "1 item" date
search "castle%sgif" "Nothing found. Try fewer or shorter words." nothing
check_alive

adb shell rm -rf "$album"
echo "Search test passed on API $sdk"
