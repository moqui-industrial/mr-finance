#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
root=$PWD
src=$(realpath "${MR_MOQUI:-../mr-moqui}")
keys=${FINANCE_KEYS:-$HOME/.config/mr-finance}
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
bt="$sdk/build-tools/36.0.0"
version=0.1.4
code=5
out="$root/build"
mkdir -p "$out"
tmp=$(mktemp -d "$out/res.XXXXXXXX")
trap 'rm -rf "$tmp"' EXIT
cp -R android/res/. "$tmp/"
mkdir -p "$tmp/drawable-nodpi"
cp screen/Finance/butler.png "$tmp/drawable-nodpi/"
for density in mdpi hdpi xhdpi xxhdpi xxxhdpi; do
    mkdir -p "$tmp/mipmap-$density"
    for name in ic_launcher ic_launcher_round; do
        cp screen/Finance/butler.png "$tmp/mipmap-$density/$name.png"
    done
done
cp "$tmp/mipmap-anydpi-v26/ic_launcher.xml" "$tmp/mipmap-anydpi-v26/ic_launcher_round.xml"
export MOQUI_CLIENT_CONF="$root/android/client-conf.xml" MOQUI_ANDROID_RES="$tmp"
export MOQUI_ANDROID_APP_ID=org.moqui.finance MOQUI_ANDROID_APP_LABEL='Mr. Finance'
# Keep local checkout and dependency paths out of the published library.
export RUSTFLAGS="${RUSTFLAGS:-} --remap-path-prefix=$HOME/.cargo=/cargo --remap-path-prefix=$src=/src"
export CARGO_BUILD_JOBS=${CARGO_BUILD_JOBS:-2}
export MOQUI_ANDROID_KEYSTORE="$keys/app.jks" MOQUI_ANDROID_KEY_ALIAS=finance
MOQUI_ANDROID_KEYSTORE_PASSWORD=$(cat "$keys/password")
export MOQUI_ANDROID_KEYSTORE_PASSWORD
config=$(printf '{"version":"%s","bundle":{"android":{"versionCode":%s}}}' "$version" "$code")
cd "$src"
./moq android build --release -- --target aarch64 --apk --config "$config"
apk="$out/mr-finance-$version.apk"
cp crates/moqui-mobile/gen/android/app/build/outputs/apk/universal/release/app-universal-release.apk "$apk"
"$bt/apksigner" verify --print-certs "$apk"
"$bt/aapt" dump badging "$apk" | grep -E '^(package:|application:|launchable-activity:|targetSdkVersion:)'
sha256sum "$apk"
