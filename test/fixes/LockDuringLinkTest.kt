package fixes

import android.widget.Button
import journeys.Books
import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/** Regression test: locking the app while an external bank-link session is open must end that link session. */
object LockDuringLinkTest {
    @JvmField val STEPS = arrayOf(
        Step("cli5x Lock during bank linking ends the linking session and shows Session expired", "lockEndsLink"),
    )

    @JvmStatic
    fun lockEndsLink() {
        val (phone, service) = Books.linked()
        val second = service.bank("access-two", "ins_two").apply { account("s", "Savings", "10.00") }
        phone.tab("Accounts").tap("Add another bank").type("Bank nickname", "Second")
        val continueBtn = phone.views().first { it is Button && it.text.toString().startsWith("Continue") }
        phone.tap(continueBtn).unlock()
        check(phone.linkOpen(), "bank link session is open")
        phone.idle(120_000)
        same("Unlock your accounts", phone.title(), "the app locked during link")
        phone.finishLink(service.linkable(second), second.institution)
        phone.see("Session expired. Open your accounts again.")
        check(!phone.prompted(), "no unlock prompt after lock ended the link session")
        same(0, service.calls("item/public_token/exchange").count { it["public_token"].asString == "public-access-two" },
            "no token exchange for expired link session")
    }
}
