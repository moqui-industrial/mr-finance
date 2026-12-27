package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/** Story LinkInstitution: the first link of a book (Task.LINK and Task.FINISH, Plaid.link and Plaid.exchange). */
object LinkInstitution {
    @JvmField val STEPS = arrayOf(
        Step("cli1c The Company book with no connection: Connect Company, its text and Add account with Plaid", "cli1c"),
        Step("cli2t Add account with Plaid: Checking Plaid… and a link/token/create for 730 days of transactions", "cli2t"),
        Step("cli3r Link token errors show the reason of each code; a failed Link start shows Could not open Plaid. Try again.", "cli3r"),
        Step("cli4l A bank chosen in Plaid Link and an unlock: Checking Plaid… and one item/public_token/exchange", "cli4l"),
        Step("cli5x A lock during Plaid Link (the dashboard's two-minute lock), then the Link result: Session expired. Open your accounts again.", "cli5xLock"),
        Step("cli5x Plaid Link closed: Plaid closed. Open your accounts to try again.; a Link result after the app restarted: Session expired.", "cli5x"),
        Step("cli6w Another institution: The selected bank could not be verified. and item/remove; a failed remove: Check your Plaid dashboard…", "cli6w"),
        Step("cli8f A finished link shows the first dashboard; PRODUCT_NOT_READY shows Plaid is preparing transactions.", "cli8f"),
    )

    /** A linked Personal book, locked, with the Company book chosen and unlocked. */
    private fun company(): Pair<Phone, FakePlaid> {
        val (phone, plaid) = Books.linked()
        phone.tap("Lock").tap("Switch to Company").tap("Unlock saved accounts").unlock()
        return phone to plaid
    }

    private fun business(plaid: FakePlaid) = plaid.bank("access-biz", "ins_biz").apply {
        account("b1", "Operating", "5000.00", mask = "3333")
        account("b2", "Reserve", "900.00", mask = "4444")
        add("ads", "b1", Books.day(2), "60.00", "Ad network")
    }

    @JvmStatic fun cli1c() {
        val (phone, _) = company()
        same("Connect Company", phone.title(), "the title")
        phone.see("Select your bank. Sign in and choose your accounts. Use each login in only one view.", "Add account with Plaid", "Back")
    }

    @JvmStatic fun cli2t() {
        val (phone, plaid) = company()
        plaid.hold("link/token/create")
        phone.tap("Add account with Plaid").unlock()
        phone.reach(plaid, "link/token/create")
        phone.device.drain()
        same("Checking Plaid…", phone.title(), "the screen")
        plaid.release("link/token/create")
        phone.settle()
        val request = plaid.calls("link/token/create").last()
        same(730, request.getAsJsonObject("transactions")["days_requested"].asInt, "days of transactions")
        same("transactions", request.getAsJsonArray("products")[0].asString, "the product")
        check(!request.has("access_token"), "a new link has no access token")
        check(phone.linkOpen(), "Plaid Link opens")
    }

    @JvmStatic fun cli3r() {
        val (phone, plaid) = company()
        for ((code, reason) in listOf(
            "INVALID_API_KEYS" to "Check your client ID and Production secret in Plaid.",
            "INVALID_ANDROID_PACKAGE_NAME" to "Check the Android package and publish your Link settings in Plaid.",
            "ACCESS_NOT_GRANTED" to "Check production access to Transactions in your Plaid dashboard.")) {
            plaid.fail("link/token/create", code)
            if (!phone.has("Add account with Plaid")) phone.tap("Unlock saved accounts").unlock()
            phone.tap("Add account with Plaid").unlock()
            phone.see(reason)
        }
        plaid.down["link/token/create"] = 1
        phone.tap("Unlock saved accounts").unlock().tap("Add account with Plaid").unlock()
        phone.see("Could not finish the Plaid request. Check network access and your Plaid project.")
        // Plaid Link refuses to start (an empty link token)
        plaid.blankLinkToken = true
        phone.tap("Unlock saved accounts").unlock().tap("Add account with Plaid").unlock()
        phone.see("Could not open Plaid. Try again.")
    }

    @JvmStatic fun cli4l() {
        val (phone, plaid) = company()
        phone.tap("Add account with Plaid").unlock()
        val bank = business(plaid)
        phone.finishLink(plaid.linkable(bank), bank.institution)
        check(phone.prompted(), "the unlock after Plaid Link")
        plaid.hold("item/public_token/exchange")
        phone.unlock()
        phone.reach(plaid, "item/public_token/exchange")
        phone.device.drain()
        same("Checking Plaid…", phone.title(), "the screen")
        plaid.release("item/public_token/exchange")
        phone.settle()
        same(listOf("public-access-one", "public-access-biz"), plaid.calls("item/public_token/exchange").map { it["public_token"].asString },
            "one exchange for this link (after the Personal one)")
    }

    @JvmStatic fun cli5x() {
        val (phone, _) = company()
        phone.tap("Add account with Plaid").unlock()
        phone.exitLink()
        phone.see("Plaid closed. Open your accounts to try again.")
        same("Unlock your accounts", phone.title(), "the screen")
        // Android stops the app while Plaid Link is open; Link gives its result to the new activity
        phone.tap("Unlock saved accounts").unlock().tap("Add account with Plaid").unlock()
        check(phone.linkOpen(), "Plaid Link is open")
        phone.close()
        Journey.inNewProcess(LinkInstitution::class.java, "cli5xRestart", "")
    }

    /** The app locks while Plaid Link is open: the two-minute lock that the dashboard started fires during Link. */
    @JvmStatic fun cli5xLock() {
        val (phone, plaid) = Books.linked()
        val second = plaid.bank("access-two", "ins_two").apply { account("s", "Savings", "10.00") }
        phone.tab("Accounts").tap("Add another bank").type("Bank nickname", "Second").tap("Continue to Plaid").unlock()
        check(phone.linkOpen(), "Plaid Link is open")
        phone.idle(120_000)
        same("Unlock your accounts", phone.title(), "the app locked during Link")
        phone.finishLink(plaid.linkable(second), second.institution)
        Journey.expectFailure("cli5x", "a lock during Plaid Link does not end the Link session: the Link result asks to unlock again") {
            phone.see("Session expired. Open your accounts again.")
            check(!phone.prompted(), "no unlock for a Link session that the lock ended")
        }
        // What the release does instead: the unlock finishes the link of the primary book's key, which fails
        phone.unlock()
        same(0, plaid.calls("item/public_token/exchange").count { it["public_token"].asString == "public-access-two" }, "no exchange of the second bank")
    }

    @JvmStatic fun cli5xRestart(unused: String) {
        val phone = Phone().open()
        val link = phone.state<androidx.activity.result.ActivityResultLauncher<Any?>>("link")
        link.answer(com.plaid.link.result.LinkSuccess("public-late", com.plaid.link.result.LinkSuccessMetadata(com.plaid.link.result.LinkInstitution("ins_biz"))))
        phone.settle()
        phone.see("Session expired. Open your accounts again.")
        check(!phone.prompted(), "no unlock for a stale Link result")
    }

    @JvmStatic fun cli6w() {
        val (phone, plaid) = company()
        val bank = business(plaid)
        phone.tap("Add account with Plaid").unlock()
        phone.finishLink(plaid.linkable(bank), "ins_other").unlock()
        phone.see("The selected bank could not be verified.")
        same(listOf("access-biz"), plaid.calls("item/remove").map { it["access_token"].asString }, "the new Item is removed")
        val again = plaid.bank("access-biz2", "ins_biz2").apply { account("c", "Card", "1.00", "credit") }
        plaid.fail("item/remove", "INTERNAL_SERVER_ERROR")
        phone.tap("Unlock saved accounts").unlock().tap("Add account with Plaid").unlock()
        phone.finishLink(plaid.linkable(again), "ins_other").unlock()
        phone.see("Check your Plaid dashboard for an active connection before trying again.")
        phone.tap("Unlock saved accounts").unlock()
        same("Connect Company", phone.title(), "no connection is kept")
    }

    @JvmStatic fun cli8f() {
        val (phone, plaid) = company()
        val bank = business(plaid)
        phone.tap("Add account with Plaid").unlock()
        phone.finishLink(plaid.linkable(bank), bank.institution).unlock()
        phone.see("Dashboard", "Company", "$5,900.00")
        phone.tab("Accounts")
        phone.see("Operating  ••3333", "Reserve  ••4444")
        // Another book whose first sync is not ready
        phone.tap("Lock").tap("Switch to Personal").tap("Plaid settings").tap("Disconnect Personal").unlock()
        phone.see("Disconnected.")
        val fresh = plaid.bank("access-new", "ins_new").apply { account("n", "Checking", "10.00") }
        fresh.failAt[null] = "PRODUCT_NOT_READY"
        phone.tap("Unlock saved accounts").unlock().tap("Add account with Plaid").unlock()
        phone.finishLink(plaid.linkable(fresh), fresh.institution).unlock()
        phone.see("Plaid is preparing transactions. Refresh in a few minutes.")
    }
}
