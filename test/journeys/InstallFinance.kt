package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/** Story InstallFinance: the first screen of a clean install (FinanceActivity.home with no vault). */
object InstallFinance {
    @JvmField val STEPS = arrayOf(
        Step("cin2h A clean install shows Connect with Plaid, Personal  ·  Plaid and the Plaid Trial text", "cin2h"),
        Step("cin4p A phone that had a computer connection shows the text about the previous connection", "cin4p"),
    )

    @JvmStatic fun cin2h() {
        val phone = Phone().open()
        same("Connect with Plaid", phone.title(), "the title")
        phone.see("Personal  ·  Plaid",
            "Use your own Plaid Trial to see balances and up to two years of transactions on this phone.",
            "Enter Plaid keys", "Set up my Plaid Trial", "Test hardware vault", "Switch to Company")
        phone.notSee("Unlock saved accounts")
        check(phone.activity.window.hideOverlays, "the window hides other apps' overlays")
    }

    @JvmStatic fun cin4p() {
        val device = fake.Device.now
        synchronized(device.prefs) { device.prefs["finance-link"] = mutableMapOf<String, Any>("origin" to "https://computer.test") }
        val phone = Phone().open()
        phone.see("Disconnect any previous computer connection separately before linking the same login.")
    }
}
