#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_HOME=${ANDROID_HOME:-$HOME/Android/Sdk}
bt="$ANDROID_HOME/build-tools/36.0.0"
keys=${FINANCE_KEYS:-$HOME/.config/mr-finance}
version=$(awk -F'"' '/versionName =/ {print $2}' android/phone/build.gradle)
mkdir -p build android/phone/build/icons/drawable-nodpi
cp screen/Finance/butler.png android/phone/build/icons/drawable-nodpi/
"${GRADLE:-gradle}" -p android/phone testDebugUnitTest assembleRelease
apk="build/mr-finance-$version.apk"
"$bt/apksigner" sign --ks "$keys/app.jks" --ks-key-alias finance --ks-pass "file:$keys/password" \
    --out "$apk" android/phone/build/outputs/apk/release/finance-release-unsigned.apk
"$bt/apksigner" verify --print-certs "$apk"
"$bt/aapt" dump badging "$apk" | grep "^package: name='org.moqui.mrfinance'"
sha256sum "$apk"
