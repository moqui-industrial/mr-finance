package journeys

import java.time.YearMonth

/**
 * Test banks of the journeys. [month] is the month of the phone's fixed calendar (fake.Clock, 2026-12-15 unless a step
 * sets another date first), so the rows are dated in this month and the months before it.
 */
object Books {
    val month: YearMonth = fake.Clock.yearMonth()
    fun day(d: Int, back: Long = 0) = month.minusMonths(back).atDay(d).toString()

    /** The primary bank: Checking with 248.00, a bakery charge this month and a transit charge in each of three months. */
    fun primary(plaid: FakePlaid): FakePlaid.Bank = plaid.bank("access-one", "ins_one").apply {
        account("a", "Checking", "248.00", mask = "1111")
        add("bread", "a", day(1), "12.00", "Bakery")
        for (m in 1L..3L) add("pass$m", "a", day(8, m), "30.00", "Transit", category = "TRANSPORTATION")
    }

    /** A linked Personal book on the dashboard after its first refresh. */
    fun linked(plaid: FakePlaid = FakePlaid()): Pair<Phone, FakePlaid> {
        val phone = Phone.linked(plaid, primary(plaid))
        return phone to plaid
    }
}

/** A second bank of the Personal book, added through Accounts, Add another bank, its nickname and Plaid Link. */
fun Phone.addBank(plaid: FakePlaid, bank: FakePlaid.Bank, nickname: String = "Second"): Phone {
    tab("Accounts")
    tap("Add another bank")
    type("Bank nickname", nickname)
    tap("Continue to Plaid")
    unlock()
    finishLink(plaid.linkable(bank), bank.institution)
    unlock()
    return this
}
