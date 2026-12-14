# Mr. Finance

Review transactions, track spending, plan budgets and reconcile bank statements on MR Moqui.
The [workflow guide](plan/workflows.md) covers reports, goals, rules and posting.
See the [private hardware preview](private/README.md) for separate local books and an offline Android reader.

## Android

1. Download [Obtainium for Android](https://github.com/ImranR98/Obtainium/releases/latest/download/app-release.apk) from its [official releases](https://github.com/ImranR98/Obtainium/releases/latest).
2. Open the APK. If Android asks, tap **Settings** and enable **Allow from this source** for your browser.
3. Return to the installer. Tap **Install**, then **Open**. You can turn off the browser permission now.
4. In Obtainium, tap **Add App**. Paste `https://github.com/moqui/mr-finance` into **App source URL**.
5. Tap **Add**, then **Install**. If prompted, allow installs from Obtainium and return to confirm.
6. Open **Mr. Finance**. Enter your server address or paste your Finance overview link.
7. Verify the server. Enter your MR Moqui username and password. Tap **Sign in**. Enter a verification code if requested.
8. Select an organization in Banking if prompted. Return to Finance and tap **Check again**.

The Android app signs in directly with the MR Moqui mobile client. No browser or separate connection check is required.
**Remember server address** stores the address locally. Clear it to forget the saved address.
**Test connection** checks the server without sending your username or password. It cannot block sign-in.
If Android blocks network access, tap **Open app settings → Permissions → Network → Allow**. Return to Finance and tap **Test connection**.
If your server requires a VPN, make sure this app can use it. Check [Tailscale’s Android app exclusions](https://tailscale.com/docs/features/client/android-app-split-tunneling).
New accounts default to shared-device storage. Existing personal accounts retain their storage policy until removed.

The ARM64 Android build uses MR Moqui's mobile client with a Finance sign-in screen.
Finance skips the shared client’s call setup. Banking does not require access to contacts, microphone or location.
Finance needs a network connection. Without an active organization, it shows setup instructions.
The [Mercury setup guide](feeds/README.md) explains the separate read-only Plaid connection.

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

Set MR_MOQUI to a checkout of [MR Moqui](https://github.com/moqui/mr-moqui/tree/7068eaabde0173ce8c41b0b428a8a365e0a779b7).
Follow the [Android build instructions](https://github.com/moqui/mr-moqui/blob/7068eaabde0173ce8c41b0b428a8a365e0a779b7/crates/moqui-mobile/README.md).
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

The build stages a separate Finance shell under the framework’s target directory. Use a dedicated checkout. The build temporarily adapts MainActivity and restores it when the build exits.
Run `gjs -m android/check-signin.js "$MR_MOQUI/target/finance-shell"` to check the staged sign-in flow with simulated responses.

Increase the version and code in `android/build.sh` for each update.
Publish the verified APK from `build/` as the single APK on the matching GitHub release.
