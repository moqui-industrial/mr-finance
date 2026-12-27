package journeys

import android.graphics.Color
import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/**
 * Story RefreshAccounts: the refresh of all banks of a book (FinanceActivity.access, Connections.refresh, Plaid.sync,
 * Dashboard.save) on the fake phone, against the fake Plaid API with a primary and an additional bank.
 */
object RefreshAccounts {
    @JvmField val STEPS = arrayOf(
        Step("crf1r Refresh on a saved dashboard: Saved … · Refreshing… with the saved data and no Refresh button", "crf1r"),
        Step("crf2b A second refresh while one runs: Finishing the previous Plaid request. Try again shortly.", "crf2b"),
        Step("crf3s Two banks: balances, added, changed and removed transactions, one cursor for each bank", "crf3s"),
        Step("crf4i Regression: two banks with the same account and transaction ids keep separate rows with the nickname", "crf4i"),
        Step("crf5p A posted transaction replaces its pending one and keeps the decision saved on it", "crf5p"),
        Step("crf6m A mutation during pages starts the sync again from the saved cursor and finishes", "crf6m"),
        Step("crf7f Regression: a failed second bank keeps its last good rows, balance and cursor; Check connections", "crf7f"),
        Step("crf8u One bank, failed sync: the saved dashboard with Saved … · Refresh unavailable and the reason in red", "crf8u"),
        Step("crf9l ITEM_LOGIN_REQUIRED, INVALID_ACCESS_TOKEN and a network failure show their reasons", "crf9l"),
        Step("crfan A failed refresh with no saved dashboard shows the reason on Unlock your accounts", "crfan"),
        Step("crfbd Regression: a lost second-bank response, then a restart, keeps the saved rows, decision and cursors", "crfbd"),
        Step("crfcc A next_cursor used before with has_more stops the refresh with no change to the vault", "crfcc"),
        Step("crfdn A finished refresh: Saved … with its time, and one net worth snapshot for this month", "crfdn"),
    )

    private val coral = Color.rgb(180, 58, 46)

    /** The primary bank and a second bank "Second", both refreshed once. */
    private fun twoBanks(sameIds: Boolean = false): Triple<Phone, FakePlaid, FakePlaid.Bank> {
        val (phone, plaid) = Books.linked()
        val second = plaid.bank("access-two", "ins_two").apply {
            if (sameIds) {
                account("a", "Checking", "100.00", mask = "2222")
                add("bread", "a", Books.day(1), "12.00", "Bakery")
            } else {
                account("s", "Savings", "1000.00", mask = "2222")
                add("rent", "s", Books.day(3), "700.00", "Landlord")
            }
        }
        phone.addBank(plaid, second)
        return Triple(phone, plaid, second)
    }

    @JvmStatic fun crf1r() {
        val (phone, plaid) = Books.linked()
        plaid.hold("transactions/sync")
        phone.tap("Refresh").unlock(wait = false)
        phone.reach(plaid, "transactions/sync")
        phone.runUntil { phone.hasPart("Refreshing…") }
        same(phone.dashboard()!!.label() + " · Refreshing…", phone.status(), "the status during the refresh")
        phone.see("$248.00", "Bakery")
        check(!phone.has("Refresh"), "no Refresh button during the refresh: ${phone.screen()}")
        plaid.release("transactions/sync")
        phone.settle()
        phone.see("Refresh")
    }

    @JvmStatic fun crf2b() {
        val (phone, plaid) = Books.linked()
        plaid.hold("accounts/get")
        phone.tap("Refresh").unlock(wait = false)
        phone.reach(plaid, "accounts/get")
        phone.runUntil { phone.hasPart("Refreshing…") }
        phone.tap("Lock")
        phone.tap("Unlock and refresh")
        phone.see("Finishing the previous Plaid request. Try again shortly.")
        check(!phone.prompted(), "no screen lock prompt for the second refresh")
        plaid.release("accounts/get")
        phone.settle()
        same(1, plaid.calls("accounts/get").size - 1, "one refresh after the link")
    }

    @JvmStatic fun crf3s() {
        val (phone, plaid, second) = twoBanks()
        val primary = plaid.bank("access-one")
        primary.account("a", "Checking", "236.00", mask = "1111")
        primary.modify("bread", "a", Books.day(1), "14.00", "Bakery")
        primary.add("tea", "a", Books.day(2), "3.00", "Tea house")
        second.remove("rent")
        phone.tap("Refresh").unlock()
        phone.tab("Transactions")
        phone.see("Tea house", "-$14.00")
        phone.notSee("Landlord")
        phone.tab("Accounts")
        phone.see("236.00 USD", "Second · Savings  ••2222", "1000.00 USD")
        val vault = phone.vault()!!
        val keys = vault.keySet().filter { it.startsWith("cursor:") }
        same(2, keys.size, "one cursor for each bank: $keys")
        same(primary.cursor, vault["cursor:Personal"].asString, "the primary bank's cursor")
        same(second.cursor, vault[keys.single { it != "cursor:Personal" }].asString, "the second bank's cursor")
    }

    @JvmStatic fun crf4i() {
        val (phone, _, _) = twoBanks(sameIds = true)
        val saved = phone.dashboard()!!
        same(2, saved.accounts.size, "two accounts with the account id a")
        same(2, saved.rows.count { it.name == "Bakery" }, "two bakery rows with the transaction id bread")
        phone.tab("Accounts")
        phone.see("Checking  ••1111", "Second · Checking  ••2222")
        phone.tab("Dashboard")
        phone.see("$348.00")
        phone.tab("Transactions")
        phone.seePart("Review · Checking  ••1111", "Review · Second · Checking  ••2222")
    }

    @JvmStatic fun crf5p() {
        val plaid = FakePlaid()
        val bank = plaid.bank("access-one", "ins_one").apply {
            account("a", "Checking", "248.00")
            add("hold", "a", Books.day(1), "12.00", "Bakery", pending = true)
        }
        val phone = Phone.linked(plaid, bank)
        phone.tab("Transactions")
        phone.tap("Bakery").type("Category or Income", "Meals").tap("Save decision").unlock()
        bank.add("bread", "a", Books.day(1), "12.00", "Bakery", pendingId = "hold")
        phone.tap("Refresh").unlock()
        phone.tab("Transactions")
        same(1, phone.count("Bakery"), "one bakery row")
        phone.seePart("Meals · Checking")
        same("Meals", phone.ledger().edits["bread"]?.category, "the decision moved to the posted transaction")
        same(null, phone.ledger().edits["hold"], "no decision left on the pending id")
    }

    @JvmStatic fun crf6m() {
        val (phone, plaid) = Books.linked()
        val bank = plaid.bank("access-one")
        val saved = bank.cursor
        bank.pageSize = 1
        bank.add("tea", "a", Books.day(2), "3.00", "Tea house").add("cake", "a", Books.day(3), "5.00", "Cake shop")
        bank.failAt["access-one-c2"] = "TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION"
        phone.tap("Refresh").unlock()
        val cursors = plaid.calls("transactions/sync").drop(1).map { it["cursor"]?.asString }
        same(listOf(saved, "access-one-c2", saved, "access-one-c2"), cursors, "the cursors of the pages: again from the saved cursor")
        phone.tab("Transactions")
        phone.see("Tea house", "Cake shop")
        same(bank.cursor, phone.vault()!!["cursor:Personal"].asString, "the cursor after the last page")
    }

    @JvmStatic fun crf7f() {
        val (phone, plaid, second) = twoBanks()
        val cursor = phone.vault()!!.keySet().single { it.startsWith("cursor:Personal/") }
        val before = phone.vault()!![cursor].asString
        val updated = phone.dashboard()!!.updated!!.getValue(cursor.removePrefix("cursor:"))
        plaid.bank("access-one").add("tea", "a", Books.day(2), "3.00", "Tea house")
        second.account("s", "Savings", "1.00")
        plaid.fail("accounts/get access-two", "ITEM_LOGIN_REQUIRED")
        phone.tap("Refresh").unlock()
        phone.tab("Dashboard")
        val time = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(updated))
        phone.see("Refresh failed · Second · Last updated $time", "Needs attention", "Check connections")
        same(coral, phone.color("Refresh failed · Second · Last updated $time"), "the failure line color")
        phone.tab("Transactions")
        phone.see("Tea house", "Landlord")
        phone.tab("Accounts")
        phone.see("1000.00 USD")
        same(before, phone.vault()!![cursor].asString, "the failed bank's cursor")
        phone.tab("Dashboard")
        phone.tap("Check connections")
        phone.see("Connections")
        // A bank with no saved data that fails: No data yet
        val third = plaid.bank("access-three", "ins_three").apply { account("t", "Card", "5.00", "credit") }
        plaid.fail("accounts/get access-three", "ITEM_LOGIN_REQUIRED")
        plaid.fail("accounts/get access-two", "ITEM_LOGIN_REQUIRED")
        phone.addBank(plaid, third, "Third")
        phone.tab("Dashboard")
        phone.see("Refresh failed · Third · No data yet")
    }

    @JvmStatic fun crf8u() {
        val (phone, plaid) = Books.linked()
        val saved = phone.dashboard()!!
        plaid.fail("transactions/sync", "INTERNAL_SERVER_ERROR")
        phone.tap("Refresh").unlock()
        same(saved.label() + " · Refresh unavailable", phone.status(), "the status")
        val reason = "Could not finish the Plaid request. Check network access and your Plaid project."
        phone.see(reason, "$248.00", "Bakery")
        same(coral, phone.color(reason), "the reason color")
        same(saved.savedAt, phone.dashboard()!!.savedAt, "the saved dashboard is unchanged")
    }

    @JvmStatic fun crf9l() {
        val (phone, plaid) = Books.linked()
        for ((code, reason) in listOf("ITEM_LOGIN_REQUIRED" to "Tap Manage accounts and sign in again.",
            "INVALID_ACCESS_TOKEN" to "Your connection is invalid. Disconnect it in Plaid settings and reconnect.")) {
            plaid.fail("transactions/sync", code)
            phone.tap("Refresh").unlock()
            phone.see(reason)
            check(phone.status().endsWith(" · Refresh unavailable"), "the status for $code: ${phone.status()}")
        }
        plaid.down["accounts/get"] = 1
        phone.tap("Refresh").unlock()
        phone.see("Could not finish the Plaid request. Check network access and your Plaid project.")
    }

    @JvmStatic fun crfan() {
        val plaid = FakePlaid()
        val bank = Books.primary(plaid)
        plaid.fail("accounts/get", "ITEM_LOGIN_REQUIRED")
        val phone = Phone.linked(plaid, bank)
        same("Unlock your accounts", phone.title(), "the screen")
        phone.see("Tap Manage accounts and sign in again.")
        same(null, phone.dashboard(), "no saved dashboard")
    }

    @JvmStatic fun crfbd() {
        val (phone, plaid, second) = twoBanks()
        val rent = phone.dashboard()!!.rows.single { it.name == "Landlord" }.id!!
        phone.tab("Transactions")
        phone.tap("Landlord").type("Category or Income", "Housing").tap("Save decision").unlock()
        val before = phone.vault()!!
        second.add("gym", "s", Books.day(4), "40.00", "Gym")
        plaid.lost["transactions/sync access-two"] = 1
        phone.tap("Refresh").unlock()
        phone.close()
        Journey.inNewProcess(RefreshAccounts::class.java, "crfbdRestart", rent)
        val after = plaid.calls("transactions/sync").last()
        same(before.keySet().filter { it.startsWith("cursor:Personal/") }.map { before[it].asString }.single(), after["cursor"].asString,
            "the next refresh syncs the second bank from its saved cursor")
    }

    @JvmStatic fun crfbdRestart(rent: String) {
        val phone = Phone().open()
        phone.tap("Unlock saved accounts").unlock()
        phone.tab("Transactions")
        phone.see("Landlord", "Bakery")
        phone.seePart("Housing · Second · Savings")
        phone.notSee("Gym")
        same("Housing", phone.ledger().edits[rent]?.category, "the saved decision after the restart")
        same(2, phone.vault()!!.keySet().count { it.startsWith("cursor:") }, "both cursors")
        phone.tap("Refresh").unlock()
        phone.tab("Transactions")
        phone.see("Gym")
    }

    @JvmStatic fun crfcc() {
        val (phone, plaid) = Books.linked()
        val bank = plaid.bank("access-one")
        val saved = bank.cursor
        bank.page(saved, FakePlaid.json("""{"added":[],"modified":[],"removed":[],"has_more":true,"next_cursor":"loop"}"""))
        bank.page("loop", FakePlaid.json("""{"added":[],"modified":[],"removed":[],"has_more":true,"next_cursor":"loop"}"""))
        val before = phone.vault().toString()
        phone.tap("Refresh").unlock()
        check(phone.status().endsWith(" · Refresh unavailable"), "the refresh stops: ${phone.status()}")
        same(before, phone.vault().toString(), "the vault state")
    }

    @JvmStatic fun crfdn() {
        val (phone, _) = Books.linked()
        val saved = phone.dashboard()!!
        same(saved.label(), phone.status(), "the status")
        val month = java.time.Instant.ofEpochMilli(saved.savedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString().take(7)
        same(setOf(month), saved.balances!!.keys, "the net worth snapshots")
        same(mapOf("USD" to "248.00"), saved.balances!![month], "this month's snapshot")
    }
}
