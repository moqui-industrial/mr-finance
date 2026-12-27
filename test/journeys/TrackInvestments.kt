package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/** Story TrackInvestments: manual holdings and the holdings sync (Task.HOLDINGS, Plaid.holdings) of a saved book. */
object TrackInvestments {
    @JvmField val STEPS = arrayOf(
        Step("civ3a Add holding Index 2 × 100 with cost 150; abc as units gives Check the name, amounts and date.; Remove holding", "civ3a"),
        Step("civ4s Sync holdings: Sync investments, Sync now and unlock: Saved … · Holdings updated and a linked holding with no edit", "civ4s"),
        Step("civ5f A failed holdings sync: the reason, Saved … · Refresh unavailable and the last holdings", "civ5f"),
    )

    private fun investments(phone: Phone) = phone.tab("Dashboard").tap("Investments")

    @JvmStatic fun civ3a() {
        val (phone, _) = Books.linked()
        investments(phone).tap("Add holding")
        phone.type("Symbol or name", "Index").type("Units", "abc").type("Price per unit", "100").tap("Save holding")
        same(listOf("Check the name, amounts and date."), phone.device.toasts, "the message for abc")
        phone.type("Units", "2").type("Total cost (optional)", "150").tap("Save holding").unlock()
        investments(phone)
        phone.see("Tracked holdings · USD", "$200.00", "Unrealized gain", "$50.00", "Index", "100.0% of portfolio", "Manual", "Gain / loss")
        phone.tap("Index").tap("Remove holding").unlock()
        same(true, phone.ledger().holdings.isEmpty(), "no holding")
    }

    private fun linkedHolding(): Pair<Phone, FakePlaid> {
        val (phone, plaid) = Books.linked()
        plaid.bank("access-one").holding("a", "sec1", "IDX", "3", "300")
        investments(phone).tap("Sync holdings with Plaid")
        same("Sync investments", phone.title(), "the title")
        phone.see("Requires Investments access for this connection. Your Plaid project may incur charges. Sync replaces linked holdings and keeps manual entries.")
        phone.tap("Sync now").unlock()
        return phone to plaid
    }

    @JvmStatic fun civ4s() {
        val (phone, _) = linkedHolding()
        same(phone.dashboard()!!.label() + " · Holdings updated", phone.status(), "the status")
        investments(phone)
        phone.see("IDX", "$300.00", "Checking  ••1111")
        val t = phone.texts()
        check(t[t.indexOf("IDX") + 2] != "  ›", "a linked holding has no edit: $t")
    }

    @JvmStatic fun civ5f() {
        val (phone, plaid) = linkedHolding()
        plaid.fail("investments/holdings/get", "PRODUCTS_NOT_SUPPORTED")
        investments(phone).tap("Sync holdings with Plaid").tap("Sync now").unlock()
        same(phone.dashboard()!!.label() + " · Refresh unavailable", phone.status(), "the status")
        phone.see("Check production access to Transactions in your Plaid dashboard.")
        same(listOf("IDX"), phone.ledger().holdings.values.map { it.name }, "the last holdings")
    }
}
