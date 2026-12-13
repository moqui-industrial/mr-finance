#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
bt=$sdk/build-tools/36.0.0
platform=$sdk/platforms/android-36/android.jar
keys=${FINANCE_KEYS:-$HOME/.config/mr-finance}
out=$PWD/build
mkdir -p "$out"
tmp=$(mktemp -d "$out/tmp.XXXXXXXX")
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp"/{res/drawable-nodpi,classes}
cp -R android/res/. "$tmp/res/"
cp screen/Finance/butler.png "$tmp/res/drawable-nodpi/"
"$bt/aapt2" compile --dir "$tmp/res" -o "$tmp/res.zip"
"$bt/aapt2" link -o "$tmp/app.apk" -I "$platform" --manifest private/android/AndroidManifest.xml "$tmp/res.zip"
javac --release 8 -cp "$platform" -d "$tmp/classes" private/android/*.java
"$bt/d8" --release --min-api 31 --lib "$platform" --output "$tmp" "$tmp"/classes/org/moqui/finance/privatebooks/*.class
(cd "$tmp"; zip -q app.apk classes.dex)
"$bt/zipalign" -f -P 16 4 "$tmp/app.apk" "$tmp/aligned.apk"
version=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' private/android/AndroidManifest.xml)
apk="$out/mr-finance-private-$version.apk"
"$bt/apksigner" sign --ks "$keys/app.jks" --ks-pass "file:$keys/password" --out "$apk" "$tmp/aligned.apk"
"$bt/apksigner" verify --verbose --print-certs "$apk"
"$bt/aapt" dump badging "$apk" | grep -E '^(package:|application:|launchable-activity:|targetSdkVersion:)'
sha256sum "$apk"
