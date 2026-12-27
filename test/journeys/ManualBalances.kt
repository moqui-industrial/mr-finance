package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/** Story ManualBalances: the Accounts tab with linked and manual balances (FinanceActivity.dashboard, manualAssets). */
object ManualBalances {
    @JvmField val STEPS = arrayOf(
        Step("cma1a Accounts: Current balances, Net worth, Investments and Checking under Depository; it opens its transactions", "cma1a"),
        Step("cma2d Add Home 200 and a Loan 75 as a debt; an empty name gives Check the name, amounts and date.", "cma2d"),
        Step("cma3l Manual balances with both values and Combined · USD; Remove from all months", "cma3l"),
    )

    @JvmStatic fun cma1a() {
        val (phone, _) = Books.linked()
        phone.tab("Accounts")
        phone.see("Current balances", "Net worth", "Investments", "Depository", "Checking  ••1111", "248.00 USD")
        val t = phone.texts()
        check(t.indexOf("Depository") < t.indexOf("Checking  ••1111"), "Checking under Depository")
        phone.tap("Checking  ••1111")
        phone.see("Bakery")
        same("Transactions", phone.texts()[1], "its transactions")
    }

    private fun asset(phone: Phone, name: String, value: String, debt: Boolean = false) {
        phone.tab("Accounts").tap("Add asset or debt").type("Name", name).type("Current value", value)
        if (debt) phone.check("Debt or liability")
        phone.tap("Save balance")
    }

    @JvmStatic fun cma2d() {
        val (phone, _) = Books.linked()
        asset(phone, "", "10")
        same(listOf("Check the name, amounts and date."), phone.device.toasts, "the message for an empty name")
        phone.tap("Cancel")
        asset(phone, "Home", "200"); phone.unlock()
        asset(phone, "Loan", "75", debt = true); phone.unlock()
        val assets = phone.ledger().assets.values.associate { it.name to it.debt }
        same(mapOf("Home" to false, "Loan" to true), assets, "the saved assets")
    }

    @JvmStatic fun cma3l() {
        val (phone, _) = Books.linked()
        asset(phone, "Home", "200"); phone.unlock()
        asset(phone, "Loan", "75", debt = true); phone.unlock()
        phone.tab("Accounts")
        phone.see("Manual balances", "Home", "$200.00", "Loan", "-$75.00", "Combined · USD", "$373.00")
        phone.tap("Loan").tap("Remove from all months").unlock()
        phone.tab("Accounts")
        phone.notSee("Loan")
        phone.see("$448.00")
    }
}
