# Mr. Finance on Android

Mr. Finance is designed to bring all your accounts together through your own Plaid plan.
The Android preview currently supports Mercury accounts only. It shows balances and up to 30 days of transactions.
The app encrypts your Plaid credentials on your phone.

**Personal-use preview.** The app creates Plaid Link tokens directly on the phone.
A compromised phone or malicious update can expose your project secret and account tokens.
Never enter shared, employer or customer credentials. Use a dedicated personal project only if you accept this risk.
Read the [full warning](../README.md) before installing. The banking tests use simulated responses.

## Install and test without bank credentials

Use Android 8 or later with a screen lock and hardware-backed Android Keystore. No MR Moqui login is required.

1. Install the APK from [Mr. Finance releases](https://github.com/moqui/mr-finance/releases/latest).
2. Tap **Test hardware vault**. The app uses disposable keys and random data.
3. Tap **Test authenticated unlock**. Complete the phone unlock.
4. Tap **Unlock again to verify**. Confirm that the test data opens.

Stop if either test fails. Do not enter real keys. The offline tests do not access your Plaid vault.

## View Mercury accounts

Follow [Connect Mercury](../README.md#connect-mercury) to configure your own Plaid project and choose accounts.
The app shows balances and up to 30 days of transactions.
If the history is empty while Plaid prepares it, tap **Refresh** later.
Use **Add or manage accounts** to change the selection.

## Categorize spending, set budgets and track savings goals

The [self-hosted workspace](../plan/workflows.md) uses its own imported statements. It does not sync with the Android preview.
Use sample data to try the following steps.

1. Import a CSV or OFX statement in **Banking**.
2. Open **Transactions**. Select the pencil beside a purchase and choose a category.
3. Set a monthly limit for that category. Save each budget row before editing the next one.
4. In **Goals**, set a savings target for an account. Check the monthly amount needed to reach it.

## Disconnect before removing the app

1. Open each connected view. Select **Plaid settings → Disconnect**.
2. After disconnecting all views, delete the saved keys.

Deleting local data does not revoke the Plaid connection.
Read [Updating from earlier versions](../README.md#updating-from-earlier-versions) for old Mercury tokens and computer connections.
See [Android updates](../README.md#install-on-android) and [APK builds](../README.md#build-the-apk).
