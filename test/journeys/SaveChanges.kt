package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/**
 * Story SaveChanges: the local save of a change (FinanceActivity.commit and Task.SAVE), its undo and its failures,
 * and the survival of six kinds of change through a lost refresh response and a restart.
 */
object SaveChanges {
    @JvmField val STEPS = arrayOf(
        Step("csc1s Save a category, unlock: Saved … · Saved locally and the category", "csc1s"),
        Step("csc2b A save during a refresh: Refresh is still running. Try again shortly. and no change", "csc2b"),
        Step("csc3f A failed vault write: Could not confirm your local change. Unlock and verify it.; a canceled unlock saves nothing", "csc3f"),
        Step("csc4u Undo last change and unlock: the earlier category", "csc4u"),
        Step("csc5r Regression: a decision, goal, budget, holding, manual asset and payment survive a lost refresh and a restart", "csc5r"),
    )

    private fun categorize(phone: Phone, name: String, category: String) {
        phone.tab("Transactions")
        phone.tap(name).type("Category or Income", category).tap("Save decision")
    }

    @JvmStatic fun csc1s() {
        val (phone, _) = Books.linked()
        categorize(phone, "Bakery", "Meals")
        check(phone.prompted(), "the save asks for the screen lock")
        phone.unlock()
        same(phone.dashboard()!!.label() + " · Saved locally", phone.status(), "the status")
        phone.tab("Transactions")
        phone.seePart("Meals · Checking")
    }

    @JvmStatic fun csc2b() {
        val (phone, plaid) = Books.linked()
        plaid.hold("accounts/get")
        phone.tap("Refresh").unlock()
        phone.reach(plaid, "accounts/get")
        phone.runUntil { phone.hasPart("Refreshing…") }
        categorize(phone, "Bakery", "Meals")
        phone.see("Refresh is still running. Try again shortly.")
        check(!phone.prompted(), "no save prompt")
        plaid.release("accounts/get")
        phone.settle()
        same(null, phone.ledger().edits["bread"], "no saved decision")
    }

    @JvmStatic fun csc3f() {
        val (phone, _) = Books.linked()
        phone.device.failWrites = true
        categorize(phone, "Bakery", "Meals")
        phone.unlock()
        phone.see("Could not confirm your local change. Unlock and verify it.")
        phone.device.failWrites = false
        same(null, phone.ledger().edits["bread"], "no saved decision after the failed write")
        phone.tap("Unlock saved accounts").unlock()
        categorize(phone, "Bakery", "Meals")
        phone.cancelUnlock()
        same(null, phone.ledger().edits["bread"], "no saved decision after a canceled unlock")
        phone.tap("Unlock saved accounts").unlock()
        phone.tab("Transactions")
        phone.seePart("Review · Checking")
    }

    @JvmStatic fun csc4u() {
        val (phone, _) = Books.linked()
        categorize(phone, "Bakery", "Meals")
        phone.unlock()
        categorize(phone, "Bakery", "Gifts")
        phone.unlock()
        phone.tap("Undo last change").unlock()
        same("Meals", phone.ledger().edits["bread"]?.category, "the earlier category in the vault")
        phone.tab("Transactions")
        phone.seePart("Meals · Checking")
    }

    @JvmStatic fun csc5r() {
        val (phone, plaid) = Books.linked()
        categorize(phone, "Bakery", "Meals"); phone.unlock()
        phone.tab("Dashboard").tap("Goals").tap("Add goal")
        phone.type("Goal name", "Vacation").type("Target", "500").tap("Save goal").unlock()
        phone.tab("Budget").tap("Create budget")
        phone.type("Income", "1000").type("Category", "Food").type("Amount", "200").tap("Review budget").tap("Save budget").unlock()
        phone.tab("Dashboard").tap("Investments").tap("Add holding")
        phone.type("Symbol or name", "Index").type("Units", "2").type("Price per unit", "100").tap("Save holding").unlock()
        phone.tab("Accounts").tap("Add asset or debt")
        phone.type("Name", "Home").type("Current value", "200").tap("Save balance").unlock()
        phone.tab("Dashboard").tap("Recurring").tap("Add recurring payment")
        phone.type("Merchant", "Rent").type("Payment", "100").tap("Save payment").unlock()
        plaid.bank("access-one").add("tea", "a", Books.day(2), "3.00", "Tea house")
        plaid.lost["transactions/sync"] = 1
        phone.tap("Refresh").unlock()
        phone.close()
        Journey.inNewProcess(SaveChanges::class.java, "csc5rRestart", "")
    }

    @JvmStatic fun csc5rRestart(unused: String) {
        val phone = Phone().open()
        phone.tap("Unlock saved accounts").unlock()
        val l = phone.ledger()
        same("Meals", l.edits["bread"]?.category, "the decision")
        same(listOf("Vacation"), l.goals.values.map { it.name }, "the goal")
        same(200.toBigDecimal(), l.plans["${Books.month} USD"]?.limits?.get("Food"), "the budget")
        same(listOf("Index"), l.holdings.values.map { it.name }, "the holding")
        same(listOf("Home"), l.assets.values.map { it.name }, "the manual asset")
        same(listOf("Rent"), l.bills.values.map { it.name }, "the payment")
        phone.tab("Transactions")
        phone.seePart("Meals · Checking")
        phone.notSee("Tea house")
        phone.tab("Dashboard").tap("Goals")
        phone.see("Vacation")
    }
}
