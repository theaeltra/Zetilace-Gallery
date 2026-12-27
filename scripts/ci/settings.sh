#!/usr/bin/env bash
# Changes theme and language, and shows a hidden album again.
# Usage: settings.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
album=/sdcard/Pictures/Private
work="$(mktemp -d)"
source "$(dirname "$0")/device.sh"

open_settings() { # <albums> <more options> <settings>
    start_app
    tap_text "$1"
    tap_text "$2"
    tap_text "$3"
}

echo "== Theme"
mkdir -p "$out"
install_app
python3 scripts/ci/make_media.py "$work/media" 2
adb shell rm -rf "$album"
adb shell mkdir -p "$album"
adb push "$work/media/IMG_1.png" "$work/media/IMG_2.png" "$album/" > /dev/null
scan "$album/IMG_1.png" "$album/IMG_2.png"
allow_all_files
open_settings Albums "More options" Settings
wait_for_text "Appearance"
screenshot settings
tap_text "Theme"
tap_text "Dark"
sleep 1
screenshot dark

echo "== Hidden album"
adb shell input keyevent KEYCODE_BACK
scroll_to "Private, 2 items"
tap_text "Private, 2 items"
tap_text "More options"
tap_text "Hide album"
sleep 1
start_app
tap_text "Albums"
wait_for_text "Favorites"
if grep -q '"Private, 2 items' "$out/ui.xml"; then fail "A hidden album is still listed"; fi
tap_text "More options"
tap_text "Hidden albums"
wait_for_text "Private, 2 items"
screenshot hidden-albums
open_settings Albums "More options" Settings
scroll_to "Show album again"
screenshot hidden
tap_text "Show album again"
wait_for_text "No album is hidden. To hide one, open it and use its menu."

echo "== Language"
open_settings Albums "More options" Settings
tap_text "Language"
tap_text "Bahasa Indonesia"
wait_for_text "Tampilan"
screenshot indonesian
# Still there after the app was closed.
open_settings Album "Opsi lain" Pengaturan
wait_for_text "Gelap"
tap_text "Bahasa"
tap_text "English"
wait_for_text "Appearance"
check_alive

adb shell rm -rf "$album"
echo "Settings test passed on API $sdk"
