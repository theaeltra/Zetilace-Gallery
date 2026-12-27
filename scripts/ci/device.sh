# shellcheck shell=bash
# Shared by the emulator scripts, which set apk, app and out first.
sdk="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
mkdir -p "$out/screenshots"

fail() { echo "::error::API $sdk: $*" >&2; exit 1; }

save_state() {
    adb logcat -d > "$out/logcat.txt" || true
    adb exec-out screencap -p > "$out/screenshots/last.png" || true
}
trap save_state EXIT

dump_ui() {
    adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1 || return 1
    adb exec-out cat /data/local/tmp/ui.xml
}

# Prints the bounds of the node with this text or description: left top right bottom.
bounds_of() {
    python3 - "$out/ui.xml" "$1" <<'PY'
import re, sys
import xml.etree.ElementTree as tree
for node in tree.parse(sys.argv[1]).iter("node"):
    if sys.argv[2] in (node.get("text"), node.get("content-desc")):
        print(*re.findall(r"-?\d+", node.get("bounds")))
        break
PY
}

tap_node() {
    local left top right bottom
    read -r left top right bottom <<< "$(bounds_of "$1")"
    adb shell input tap $(((left + right) / 2)) $(((top + bottom) / 2))
}

wait_for_text() {
    for _ in $(seq 1 30); do
        if dump_ui > "$out/ui.xml"; then
            if grep -qF "\"$1\"" "$out/ui.xml"; then return 0; fi
            # Slow system apps on the emulator. check_alive finds the same problem in our app.
            if grep -qF "responding" "$out/ui.xml" && grep -qF '"Wait"' "$out/ui.xml"; then tap_node Wait; fi
        fi
        sleep 1
    done
    fail "Text not found on screen: $1"
}

# Prints the first text or description that matches a regular expression.
find_text() {
    for _ in $(seq 1 30); do
        if dump_ui > "$out/ui.xml" && grep -oE "\"$1\"" "$out/ui.xml" | head -1 | tr -d '"' | grep .; then return 0; fi
        sleep 1
    done
    fail "Nothing on screen matches: $1"
}

tap_text() {
    wait_for_text "$1"
    tap_node "$1"
}

# Scrolls down until a text is on screen, above the bar at the bottom.
scroll_to() {
    local size width height left top right bottom
    size="$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -1)"
    width="${size%x*}"
    height="${size#*x}"
    for _ in $(seq 1 10); do
        if dump_ui > "$out/ui.xml" && grep -qF "\"$1\"" "$out/ui.xml"; then
            read -r left top right bottom <<< "$(bounds_of "$1")"
            if [ $(((top + bottom) / 2)) -lt $((height * 3 / 4)) ]; then return 0; fi
        fi
        adb shell input swipe $((width / 2)) $((height * 2 / 3)) $((width / 2)) $((height / 3)) 600
        sleep 1
    done
    wait_for_text "$1"
}

wait_for_activity() {
    for _ in $(seq 1 20); do
        if adb shell dumpsys activity activities | grep -E "ResumedActivity" | grep -q "$1"; then return 0; fi
        sleep 1
    done
    fail "Activity not in front: $1"
}

check_alive() {
    adb shell pidof "$app" > /dev/null || fail "$app is not running"
    adb logcat -d > "$out/logcat.txt"
    # Other apps on the emulator crash too. Native crash lines show the last 15 characters only.
    if grep -F -e "Process: $app," -e "ANR in $app" -e ">>> $app <<<" -e "(${app: -15})" "$out/logcat.txt"; then
        fail "Crash found in logcat"
    fi
    if grep -E "MediaRepository: Sync failed|MediaStoreSync: Could not scan" "$out/logcat.txt"; then
        fail "Sync error found in logcat"
    fi
}

install_app() {
    adb shell settings put global hide_error_dialogs 1
    adb shell settings put secure immersive_mode_confirmations confirmed
    adb install -r "$apk"
    adb logcat -G 16M
    # Android 8 refuses now and then while the log is busy. Older lines are not about this app anyway.
    for _ in 1 2 3; do
        if adb logcat -c; then break; fi
        sleep 1
    done
    adb shell settings put global window_animation_scale 0
    adb shell settings put global transition_animation_scale 0
}

start_app() {
    adb shell am force-stop "$app"
    # A settings page opened by the app would otherwise stay on top of it.
    adb shell am start -W --activity-clear-task -n "$app/com.zetilace.gallery.MainActivity"
}

allow_all_files() {
    if [ "$sdk" -ge 30 ]; then
        adb shell appops set --uid "$app" MANAGE_EXTERNAL_STORAGE allow
    else
        adb shell pm grant "$app" android.permission.READ_EXTERNAL_STORAGE
        adb shell pm grant "$app" android.permission.WRITE_EXTERNAL_STORAGE
    fi
}

# From Android 11 on: photos and videos can be seen, but not changed.
allow_viewing() {
    adb shell appops set --uid "$app" MANAGE_EXTERNAL_STORAGE deny
    if [ "$sdk" -ge 33 ]; then
        adb shell pm grant "$app" android.permission.READ_MEDIA_IMAGES
        adb shell pm grant "$app" android.permission.READ_MEDIA_VIDEO
    else
        adb shell pm grant "$app" android.permission.READ_EXTERNAL_STORAGE
    fi
}

screenshot() {
    adb exec-out screencap -p > "$out/screenshots/$1.png"
}

scan() {
    if [ "$sdk" -ge 30 ]; then
        adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null
    else
        for file in "$@"; do
            adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
                -d "file:///storage/emulated/0${file#/sdcard}" > /dev/null
        done
    fi
}

count_media() {
    adb shell "content query --uri content://media/external/file --projection _id \
        --where 'media_type=1 OR media_type=3'" | grep -c '^Row:' || true
}

wait_for_media() {
    local count=
    for _ in $(seq 1 30); do
        count="$(count_media)"
        [ "$count" = "$1" ] && return 0
        sleep 1
    done
    fail "MediaStore has $count items instead of $1"
}

# Records the screen: record_video <file>. Without movement the video would be a single frame.
record_video() {
    adb shell screenrecord --time-limit 5 "$1" &
    local recording=$!
    for _ in 1 2 3; do
        adb shell cmd statusbar expand-notifications
        sleep 1
        adb shell cmd statusbar collapse
        sleep 0.5
    done
    wait "$recording"
}
