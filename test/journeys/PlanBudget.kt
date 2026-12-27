package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same
import java.time.format.DateTimeFormatter

/** Story PlanBudget: the Budget tab, its editor and review (FinanceActivity.dashboard, Ledger.carry) of a saved book. */
object PlanBudget {
    @JvmField val STEPS = arrayOf(
        Step("cpb1n A month with no budget: Plan your income, goals and spending for …. and Create budget", "cpb1n"),
        Step("cpb2c Create budget: Budget · …, income and goal fields, a row for each spent category; Add category and ×", "cpb2c"),
        Step("cpb3r Income 1000, Food 200 and rollover: Review · …, Category rollover enabled, Left to budget; Save budget", "cpb3r"),
        Step("cpb4b Food twice, then a negative limit: Check amounts and duplicate categories.", "cpb4b"),
        Step("cpb5v Left to budget, Carried forward, Spent … with … left and Category budgets; Food opens its transactions", "cpb5v"),
        Step("cpb7p Copy prior month opens the editor with last month's values", "cpb7p"),
        Step("cpb8g Goals with Suggested …; spending over the budget shows Over budget in Needs attention", "cpb8g"),
    )

    private val monthName = DateTimeFormatter.ofPattern("MMMM yyyy")
    private val period get() = Books.month.format(monthName)

    /** Bakery as Food this month. */
    private fun food(): Pair<Phone, FakePlaid> {
        val (phone, plaid) = Books.linked()
        phone.tab("Transactions").tap("Bakery").type("Category or Income", "Food").tap("Save decision").unlock()
        return phone to plaid
    }

    private fun save(phone: Phone, income: String, limit: String, rollover: Boolean = false) {
        phone.type("Income", income).type("Category", "Food").type("Amount", limit)
        if (rollover) phone.check("Carry remaining category balances and overspending from the previous month")
        phone.tap("Review budget").tap("Save budget").unlock()
    }

    @JvmStatic fun cpb1n() {
        val (phone, _) = Books.linked()
        phone.tab("Budget")
        phone.see("Plan your income, goals and spending for $period.", "Create budget")
    }

    @JvmStatic fun cpb2c() {
        val (phone, _) = food()
        phone.tab("Budget").tap("Create budget")
        same("Budget · $period", phone.title(), "the editor title")
        phone.see("Expected income · USD", "Goal contributions", "Category", "Limit")
        same(listOf("Food"), phone.views().filterIsInstance<android.widget.EditText>().filter { it.hint == "Category" }.map { it.text.toString() },
            "a row for each category the month spent on")
        phone.tap("Add category")
        same(2, phone.views().count { it is android.widget.EditText && it.hint == "Category" }, "rows after Add category")
        phone.tap("×", 1)
        same(1, phone.views().count { it is android.widget.EditText && it.hint == "Category" }, "rows after ×")
    }

    @JvmStatic fun cpb3r() {
        val (phone, _) = food()
        phone.tab("Budget").tap("Create budget")
        phone.type("Income", "1000").type("Amount", "200").check("Carry remaining category balances and overspending from the previous month")
        phone.tap("Review budget")
        same("Review · $period", phone.title(), "the review title")
        phone.see("Category rollover enabled", "Left to budget", "$800.00", "Food", "$200.00")
        phone.tap("Save budget")
        check(phone.prompted(), "Save budget asks for the screen lock")
        phone.unlock()
        same(true, phone.ledger().plans["${Books.month} USD"]?.rollover, "the saved rollover")
    }

    @JvmStatic fun cpb4b() {
        val (phone, _) = food()
        phone.tab("Budget").tap("Create budget").tap("Add category")
        val names = phone.views().filterIsInstance<android.widget.EditText>().filter { it.hint == "Category" }
        val amounts = phone.views().filterIsInstance<android.widget.EditText>().filter { it.hint == "Amount" }
        names[1].setText("food"); amounts[0].setText("10"); amounts[1].setText("20")
        phone.tap("Review budget")
        phone.type("Category", "Food")
        names[1].setText("Rent"); amounts[1].setText("-5")
        phone.tap("Review budget")
        same(listOf("Check amounts and duplicate categories.", "Check amounts and duplicate categories."), phone.device.toasts, "the messages")
        same("Budget · $period", phone.title(), "the editor stays open")
    }

    @JvmStatic fun cpb5v() {
        val (phone, _) = food()
        phone.tab("Budget").tap("Previous month").tap("Create budget")
        save(phone, "1000", "50", rollover = true)
        phone.tab("Budget").tap(Books.month.minusMonths(1).format(monthName)).tap("Create budget")
        save(phone, "1000", "200", rollover = true)
        phone.tab("Budget")
        phone.see("Left to budget", "$800.00", "Carried forward", "$50.00", "Spent $12.00", "$238.00 left", "Category budgets", "$12.00 spent of $250.00")
        phone.tap("Food")
        phone.see("Bakery")
        same(listOf("Dashboard", "Accounts", "Transactions", "Cash flow", "Budget"), Dock.tabs(phone), "the dock")
        same("Transactions", phone.texts()[1], "the Transactions page")
    }

    @JvmStatic fun cpb7p() {
        val (phone, _) = food()
        phone.tab("Budget").tap("Previous month").tap("Create budget")
        save(phone, "900", "75")
        phone.tab("Budget").tap(Books.month.minusMonths(1).format(monthName))
        phone.tap("Copy prior month")
        same("Budget · $period", phone.title(), "the editor of this month")
        same("900", phone.field("Income").text.toString(), "last month's income")
        same("75", phone.field("Amount").text.toString(), "last month's Food limit")
    }

    @JvmStatic fun cpb8g() {
        val (phone, _) = food()
        phone.tab("Dashboard").tap("Goals").tap("Add goal")
        phone.type("Goal name", "Vacation").type("Target", "1200").type("Target month (YYYY-MM)", Books.month.plusMonths(11).toString()).tap("Save goal").unlock()
        phone.tab("Budget")
        phone.see("Goals", "Suggested $100.00")
        phone.tap("Suggested $100.00")
        phone.see("Vacation")
        phone.tab("Budget").tap("Create budget")
        save(phone, "1000", "5")
        phone.tab("Dashboard")
        phone.see("Needs attention", "Over budget", "$7.00")
    }
}
