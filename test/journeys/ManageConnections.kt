package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/** Story ManageConnections: more banks, sign in again and disconnect (Accounts, Plaid settings, Connections.disconnect). */
object ManageConnections {
    @JvmField val STEPS = arrayOf(
        Step("cmc1l Accounts shows Connections with Primary and Manage", "cmc1l"),
        Step("cmc2a Add another bank: Primary is refused as a nickname; Second links and shows in Connections", "cmc2a"),
        Step("cmc3r A bank that needs a new sign-in: Manage accounts opens Link with its access token; then no Refresh failed", "cmc3r"),
        Step("cmc4d Regression: Disconnect Second: its text, Disconnected., no Second rows; the first bank's rows, decisions and history stay", "cmc4d"),
        Step("cmc5p Disconnect Personal with Second linked: Disconnect additional banks from Accounts first.", "cmc5p"),
        Step("cmc6n Disconnect the primary: Disconnected.; again: No connection for this view.", "cmc6n"),
        Step("cmc7k Delete unlinked keys with a linked book: Disconnect both views before deleting your keys.; unlinked: Connect with Plaid", "cmc7k"),
    )

    private fun second(plaid: FakePlaid) = plaid.bank("access-two", "ins_two").apply {
        account("s", "Savings", "1000.00", mask = "2222")
        add("rent", "s", Books.day(3), "700.00", "Landlord")
    }

    @JvmStatic fun cmc1l() {
        val (phone, _) = Books.linked()
        phone.tab("Accounts")
        phone.see("Connections", "Primary", "Manage", "Add another bank")
    }

    @JvmStatic fun cmc2a() {
        val (phone, plaid) = Books.linked()
        phone.tab("Accounts").tap("Add another bank")
        phone.see("Connect a different login to Personal. Linking the same accounts twice can duplicate balances and consume another Plaid slot.")
        phone.type("Bank nickname", "primary").tap("Continue to Plaid")
        same("Choose a unique name up to 32 characters.", phone.field("Bank nickname").error?.toString(), "the refused nickname")
        check(!phone.prompted(), "no unlock for a refused nickname")
        phone.tap("Cancel")
        phone.addBank(plaid, second(plaid))
        phone.tab("Accounts")
        phone.see("Primary", "Second", "Second · Savings  ••2222")
    }

    @JvmStatic fun cmc3r() {
        val (phone, plaid) = Books.linked()
        phone.addBank(plaid, second(plaid))
        plaid.fail("accounts/get access-two", "ITEM_LOGIN_REQUIRED")
        phone.tap("Refresh").unlock()
        phone.tab("Dashboard")
        phone.seePart("Refresh failed · Second")
        phone.tab("Accounts").tap("Manage", 1)
        same("Second", phone.title(), "the connection page")
        phone.see("Select accounts or sign in again for this connection.")
        phone.tap("Manage accounts").unlock()
        val request = plaid.calls("link/token/create").last()
        same("access-two", request["access_token"]?.asString, "the link token is for the second bank")
        check(request.getAsJsonObject("update")["account_selection_enabled"].asBoolean, "account selection")
        phone.finishLink("public-update", "ins_two").unlock()
        phone.tab("Dashboard")
        phone.notSee("Refresh failed")
        same(0, plaid.calls("item/public_token/exchange").count { it["public_token"].asString == "public-update" }, "an update link exchanges nothing")
    }

    @JvmStatic fun cmc4d() {
        val (phone, plaid) = Books.linked()
        phone.addBank(plaid, second(plaid))
        phone.tab("Transactions").tap("Bakery").type("Category or Income", "Meals").tap("Save decision").unlock()
        val last = Books.month.minusMonths(1).toString()
        phone.editVault { it.getAsJsonObject("dashboard:Personal").getAsJsonObject("balances").add(last, FakePlaid.json("""{"USD":"1100.00"}""")) }
        val before = phone.dashboard()!!
        phone.tab("Accounts").tap("Manage", 1).tap("Disconnect")
        same("Disconnect Second?", phone.title(), "the title")
        phone.see("This revokes the connection and removes its transactions, linked goals and holdings. Historical net worth snapshots remain.")
        phone.tap("Confirm disconnect").unlock()
        phone.see("Disconnected.")
        same(listOf("access-two"), plaid.calls("item/remove").map { it["access_token"].asString }, "only the second Item is removed")
        phone.tap("Unlock saved accounts").unlock()
        phone.tab("Transactions")
        phone.notSee("Landlord")
        phone.seePart("Meals · Checking")
        phone.tab("Accounts")
        phone.notSee("Second")
        val after = phone.dashboard()!!
        same(before.rows.filter { it.id?.startsWith("@bank/") != true }, after.rows, "the first bank's rows")
        same("Meals", phone.ledger().edits["bread"]?.category, "the first bank's decision")
        same(before.balances!![last], after.balances!![last], "last month's net worth snapshot")
        same(mapOf("USD" to "248.00"), after.balances!![Books.month.toString()], "this month's snapshot: the banks that remain")
    }

    @JvmStatic fun cmc5p() {
        val (phone, plaid) = Books.linked()
        phone.addBank(plaid, second(plaid))
        phone.tap("Lock").tap("Plaid settings").tap("Disconnect Personal").unlock()
        phone.see("Disconnect additional banks from Accounts first.")
        same(0, plaid.calls("item/remove").size, "nothing removed")
    }

    @JvmStatic fun cmc6n() {
        val (phone, plaid) = Books.linked()
        phone.tap("Lock").tap("Plaid settings")
        phone.see("Disconnect removes the Personal connection from Plaid. It does not restore Trial slots.")
        phone.tap("Disconnect Personal").unlock()
        same("Unlock your accounts", phone.title(), "the screen")
        phone.see("Disconnected.")
        phone.tap("Plaid settings").tap("Disconnect Personal").unlock()
        phone.see("No connection for this view.")
        same(1, plaid.calls("item/remove").size, "one removal")
    }

    @JvmStatic fun cmc7k() {
        val (phone, _) = Books.linked()
        phone.tap("Lock").tap("Plaid settings").tap("Delete unlinked keys").unlock()
        phone.see("Disconnect both views before deleting your keys.")
        phone.tap("Plaid settings").tap("Disconnect Personal").unlock()
        phone.tap("Plaid settings").tap("Delete unlinked keys").unlock()
        same("Connect with Plaid", phone.title(), "the screen after the delete")
        check(!org.moqui.mrfinance.Vault(phone.activity).exists(), "no vault file")
    }
}
