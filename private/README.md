# Mr. Finance Private

**Hardware preview. Keep real bank data out until device validation and independent review pass.**
This is a separate Linux client and a read-only Android app. The hosted app cannot open these books.
There is no server login, web viewer, demo data, remote recovery, or unattended sync.

## Install

Use a dedicated Linux account, verified boot, encrypted storage and encrypted swap.
Disable session recording, clipboard history and terminal logging. Reports can persist in scrollback.
Connect one trusted USB FIDO2 key with a PIN and the hmac-secret extension.
Use Python 3.12 or newer, OpenSSL, a graphical browser and a private terminal.

1. Get the Linux ZIP and private APK from the same private preview release.
2. Check the SHA-256 of both files against an independent copy.
3. Run `jarsigner -verify -verbose -certs FILE.zip`. Reject unsigned entries or signature errors.
4. Check the certificate with `keytool -printcert -jarfile FILE.zip` and `apksigner verify --print-certs FILE.apk`.
5. Compare the signer fingerprint on both devices with a separately trusted copy.
6. Extract the ZIP into an empty local directory. Run these commands there.

```sh
python3 -m venv .venv
.venv/bin/python -m pip install --require-hashes -r private/requirements.txt
finance() { .venv/bin/python -E -s private/finance.py "$@"; }
finance init
finance dashboard
```

Use the arrow keys to switch pages and scroll. Press Q to close the dashboard.
The dashboard exits after 60 seconds without input. The command limit is ten minutes.
Run the shell function definition again when you open a new terminal.

## Pair an empty book first

Use Android 12 or later with StrongBox, verified boot and a strong biometric.
The package is `org.moqui.finance.privatebooks`. It installs separately from the hosted app.

1. Install the private APK. In Obtainium, add `https://github.com/moqui/mr-finance` with pre-releases enabled and the release tag filter `^private-v`.
2. Confirm the private package before installing. If the existing source conflicts, install this APK directly.
3. Run `finance invite desktop.json`. Copy that file by USB to local phone storage.
4. Tap **Open invitation**. Compare every digit of the desktop fingerprint before accepting.
5. Tap **Save phone certificate**. Copy the new phone.json to the desktop.
6. Run `finance pair phone.json`. Compare every digit of the phone fingerprint before approval.
7. Run `finance export first.mf`. Copy first.mf by USB. Tap **Import snapshot** and authenticate.
8. Keep each file until the phone accepts it. Use a new filename for each export.

The desktop checks the Google certificate chain, revocation list, challenge, app identity, signer, verified boot and StrongBox authorization.
Pairing needs internet for the public revocation list. The APK has no internet permission.
Pairing files contain public keys and device metadata. Delete the transfer files after use.
If you lose a snapshot or change biometrics, run `finance revoke`, remove pairing on the phone and pair again.
Revocation stops future exports. It cannot withdraw a copy that already exists.

## Bank workflow after validation

1. Use a separate Plaid production app with Transactions access and Hosted Link enabled.
2. Run `finance connect`. Authorize both local records with the security key.
3. Enter the Plaid client ID and production secret at the hidden terminal prompts. Never use shell arguments.
4. Select the Mercury institution ID. Verify the Plaid and bank domains in the browser.
5. Authorize only the intended accounts. Return to the terminal and confirm the masked accounts.
6. Run `finance sync` for each refresh. Check the provider status before relying on totals.
7. Run `finance disconnect` to remove the Plaid Item. This keeps local history.

A failed initial import can leave an authorized Item. Retry connect or disconnect it.
Changed account identifiers stop import to prevent duplicates. Rebinding after a new grant needs manual review.
The endpoint allowlist does not narrow the actual rights of a stolen provider credential.

## Review and recovery

- Use `finance dashboard --month 2026-01` or `finance report --month 2026-01`. Balances reflect the latest check.
- Use `search`, `category`, `rule` or `budget` after `finance`. Rules match an exact merchant name without case.
- The category `Transfer` excludes internal transfers from cash flow. Totals exclude pending items and keep currencies separate.
- Use `finance reconcile` to mark a posted row. Use `finance review` to see changed or removed reconciled rows.
- Use `finance export january.mf --month 2026-01` for a signed monthly view and current account balances. Maximum size is 32 MiB.
- Run `finance backup /media/first/books.mf /media/second/recovery.key` with separate local Linux filesystems that support hard links.
- Store the two media apart. Record the archive hash independently to detect rollback.
- On a clean account, run `finance restore /media/first/books.mf /media/second/recovery.key`. Compare reports before reconnecting.
- Lost desktop or key? Revoke the Item at the provider and rotate the Plaid secret from a clean device.

## Trust boundary

- The ledger and connector each use a separate FIDO2 credential. A verified PRF result wraps a random AES-256 key.
- The encrypted files live in `~/.local/share/mr-finance-private/`. Each update replaces one authenticated file atomically.
- The production secret is entered each time. Only the connector stores the encrypted Item token.
- The foreground connector gets a cursor over an anonymous pipe. The browser receives a temporary Hosted Link URL.
- The desktop stores its signing key inside the encrypted ledger. It exists in software during use.
- The phone unwraps a fresh snapshot key with StrongBox after biometric authorization. It receives no bank credentials.
- Recovery uses AES-GCM with a separate random key. It excludes tokens, cursors, pairings and signing keys.
- The release signer uses the existing build machine. Protect that machine independently of any hosted service.
- A compromised endpoint, signer, browser, provider or hardware key can defeat these protections. The clients cannot guarantee memory erasure.

This preview uses a small local accounting engine. It does not post to the MR Moqui general ledger.
It uses signed encrypted files instead of a network sync service. It has no multi-device conflict resolution.
It cannot detect rollback of the entire local data directory. It does not verify the desktop key manufacturer's attestation.
Physical hardware, production bank access and clean-device recovery still need validation.

## Build from source

Run `python -m unittest discover -s private` and `python -m unittest discover -s feeds` from the repository root.
Tests require a JDK and a separate tmpfs at /dev/shm.
Run `private/android/build.sh` with Android SDK 36 and build tools 36.0.0.
Run `private/package.sh` for the signed desktop ZIP. Both scripts read app.jks and password from FINANCE_KEYS.
Independent distributions must pin their own release certificate in pair.py.
The pinned roots come from the [Android attestation root set](https://android.googleapis.com/attestation/root).
Review [Android attestation guidance](https://developer.android.com/privacy-and-security/security-key-attestation) before updating them.
