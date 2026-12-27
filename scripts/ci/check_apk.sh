#!/usr/bin/env bash
# Verifies release APKs: ABIs, 16 KB alignment, permissions and signature.
set -euo pipefail

apk_dir="$1"
root="$(cd "$(dirname "$0")/../.." && pwd)"
build_tools="$ANDROID_HOME/build-tools/36.0.0"
readelf="$(echo "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-readelf)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

fail() { echo "::error::$*"; exit 1; }

shopt -s nullglob
apks=("$apk_dir"/*.apk)
[ "${#apks[@]}" -eq 5 ] || fail "Expected 5 APKs, found ${#apks[@]}"

universal=("$apk_dir"/*universal*.apk)
[ "${#universal[@]}" -eq 1 ] || fail "Universal APK is missing"

unzip -q "${universal[0]}" 'lib/*' -d "$work"
for abi in arm64-v8a armeabi-v7a x86_64 x86; do
    [ -f "$work/lib/$abi/libzetilace.so" ] || fail "libzetilace.so is missing for $abi"
done

for lib in "$work"/lib/{arm64-v8a,x86_64}/*.so; do
    aligns="$("$readelf" -lW "$lib" | awk '$1 == "LOAD" { print $NF }')"
    [ -n "$aligns" ] || fail "No LOAD segments in $lib"
    for align in $aligns; do
        (( align >= 0x4000 )) || fail "$lib has a LOAD segment aligned to $align"
    done
done

expected_cert="$(tr -d '[:space:]' < "$root/scripts/ci/release-cert.sha256")"
for apk in "${apks[@]}"; do
    "$build_tools/zipalign" -c -P 16 4 "$apk" || fail "$apk is not 16 KB aligned"

    unzip -l "$apk" assets/dexopt/baseline.prof > /dev/null || fail "$apk has no baseline profile"

    permissions="$("$build_tools/aapt2" dump permissions "$apk")"
    if grep -q 'android.permission.INTERNET' <<< "$permissions"; then
        fail "$apk requests INTERNET"
    fi

    if [ "${REQUIRE_SIGNATURE:-true}" = true ]; then
        cert="$("$build_tools/apksigner" verify --print-certs "$apk" |
            sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)"
        [ "$cert" = "$expected_cert" ] || fail "$apk is signed with an unexpected certificate"
    fi
    echo "OK $(basename "$apk") $(stat -c %s "$apk") bytes"
done
