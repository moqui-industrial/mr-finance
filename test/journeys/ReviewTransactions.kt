package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/**
 * Story ReviewTransactions: the Transactions tab and the decision editor (FinanceActivity.dashboard, Ledger.choice,
 * Plaid.sync categories) of a saved book on the fake phone.
 */
object ReviewTransactions {
    @JvmField val STEPS = arrayOf(
        Step("ctr1l Transactions by day with day totals and the tags Auto · …, Pending, Excluded and Review", "ctr1l"),
        Step("ctr2s Search bak, a note and an account name; zzz gives No matching transactions", "ctr2s"),
        Step("ctr3r Needs review shows only posted rows with no category; Show all shows every row", "ctr3r"),
        Step("ctr4a Regression: a LOW confidence charge shows Review and counts to review; HIGH shows Auto · Food and drink", "ctr4a"),
        Step("ctr5e Save Meals with a note and 4 for Gifts on the bakery row: Meals on the row", "ctr5e"),
        Step("ctr6c An empty category, a split equal to the charge and Income with a split: Check category and split amount.", "ctr6c"),
        Step("ctr7n A row with no id from an older version: Refresh once to enable edits.", "ctr7n"),
        Step("ctr8u Apply category to unedited matches: Food on the merchant's other rows and on a new row after a refresh", "ctr8u"),
        Step("ctr9p Regression: a saved decision beats a merchant rule beats the automatic category, after a restart, per book", "ctr9p"),
        Step("ctras A split, a refund and an excluded transfer: Meals 60, Gifts 40 and spending 100", "ctras"),
    )

    private fun tags(plaid: FakePlaid) = plaid.bank("access-one", "ins_one").apply {
        account("a", "Checking", "248.00")
        add("bread", "a", Books.day(1), "12.00", "Bakery")
        add("grocer", "a", Books.day(1), "30.00", "Grocer", category = "FOOD_AND_DRINK")
        add("coffee", "a", Books.day(2), "4.00", "Coffee", pending = true)
        add("move", "a", Books.day(2), "500.00", "Move to savings")
    }

    @JvmStatic fun ctr1l() {
        val plaid = FakePlaid()
        val phone = Phone.linked(plaid, tags(plaid))
        phone.tab("Transactions").tap("Move to savings").check("Transfer or excluded").tap("Save decision").unlock()
        phone.tab("Transactions")
        val day1 = Books.month.atDay(1).format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy"))
        val day2 = Books.month.atDay(2).format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy"))
        phone.see(day1, "-$42.00", day2, "$0.00")
        phone.see("Review · Checking", "Auto · Food and drink · Checking", "Pending · Checking", "Excluded · Checking")
        val t = phone.texts()
        check(t.indexOf(day2) < t.indexOf("Coffee") && t.indexOf("Coffee") < t.indexOf(day1) && t.indexOf(day1) < t.indexOf("Bakery"),
            "newest day first, each row under its day: $t")
    }

    @JvmStatic fun ctr2s() {
        val plaid = FakePlaid()
        val phone = Phone.linked(plaid, tags(plaid))
        phone.tab("Transactions").tap("Grocer").type("Note", "birthday cake").type("Category or Income", "Food").tap("Save decision").unlock()
        fun search(q: String) { phone.tab("Transactions").type("Search merchants, accounts or categories", q).tap("Search") }
        search("bak"); phone.see("Bakery"); phone.notSee("Grocer", "Coffee")
        search("birthday"); phone.see("Grocer"); phone.notSee("Bakery")
        search("checking"); phone.see("Bakery", "Grocer", "Coffee")
        search("zzz"); phone.see("No matching transactions")
    }

    @JvmStatic fun ctr3r() {
        val plaid = FakePlaid()
        val phone = Phone.linked(plaid, tags(plaid))
        phone.tab("Transactions").tap("Needs review")
        phone.see("Bakery", "Move to savings", "Show all")
        phone.notSee("Grocer", "Coffee")
        phone.tap("Show all")
        phone.see("Bakery", "Grocer", "Coffee", "Needs review")
    }

    @JvmStatic fun ctr4a() {
        val plaid = FakePlaid()
        val bank = plaid.bank("access-one", "ins_one").apply {
            account("a", "Checking", "248.00")
            add("low", "a", Books.day(1), "9.00", "Diner", category = "FOOD_AND_DRINK", confidence = "LOW")
            add("high", "a", Books.day(1), "7.00", "Pizzeria", category = "FOOD_AND_DRINK", confidence = "HIGH")
        }
        val phone = Phone.linked(plaid, bank)
        phone.see("1 to review")
        phone.tab("Transactions")
        val t = phone.texts()
        same("Review · Checking", t[t.indexOf("Diner") + 1], "the LOW confidence charge")
        same("Auto · Food and drink · Checking", t[t.indexOf("Pizzeria") + 1], "the HIGH confidence charge")
    }

    @JvmStatic fun ctr5e() {
        val (phone, _) = Books.linked()
        phone.tab("Transactions").tap("Bakery")
        phone.type("Category or Income", "Meals").type("Note", "team breakfast").type("Second category (optional)", "Gifts").type("Amount for second category", "4")
        phone.tap("Save decision").unlock()
        val d = phone.ledger().edits.getValue("bread")
        same(listOf("Meals", "team breakfast", "Gifts", "4"), listOf(d.category, d.note, d.split, d.portion.toPlainString()), "the saved decision")
        phone.tab("Transactions")
        phone.seePart("Meals · Checking")
    }

    @JvmStatic fun ctr6c() {
        val (phone, _) = Books.linked()
        phone.tab("Transactions").tap("Bakery")
        phone.tap("Save decision")
        phone.see("Check category and split amount.")
        phone.type("Category or Income", "Meals").type("Second category (optional)", "Gifts").type("Amount for second category", "12").tap("Save decision")
        same(2, phone.count("Check category and split amount."), "the message for a split equal to the charge")
        phone.type("Category or Income", "Income").type("Amount for second category", "4").tap("Save decision")
        same(3, phone.count("Check category and split amount."), "the message for Income with a split")
        check(!phone.prompted(), "no save")
        phone.tap("Back")
        phone.seePart("Review · Checking")
        same(true, phone.ledger().edits.isEmpty(), "no saved decision")
    }

    @JvmStatic fun ctr7n() {
        val (phone, _) = Books.linked()
        phone.editVault { state ->
            for (r in state.getAsJsonObject("dashboard:Personal").getAsJsonArray("rows")) r.asJsonObject.remove("id")
        }
        phone.tap("Lock").tap("Unlock saved accounts").unlock()
        phone.tab("Transactions").tap("Bakery")
        phone.see("Refresh once to enable edits.")
        check(!phone.has("Save decision"), "no editor")
    }

    @JvmStatic fun ctr8u() {
        val (phone, plaid) = Books.linked()
        plaid.bank("access-one").add("bread2", "a", Books.day(3), "6.00", "Bakery")
        phone.tap("Refresh").unlock()
        phone.tab("Transactions").tap("Bakery")
        phone.type("Category or Income", "Food").tap("Apply category to 2 unedited matches and future matches").unlock()
        same("Food", phone.ledger().rules["bakery"], "the merchant rule")
        plaid.bank("access-one").add("bread3", "a", Books.day(4), "5.00", "Bakery")
        phone.tap("Refresh").unlock()
        phone.tab("Transactions")
        same(3, phone.texts().count { it == "Food · Checking  ••1111" }, "Food on each bakery row, new and old")
    }

    @JvmStatic fun ctr9p() {
        val plaid = FakePlaid()
        val bank = plaid.bank("access-one", "ins_one").apply {
            account("a", "Checking", "248.00")
            add("c1", "a", Books.day(1), "8.00", "Cafe", category = "TRAVEL")
            add("c2", "a", Books.day(2), "9.00", "Cafe", category = "TRAVEL")
        }
        val phone = Phone.linked(plaid, bank)
        phone.tab("Transactions")
        phone.tap("Cafe", 1).type("Category or Income", "Gifts").tap("Save decision").unlock()
        phone.tab("Transactions").tap("Cafe", 0).type("Category or Income", "Food").tap("Apply category to 1 unedited matches and future matches").unlock()
        val biz = plaid.bank("access-biz", "ins_biz").apply {
            account("b", "Operating", "500.00")
            add("c3", "b", Books.day(1), "10.00", "Cafe", category = "TRAVEL")
        }
        phone.tap("Lock").tap("Switch to Company").tap("Unlock saved accounts").unlock().tap("Add account with Plaid").unlock()
        phone.finishLink(plaid.linkable(biz), biz.institution).unlock()
        phone.close()
        Journey.inNewProcess(ReviewTransactions::class.java, "ctr9pRestart", "")
    }

    @JvmStatic fun ctr9pRestart(unused: String) {
        val phone = Phone().open()
        phone.tap("Unlock saved accounts").unlock().tab("Transactions")
        val personal = phone.texts()
        same("Food · Checking", personal[personal.indexOf("Cafe") + 1], "the other row of the merchant (day 2)")
        same("Gifts · Checking", personal[personal.lastIndexOf("Cafe") + 1], "the row with the saved decision (day 1)")
        phone.tap("Lock").tap("Switch to Company").tap("Unlock saved accounts").unlock().tab("Transactions")
        phone.see("Auto · Travel · Operating")
    }

    @JvmStatic fun ctras() {
        val plaid = FakePlaid()
        val bank = plaid.bank("access-one", "ins_one").apply {
            account("a", "Checking", "248.00")
            add("store", "a", Books.day(1), "120.00", "Store")
            add("refund", "a", Books.day(2), "-20.00", "Store refund")
            add("move", "a", Books.day(3), "500.00", "Move to savings")
        }
        val phone = Phone.linked(plaid, bank)
        phone.tab("Transactions").tap("Store").type("Category or Income", "Meals").type("Second category (optional)", "Gifts")
            .type("Amount for second category", "40").tap("Save decision").unlock()
        phone.tab("Transactions").tap("Store refund").type("Category or Income", "Meals").tap("Save decision").unlock()
        phone.tab("Transactions").tap("Move to savings").check("Transfer or excluded").tap("Save decision").unlock()
        phone.tab("Cash flow")
        val t = phone.texts()
        same("$60.00", t[t.indexOf("Meals") + 1], "Meals")
        same("$40.00", t[t.indexOf("Gifts") + 1], "Gifts")
        same("$100.00", t[t.indexOf("Expenses") + 1], "spending")
    }
}
