# Mr. Finance

Mr. Finance is a personal finance app designed to bring all your accounts together through your own Plaid plan. The goal is to see every transaction, categorize spending, set budgets and track savings goals while you control your data.

Connect a supported US institution with Plaid Link on Android. New links request up to 730 days of history.
The [self-hosted workspace](plan/workflows.md) supports categories, monthly budgets and savings goals for imported statements.
It does not receive the Android feed.
Use your own Plaid project, a screen lock and hardware-backed Android Keystore. No computer or MR Moqui login is required.

**Personal-use preview.** [Plaid advises against creating Link tokens on mobile](https://plaid.com/docs/link/android/).
This phone-only build makes that call directly. A compromised phone or malicious update can capture your project secret and account tokens.
Never enter shared, employer or customer credentials. Use a dedicated personal project only if you accept this risk.
The banking tests use simulated responses. Verify authenticated unlock on your device before entering real keys.

[Android guide](docs/Android.md) · Installation, first use and troubleshooting

## Connect an institution

1. Tap **Set up my Plaid Trial**. [Sign up](https://dashboard.plaid.com/signup) and [apply for Trial](https://dashboard.plaid.com/trial-plan) with Transactions. Wait for production access.
2. In [API settings](https://dashboard.plaid.com/developers/api), add `org.moqui.mrfinance` under **Allowed Android package names**. Save.
3. Open the default [Link customization](https://dashboard.plaid.com/link). Choose your Data Transparency use case. Enable multiple accounts in Account Select. Publish.
4. Tap **Enter Plaid keys**. Copy your client ID and Production secret from [Build → Keys](https://dashboard.plaid.com/developers/keys). Paste each into its field. Clear clipboard history.
5. Tap **Save and open Plaid**. Unlock the phone. Choose your institution and authorize your accounts in Link. Unlock again to finish.
6. Tap **Refresh** if Plaid is preparing your history. Use **Add or manage accounts** to change account selection.

Choose **Switch to Company** before linking a business login. Use each institution login only once.
Both views share one project and phone unlock. Linking the same login twice can consume an extra Trial slot.
Use **Plaid settings → Disconnect** for each view before deleting saved keys. Deleting local data cannot revoke a Plaid connection.

## Combine institutions

1. Open **Accounts** and tap **Add another bank**.
2. Enter a unique nickname. Continue to Plaid and select a different login.
3. Open **Connections** on the Accounts tab to change account selection or sign in again.

Each connection keeps its own sync position. An unavailable institution retains its last saved data.
Check the warning and timestamp before using combined totals. Refresh after unlock to update balances.
Disconnect additional banks before the primary bank. Disconnecting an additional bank removes its transactions and linked goals.
Historical net worth snapshots remain. Linking the same login twice can duplicate balances.

Open **Review** on the dashboard to check possible duplicates and transfers. The app excludes entries only after confirmation.
High-confidence categories appear automatically. Saved merchant rules and individual corrections take priority.

## Plan and review your finances

Open the dashboard after unlocking saved accounts. Each view keeps its own encrypted records.
Disconnecting a view deletes its manual records and saved history too.

- **Goals** tracks savings and debt. Enter progress or select a dedicated account. These goals do not transfer money.
- **Investments** shows holdings and cost basis when available. Manual holdings need price updates.
  Sync requires Plaid Investments access and may incur charges. An ordinary refresh does not request holdings.
  Net worth uses balances. Do not add a linked balance again as a manual asset.
- **Accounts** includes manual assets and debts. Update their values each month. The last value carries forward.
- **Recurring** forecasts payments. Check suggested schedules before saving. Forecasts do not create transactions.
- **Reports** filters saved posted transactions for one to 24 months. Missing data can leave months empty.
- **Budget** can carry positive and negative category balances across consecutive months with matching categories.

## Test your phone first

Tap **Test hardware vault**. This offline check uses disposable keys and random data.
It checks hardware encryption and decryption. On Android 11 and later it also tests that an unauthorized operation fails.
Tap **Test authenticated unlock** to encrypt test data. Tap **Unlock again to verify** to reopen it.
Stop if the test fails. The test never opens your Plaid vault.

## Protect your keys

After unlock, the app shows the last complete dashboard for that view while it refreshes.
Check the saved time before using balances. Disconnecting removes that view’s saved data.
The dashboard shares the encrypted vault with the account tokens.

The app requests StrongBox first and accepts hardware-backed trusted execution as a fallback.
Android Keystore holds a non-exportable AES key. It wraps a random data key that encrypts the project credentials and Item tokens with AES-GCM.
The encrypted file stays in private storage excluded from backups. Unlocking temporarily exposes the data key and credentials in app memory.
Android 11 and later require authentication for each vault session. Earlier versions use a 20-second key authorization window.
The app checks that secure hardware enforces authentication. New Android 15+ keys also require an unlocked device.
The dashboard and key form close after two minutes of inactivity. Tap **Lock** to leave the dashboard immediately.
The phone clears matching clipboard text after a standard paste on Android 9 and later when permitted.
Clear any separate keyboard clipboard history yourself.
Locking prevents new account requests. Requests already sent may finish. Cleanup can revoke a newly issued token if saving fails.
If the phone is lost, revoke access and rotate your [Plaid credentials](https://dashboard.plaid.com/developers/keys).

## Updating from earlier versions

Version 0.1.14 replaces the direct Mercury connection. You do not need a Mercury API token.
If you created one in 0.1.13, revoke it at Mercury. Delete its local copy from the home screen.
Older computer connections remain active until disconnected. Stop the old connector before running
`python3 ~/Downloads/mr-finance.pyz disconnect --book personal`. Repeat for `company` if needed.
Versions before 0.1.10 use a different Android package. Check that Obtainium tracks `org.moqui.mrfinance`.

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
