# Mr. Finance

Review transactions, track spending, plan budgets and reconcile bank statements on MR Moqui.
The [workflow guide](plan/workflows.md) covers reports, goals, rules and posting.

## Android

1. Download [Obtainium for Android](https://github.com/ImranR98/Obtainium/releases/latest/download/app-release.apk) from its [official releases](https://github.com/ImranR98/Obtainium/releases/latest).
2. Open the APK. If Android asks, tap **Settings** and enable **Allow from this source** for your browser.
3. Return to the installer. Tap **Install**, then **Open**. You can turn off the browser permission now.
4. In Obtainium, tap **Add App**. Paste `https://github.com/moqui/mr-finance` into **App source URL**.
5. Tap **Add**, then **Install**. If prompted, allow installs from Obtainium and return to confirm.
6. Open **Mr. Finance**. Enter your server address and tap **Open Mr. Finance**.
7. Sign in and select your organization in Banking. Use Obtainium for updates.

The app opens the Finance screen in an Android Custom Tab or your default browser.
Return to the setup screen with Back to change servers. The app remembers only the server address.
The browser handles sign-in, downloads and uploads. The server must be online.

## Server

Use development data only. Install MR Moqui, MR Mantle and MR BOSS.
This distribution uses the component ID `mr-home`. Use one copy per runtime.
Place the checkout at `runtime/components/addon/mr-home` in a development installation.
Load the setup data on a new development instance with `./moq load`. Run `./moq run`.
Open `/qapps/Finance/Overview` with a banking role and an active organization.
Bank readers share the bank lines and notes in their organization. Separate unrelated sets of books.
Posting requires reconciliation and ledger permissions.

Run `./moq test mr-home --spec Finance` from the framework root.
Run `python3 -B -m unittest discover -s feeds` here for the connector tests.
See the [connector guide](feeds/README.md) for the separate read-only Plaid viewer.
The hosted component does not import live Plaid records.

## Build the APK

Use a JDK, Android SDK platform 36, build tools 36.0.0 and zip.
Set ANDROID_HOME to your SDK directory. Set FINANCE_KEYS to a private directory outside the checkout.
Create the signing key once. Keep secure backups of both files for future updates.

```sh
umask 077
mkdir -p "$FINANCE_KEYS"
test ! -e "$FINANCE_KEYS/password" && openssl rand -hex 32 > "$FINANCE_KEYS/password"
keytool -genkeypair -alias finance -keystore "$FINANCE_KEYS/app.jks" \
  -storepass:file "$FINANCE_KEYS/password" -keypass:file "$FINANCE_KEYS/password" \
  -keyalg RSA -keysize 3072 -validity 12000 -dname 'CN=Mr. Finance'
android/build.sh
```

Increase both version fields in the Android manifest for each update.
Publish the verified APK from `build/` as the single APK on the matching GitHub release.
