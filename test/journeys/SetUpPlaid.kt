package journeys

import android.text.InputType
import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/** Story SetUpPlaid: the Plaid Trial guide and the keys form (FinanceActivity.guide, connect), and the first vault write. */
object SetUpPlaid {
    @JvmField val STEPS = arrayOf(
        Step("csp1g Set up my Plaid Trial: the three steps, org.moqui.mrfinance and the four Plaid pages", "csp1g"),
        Step("csp2b With no browser, Open API settings shows Visit dashboard.plaid.com/developers/api", "csp2b"),
        Step("csp3k Enter Plaid keys: Your Plaid keys, two hidden fields, and the clipboard is empty after the paste", "csp3k"),
        Step("csp4v A 7-character client ID and a 15-character secret are refused with their messages", "csp4v"),
        Step("csp5s Valid keys and unlock: Checking Plaid…, the vault file in no-backup storage with no key text", "csp5s"),
        Step("csp6l No PIN: Set a PIN or password…; a canceled unlock shows the Android message and writes no vault", "csp6l"),
        Step("csp8i Two minutes with no touch close the form; leaving the app empties the secret field", "csp8i"),
    )

    @JvmStatic fun csp1g() {
        val phone = Phone().open()
        phone.tap("Set up my Plaid Trial")
        same("Set up your Plaid Trial", phone.title(), "the title")
        phone.seePart("1   Create a developer account.", "2   Under Allowed Android package names", "3   Open the default Link customization.")
        phone.see("org.moqui.mrfinance")
        for (link in listOf("Create Plaid account", "Apply for Trial", "Open API settings", "Open Link settings")) phone.tap(link)
        same(listOf("signup", "trial-plan", "developers/api", "link").map { "https://dashboard.plaid.com/$it" },
            phone.device.started.map { it.data.toString() }, "the Plaid pages opened")
    }

    @JvmStatic fun csp2b() {
        val phone = Phone().open()
        phone.device.browsers = false
        phone.tap("Set up my Plaid Trial").tap("Open API settings")
        same(listOf("Visit dashboard.plaid.com/developers/api"), phone.device.toasts, "the message")
    }

    @JvmStatic fun csp3k() {
        val phone = Phone().open()
        phone.tap("Enter Plaid keys")
        same("Your Plaid keys", phone.title(), "the title")
        for (hint in listOf("Client ID", "Production secret")) {
            val f = phone.field(hint)
            check(f.inputType and InputType.TYPE_TEXT_VARIATION_PASSWORD == InputType.TYPE_TEXT_VARIATION_PASSWORD, "$hint is hidden")
            check(!f.isSaveEnabled, "$hint is not kept in the saved instance state")
        }
        phone.device.clipboard = Phone.CLIENT
        check(phone.field("Client ID").onTextContextMenuItem(android.R.id.paste), "the paste")
        same(Phone.CLIENT, phone.field("Client ID").text.toString(), "the pasted client ID")
        same(null, phone.device.clipboard, "the clipboard after the paste")
    }

    @JvmStatic fun csp4v() {
        val phone = Phone().open()
        phone.tap("Enter Plaid keys")
        phone.type("Client ID", "1234567").type("Production secret", Phone.SECRET).tap("Save and open Plaid")
        same("Paste your Plaid client ID.", phone.field("Client ID").error?.toString(), "the client ID message")
        phone.type("Client ID", Phone.CLIENT).type("Production secret", "123456789012345").tap("Save and open Plaid")
        same("Paste your Production secret.", phone.field("Production secret").error?.toString(), "the secret message")
        check(!phone.prompted(), "no unlock with refused keys")
    }

    @JvmStatic fun csp5s() {
        val plaid = FakePlaid()
        val phone = Phone().open()
        phone.tap("Enter Plaid keys").type("Client ID", Phone.CLIENT).type("Production secret", Phone.SECRET)
        plaid.hold("link/token/create")
        phone.tap("Save and open Plaid").unlock()
        phone.reach(plaid, "link/token/create")
        phone.device.drain()
        same("Checking Plaid…", phone.title(), "the screen")
        plaid.release("link/token/create")
        phone.settle()
        val file = java.io.File(phone.activity.noBackupFilesDir, "finance.plaid.v2")
        check(file.isFile, "the vault file in no-backup storage")
        val bytes = String(file.readBytes(), Charsets.ISO_8859_1)
        check(!bytes.contains(Phone.CLIENT) && !bytes.contains(Phone.SECRET) && !bytes.contains("client_id"), "no key text in the vault file")
        same(Phone.SECRET, phone.vault()!!["secret"].asString, "the secret inside the vault")
    }

    @JvmStatic fun csp6l() {
        val phone = Phone().open()
        phone.device.secure = false
        phone.tap("Enter Plaid keys").type("Client ID", Phone.CLIENT).type("Production secret", Phone.SECRET).tap("Save and open Plaid")
        phone.see("Set a PIN or password in Android Settings first.")
        phone.device.secure = true
        phone.tap("Enter Plaid keys").type("Client ID", Phone.CLIENT).type("Production secret", Phone.SECRET).tap("Save and open Plaid")
        phone.cancelUnlock("Authentication canceled by user")
        phone.see("Authentication canceled by user")
        same("Connect with Plaid", phone.title(), "the screen")
        check(!org.moqui.mrfinance.Vault(phone.activity).exists(), "no vault file")
    }

    @JvmStatic fun csp8i() {
        val phone = Phone().open()
        phone.tap("Enter Plaid keys").type("Client ID", Phone.CLIENT).type("Production secret", Phone.SECRET)
        val secret = phone.field("Production secret")
        phone.idle(120_000)
        same("Connect with Plaid", phone.title(), "after two minutes with no touch")
        same("", secret.text.toString(), "the secret field")
        phone.tap("Enter Plaid keys").type("Client ID", Phone.CLIENT).type("Production secret", Phone.SECRET)
        phone.leave().comeBack()
        same("Your Plaid keys", phone.title(), "the form stays")
        same("", phone.field("Production secret").text.toString(), "the secret field after leaving")
        phone.tap("Cancel")
        same("Connect with Plaid", phone.title(), "after Cancel")
    }
}
