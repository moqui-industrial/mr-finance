package org.moqui.mrfinance

import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.hardware.biometrics.BiometricManager.Authenticators.*
import android.hardware.biometrics.BiometricPrompt
import android.os.Build.VERSION.SDK_INT
import android.os.CancellationSignal
import javax.crypto.Cipher
import com.plaid.link.OpenPlaidLink
import com.plaid.link.Plaid as LinkSdk
import com.plaid.link.configuration.LinkTokenConfiguration
import com.plaid.link.result.LinkSuccess

class FinanceActivity : ComponentActivity() {
    private companion object {
        val busy = java.util.concurrent.atomic.AtomicBoolean()
    }
    private var probe: VaultCheck? = null
    private val idleLock = Runnable { home() }
    private var sensitive = false
    override fun onUserInteraction() {
        super.onUserInteraction()
        if (sensitive) armLock()
    }
    private fun armLock() {
        sensitive = true
        scroll.removeCallbacks(idleLock)
        scroll.postDelayed(idleLock, 120_000)
    }
    private var secretInput: EditText? = null
    private var book = "Personal"
    private val vault get() = Vault(this)
    @Volatile private var generation = 0
    private var setup = false
    private var token: ByteArray? = null
    private var prompt: CancellationSignal? = null
    private var legacy = false
    private enum class Task { VIEW, LINK, FINISH, REMOVE, RESET }
    private var task = Task.VIEW
    private var linking = false
    private var updating = false
    private var resultToken = ""
    private var bank = ""
    private val link = registerForActivityResult(OpenPlaidLink()) { result ->
        if (!linking) return@registerForActivityResult home("Session expired. Open your accounts again.")
        linking = false
        if (result !is LinkSuccess) return@registerForActivityResult home("Plaid closed. Open your accounts to try again.")
        if (updating) authenticate()
        else {
            resultToken = result.publicToken
            bank = result.metadata.institution?.id.orEmpty()
            authenticate(Task.FINISH)
        }
    }
    private val back = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = home()
    }
    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (!legacy) return@registerForActivityResult
        legacy = false
        if (it.resultCode == RESULT_OK) runCatching { access(vault.prepare(token != null)) }.onFailure { failed() }
        else home()
    }
    private val ink = Color.rgb(24,45,43)
    private val teal = Color.rgb(0,103,92)
    private val gray = Color.rgb(80,99,96)
    private lateinit var pane: LinearLayout
    private lateinit var scroll: ScrollView
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (android.os.Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(true)
        scroll = ScrollView(this).apply { setBackgroundColor(Color.rgb(248,249,247)); isFillViewport = true }
        pane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24),dp(26),dp(24),dp(36)) }
        scroll.addView(pane)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, w ->
            val b = w.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left,b.top,b.right,b.bottom)
            w
        }
        if (SDK_INT >= 29) scroll.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        scroll.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setContentView(scroll)
        onBackPressedDispatcher.addCallback(this,back)

        home()
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val blocked = MotionEvent.FLAG_WINDOW_IS_OBSCURED or
            (if (SDK_INT >= 29) MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED else 0)
        if (event.flags and blocked != 0) return false
        return super.dispatchTouchEvent(event)
    }
    override fun onStop() {
        super.onStop()
        secretInput?.text?.clear()
        if (!legacy && !linking && !setup && prompt == null) {
            home()
        }
    }
    override fun onDestroy() {
        token?.fill(0)
        prompt?.cancel()
        scroll.removeCallbacks(idleLock)
        probe?.let { runCatching { it.store.remove() } }
        super.onDestroy()
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Int = 16, color: Int = gray, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(0,dp(8),0,dp(8))
            pane.addView(this)
        }
    private fun action(label: String, primary: Boolean = true, run: () -> Unit) {
        val button = Button(this).apply {
            text = label
            textSize = 16f
            isAllCaps = false
            minHeight = dp(54)
            filterTouchesWhenObscured = true
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(if (primary) teal else Color.rgb(229,241,238))
            }
            setTextColor(if (primary) Color.WHITE else teal)
            setOnClickListener { run() }
        }
        pane.addView(button, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(12) })
    }
    private fun header(title: String) {
        secretInput?.text?.clear()
        secretInput = null
        pane.removeAllViews()
        scroll.scrollTo(0,0)
        val logo = text("  Mr. Finance",23,ink,true)
        val icon = applicationInfo.loadIcon(packageManager)
        icon.setBounds(0,0,dp(46),dp(46))
        logo.setCompoundDrawables(icon,null,null,null)
        logo.gravity = Gravity.CENTER_VERTICAL
        logo.typeface = Typeface.SERIF
        text(title,29,ink,true)
    }
    private fun home(error: String = "") {
        generation++
        setup = false
        sensitive = false
        scroll.removeCallbacks(idleLock)
        probe?.let { runCatching { it.store.remove() } }
        probe = null
        prompt?.cancel()
        prompt = null
        token?.fill(0)
        token = null
        back.isEnabled = false
        resultToken = ""
        bank = ""
        header(if (vault.exists()) "Unlock your accounts" else "Connect Mercury with Plaid")
        if (error.isNotEmpty()) text(error,16,Color.rgb(155,59,35))
        text(book + "  ·  Mercury",17,teal,true)
        if (vault.exists()) {
            action("Open accounts") { authenticate() }
            action("Plaid settings",false) { settings() }
        } else {
            text("Use your own Plaid Trial to see balances and 30 days of transactions on this phone.")
            action("Enter Plaid keys") { connect() }
            action("Set up my Plaid Trial",false) { guide() }
        }
        action("Test hardware vault",false) { checkVault() }
        val next = if (book == "Personal") "Company" else "Personal"
        action("Switch to " + next,false) { book = next; home() }
        if (getSharedPreferences("finance-link",MODE_PRIVATE).contains("origin"))
            text("Disconnect any previous computer connection separately before linking the same login.",14)
        for (old in listOf("Personal","Company")) {
            val direct = Vault(this,"finance.mercury.v1." + old)
            if (direct.exists()) {
                text("Revoke your old $old API token in Mercury. It cannot be used with Plaid.",14)
                action("Delete old $old token from phone",false) {
                    try { direct.remove(); home() } catch (_: Exception) { failed() }
                }
            }
        }
    }
    private fun checkVault() {
        back.isEnabled = true
        header("Hardware vault test")
        text("Offline test with disposable data. No Plaid keys or accounts are opened.")
        val test = VaultCheck(this)
        probe = test
        try {
            text(test.hardware(),16,teal,true)
            if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) {
                val blocked = runCatching { test.store.prepare(true) }.isFailure
                test.store.remove()
                check(blocked)
                text("No secure screen lock. Protected vault creation was blocked.",16,teal,true)
                text("Set a PIN or password to test authenticated unlock.")
            } else if (SDK_INT >= 30) {
                test.unauthorized()
                text(test.store.protection + " refused an operation without an unlock.",16,teal,true)
                text("Optional: authenticate twice to write and reopen disposable data.")
                action("Test authenticated unlock") { checkUnlock(test,true) }
            } else text("Per-operation checks require Android 11 or later.")
        } catch (_: Exception) {
            text("Hardware vault test incomplete. Do not enter keys on this device.",16,Color.rgb(155,59,35),true)
        }
        action("Done",false) { home() }
    }
    private fun checkUnlock(test: VaultCheck, write: Boolean) {
        if (SDK_INT < 30 || probe !== test) return
        header(if (write) "Encrypt test data" else "Reopen test data")
        val id = ++generation
        try {
            val cipher = test.store.prepare(write)
            val signal = CancellationSignal()
            prompt = signal
            BiometricPrompt.Builder(this).setTitle("Test Mr. Finance vault")
                .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL).build()
                .authenticate(BiometricPrompt.CryptoObject(cipher),signal,mainExecutor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationError(code: Int, message: CharSequence) {
                            if (generation == id) home("Test canceled. No bank connection was opened.")
                        }
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (generation != id) return
                            prompt = null
                            try {
                                check(result.cryptoObject?.cipher === cipher)
                                if (write) {
                                    test.write(cipher)
                                    action("Unlock again to verify") { checkUnlock(test,false) }
                                } else {
                                    test.read(cipher)
                                    test.store.remove()
                                    header("Authenticated unlock passed")
                                    text(test.store.protection + " protected the test data. Test key deleted.")
                                    action("Done") { home() }
                                }
                            } catch (_: Exception) { home("Vault test failed. Do not enter keys.") }
                        }
                    })
        } catch (_: Exception) { home("Vault test failed. Do not enter keys.") }
    }
    private fun settings() {
        back.isEnabled = true
        header("Plaid settings")
        text("Disconnect removes the $book connection from Plaid. It does not restore Trial slots.")
        action("Disconnect $book",false) { authenticate(Task.REMOVE) }
        action("Manage accounts",false) { authenticate(Task.LINK) }
        text("To change projects, disconnect both views first. Then delete your saved keys.",14)
        action("Delete unlinked keys",false) { authenticate(Task.RESET) }
        action("Back",false) { home() }
    }
    private fun open(path: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://dashboard.plaid.com/" + path))) }
        catch (_: Exception) { Toast.makeText(this,"Visit dashboard.plaid.com/" + path,Toast.LENGTH_LONG).show() }
    }
    private fun guide() {
        setup = true
        back.isEnabled = true
        header("Set up your Plaid Trial")
        text("1   Create a developer account. Apply for Trial with Transactions. Wait for production access.")
        action("Create Plaid account",false) { open("signup") }
        action("Apply for Trial",false) { open("trial-plan") }
        text("2   Under Allowed Android package names, add this name and save.")
        text("org.moqui.mrfinance",17,teal,true).setTextIsSelectable(true)
        action("Open API settings",false) { open("developers/api") }
        text("3   Open the default Link customization. In Data Transparency choose your use case. Enable multiple accounts in Account Select. Publish.")
        action("Open Link settings",false) { open("link") }
        action("Enter Plaid keys") { connect() }
    }
    private fun connect() {
        setup = true
        back.isEnabled = true
        armLock()
        header("Your Plaid keys")
        text("Copy the client ID from Build → Keys. Return here and paste it. Repeat for the Production secret.")
        action("Open Plaid keys",false) { open("developers/keys") }
        fun field(label: String) = object : EditText(this@FinanceActivity) {
            override fun onTextContextMenuItem(id: Int): Boolean {
                val handled = super.onTextContextMenuItem(id)
                if (handled && SDK_INT >= 28 && (id == android.R.id.paste || id == android.R.id.pasteAsPlainText)) {
                    val clipboard = getSystemService(android.content.ClipboardManager::class.java)
                    runCatching {
                        val clip = clipboard.primaryClip
                        if (clip != null && clip.itemCount == 1 && text.length >= 8 &&
                            android.text.TextUtils.equals(clip.getItemAt(0).text,text)) clipboard.clearPrimaryClip()
                    }
                }
                return handled
            }
        }.apply {
            hint = label
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            filterTouchesWhenObscured = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setSingleLine()
            pane.addView(this)
        }
        val client = field("Client ID")
        val secret = field("Production secret")
        secretInput = secret
        text("Use only your own project. Plaid advises against phone storage. Hardware encryption protects saved keys. A compromised phone can read them during use.",14)
        text("Clear clipboard history. Never enter your bank password here.",14)
        action("Save and open Plaid") {
            val cid = client.text.toString().trim()
            val key = secret.text.toString().trim()
            if (cid.length !in 8..256) client.error = "Paste your Plaid client ID."
            else if (key.length !in 16..256) secret.error = "Paste your Production secret."
            else {
                client.text.clear()
                secret.text.clear()
                sensitive = false
                scroll.removeCallbacks(idleLock)
                setup = false
                token = Plaid.project(cid,key).toString().toByteArray()
                authenticate(Task.LINK)
            }
        }
        action("Cancel",false) { home() }
    }
    private fun failed() {
        home("Could not unlock the hardware vault. Check your screen lock. If the key was lost, revoke access in Plaid before resetting.")
        if (vault.exists()) action("Reset unavailable vault",false) {
            header("Delete local keys?")
            back.isEnabled = true
            text("This permanently removes this phone’s Plaid keys for both views. Revoke connections in Plaid separately.")
            action("Delete local keys",false) {
                if (!busy.get()) try { vault.remove(); home() } catch (_: Exception) { home("Could not reset the vault.") }
            }
            action("Cancel",false) { home() }
        }
    }
    private fun authenticate(next: Task = Task.VIEW) {
        if (busy.get()) return home("Finishing the previous Plaid request. Try again shortly.")
        task = next
        val id = ++generation
        back.isEnabled = true
        header("Unlock with your screen lock")
        try {
            val manager = getSystemService(KeyguardManager::class.java)
            if (!manager.isDeviceSecure) return home("Set a PIN or password in Android Settings first.")
            if (SDK_INT < 30) {
                val intent = manager.createConfirmDeviceCredentialIntent("Mr. Finance","Unlock accounts") ?: return failed()
                legacy = true
                unlock.launch(intent)
                return
            }
            val cipher = vault.prepare(token != null)
            val signal = CancellationSignal()
            prompt = signal
            BiometricPrompt.Builder(this).setTitle("Unlock Mr. Finance")
                .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL).build()
                .authenticate(BiometricPrompt.CryptoObject(cipher),signal,mainExecutor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationError(code: Int, message: CharSequence) {
                            if (generation == id) home(message.toString())
                        }
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (generation != id) return
                            prompt = null
                            if (result.cryptoObject?.cipher !== cipher) return failed()
                            access(cipher)
                        }
                    })
        } catch (_: Exception) { legacy = false; failed() }
    }
    private fun explain(e: Exception) = when ((e as? PlaidFailure)?.reason) {
        "INVALID_API_KEYS","INVALID_CREDENTIALS" -> "Check your client ID and Production secret in Plaid."
        "MERCURY_UNAVAILABLE" -> "Mercury Transactions is unavailable for this project. Check Trial approval."
        "WRONG_BANK" -> "Choose Mercury in Plaid."
        "CHECK_CONNECTION" -> "Check your Plaid dashboard for an active connection before trying again."
        "PRODUCT_NOT_READY" -> "Plaid is preparing transactions. Refresh in a few minutes."
        "ITEM_LOGIN_REQUIRED","PENDING_EXPIRATION","PENDING_DISCONNECT" -> "Tap Manage accounts and sign in to Mercury again."
        "INVALID_FIELD","INVALID_CONFIGURATION","INVALID_ANDROID_PACKAGE_NAME" -> "Check the Android package and publish your Link settings in Plaid."
        "INVALID_ACCESS_TOKEN" -> "Your connection is invalid. Disconnect it in Plaid settings and reconnect."
        "INVALID_PRODUCT","PRODUCTS_NOT_SUPPORTED","ACCESS_NOT_GRANTED" -> "Check production access to Transactions in your Plaid dashboard."
        "LINKED" -> "Disconnect both views before deleting your keys."
        else -> "Could not finish the Plaid request. Check network access and your Plaid project."
    }

    private fun access(cipher: Cipher) {
        val id = ++generation
        val store = vault
        val raw = token
        token = null
        if (!busy.compareAndSet(false,true)) {
            raw?.fill(0)
            return home("A Plaid request is still running. Try again shortly.")
        }
        val session = try { store.open(cipher,raw) } catch (_: Exception) {
            busy.set(false)
            return failed()
        }
            finally { raw?.fill(0) }
        val work = task
        val view = book
        val publicToken = resultToken
        val institution = bank
        resultToken = ""
        bank = ""
        back.isEnabled = false
        header("Checking Plaid…")
        pane.addView(ProgressBar(this))
        fun show(block: () -> Unit) = runOnUiThread {
            if (generation == id && !isDestroyed && !isFinishing) {
                back.isEnabled = true
                try { block() } catch (_: Exception) { linking = false; home("Could not open Plaid. Try again.") }
            }
        }
        Thread {
            try {
                val deadline = android.os.SystemClock.elapsedRealtime() + 90_000
                val api = Plaid(session.state, active = {
                    generation == id && android.os.SystemClock.elapsedRealtime() < deadline
                })
                val connected = api.connected(view)
                when (work) {
                    Task.RESET -> {
                        if (api.connected("Personal") || api.connected("Company")) throw PlaidFailure("LINKED")
                        store.remove()
                        show { home() }
                        return@Thread
                    }
                    Task.REMOVE -> {
                        if (connected) {
                            api.remove(view)
                            session.persist()
                        }
                        show { home(if (connected) "Disconnected." else "No connection for this view.") }
                        return@Thread
                    }
                    Task.LINK -> {
                        val linkToken = api.link(view)
                        if (!connected) session.persist()
                        show {
                            updating = connected
                            val config = LinkTokenConfiguration.Builder().token(linkToken).build()
                            val sdk = LinkSdk.createPlaidLinkSession(applicationContext,config)
                            linking = true
                            link.launch(sdk)
                        }
                        return@Thread
                    }
                    Task.FINISH -> api.exchange(view,publicToken,institution) { session.persist() }
                    Task.VIEW -> if (!connected) {
                        show {
                            header("Connect " + view)
                            text("Select Mercury. Sign in and choose your accounts. Use each login in only one view.")
                            action("Add account with Plaid") { authenticate(Task.LINK) }
                            action("Back",false) { home() }
                        }
                        return@Thread
                    }
                }
                val accounts = api.accounts(view)
                val warnings = mutableListOf<String>()
                val rows = try { api.history(view, accounts) { generation == id } }
                    catch (e: Exception) { warnings.add(explain(e)); emptyList() }
                show { dashboard(accounts,rows,warnings) }
            } catch (e: Exception) {
                val message = explain(e)
                show { home(message) }
            } finally {
                session.close()
                busy.set(false)
            }
        }.start()
    }
    private fun dashboard(accounts: List<Account>, rows: List<Entry>, missing: List<String>) {
        armLock()
        header(book + " accounts")
        for (a in accounts) {
            text(a.title,15,teal,true)
            text(a.balance,23,ink,true)
        }
        action("Refresh") { authenticate() }
        action("Add or manage accounts",false) { authenticate(Task.LINK) }
        action("Lock",false) { home() }
        text("Transactions · Last 30 days",20,ink,true)
        for (warning in missing) text(warning)
        if (rows.isEmpty() && missing.isEmpty()) text("No transactions in this period.")
        fun page(start: Int) {
            val end = minOf(start+40,rows.size)
            for (row in rows.subList(start,end)) {
                text(row.name + "   " + row.amount,16,ink,true)
                text(row.at.take(10) + "  ·  " + row.account + "  ·  " + row.status,14)
            }
            if (end < rows.size) action("Show more",false) { pane.removeViewAt(pane.childCount-1); page(end) }
        }
        page(0)
    }
}
