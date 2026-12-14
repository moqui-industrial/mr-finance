# Mr. Finance

Connect your own Mercury accounts through Plaid. Review balances and transactions on Android.
Use your own [Plaid Trial](https://dashboard.plaid.com/trial-plan) and a trusted Linux computer.
Each installation belongs to one owner. You do not need an MR Moqui login to use Plaid.

This release is a preview. We tested the connection logic with simulated Plaid responses.
Live Mercury authorization and account coverage still need verification. Never share your developer keys or an invitation.

## Moving from 0.1.9 or earlier

Version 0.1.10 uses `org.moqui.mrfinance`. Android installs it alongside `org.moqui.finance`.
Both icons say Mr. Finance. Check the version in Android App info.

1. Add `org.moqui.mrfinance` to [Plaid’s allowed Android packages](https://plaid.com/docs/link/android/).
2. Install the [new APK](https://github.com/moqui/mr-finance/releases/download/v0.1.12/mr-finance-0.1.12.apk). Keep the old installation until you verify access.
3. In Obtainium, stop tracking the old entry without uninstalling it. Add the repository again and verify the new package ID.
4. If already paired, stop the old connector. Download the new connector below. Use the same Linux login. Run `python3 ~/Downloads/mr-finance.pyz pair`.
5. Tap **Scan pairing code** in the new app. Pairing replaces the previous phone key. Existing Plaid connections stay on the computer.
6. If you use MR Moqui, sign in again. Android keeps the two installations’ local data separate.

First-time users can start below.

## Install on Android

Use an ARM64 phone with Android 8 or later and a screen lock.
Install [Mr. Finance](https://github.com/moqui/mr-finance/releases/latest) directly or follow these steps for automatic updates.

1. Download [Obtainium for Android](https://github.com/ImranR98/Obtainium/releases/latest/download/app-release.apk) from its [official releases](https://github.com/ImranR98/Obtainium/releases/latest).
2. Open the APK. If Android asks, tap **Settings** and enable **Allow from this source** for your browser.
3. Return to the installer. Tap **Install**, then **Open**. You can turn off the browser permission now.
4. In Obtainium, tap **Add App**. Paste `https://github.com/moqui/mr-finance` into **App source URL**.
5. Tap **Add**, then **Install**. If prompted, allow installs from Obtainium and return to confirm.
6. Open **Mr. Finance → Set up my Plaid Trial**. Use version 0.1.12 or later.
7. If prompted, tap **Open app settings → Permissions → Network → Allow**. Return to Mr. Finance.

## Connect Mercury

### 1. Create your Plaid project

1. [Sign up for Plaid](https://dashboard.plaid.com/signup) and verify your email. Use your actual individual or business details.
2. [Apply for Trial](https://dashboard.plaid.com/trial-plan). Complete identity verification and review the agreement before accepting.
3. Select **Transactions**. Continue after approval.
4. Under [Build → API](https://dashboard.plaid.com/developers/api) → **Allowed Android package names**, add `org.moqui.mrfinance`. Save changes.
5. Tap **I saved the package → Open Plaid Link settings**. In the [default customization](https://dashboard.plaid.com/link), open **Data Transparency**. Choose your financial management use case. Allow multiple accounts under **Account Select** if needed. Tap **Publish**.
6. Open [Build → Keys](https://dashboard.plaid.com/developers/keys). Keep the client ID and production secret there until the connector prompts you.

The [Trial plan](https://support.plaid.com/hc/en-us/articles/39994173227159-What-is-the-Plaid-Trial-plan) offers eligible US and Canadian developers ten lifetime production connections at no cost.
It does not require business registration. Eligibility depends on your Plaid team and prior access.
If the Trial option is absent, check your eligibility before requesting paid access.
[Paid plans](https://plaid.com/docs/account/billing/) can charge monthly per connected Item, even when you stop using the app.
See [Android registration](https://plaid.com/docs/link/android/) and [account selection](https://plaid.com/docs/link/update-mode/).

### 2. Start your connector

Use your own trusted Linux computer, separate from any hosted MR Moqui instance.
Keep it awake and online while using the bank view. The computer can read the accounts you authorize.
Use a private Linux login and encrypted storage.

1. Install [Tailscale](https://tailscale.com/download) on the phone and computer. Sign in to the same private network.
2. Enable [HTTPS](https://tailscale.com/kb/1153/enabling-https). Allow only your devices to reach the computer on TCP 9443.
3. Download [Mr. Finance Connect](https://github.com/moqui/mr-finance/releases/latest/download/mr-finance.pyz) to Downloads.
4. Open Terminal. Run `python3 ~/Downloads/mr-finance.pyz`.
5. Paste the client ID and production secret from [Build → Keys](https://dashboard.plaid.com/developers/keys) at the hidden prompts.
6. Leave Terminal open. If Tailscale asks, enable private **Serve**. Never enable Funnel.

Use Bash 5, Python 3.10+, Python cryptography, libqrencode and systemd-creds with `--user` support.
On Fedora, install missing dependencies with `sudo dnf install python3-cryptography qrencode-libs systemd`.
To run from source, use `./feeds/connect`. Build the download with `python3 feeds/package_mobile.py`.

### 3. Pair and sign in

1. Tap **Scan pairing code**. Scan the computer screen within ten minutes.
   If the camera is unavailable, tap **Paste invitation instead**. Transfer the full invitation privately, including the part after `#`.
2. Check the computer address against your terminal. Tap **Pair with screen lock** and unlock your phone.
3. Use **Personal accounts** for your own books. Tap **Switch to company** for business accounts you can access.
4. Tap **Add account with Plaid**. Select Mercury. Authenticate only with Plaid or Mercury.
5. Choose the accounts to share. Complete authorization and review the returned balances.
6. Tap **Refresh** if transaction history is still loading. Pending activity can change.

The two views share one owner and one phone. They separate records by connection.
They do not provide separate permissions for employees. This version supports one Mercury login per view.
For several accounts under one login, select them together. Use **Add or manage accounts** later to change the selection.
Avoid linking the same login in both views. A duplicate connection can consume another Trial slot.

### Return, disconnect, or recover

- **Return:** Run `python3 ~/Downloads/mr-finance.pyz` if the connector stopped. Tap **Sign in to accounts** and unlock the phone.
- **Sign out:** Tap **Sign out** to clear the native account view. This leaves the Plaid connection active.
- **Stop:** Press Ctrl+C in the terminal before changing settings. The private Serve proxy stops with the process.
- **Expired invitation or new phone:** Run `python3 ~/Downloads/mr-finance.pyz pair`. Successful pairing replaces the old phone.
- **Lost phone:** Stop the connector. Run `python3 ~/Downloads/mr-finance.pyz unpair` to remove the phone and outstanding invitation.
- **Disconnect Mercury:** Stop the connector. Run `python3 ~/Downloads/mr-finance.pyz disconnect --book personal` or `python3 ~/Downloads/mr-finance.pyz disconnect --book company`.
  This revokes the selected connection. It does not restore a Trial slot.
- **Rotated secret:** Run `python3 ~/Downloads/mr-finance.pyz configure` with keys from the same project. Restart with `python3 ~/Downloads/mr-finance.pyz`.
- **Unable to connect:** Check Android Network permission, [Tailscale app exclusions](https://tailscale.com/docs/features/client/android-app-split-tunneling), and the running terminal.
  Check that no other service uses TCP 9443 or local port 19443. Keep unrelated Serve routes intact.

### What each system can see

The connector stores the Plaid client ID, secret, Item tokens, invitation and paired public key in
`~/.local/share/mr-finance/mobile/production.cred`, encrypted with `systemd-creds --user`.
A process running as your Linux user or root can access this information.
The phone signs requests with an Android Keystore key. Each request uses a fresh challenge.
The phone receives a temporary Link token, account data and transaction history. The connector keeps the transaction cache in memory.
No provider secret belongs in the repository, APK or hosted accounting system.
If exposed, [rotate your secret](https://plaid.com/docs/account/security/), revoke affected connections and follow [Plaid’s incident policy](https://plaid.com/legal/).

## Optional MR Moqui accounting

Tap **Sign in to MR Moqui**. Enter your server, username and password. Complete verification if prompted.
New users need an account with banking access and membership in an accounting organization.
Select the organization in Banking if prompted. Return to Finance and tap **Check again**.
The [accounting workspace](plan/workflows.md) has budgets, reports and reconciliation. It does not receive the private Plaid feed.
The [standalone desktop viewer](feeds/README.md) and [hardware preview](private/README.md) are separate workflows.
Do not create another Plaid connection there for the same login unless you intend to use another Trial slot.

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

The build stages a separate Finance shell under the framework’s target directory. Use a dedicated checkout. The build stages the launcher, manifest and Plaid SDK dependency. It restores the dedicated checkout on exit.
Run `gjs -m android/check-signin.js "$MR_MOQUI/target/finance-shell"` to check the staged sign-in flow with simulated responses.

Increase the version and code in `android/build.sh` for each update.
Publish the verified APK from `build/` as the single APK on the matching GitHub release.
