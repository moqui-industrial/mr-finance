# Mr. Finance workflows

Use a development instance with synthetic data. Use one organization per set of books.
Bank readers can view all accounts and saved notes in their active organization.
Bank reconciliation permission controls changes. General ledger posting also requires ACCOUNTING_GL_POST.

## Getting started

Open `/qapps/Finance/Overview`. Use the month picker to choose a reporting month.
The Banking tab accepts mapped CSV and bank OFX statements. Use the Accounting link for other column layouts.
Check the destination before confirming. CSV alone cannot identify the bank account.
The statement preview shows up to 100 rows. The import includes all new rows.
Use the [provider guide](../feeds/README.md) for the optional account-bound inbox.

## Review, post and reconcile

1. Review unmatched activity in Transactions. Search by merchant, note or tag.
2. Choose the pencil. Enter the category, display name, tags, review flag and note.
3. Split an expense between two categories if needed. Enter the second amount. The first takes the remainder.
4. Save. Reopen the transaction and choose Match or post.
5. If a payment, deposit or journal matches, verify it before matching. Possible matches block new journals.
6. For an unmatched line, choose a posting account for each category. The bank supplies the cash account.
7. Review amounts, posting date and debit and credit accounts. Confirm Post and match.
8. Check the statement opening balance, cleared lines and closing balance in Accounting. Finish only at zero difference.

Mr. Finance prepares the journal, checks the amounts and date with Mantle, posts and matches the cash leg.
A failed match rolls back the new journal. A stale review or replay cannot create another posting.
The last posting account for the first category is suggested next time. Review it before posting.
Changing a label does not edit posted entries. Use the Accounting reversal process for a posted correction.
Apply matching rules runs Mantle's exact payment rules for the selected account. It does not authorize payments.

## Cash flow

- A credit in an expense category reduces that category's spending. An Income or Uncategorized credit adds to inflow.
- Equal opposite lines in different accounts within three days appear as transfer candidates. Confirm a pair to exclude both sides.
- Undo a pair to restore the earlier explicit labels. A single Transfer label excludes only that line.
- Remembered rules match a trimmed, lowercased bank name across the organization. A manual label takes priority.
- Reports supports account and date filters within the selected three months. Group by category, merchant, account or month.
- Select a group for its contributing amounts. Export a summary or download filtered transaction details.
- Bank activity differs from accrual reports. The dashboard omits excluded lines and non-USD activity. It names omitted currencies.

## Planning

Budget groups are Fixed, Non-monthly and Flex. Each category has a monthly limit.
Carry adds last month's limit minus last month's spending. It does not compound earlier carry amounts.
Save one budget row at a time. A save reloads the screen and discards other unsaved edits.

Net worth shows twelve months of available USD balances and manual asset, investment and debt valuations.
The latest dated balance carries forward. A missing balance leaves the total incomplete.
Record zero to retire a manual value. Avoid entering bank accounts again as manual assets.
Investment values are manual. No quote feed or performance calculation runs.

Goals use one savings target per bank account and its latest stored statement balance.
Target pace divides the shortfall over remaining months, including the selected month.
Recurring estimates the next weekly, fortnightly or monthly date from two equal payments or deposits.
Only the next occurrence appears. Variable bills and annual payments can be missed.

## Operating limits

- Statements and correction data stay local. The app cannot connect to production banks or billers.
- The account inbox imports on open after explicit opt-in. The separate exporter supplies its snapshots.
- Treasury users must confirm transfers and new journal postings. Month-end close remains in Accounting.
- The service refuses more than 5,000 bank rows per reporting window or 10,000 saved settings per organization.
- Android opens the responsive web screens. The app requires a network connection.
