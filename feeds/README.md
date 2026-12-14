# Standalone Mercury viewer

For the Android app, follow [Connect Mercury](../README.md#connect-mercury). This desktop viewer creates its own Plaid connection.

Run the standalone viewer on your own computer with Python 3.10 or later.
The MR Moqui development server must stay free of real data and credentials.

1. [Sign in to Plaid](https://dashboard.plaid.com/) or [create an account](https://dashboard.plaid.com/signup).
2. Check **Build → Keys** for production access to Transactions. The [Trial plan](https://support.plaid.com/hc/en-us/articles/39994173227159-What-is-the-Plaid-Trial-plan) supports real accounts for eligible developers.
3. Run `python3 -B plaid_mercury.py --check` to check Mercury coverage before creating a connection.
4. Run `python3 -B plaid_mercury.py` from this directory.
5. Enter the client ID and production secret at the hidden terminal prompts.
6. Check the Mercury entry. Select **Prepare connection**, then **Open Plaid**.
7. Select Mercury in Plaid. Authorize the accounts to include.
8. Return to the viewer. Select **Finish connection**.
9. Select **Refresh** to request updates. Plaid and Mercury control the available history and update time.
10. Select **Disconnect** to revoke this connection before closing the terminal.

Plaid Trial counts new connections, even after you disconnect. The limit is ten Items.
On Linux, use `--remember` with Secret Service to reuse a connection between launches.

Use [Plaid developer keys](https://dashboard.plaid.com/developers/keys). Never enter bank credentials in the terminal.
The program also accepts PLAID_CLIENT_ID and PLAID_PRODUCTION_SECRET.
Use `--check` to check institution coverage without starting Link.
Use `--sandbox` with PLAID_SANDBOX_SECRET for test accounts only.

The viewer listens on loopback. Keep the single-use launch link private.
The browser holds its viewer key in page memory. Reloading requires a fresh launch.
The connector removes its Plaid environment variables before opening a browser.
Prefer the hidden prompts. Environment variables can still be present in your parent shell.
It requests up to 730 days. It reads all selected accounts and keeps transaction data in memory.
It preserves the decimal amounts Plaid sends. Credits appear positive and debits negative.
Posted totals use separate currencies. Transfers count. Pending transactions appear separately from posted totals.
A refresh can change past rows. The viewer does not write to Mantle or reconcile the ledger.

## Closing the viewer

Use **Disconnect** to revoke access at Plaid. Wait for confirmation before closing.
Use **Close viewer** to clear the display and end the local session.
After ten minutes without a successful server request, the viewer expires. Reading and filtering do not reset that timer.
The server checks its own deadline before returning financial data. A suspended browser can delay clearing the display.
A normal tab close requests shutdown. A browser crash can leave the process running until its deadline.
By default the connector also attempts revocation on shutdown, including Ctrl+C and timeout.
A crash or network failure can prevent revocation. Closing the viewer is not proof of revocation.
After an unexpected exit, check [Plaid Portal](https://my.plaid.com/) for remaining access.
Use `--remember` with Python keyring and Linux Secret Service to keep the connection across restarts.
This saves the Plaid item token in your desktop keyring. It does not save the developer secret.
With this option, closing the viewer leaves the bank connection active by design.
An unlocked keyring and an open viewer both depend on the security of your desktop account.
Use **Disconnect** to remove the item.

# Statement exports for sandbox accounts

Use synthetic data only. Run the exporter with Python 3.10 or newer from this directory.
Run `python3 -B -m unittest -v` to check both adapters without credentials.

Use a private directory outside the checkout for the JSON state and CSV output.
The state contains unencrypted account and transaction data. Never commit either file.
Use a distinct state file per account. Run one export at a time for that file.

## Mercury

1. Create a read-only [sandbox token](https://docs.mercury.com/docs/using-mercury-sandbox). Supply it as MERCURY_SANDBOX_TOKEN.
2. Run `python3 statement.py mercury` to list accounts and balances.
3. Select a USD deposit account. Substitute its ID and the date range below.

```sh
umask 077
python3 statement.py mercury --account "$ACCOUNT" --start 2026-01-01 --end 2026-01-31 --state "$HOME/mercury-demo.json" > "$HOME/mercury-demo.csv"
```

Repeat the original date range to catch status changes. Only sent transactions with posting dates enter the CSV.
The exporter uses the date part of postedAt. Check the date against the statement near midnight.
It cannot detect records that disappear without a status update.

## Mountain America Credit Union and Bluevine

1. Supply PLAID_CLIENT_ID and PLAID_SANDBOX_SECRET from the operator's Plaid sandbox.
2. Run `python3 statement.py macu` or `python3 statement.py bluevine`.
3. Check the exact institution and login type. Stop if the correct institution is absent.
4. Use [Plaid Sandbox](https://plaid.com/docs/api/sandbox/) to create and exchange a sandbox public token for Transactions.
5. Supply the result as PLAID_SANDBOX_ACCESS_TOKEN.
6. Run `python3 statement.py macu --institution "$INSTITUTION"` to list USD deposit accounts.
7. Select an account. Use the corresponding bank name and a different state path for Bluevine.

```sh
umask 077
python3 statement.py macu --institution "$INSTITUTION" --account "$ACCOUNT" --state "$HOME/macu-demo.json" > "$HOME/macu-demo.csv"
```

[Plaid sync](https://plaid.com/docs/api/products/transactions/) may return an empty first update. Retry after the provider reports the data is ready.
Sandbox availability does not establish production coverage. The commands do not implement consent or production Link.

## Review

Open Accounts in Mr. Finance. Select Import statement. Choose the matching account and CSV.
Check the date, amount, description and reference fields. Compare the preview with the sample statement before committing.
CSV has no account validation. Selecting the wrong account will put the lines in the wrong books.

The exporter writes the full saved snapshot, minus corrections. It hashes each provider ID and account binding into Reference.
Mantle includes the reference and row content in its import key. Repeating an unchanged file detects duplicates.
A changed or removed posted row stays in the JSON corrections map. Review it against prior imports in Accounting.
No exporter operation removes an existing bank line, reverses a journal or updates a statement balance.
Resolve corrections manually before relying on totals. Retain the state file between exports.

## Account-bound inbox

Use the organization and method identifiers shown on the Banking tab.
Keep the provider state directory private and separate from the inbox.
Append these arguments to the single-account commands above. Remove the CSV output redirection.

```sh
--inbox ../../../../tmp/mr-finance --organization "$ORG" --method "$METHOD"
```

From this directory the runtime inbox is `../../../../tmp/mr-finance` only when installed under the runtime components directory.
The operator must select a different payment method for each source. Files contain synthetic activity and balance data.
They do not contain the access token or provider cursor.
Choose Review local snapshot. Verify the source, institution and account. Confirm the destination.
Enable automatic import to ingest later snapshots when a treasury user opens Mr. Finance.
Use Pause imports on Banking to disable it. Existing matches and journals remain unchanged.

A correction stops ingestion for that account. Inspect the old and new rows.
Resolve posted differences through Accounting. Use a fresh synthetic test account for a new rehearsal.
The provider balance is informational. A reconciled statement supplies the accounting balance.

## Refresh all three sandbox sources

Place a JSON file outside the checkout. Use your sandbox identities in place of the example values.

```json
[
  {"bank":"mercury","account":"example-uuid","organization":"Example","method":"BankOne","start":"2026-01-01"},
  {"bank":"macu","account":"example-account","institution":"example-institution","organization":"Example","method":"BankTwo"},
  {"bank":"bluevine","account":"example-account","institution":"example-institution","organization":"Example","method":"BankThree"}
]
```

Set MERCURY_SANDBOX_TOKEN, PLAID_CLIENT_ID, PLAID_SANDBOX_SECRET, MACU_SANDBOX_ACCESS_TOKEN and BLUEVINE_SANDBOX_ACCESS_TOKEN outside Moqui.
Run `python3 -B refresh.py "$HOME/private/accounts.json"` from this directory.
Standalone checkouts write snapshots to `inbox/` beside the configuration file. Provider state stays in `state/`.
Under `runtime/components/addon/`, snapshots go to `runtime/tmp/mr-finance/`.
It runs once. A local scheduler can call the same command with the same environment. Avoid overlapping runs.
The exporter keeps a separate state file per destination next to the configuration. Failed sources do not block other sources.
It refreshes the account files before the app imports them. It never writes journals.
