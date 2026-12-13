#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
keys=${FINANCE_KEYS:-$HOME/.config/mr-finance}
version=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' private/android/AndroidManifest.xml)
mkdir -p build
bundle=build/mr-finance-private-linux-$version.zip
tmp=$(mktemp -d build/bundle.XXXXXXXX)
trap 'rm -rf "$tmp"' EXIT
zip -q "$tmp/client.zip" LICENSE.md private/{README.md,requirements.txt,roots.pem,connector.py,dashboard.py,finance.py,pair.py,vault.py} feeds/{plaid_mercury,statement}.py
jarsigner -keystore "$keys/app.jks" -storepass:file "$keys/password" -signedjar "$bundle" "$tmp/client.zip" finance
jarsigner -verify "$bundle"
sha256sum "$bundle"
