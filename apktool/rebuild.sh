#!/usr/bin/env bash
set -euo pipefail

if (( $# != 4 )); then
  echo "Usage: $0 COMPILED_APK KEYSTORE KEY_ALIAS OUTPUT_APK" >&2
  exit 2
fi

: "${ANDROID_BUILD_TOOLS:?Set this to the Android SDK build-tools directory}"
input=$1
keystore=$2
alias=$3
output=$4
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT

# Keep Gradle's compiled Kotlin DEX files and rebuild the app resources with Apktool.
apktool d --no-src -p "$tmp/framework" -o "$tmp/decoded" "$input"
apktool b -p "$tmp/framework" -o "$tmp/unsigned.apk" "$tmp/decoded"
"$ANDROID_BUILD_TOOLS/zipalign" -f -P 16 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"

sign_options=(--ks "$keystore" --ks-key-alias "$alias")
if [[ -v TOOLKIT_KEYSTORE_PASSWORD ]]; then
  sign_options+=(--ks-pass env:TOOLKIT_KEYSTORE_PASSWORD)
fi
if [[ -v TOOLKIT_KEY_PASSWORD ]]; then
  sign_options+=(--key-pass env:TOOLKIT_KEY_PASSWORD)
fi
"$ANDROID_BUILD_TOOLS/apksigner" sign "${sign_options[@]}" --v4-signing-enabled false \
  --out "$tmp/signed.apk" "$tmp/aligned.apk"
"$ANDROID_BUILD_TOOLS/apksigner" verify --verbose "$tmp/signed.apk"
"$ANDROID_BUILD_TOOLS/zipalign" -c -P 16 4 "$tmp/signed.apk"
mv "$tmp/signed.apk" "$output"
