# Mr. Finance

Use your Android phone to view Mercury checking and savings balances and the last 30 days of transactions.
The phone talks directly to Mercury. You need a screen lock, hardware-backed Android Keystore and access to Mercury API tokens.
No computer, Plaid account, VPN or MR Moqui login is required.

## Connect Mercury

1. Tap **Connect Mercury**. For business accounts, tap **Switch to Company** first.
2. Tap **Open Mercury tokens**. Sign in to Mercury. Choose **Create an API Token → Read Only**.
3. Copy the token. Return to Mr. Finance. Paste it and confirm **Read Only**.
4. Tap **Verify and save**. Unlock your phone. Clear the token from your clipboard history.

Use only a [read-only token](https://docs.mercury.com/docs/getting-started).
The app makes GET requests only. It cannot independently verify the permission tier you selected.
A read-only token can expose financial records. Never share it or paste it in chat.
If your Mercury account lacks API access, this connection method cannot work.
One token per view covers the checking and savings accounts that token can read.
Both views use the same phone unlock. They do not separate users.
Credit and Treasury accounts are outside this version. Live Mercury authorization still needs verification.

## Protect your token

Android Keystore holds a non-exportable AES-256 key per view. The app requests StrongBox first.
It accepts a hardware-backed trusted execution environment as a fallback. Software keys fail the hardware check.
The app saves only AES-GCM ciphertext and its nonce in private storage excluded from backup.
Android 11 and later require authentication for each vault operation. Older versions use a 20-second key authorization window.
The token must briefly exist in app memory during requests. A compromised phone or malicious update could read it.
Balances and transactions stay in memory. Tap **Lock** to leave the dashboard.
To disconnect, revoke the token in [Mercury](https://app.mercury.com/settings/tokens). Then tap **Remove connection → Delete from this phone**.

## Updating from earlier versions

Version 0.1.13 replaces the Android Plaid and MR Moqui screens. The hosted accounting workspace remains separate.
Updating cannot revoke a prior Plaid connection. Disconnect old accounts separately before retiring a connector.
For the old Linux connector, stop it and run `python3 ~/Downloads/mr-finance.pyz disconnect --book personal`.
Repeat for `company` if connected. Revoke old credentials at the provider.
Versions before 0.1.10 use another Android package. Check that Obtainium tracks `org.moqui.mrfinance`.

## Install on Android

Use a phone with Android 8 or later and a screen lock.
Install [Mr. Finance](https://github.com/moqui/mr-finance/releases/latest) directly or follow these steps for automatic updates.

1. Download [Obtainium for Android](https://github.com/ImranR98/Obtainium/releases/latest/download/app-release.apk) from its [official releases](https://github.com/ImranR98/Obtainium/releases/latest).
2. Open the APK. If Android asks, tap **Settings** and enable **Allow from this source** for your browser.
3. Return to the installer. Tap **Install**, then **Open**. You can turn off the browser permission now.
4. In Obtainium, tap **Add App**. Paste `https://github.com/moqui/mr-finance` into **App source URL**.
5. Tap **Add**, then **Install**. If prompted, allow installs from Obtainium and return to confirm.

## Separate MR Moqui workspace

The [accounting workspace](plan/workflows.md) has budgets, reports and reconciliation. It does not receive the phone feed.
The [desktop viewer](feeds/README.md) and [hardware preview](private/README.md) are independent tools.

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

Use JDK 17, Gradle 9.6.1 and Android SDK platform 37. Set GRADLE to the Gradle executable if needed.
Use Android SDK build tools 36.0.0 for signature checks.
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

The build runs the phone unit tests, signs the APK and verifies its signature.
The standalone Android project is in `android/phone`. The old MR Moqui shell sources are excluded.
Increase versionName and versionCode in `android/phone/build.gradle` for updates.
Publish the signed APK from `build/` on the matching GitHub release.
