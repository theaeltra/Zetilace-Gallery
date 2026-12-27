#!/usr/bin/env bash
# Runs all emulator tests, also those after a failed one, so that one CI run shows every problem.
# Usage: emulator.sh <release apk> <output dir> [debug apk]
set -uo pipefail

release="$1"
out="$2"
debug="${3:-}"
failed=()

run() {
    echo "#### $1"
    bash "$(dirname "$0")/$1.sh" "$2" "$3" || failed+=("$1")
}

run smoke "$release" "$out"
run viewer "$release" "$out/viewer"
run files "$release" "$out/files"
run trash "$release" "$out/trash"
run search "$release" "$out/search"
run edit "$release" "$out/edit"
run settings "$release" "$out/settings"
run root "$release" "$out/root"
run screens "$release" "$out/screens"
run card "$release" "$out/card"
if [ -n "$debug" ]; then
    run usb "$debug" "$out/usb"
    run scroll "$debug" "$out/scroll"
fi

if [ "${#failed[@]}" -gt 0 ]; then
    echo "::error::Failed: ${failed[*]}"
    exit 1
fi
