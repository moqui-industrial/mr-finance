package journeys

import android.widget.LinearLayout
import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same
import java.time.format.DateTimeFormatter

/** Story ViewDashboard: the dashboard of a saved book (FinanceActivity.dashboard and nav) on the fake phone. */
object ViewDashboard {
    @JvmField val STEPS = arrayOf(
        Step("cvd1h The dashboard: Dashboard, the book name, Saved locally after a save, and the five tabs", "cvd1h"),
        Step("cvd2w Regression (logic level): every tab keeps five equal-width dock cells that share the screen width", "cvd2w"),
        Step("cvd3m Previous month, Next month and the month name move the month", "cvd3m"),
        Step("cvd5n Net worth, Linked · USD, $248.00 and the change over five months; no history: the two-balance text", "cvd5n"),
        Step("cvd6a Needs attention: Check connections, Possible matches, Over budget and a payment, each opening its tab", "cvd6a"),
        Step("cvd8t Transactions with 1 to review and the bakery charge; an empty month: No transactions for …", "cvd8t"),
        Step("cvdar Possible recurring charges: Transit opens All months with three transit rows", "cvdar"),
    )

    private val monthName = DateTimeFormatter.ofPattern("MMMM yyyy")

    @JvmStatic fun cvd1h() {
        val (phone, _) = Books.linked()
        phone.tab("Transactions").tap("Bakery").type("Category or Income", "Meals").tap("Save decision").unlock()
        phone.see("Dashboard", "Personal")
        check(phone.status().endsWith(" · Saved locally"), "Saved locally: ${phone.status()}")
        same(listOf("Dashboard", "Accounts", "Transactions", "Cash flow", "Budget"), Dock.tabs(phone), "the five tabs")
    }

    @JvmStatic fun cvd2w() {
        val (phone, plaid) = Books.linked()
        val card = plaid.bank("access-two", "ins_two").apply {
            account("c", "Card", "12.00", "credit")
            add("bread2", "c", Books.day(1), "-12.00", "Payment")
        }
        phone.addBank(plaid, card)
        fun checkDock(where: String) {
            val cells = Dock.cells(phone)
            same(5, cells.size, "dock cells on $where")
            for (c in cells) {
                val p = c.layoutParams as LinearLayout.LayoutParams
                check(p.width == 0 && p.weight > 0f, "$where: each cell takes a share of the width, not a fixed width")
            }
        }
        for (tab in listOf("Dashboard", "Transactions", "Cash flow", "Budget")) { phone.tab(tab); checkDock(tab) }
        for (page in listOf("Goals", "Investments", "Reports", "Recurring", "Possible matches")) {
            phone.tab("Dashboard").tap(page)
            checkDock(page)
        }
        same("Review", phone.texts()[1], "the Review page title")
    }

    @JvmStatic fun cvd3m() {
        val (phone, _) = Books.linked()
        val now = Books.month
        phone.see(now.format(monthName))
        phone.tap("Previous month")
        phone.see(now.minusMonths(1).format(monthName))
        phone.tap("Next month").tap("Next month")
        phone.see(now.plusMonths(1).format(monthName))
        phone.tap(now.plusMonths(1).format(monthName))
        phone.see(now.format(monthName))
    }

    @JvmStatic fun cvd5n() {
        val (phone, _) = Books.linked()
        val m = Books.month
        val history = listOf("248", "208", "218", "174", "152")
        phone.editVault { state ->
            val balances = com.google.gson.JsonObject()
            for (i in 4 downTo 0) balances.add(m.minusMonths(i.toLong()).toString(), com.google.gson.JsonObject().apply { addProperty("USD", history[i]) })
            state.getAsJsonObject("dashboard:Personal").add("balances", balances)
        }
        phone.tap("Lock").tap("Unlock saved accounts").unlock()
        phone.see("Net worth", "Linked · USD", "$248.00", "$96.00   ·   ${m.minusMonths(4)} – $m")
        phone.editVault { it.getAsJsonObject("dashboard:Personal").remove("balances") }
        phone.tap("Lock").tap("Unlock saved accounts").unlock()
        phone.see("Monthly history starts with two saved balances.")
    }

    @JvmStatic fun cvd6a() {
        val (phone, plaid) = Books.linked()
        plaid.bank("access-one").add("bread2", "a", Books.day(1), "12.00", "Bakery")
        val second = plaid.bank("access-two", "ins_two").apply { account("s", "Savings", "10.00") }
        phone.addBank(plaid, second)
        plaid.fail("accounts/get access-two", "ITEM_LOGIN_REQUIRED")
        phone.tab("Budget").tap("Create budget")
        phone.type("Income", "100").type("Category", "Food").type("Amount", "5").tap("Review budget").tap("Save budget").unlock()
        phone.tab("Dashboard").tap("Recurring").tap("Add recurring payment")
        phone.type("Merchant", "Rent").type("Payment", "100").type("First due date (YYYY-MM-DD)", Books.month.atEndOfMonth().toString()).tap("Save payment").unlock()
        phone.tap("Refresh").unlock()
        phone.tab("Dashboard")
        phone.see("Needs attention", "Check connections", "Possible matches", "Over budget", "$19.00", "Rent · ${Books.month.atEndOfMonth()}")
        phone.tap("Check connections"); phone.see("Connections")
        phone.tab("Dashboard").tap("Possible matches"); phone.see("Possible duplicate")
        phone.tab("Dashboard").tap("Over budget"); phone.see("Category budgets")
        phone.tab("Dashboard").tap("Rent · ${Books.month.atEndOfMonth()}"); phone.see("Scheduled payments")
    }

    @JvmStatic fun cvd8t() {
        val (phone, _) = Books.linked()
        phone.see("Transactions", "1 to review", "Bakery")
        repeat(5) { phone.tap("Previous month") }
        phone.see("No transactions for " + Books.month.minusMonths(5).format(monthName))
    }

    @JvmStatic fun cvdar() {
        val (phone, _) = Books.linked()
        phone.see("Possible recurring charges")
        phone.tap("Transit", phone.texts().filter { it == "Transit" }.size - 1)
        phone.see("All months")
        same(3, phone.count("Transit"), "three transit rows")
    }
}
