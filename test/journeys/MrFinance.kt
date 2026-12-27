package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/**
 * Story MrFinance: the phone part of the release smoke run, on the released FinanceActivity with a fake Plaid API
 * (two test banks) and a fake Android Keystore. Each step walks one core path from the keys to the budget.
 */
object MrFinance {
    @JvmField val STEPS = arrayOf(
        Step("cmf3k Save and open Plaid with the keys, unlock: Checking Plaid…, a link token and Plaid Link opens", "cmf3k"),
        Step("cmf4l Link the first test bank and unlock again: the dashboard shows its account", "cmf4l"),
        Step("cmf5u Lock, network off, Unlock saved accounts: the same dashboard with Saved … and no request", "cmf5u"),
        Step("cmf6r Refresh: Saved … · Refreshing… on the saved dashboard, then the time of the new refresh", "cmf6r"),
        Step("cmf8d The dashboard shows Net worth, Transactions, Cash flow and Budget", "cmf8d"),
        Step("cmf9t Set a category, unlock: Saved locally; Undo last change gives the earlier category", "cmf9t"),
        Step("cmfab Create and save a budget for the month: Left to budget", "cmfab"),
    )

    @JvmStatic fun cmf3k() {
        val plaid = FakePlaid()
        val phone = Phone().open()
        phone.tap("Enter Plaid keys")
        phone.type("Client ID", Phone.CLIENT).type("Production secret", Phone.SECRET)
        plaid.hold("link/token/create")
        phone.tap("Save and open Plaid")
        check(phone.prompted(), "the screen lock prompt opens")
        same("Unlock with your screen lock", phone.title(), "the screen under the prompt")
        phone.unlock(wait = false)
        phone.reach(plaid, "link/token/create")
        phone.device.drain()
        same("Checking Plaid…", phone.title(), "the screen while Plaid answers")
        plaid.release("link/token/create")
        phone.settle()
        check(phone.linkOpen(), "Plaid Link opens: ${phone.screen()}")
        val request = plaid.calls("link/token/create").single()
        same(Phone.CLIENT, request["client_id"].asString, "the client ID sent to Plaid")
        same("org.moqui.mrfinance", request["android_package_name"].asString, "the Android package")
    }

    @JvmStatic fun cmf4l() {
        val (phone, plaid) = Books.linked()
        same(listOf("link/token/create", "item/public_token/exchange", "item/get", "accounts/get", "transactions/sync"), plaid.paths(), "the Plaid requests of a first link")
        phone.see("Dashboard", "Personal", "Net worth", "$248.00")
        check(phone.status().startsWith("Saved "), "the status line: ${phone.status()}")
        phone.tab("Accounts")
        phone.see("Checking  ••1111", "248.00 USD")
    }

    @JvmStatic fun cmf5u() {
        val (phone, plaid) = Books.linked()
        val before = phone.status()
        phone.tap("Lock")
        same("Unlock your accounts", phone.title(), "the screen after Lock")
        System.getProperties().remove("journey.plaid") // network off: any request fails
        val sent = plaid.requests.size
        phone.tap("Unlock saved accounts").unlock()
        same(sent, plaid.requests.size, "Plaid requests while the network is off")
        phone.see("Dashboard", "$248.00", before)
        same(phone.dashboard()!!.label(), phone.status(), "the status shows the saved time")
    }

    @JvmStatic fun cmf6r() {
        val (phone, plaid) = Books.linked()
        val first = phone.dashboard()!!.savedAt
        Books.primary(plaid).add("coffee", "a", Books.day(2), "4.50", "Cafe")
        plaid.hold("accounts/get")
        phone.tap("Refresh").unlock(wait = false)
        phone.reach(plaid, "accounts/get")
        phone.runUntil { phone.hasPart("Refreshing…") }
        same(phone.dashboard()!!.label() + " · Refreshing…", phone.status(), "the saved dashboard while it refreshes")
        phone.notSee("Cafe")
        check(!phone.has("Refresh"), "no Refresh button during the refresh")
        plaid.release("accounts/get")
        phone.settle()
        val saved = phone.dashboard()!!
        check(saved.savedAt >= first, "a new refresh time")
        same(saved.label(), phone.status(), "the status shows the time of this refresh")
        phone.see("Cafe", "Refresh")
    }

    @JvmStatic fun cmf8d() {
        val (phone, _) = Books.linked()
        phone.see("Net worth", "Transactions", "Cash flow", "Budget", "1 to review", "Bakery")
        same(listOf("Dashboard", "Accounts", "Transactions", "Cash flow", "Budget"), Dock.tabs(phone), "the five tabs of the dock")
    }

    @JvmStatic fun cmf9t() {
        val (phone, _) = Books.linked()
        phone.tab("Transactions")
        phone.seePart("Review · Checking")
        phone.tap("Bakery")
        phone.type("Category or Income", "Meals").tap("Save decision").unlock()
        check(phone.status().endsWith(" · Saved locally"), "the status after a save: ${phone.status()}")
        same("Meals", phone.ledger().edits["bread"]?.category, "the saved decision in the vault")
        phone.tab("Transactions")
        phone.seePart("Meals · Checking")
        phone.tap("Undo last change").unlock()
        same(null, phone.ledger().edits["bread"], "the decision after Undo")
        phone.tab("Transactions")
        phone.seePart("Review · Checking")
    }

    @JvmStatic fun cmfab() {
        val (phone, _) = Books.linked()
        phone.tab("Budget")
        phone.tap("Create budget")
        phone.type("Income", "1000").type("Category", "Food").type("Amount", "200")
        phone.tap("Review budget").tap("Save budget").unlock()
        phone.tab("Budget")
        phone.see("Left to budget", "$800.00")
        check(phone.ledger().plans.containsKey("${Books.month} USD"), "the plan is saved for this month")
    }
}
