package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/** Story ReviewMatches: possible duplicates and transfers (Ledger.matches and the Review page) of a book with two banks. */
object ReviewMatches {
    @JvmField val STEPS = arrayOf(
        Step("crm2d Possible duplicate: Exclude second and unlock marks the second row Excluded", "crm2d"),
        Step("crm4k Keep both, then a restart: the pair does not come back", "crm4k"),
        Step("crm5n Regression: Review saves nothing by itself; four days apart, pending or EUR is no pair; No more possible matches", "crm5n"),
    )

    private fun duplicate(): Pair<Phone, FakePlaid> {
        val (phone, plaid) = Books.linked()
        plaid.bank("access-one").add("bread2", "a", Books.day(1), "12.00", "Bakery")
        phone.tap("Refresh").unlock()
        return phone to plaid
    }

    @JvmStatic fun crm2d() {
        val (phone, _) = duplicate()
        phone.tap("Possible matches")
        phone.see("All months", "Possible duplicate", "Exclude first", "Exclude second", "Keep both")
        phone.tap("Exclude second").unlock()
        same(setOf("bread2"), phone.ledger().edits.filterValues { it.excluded }.keys, "the second row (the later one) is excluded")
        phone.tab("Transactions")
        same(1, phone.texts().count { it == "Excluded · Checking  ••1111" }, "the second row is Excluded")
    }

    @JvmStatic fun crm4k() {
        val (phone, _) = duplicate()
        phone.tap("Possible matches").tap("Keep both").unlock()
        same(1, phone.ledger().dismissed.size, "the dismissed pair")
        phone.close()
        Journey.inNewProcess(ReviewMatches::class.java, "crm4kRestart", "")
    }

    @JvmStatic fun crm4kRestart(unused: String) {
        val phone = Phone().open()
        phone.tap("Unlock saved accounts").unlock()
        phone.notSee("Possible matches")
    }

    @JvmStatic fun crm5n() {
        val (phone, plaid) = duplicate()
        phone.tap("Possible matches")
        phone.see("Possible duplicate")
        same(true, phone.ledger().edits.isEmpty() && phone.ledger().dismissed.isEmpty(), "nothing saved by opening Review")
        phone.tab("Cash flow")
        val t = phone.texts()
        same("$24.00", t[t.indexOf("Expenses") + 1], "both rows count in the totals")
        val bank = plaid.bank("access-one")
        val changes = listOf<Pair<(FakePlaid.Bank) -> Any, String>>(
            { b: FakePlaid.Bank -> b.modify("bread2", "a", Books.day(5), "12.00", "Bakery") } to "four days later",
            { b: FakePlaid.Bank -> b.modify("bread2", "a", Books.day(1), "12.00", "Bakery", pending = true) } to "pending",
            { b: FakePlaid.Bank -> b.modify("bread2", "a", Books.day(1), "12.00", "Bakery", currency = "EUR") } to "EUR")
        for ((change, what) in changes) {
            change(bank)
            phone.tap("Refresh").unlock()
            phone.tab("Dashboard")
            check(!phone.has("Possible matches"), "no pair when the other side is $what: ${phone.screen()}")
        }
        bank.modify("bread2", "a", Books.day(1), "12.00", "Bakery")
        phone.tap("Refresh").unlock()
        phone.tab("Dashboard").tap("Possible matches").tap("Keep both").unlock()
        phone.see("No more possible matches")
    }
}
