#!/usr/bin/env bash
# Turns on root access where apps cannot get root. Everything else has to go on as before.
# Usage: root.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
source "$(dirname "$0")/device.sh"

mkdir -p "$out"
install_app
allow_all_files
start_app
tap_text "Albums"
tap_text "More options"
tap_text "Settings"
scroll_to "Open locked folders"
screenshot off
tap_text "Open locked folders"
wait_for_text "Root access was not given, so locked folders stay closed. Everything else works as before."
screenshot refused
if grep -q '"Locked folders"' "$out/ui.xml"; then fail "Locked folders are offered without root"; fi
adb shell input keyevent KEYCODE_BACK
wait_for_text "Albums"
check_alive
echo "Root test passed on API $sdk"
