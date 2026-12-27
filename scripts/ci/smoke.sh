#!/usr/bin/env bash
# Installs the release APK on the running emulator and checks access, indexing and live updates.
# Usage: smoke.sh <apk> <output dir>
set -euo pipefail

apk="$1"
out="$2"
app=com.zetilace.gallery
album=/sdcard/Pictures/Smoke
work="$(mktemp -d)"

# shellcheck source=scripts/ci/device.sh
source "$(dirname "$0")/device.sh"

echo "== Access screen"
install_app
before="$(count_media)"
for mode in no yes; do
    if [ "$sdk" -ge 29 ]; then adb shell cmd uimode night "$mode"; fi
    start_app
    wait_for_text "Allow file access"
    screenshot "access-night-$mode"
done
if [ "$sdk" -ge 30 ]; then
    tap_text "Allow file access"
    wait_for_activity com.android.settings
    screenshot access-settings
fi
check_alive

echo "== Indexing"
python3 scripts/ci/make_media.py "$work/media" 6
adb shell mkdir -p "$album"
files=()
for at in 1 2 3 4 5; do
    adb push "$work/media/IMG_$at.png" "$album/IMG_$at.png" > /dev/null
    files+=("$album/IMG_$at.png")
done
scan "${files[@]}"
total=$((before + 5))
wait_for_media "$total"

if [ "$sdk" -ge 30 ]; then
    if [ "$sdk" -ge 33 ]; then
        adb shell pm grant "$app" android.permission.READ_MEDIA_IMAGES
        adb shell pm grant "$app" android.permission.READ_MEDIA_VIDEO
    else
        adb shell pm grant "$app" android.permission.READ_EXTERNAL_STORAGE
    fi
    start_app
    wait_for_text "$total items"
    wait_for_text "You can view your media. Allow file access to copy, move or delete it."
    screenshot library-view-only
    adb shell appops set --uid "$app" MANAGE_EXTERNAL_STORAGE allow
else
    adb shell pm grant "$app" android.permission.READ_EXTERNAL_STORAGE
    adb shell pm grant "$app" android.permission.WRITE_EXTERNAL_STORAGE
fi
start_app
wait_for_text "$total items"
if grep -qF "Allow file access" "$out/ui.xml"; then fail "Notice shown despite full access"; fi
screenshot library

echo "== Live updates"
adb push "$work/media/IMG_6.png" "$album/IMG_6.png" > /dev/null
scan "$album/IMG_6.png"
wait_for_media $((total + 1))
wait_for_text "$((total + 1)) items"
adb shell "content delete --uri content://media/external/file --where \"_data LIKE '%/Smoke/IMG_1.png'\""
wait_for_media "$total"
wait_for_text "$total items"
check_alive

echo "== Restart with cached index"
start_app
wait_for_text "$total items"
check_alive
echo "Smoke test passed on API $sdk"
