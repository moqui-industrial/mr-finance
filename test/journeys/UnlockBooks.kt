package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/**
 * Story UnlockBooks: the unlock screen, the two books, the screen lock prompt, the vault failure and the locks
 * (FinanceActivity.home, authenticate, failed, armLock, onStop, dispatchTouchEvent) on the fake phone.
 */
object UnlockBooks {
    @JvmField val STEPS = arrayOf(
        Step("cub1s A linked Personal book: Unlock your accounts with five buttons; Switch to Company shows Company  ·  Plaid", "cub1s"),
        Step("cub2o Network off, Unlock saved accounts: Opening accounts…, the saved dashboard with Saved … and no request", "cub2o"),
        Step("cub3l Android 10: Unlock saved accounts opens the confirmation Unlock accounts, then the dashboard", "cub3l"),
        Step("cub4c Cancel the unlock: the Android message; no PIN: Set a PIN or password in Android Settings first.", "cub4c"),
        Step("cub5b Company with no connection: Connect Company; a connection with no saved dashboard refreshes", "cub5b"),
        Step("cub6v A deleted Keystore key: the vault message, Reset unavailable vault, Delete local keys?, Cancel, Delete", "cub6v"),
        Step("cub7r Unlock and refresh: Saved … · Refreshing… on the saved dashboard", "cub7r"),
        Step("cub8k Lock hides the merchants; two minutes with no touch and leaving the app both lock", "cub8k"),
        Step("cub9o A touch through a full or partial overlay window does nothing", "cub9o"),
    )

    @JvmStatic fun cub1s() {
        val (phone, _) = Books.linked()
        phone.tap("Lock")
        same("Unlock your accounts", phone.title(), "the title")
        phone.see("Personal  ·  Plaid", "Unlock saved accounts", "Unlock and refresh", "Plaid settings", "Test hardware vault", "Switch to Company")
        phone.tap("Switch to Company")
        same("Unlock your accounts", phone.title(), "the title of the Company book")
        phone.see("Company  ·  Plaid", "Switch to Personal")
    }

    @JvmStatic fun cub2o() {
        val (phone, plaid) = Books.linked()
        phone.tap("Lock")
        System.getProperties().remove("journey.plaid")
        val sent = plaid.requests.size
        phone.tap("Unlock saved accounts")
        phone.device.prompt!!.succeed()
        phone.device.runOne() // the unlock callback only: the worker's dashboard is not drawn yet
        same("Opening accounts…", phone.title(), "the screen while the vault opens")
        phone.settle()
        same(sent, plaid.requests.size, "no network request")
        phone.see("Dashboard", "$248.00")
        same(phone.dashboard()!!.label(), phone.status(), "Saved … with the saved time")
    }

    @JvmStatic fun cub3l() {
        val plaid = FakePlaid()
        fake.Device.now.sdk = 29
        val phone = Phone().open()
        phone.tap("Enter Plaid keys").type("Client ID", Phone.CLIENT).type("Production secret", Phone.SECRET).tap("Save and open Plaid")
        check(phone.confirming(), "the Android confirmation opens: ${phone.screen()}")
        val confirm = phone.device.launches.last()[1] as android.app.KeyguardManager.Confirm
        same("Unlock accounts", confirm.description.toString(), "the confirmation text")
        phone.confirm()
        val bank = Books.primary(plaid)
        phone.finishLink(plaid.linkable(bank), bank.institution)
        phone.confirm()
        phone.tap("Lock").tap("Unlock saved accounts").confirm()
        phone.see("Dashboard", "$248.00")
    }

    @JvmStatic fun cub4c() {
        val (phone, _) = Books.linked()
        phone.tap("Lock").tap("Unlock saved accounts")
        phone.cancelUnlock("Authentication canceled by user")
        same("Unlock your accounts", phone.title(), "the screen after Cancel")
        phone.see("Authentication canceled by user")
        phone.device.secure = false
        phone.tap("Unlock saved accounts")
        phone.see("Set a PIN or password in Android Settings first.")
        check(!phone.prompted(), "no prompt without a PIN")
    }

    @JvmStatic fun cub5b() {
        val (phone, plaid) = Books.linked()
        phone.tap("Lock").tap("Switch to Company").tap("Unlock saved accounts").unlock()
        same("Connect Company", phone.title(), "the title")
        phone.see("Select your bank. Sign in and choose your accounts. Use each login in only one view.", "Add account with Plaid")
        // A connected book with no saved dashboard (its first refresh failed): the unlock refreshes it
        val bank = plaid.bank("access-biz", "ins_biz").apply { account("b", "Operating", "500.00") }
        plaid.fail("accounts/get access-biz", "INTERNAL_SERVER_ERROR")
        phone.tap("Add account with Plaid").unlock()
        phone.finishLink(plaid.linkable(bank), bank.institution).unlock()
        same("Unlock your accounts", phone.title(), "no dashboard after the failed first refresh")
        same(null, phone.dashboard("Company"), "no saved Company dashboard")
        phone.tap("Unlock saved accounts").unlock()
        same(3, plaid.calls("accounts/get").size, "the unlock refreshes the Company book")
        phone.see("Dashboard", "Company", "$500.00")
    }

    @JvmStatic fun cub6v() {
        val (phone, _) = Books.linked()
        phone.tap("Lock")
        fake.AndroidKeyStore.delete("finance.plaid.v2")
        phone.tap("Unlock saved accounts")
        phone.see("Could not unlock the hardware vault. Check your screen lock. If the key was lost, revoke access in Plaid before resetting.")
        phone.tap("Reset unavailable vault")
        same("Delete local keys?", phone.title(), "the title")
        phone.see("This permanently removes this phone’s Plaid keys for both views. Revoke connections in Plaid separately.")
        phone.tap("Cancel")
        same("Unlock your accounts", phone.title(), "Cancel keeps the vault")
        phone.tap("Unlock saved accounts").tap("Reset unavailable vault").tap("Delete local keys")
        same("Connect with Plaid", phone.title(), "the screen after the delete")
        check(!org.moqui.mrfinance.Vault(phone.activity).exists(), "no vault file")
    }

    @JvmStatic fun cub7r() {
        val (phone, plaid) = Books.linked()
        phone.tap("Lock")
        plaid.hold("accounts/get")
        phone.tap("Unlock and refresh").unlock()
        phone.reach(plaid, "accounts/get")
        phone.runUntil { phone.hasPart("Refreshing…") }
        same(phone.dashboard()!!.label() + " · Refreshing…", phone.status(), "the status")
        plaid.release("accounts/get")
        phone.settle()
    }

    @JvmStatic fun cub8k() {
        val (phone, _) = Books.linked()
        phone.tap("Lock")
        phone.notSee("Bakery", "$248.00")
        same("Unlock your accounts", phone.title(), "after Lock")
        phone.tap("Unlock saved accounts").unlock()
        phone.idle(119_000)
        phone.see("Bakery")
        phone.touch() // a touch starts the two minutes again
        phone.idle(119_000)
        phone.see("Bakery")
        phone.idle(1_000)
        same("Unlock your accounts", phone.title(), "after two minutes with no touch")
        phone.notSee("Bakery")
        phone.tap("Unlock saved accounts").unlock()
        phone.leave().comeBack()
        same("Unlock your accounts", phone.title(), "after the home screen")
        phone.notSee("Bakery")
    }

    @JvmStatic fun cub9o() {
        val (phone, _) = Books.linked()
        phone.tap("Lock", obscured = true)
        phone.see("Bakery", "Dashboard")
        phone.tap("Lock", partly = true)
        phone.see("Bakery", "Dashboard")
        phone.tap("Lock")
        same("Unlock your accounts", phone.title(), "an unobscured touch locks")
    }
}
