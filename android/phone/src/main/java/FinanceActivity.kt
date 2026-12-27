package org.moqui.mrfinance

import java.math.BigDecimal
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
    private val vault by lazy { Vault(this) }
    private var page = 0
    private val checks = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var generation = 0
    private var setup = false
    private var token: ByteArray? = null
    private var prompt: CancellationSignal? = null
    private var legacy = false
    private enum class Task { CACHED, VIEW, LINK, FINISH, REMOVE, RESET, SAVE, HOLDINGS }
    private var banks=listOf<Connection>()
    private var selectedBank:String?=null
    private var pendingBankName=""
    private var staleBanks=emptyList<String>()
    private var task = Task.VIEW
    private var linking = false
    private var updating = false
    private var resultToken = ""
    private var bank = ""
    private var pendingSaveTask: String? = null
    private val link = registerForActivityResult(OpenPlaidLink()) { result ->
        if (!linking) {
            AttemptEmitter.end(AttemptEmitter.TASK_LINK_BANK, AttemptEmitter.OUTCOME_FAILED, "session_expired")
            return@registerForActivityResult home("Session expired. Open your accounts again.")
        }
        linking = false
        if (result !is LinkSuccess) {
            AttemptEmitter.end(AttemptEmitter.TASK_LINK_BANK, AttemptEmitter.OUTCOME_FAILED, "plaid_closed")
            return@registerForActivityResult home("Plaid closed. Open your accounts to try again.")
        }
        AttemptEmitter.waitEnd(AttemptEmitter.TASK_LINK_BANK)
        AttemptEmitter.step(AttemptEmitter.TASK_LINK_BANK)
        if (updating) {
            AttemptEmitter.end(AttemptEmitter.TASK_LINK_BANK, AttemptEmitter.OUTCOME_OK)
            authenticate()
        } else {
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
        if (android.os.Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(true)
        scroll = ScrollView(this).apply { setBackgroundColor(Color.rgb(248,249,247)); isFillViewport = true }
        pane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24),dp(26),dp(24),dp(36)) }
        scroll.addView(pane)
        val shell=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        shell.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        dock=LinearLayout(this).apply{setBackgroundColor(Color.WHITE)}
        shell.addView(dock,-1,-2)
        ViewCompat.setOnApplyWindowInsetsListener(shell) { v, w ->
            val b = w.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left,b.top,b.right,b.bottom)
            w
        }
        if (SDK_INT >= 29) scroll.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        scroll.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setContentView(shell)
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
        checks.shutdownNow()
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
            setOnClickListener { org.moqui.mobile.IssueReport.trace(if (primary) "A11" else "A12"); run() }
        }
        pane.addView(button, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(12) })
    }
    private fun header(title: String) {
        page++
        secretInput?.text?.clear()
        secretInput = null
        pane.removeAllViews()
        scroll.scrollTo(0,0)
        dock.removeAllViews();dock.visibility=View.GONE
        pane.setPadding(dp(24),dp(26),dp(24),dp(36))
        val logo = text("  Mr. Finance",23,ink,true)
        val blank = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        blank.setBounds(0,0,dp(46),dp(46))
        logo.setCompoundDrawables(blank,null,null,null)
        logo.post {
            if (logo.isAttachedToWindow) {
                val icon = getDrawable(applicationInfo.icon)
                icon?.setBounds(0,0,dp(46),dp(46))
                logo.setCompoundDrawables(icon,null,null,null)
            }
        }
        logo.gravity = Gravity.CENTER_VERTICAL
        logo.typeface = Typeface.SERIF
        pane.removeView(logo)
        pane.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(logo,LinearLayout.LayoutParams(0,-2,1f))
            addView(org.moqui.mobile.IssueReport.menu(this@FinanceActivity).apply { setTextColor(ink) },dp(48),dp(48))
        })
        text(title,29,ink,true)
    }
    private fun home(error: String = "") {
        generation++
        selectedBank=null;pendingBankName="";banks=emptyList();staleBanks=emptyList()
        reportQuery="";reportMonths=6;reportGroup=0;limit=40;merchant=null;balances=emptyMap();currency="USD";ledger=Ledger();proposed=null;undoLedger=null;filter="";reviewOnly=false;tab="Home";month=java.time.YearMonth.now()
        org.moqui.mobile.IssueReport.stopSharing()
        setup = false
        sensitive = false
        linking = false
        updating = false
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
        val linked = vault.exists()
        header(if (linked) "Unlock your accounts" else "Connect with Plaid")
        if (error.isNotEmpty()) text(error,16,Color.rgb(155,59,35))
        text(book + "  ·  Plaid",17,teal,true)
        if (linked) {
            action("Unlock saved accounts") { authenticate(Task.CACHED) }
            action("Unlock and refresh",false) { authenticate() }
            action("Plaid settings",false) { settings() }
        } else {
            text("Use your own Plaid Trial to see balances and up to two years of transactions on this phone.")
            action("Enter Plaid keys") { connect() }
            action("Set up my Plaid Trial",false) { guide() }
        }
        action("Test hardware vault",false) { checkVault() }
        val next = if (book == "Personal") "Company" else "Personal"
        action("Switch to " + next,false) { book = next; home() }
        val currentPage = page
        checks.execute {
            val origin = getSharedPreferences("finance-link",MODE_PRIVATE).contains("origin")
            val oldTokens = listOf("Personal","Company").mapNotNull { old ->
                val direct = Vault(this,"finance.mercury.v1." + old)
                if (direct.exists()) old to direct else null
            }
            runOnUiThread {
                if (isDestroyed || isFinishing || page != currentPage) return@runOnUiThread
                if (origin) text("Disconnect any previous computer connection separately before linking the same login.",14)
                for ((old,direct) in oldTokens) {
                    text("Revoke your old $old API token in Mercury. It cannot be used with Plaid.",14)
                    action("Delete old $old token from phone",false) {
                        try { direct.remove(); home() } catch (_: Exception) { failed() }
                    }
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
        "WRONG_BANK" -> "The selected bank could not be verified."
        "CHECK_CONNECTION" -> "Check your Plaid dashboard for an active connection before trying again."
        "PRODUCT_NOT_READY" -> "Plaid is preparing transactions. Refresh in a few minutes."
        "ITEM_LOGIN_REQUIRED","PENDING_EXPIRATION","PENDING_DISCONNECT" -> "Tap Manage accounts and sign in again."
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
        val edit=proposed
        proposed=null
        val saveTask = if (work == Task.SAVE) pendingSaveTask.also { pendingSaveTask = null } else null
        val view = book
        val source=selectedBank?:view
        val alias=pendingBankName
        val publicToken = resultToken
        val institution = bank
        resultToken = ""
        bank = ""
        back.isEnabled = false
        header(if (work == Task.VIEW || work==Task.CACHED) "Opening accounts…" else "Checking Plaid…")
        pane.addView(ProgressBar(this))
        fun show(block: () -> Unit) = runOnUiThread {
            if (generation == id && !isDestroyed && !isFinishing) {
                back.isEnabled = true
                try { block() } catch (_: Exception) { linking = false; home("Could not open Plaid. Try again.") }
            }
        }
        Thread {
            var saved: Dashboard? = null
            try {
                val deadline = android.os.SystemClock.elapsedRealtime() + 90_000
                val api = Plaid(session.state, active = {
                    generation == id && android.os.SystemClock.elapsedRealtime() < deadline
                })
                val connections=Connections(session.state,view)
                val connected = api.connected(source)
                var sources=connections.all
                fun present(snapshot:Dashboard,status:String=snapshot.label(),activeLedger:Ledger,errors:List<String> = emptyList()){
                    banks=sources
                    selectedBank=null
                    pendingBankName=""
                    staleBanks=snapshot.stale.orEmpty()
                    balances=snapshot.balances.orEmpty()
                    ledger=activeLedger
                    dashboard(snapshot.accounts,snapshot.rows,errors,status)
                }
                val savedLedger=Ledger.read(session.state,view)
                when (work) {
                    Task.HOLDINGS -> {
                        val copy=checkNotNull(Dashboard.read(session.state,view))
                        saved=copy
                        val bank=sources.single{it.key==source}
                        val positions=api.holdings(source).map{(k,p)->bank.prefix+k to p.copy(account=bank.prefix+p.account)}.toMap()
                        val next=savedLedger.draft()
                        next.holdings.entries.removeAll{it.value.account!=null && bank.owns(it.value.account)}
                        next.holdings.putAll(positions)
                        check(generation==id)
                        next.save(session.state,view)
                        session.persist()
                        show {
                            undoLedger=null
                            present(copy,copy.label()+" · Holdings updated",next)
                        }
                        return@Thread
                    }
                    Task.SAVE -> {
                        val copy=checkNotNull(Dashboard.read(session.state,view))
                        checkNotNull(edit)
                        check(generation==id)
                        edit.save(session.state,view)
                        session.persist()
                        org.moqui.mobile.IssueReport.trace("D01")
                        saveTask?.let {
                            AttemptEmitter.waitEnd(it)
                            AttemptEmitter.step(it)
                            AttemptEmitter.end(it, AttemptEmitter.OUTCOME_OK)
                        }
                        show {
                            balances=copy.balances.orEmpty();undoLedger=savedLedger;ledger=edit
                            dashboard(copy.accounts,copy.rows,emptyList(),copy.label()+" · Saved locally")
                            org.moqui.mobile.IssueReport.trace("U01")
                        }
                        return@Thread
                    }
                    Task.RESET -> {
                        if (api.connected("Personal") || api.connected("Company")) throw PlaidFailure("LINKED")
                        store.remove()
                        show { home() }
                        return@Thread
                    }
                    Task.REMOVE -> {
                        if (connected) {
                            if(source==view && sources.size>1){
                                show{home("Disconnect additional banks from Accounts first.")}
                                return@Thread
                            }
                            connections.disconnect(api,source)
                            session.persist()
                        }
                        show { home(if (connected) "Disconnected." else "No connection for this view.") }
                        return@Thread
                    }
                    Task.LINK -> {
                        AttemptEmitter.start(AttemptEmitter.TASK_LINK_BANK)
                        AttemptEmitter.pointer(AttemptEmitter.TASK_LINK_BANK)
                        AttemptEmitter.waitStart(AttemptEmitter.TASK_LINK_BANK)
                        val linkToken = api.link(source,anyBank=true)
                        AttemptEmitter.waitEnd(AttemptEmitter.TASK_LINK_BANK)
                        AttemptEmitter.step(AttemptEmitter.TASK_LINK_BANK)
                        if (!connected && source==view) session.persist()
                        show {
                            updating = connected
                            val config = LinkTokenConfiguration.Builder().token(linkToken).build()
                            val sdk = LinkSdk.createPlaidLinkSession(applicationContext,config)
                            linking = true
                            AttemptEmitter.waitStart(AttemptEmitter.TASK_LINK_BANK)
                            link.launch(sdk)
                        }
                        return@Thread
                    }
                    Task.FINISH -> {
                        AttemptEmitter.ensureStarted(AttemptEmitter.TASK_LINK_BANK)
                        AttemptEmitter.waitStart(AttemptEmitter.TASK_LINK_BANK)
                        if(source!=view){
                            check(source.startsWith("$view/") && api.connected(view) && alias.isNotBlank())
                            session.state.addProperty("name:$source",alias)
                            session.state.addProperty("select:$source",true)
                        }
                        api.exchange(source,publicToken,institution) { session.persist() }
                        AttemptEmitter.waitEnd(AttemptEmitter.TASK_LINK_BANK)
                        AttemptEmitter.step(AttemptEmitter.TASK_LINK_BANK)
                        AttemptEmitter.end(AttemptEmitter.TASK_LINK_BANK, AttemptEmitter.OUTCOME_OK)
                        sources=Connections(session.state,view).all
                    }
                    Task.CACHED,Task.VIEW -> if (!connected) {
                        show {
                            header("Connect " + view)
                            text("Select your bank. Sign in and choose your accounts. Use each login in only one view.")
                            action("Add account with Plaid") { authenticate(Task.LINK) }
                            action("Back",false) { home() }
                        }
                        return@Thread
                    }
                }
                if (work == Task.VIEW || work == Task.CACHED || work==Task.FINISH) {
                    org.moqui.mobile.IssueReport.trace("L00")
                    saved = try { Dashboard.read(session.state,view) }
                        catch (e: Exception) { org.moqui.mobile.IssueReport.trace("L02"); throw e }
                    org.moqui.mobile.IssueReport.trace("L01")
                    saved?.let { copy ->
                        if(work==Task.CACHED){
                            show { present(copy,activeLedger=savedLedger) }
                            return@Thread
                        }
                        show { present(copy,copy.label()+" · Refreshing…",savedLedger) }
                    }
                }
                AttemptEmitter.start(AttemptEmitter.TASK_REFRESH_ACCOUNTS)
                AttemptEmitter.waitStart(AttemptEmitter.TASK_REFRESH_ACCOUNTS)
                val fresh=Connections(session.state,view).refresh(api,System.currentTimeMillis(),saved)
                if(generation!=id)return@Thread
                org.moqui.mobile.IssueReport.trace("W00")
                fresh.save(session.state,view)
                session.persist()
                org.moqui.mobile.IssueReport.trace("W01")
                AttemptEmitter.waitEnd(AttemptEmitter.TASK_REFRESH_ACCOUNTS)
                AttemptEmitter.step(AttemptEmitter.TASK_REFRESH_ACCOUNTS)
                AttemptEmitter.end(AttemptEmitter.TASK_REFRESH_ACCOUNTS, AttemptEmitter.OUTCOME_OK)
                val updated=Ledger.read(session.state,view)
                show { undoLedger=null;present(fresh,activeLedger=updated) }
            } catch (e: Exception) {
                if(work==Task.SAVE) {
                    org.moqui.mobile.IssueReport.trace("D02")
                    saveTask?.let { AttemptEmitter.end(it, AttemptEmitter.OUTCOME_FAILED, "save_failed") }
                } else if (work == Task.LINK || work == Task.FINISH) {
                    AttemptEmitter.end(AttemptEmitter.TASK_LINK_BANK, AttemptEmitter.OUTCOME_FAILED, AttemptEmitter.plaidReason(e))
                }
                if (AttemptEmitter.isActive(AttemptEmitter.TASK_REFRESH_ACCOUNTS)) {
                    val fallback = if (saved != null) "refresh_unavailable" else "plaid_request_failed"
                    AttemptEmitter.end(AttemptEmitter.TASK_REFRESH_ACCOUNTS, AttemptEmitter.OUTCOME_FAILED, AttemptEmitter.plaidReason(e, fallback))
                }
                val message = if(work==Task.SAVE)"Could not confirm your local change. Unlock and verify it." else explain(e)
                val previous = saved
                show {
                    if (previous == null) home(message)
                    else { selectedBank=null;pendingBankName="";dashboard(previous.accounts,previous.rows,listOf(message),previous.label() + " · Refresh unavailable") }
                }
            } finally {
                session.close()
                busy.set(false)
            }
        }.start()
    }
    private var balances=emptyMap<String,Map<String,String>>()
    private var ledger=Ledger()
    private var month=java.time.YearMonth.now()
    private var currency="USD"
    private var tab="Home"
    private var reportMonths=6
    private var reportQuery=""
    private var reportGroup=0
    private var filter=""
    private var reviewOnly=false
    private var undoLedger:Ledger?=null
    private var proposed:Ledger?=null
    private fun commit(change:(Ledger)->Unit) {
        if(busy.get()) {
            pendingSaveTask?.let { AttemptEmitter.end(it, AttemptEmitter.OUTCOME_FAILED, "busy") }
            pendingSaveTask = null
            text("Refresh is still running. Try again shortly."); return
        }
        val next=ledger.draft()
        change(next)
        proposed=next
        pendingSaveTask?.let { AttemptEmitter.waitStart(it) }
        org.moqui.mobile.IssueReport.trace("I00")
        authenticate(Task.SAVE)
    }
    private fun input(hintText:String,initial:String="",lines:Int=1)=EditText(this).apply {
        hint=hintText
        contentDescription=hintText
        setText(initial)
        isSaveEnabled=false
        setMinLines(lines)
        setSingleLine(lines==1)
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            (if(lines>1) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        pane.addView(this)
    }
    private lateinit var dock: LinearLayout
    private val coral=Color.rgb(180,58,46)
    private var merchant:String?=null
    private var limit=40
    private fun box(parent:LinearLayout=pane,row:Boolean=false,card:Boolean=false):LinearLayout{
        val v=LinearLayout(this)
        v.orientation=if(row) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if(row)v.gravity=Gravity.CENTER_VERTICAL
        if(card){
            v.background=android.graphics.drawable.GradientDrawable().apply{cornerRadius=dp(17).toFloat();setColor(Color.WHITE)}
            v.setPadding(dp(16),dp(12),dp(16),dp(12))
        }
        parent.addView(v,LinearLayout.LayoutParams(-1,-2).apply{if(card)topMargin=dp(12)})
        return v
    }
    private fun label(parent:LinearLayout,s:String,size:Int=15,c:Int=ink,bold:Boolean=false,flex:Boolean=false):TextView{
        val v=TextView(this)
        v.text=s;v.textSize=size.toFloat();v.setTextColor(c)
        v.typeface=Typeface.create(if(bold)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
        v.setPadding(0,dp(4),0,dp(4))
        parent.addView(v,if(flex)LinearLayout.LayoutParams(0,-2,1f) else LinearLayout.LayoutParams(-2,-2))
        return v
    }
    private fun tap(v:View,run:()->Unit){
        v.minimumHeight=dp(48);v.isFocusable=true;v.filterTouchesWhenObscured=true
        v.setOnClickListener{run()}
        val a=obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        v.foreground=a.getDrawable(0);a.recycle()
    }
    private fun line(parent:LinearLayout,left:String,right:String,c:Int=ink,run:(()->Unit)?=null){
        val v=box(parent,true)
        label(v,left,15,ink,true,true)
        label(v,right,15,c,true)
        if(run!=null){label(v,"  ›",19,gray);tap(v,run)}
    }
    private fun money(n:BigDecimal):String{
        val fmt=java.text.NumberFormat.getCurrencyInstance(java.util.Locale.US)
        val unit=runCatching{java.util.Currency.getInstance(currency)}.getOrNull()?:return "$n $currency"
        fmt.currency=unit
        fmt.maximumFractionDigits=unit.defaultFractionDigits.coerceIn(0,4)
        fmt.minimumFractionDigits=fmt.maximumFractionDigits
        return fmt.format(n)
    }
    private fun track(parent:LinearLayout,used:BigDecimal,total:BigDecimal){
        val p=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal)
        p.max=1000
        p.progress=if(total.signum()>0)(used.toDouble()/total.toDouble()*1000).toInt().coerceIn(0,1000) else if(used.signum()>0)1000 else 0
        p.progressTintList=android.content.res.ColorStateList.valueOf(if(used>total)coral else teal)
        parent.addView(p,-1,dp(14))
    }
    private fun nav(redraw:()->Unit){
        dock.removeAllViews();dock.visibility=View.VISIBLE
        val icons=listOf("M3 10L12 3L21 10V21H15V14H9V21H3Z","M2 8L12 3L22 8ZM5 11V18M12 11V18M19 11V18M2 21H22",
            "M2 5H22V19H2ZM2 10H22M6 15H10","M4 21V13H7V21ZM10 21V4H13V21ZM16 21V9H19V21Z","M3 5L9 3L15 6L21 4V19L15 21L9 18L3 20ZM9 3V18M15 6V21")
        listOf("Home","Accounts","Transactions","Cash flow","Budget").forEachIndexed{i,name->
            val active=tab==name
            val tint=if(active)teal else gray
            val cell=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;isSelected=active}
            val glyph=androidx.core.graphics.PathParser.createPathFromPathData(icons[i])
            val paint=android.graphics.Paint(1).apply{color=tint;style=android.graphics.Paint.Style.STROKE;strokeWidth=if(active)2.4f else 1.6f;strokeJoin=android.graphics.Paint.Join.ROUND}
            cell.addView(object:View(this){
                override fun onDraw(c:android.graphics.Canvas){
                    c.scale(width/24f,height/24f);c.drawPath(glyph,paint)
                }
            },dp(22),dp(22))
            label(cell,if(i==0)"Dashboard" else name,10,tint,active).apply{
                gravity=Gravity.CENTER;maxLines=1;layoutParams.width=-1
                setAutoSizeTextTypeUniformWithConfiguration(8,11,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            }
            tap(cell){tab=name;filter="";merchant=null;limit=40;reviewOnly=false;redraw()}
            dock.addView(cell,LinearLayout.LayoutParams(0,dp(66),if(i==2)1.35f else 1f))
        }
    }
    private fun chart(parent:LinearLayout,values:List<BigDecimal>,bars:Boolean=false){
        if(values.size<2)return
        val hi=if(bars) values.maxOrNull()!!.max(BigDecimal.ZERO) else values.maxOrNull()!!
        val lo=if(bars) values.minOrNull()!!.min(BigDecimal.ZERO) else values.minOrNull()!!
        val span=(hi-lo).toFloat().coerceAtLeast(.01f)
        val paint=android.graphics.Paint(1)
        parent.addView(object:View(this){
            override fun onDraw(c:android.graphics.Canvas){
                fun y(n:BigDecimal)=dp(7)+(hi-n).toFloat()/span*(height-dp(14))
                val base=if(bars)y(BigDecimal.ZERO) else height-dp(7).toFloat()
                paint.color=Color.LTGRAY;paint.strokeWidth=1f
                c.drawLine(0f,base,width.toFloat(),base,paint)
                if(bars){
                    val slot=width.toFloat()/values.size
                    values.forEachIndexed{i,n->
                        paint.color=if(n.signum()<0)coral else teal
                        c.drawRoundRect((i+.19f)*slot,minOf(y(n),base),(i+.81f)*slot,maxOf(y(n),base),5f,5f,paint)
                    }
                }else{
                    val path=android.graphics.Path()
                    values.forEachIndexed{i,n->if(i==0)path.moveTo(0f,y(n)) else path.lineTo(i.toFloat()*width/values.lastIndex,y(n))}
                    paint.color=teal;paint.strokeWidth=dp(2).toFloat();paint.style=android.graphics.Paint.Style.STROKE
                    c.drawPath(path,paint)
                    path.lineTo(width.toFloat(),height.toFloat());path.lineTo(0f,height.toFloat());path.close()
                    paint.style=android.graphics.Paint.Style.FILL
                    paint.shader=android.graphics.LinearGradient(0f,0f,0f,height.toFloat(),0x3500675c,0x0000675c,android.graphics.Shader.TileMode.CLAMP)
                    c.drawPath(path,paint);paint.shader=null
                }
            }
        },-1,dp(108))
    }
    private fun numberInput(title:String,initial:BigDecimal?=null):EditText{
        label(pane,"$title · $currency",14,gray)
        return input(title,initial?.toPlainString().orEmpty()).apply{
            inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
    }
    private fun EditText.amount():BigDecimal{
        val value=text.toString().trim()
        require(value.matches(Regex("[0-9]{1,15}([.][0-9]{1,8})?")))
        return value.toBigDecimal()
    }
    private fun selector(names:List<String>,selected:Int=0)=Spinner(this).apply{
        adapter=ArrayAdapter(this@FinanceActivity,android.R.layout.simple_spinner_dropdown_item,names)
        isSaveEnabled=false
        setSelection(selected.coerceAtLeast(0))
        pane.addView(this,-1,dp(52))
    }
    private fun <T> validate(read:()->T,save:(T)->Unit){
        val item=runCatching(read).getOrElse{
            Toast.makeText(this,"Check the name, amounts and date.",Toast.LENGTH_LONG).show()
            return
        }
        save(item)
    }
    private fun goals(accounts:List<Account>,redraw:()->Unit){
        val now=java.time.YearMonth.now()
        val list=ledger.goals.filterValues{it.currency==currency}
        val available=accounts.filter{it.balance.endsWith(" $currency") && it.type in listOf("depository","loan","credit","investment","brokerage")}
        fun edit(id:String=java.util.UUID.randomUUID().toString(),old:Goal?=null){
            header(old?.name?:"New goal")
            val name=input("Goal name",old?.name.orEmpty())
            val choices=available.filter{a->list.none{it.key!=id && it.value.account==a.id}}
            label(pane,"Track savings or pay down a debt",14,gray)
            val source=selector(listOf("Enter progress manually")+choices.map{it.title},choices.indexOfFirst{it.id==old?.account}+1)
            val target=numberInput("Target",old?.target)
            val saved=numberInput("Already saved",old?.saved?:BigDecimal.ZERO)
            val due=input("Target month (YYYY-MM)",old?.due?:now.plusMonths(12).toString())
            source.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
                override fun onNothingSelected(parent:AdapterView<*>){}
                override fun onItemSelected(parent:AdapterView<*>,view:View?,position:Int,rowId:Long){
                    saved.isEnabled=position==0
                    val debt=choices.getOrNull(position-1)?.type in listOf("credit","loan")
                    target.hint=if(debt)"Starting debt" else "Target"
                }
            }
            text("Linked goals use the full account balance. For a loan or credit card, enter the starting debt. No money moves.",14)
            action("Save goal"){
                validate({
                    val account=choices.getOrNull(source.selectedItemPosition-1)
                    val goal=Goal(name.text.toString().trim(),currency,target.amount(),if(account==null)saved.amount() else BigDecimal.ZERO,
                        java.time.YearMonth.parse(due.text.toString().trim()).toString(),account?.id,account?.type in listOf("credit","loan"))
                    require(goal.name.isNotEmpty() && goal.target.signum()>0)
                    goal
                }){goal->commit{it.goals[id]=goal}}
            }
            if(old!=null)action("Remove goal",false){commit{it.goals.remove(id)}}
            action("Cancel",false,redraw)
        }
        if(list.isEmpty())label(box(card=true),"Set a savings target or track a debt payoff.",17,ink,true)
        for((id,g) in list){
            val card=box(card=true)
            line(card,g.name,g.due,teal){edit(id,g)}
            val current=g.progress(accounts)
            if(current==null){label(card,"Linked balance unavailable",14,gray);continue}
            label(card,money(current)+" of "+money(g.target),20,ink,true)
            track(card,current,g.target)
            label(card,when{
                current>=g.target->"Goal reached"
                java.time.YearMonth.parse(g.due)<now->"Past target month · "+money(g.target-current)+" left"
                else->money(g.monthly(current,now))+" per month"
            },14,teal)
            label(card,accounts.find{it.id==g.account}?.title?:"Manual progress",13,gray)
        }
        action("Add goal"){edit()}
    }

    private fun manualAssets(redraw:()->Unit){
        val now=java.time.YearMonth.now()
        fun edit(id:String=java.util.UUID.randomUUID().toString(),old:ManualAsset?=null){
            header("Property, cash or debt")
            val name=input("Name",old?.name.orEmpty())
            val amount=numberInput("Current value",old?.at(now)?.abs())
            val debt=CheckBox(this).apply{setText("Debt or liability");isChecked=old?.debt==true;isEnabled=old==null}
            pane.addView(debt)
            text("Only add assets and debts missing from linked accounts. This updates the current month.",14)
            action("Save balance"){
                validate({
                    val title=name.text.toString().trim()
                    require(title.isNotBlank())
                    ManualAsset(title,currency,debt.isChecked,old?.values.orEmpty()+(now.toString() to amount.amount()))
                }){item->commit{it.assets[id]=item}}
            }
            if(old!=null)action("Remove from all months",false){commit{it.assets.remove(id)}}
            action("Cancel",false,redraw)
        }
        val saved=ledger.assets.filterValues{it.currency==currency}
        if(saved.isNotEmpty()){
            val card=box(card=true)
            label(card,"Manual balances",17,ink,true)
            for((id,item) in saved)line(card,item.name,item.at(now)?.let(::money)?:"Unavailable"){edit(id,item)}
        }
        action("Add asset or debt",false){edit()}
    }

    private fun investments(accounts:List<Account>,redraw:()->Unit){
        val list=ledger.holdings.filterValues{it.currency==currency}
        val card=box(card=true)
        val total=list.values.sumOf{it.value}
        label(card,"Tracked holdings · $currency",15,gray)
        label(card,money(total),28,ink,true)
        if(list.isNotEmpty() && list.values.all{it.cost!=null}){
            val gain=total-list.values.sumOf{it.cost!!}
            line(card,"Unrealized gain",money(gain),if(gain.signum()<0)coral else teal)
        }
        label(card,"Net worth uses account balances only. Holdings show the breakdown separately.",13,gray)
        fun edit(id:String=java.util.UUID.randomUUID().toString(),old:Position?=null){
            header("Manual holding")
            val name=input("Symbol or name",old?.name.orEmpty())
            val quantity=input("Units",old?.units?.toPlainString().orEmpty())
            val price=numberInput("Price per unit",old?.let{it.value.divide(it.units,8,java.math.RoundingMode.HALF_UP).stripTrailingZeros()})
            val basis=numberInput("Total cost (optional)",old?.cost)
            action("Save holding"){
                validate({
                    val units=quantity.amount()
                    val symbol=name.text.toString().trim()
                    require(units.signum()>0 && symbol.isNotEmpty())
                    Position(symbol,currency,units,units*price.amount(),if(basis.text.isBlank())null else basis.amount(),null,java.time.LocalDate.now().toString())
                }){p->commit{it.holdings[id]=p}}
            }
            if(old!=null)action("Remove holding",false){commit{it.holdings.remove(id)}}
            action("Cancel",false,redraw)
        }
        for((id,p) in list.entries.sortedByDescending{it.value.value}){
            val row=box(card=true)
            val modify:(()->Unit)?=if(p.account==null)({edit(id,p)}) else null
            line(row,p.name,money(p.value),ink,modify)
            if(total.signum()>0 && list.values.all{it.value.signum()>=0}){
                track(row,p.value,total)
                label(row,p.value.multiply(100.toBigDecimal()).divide(total,1,java.math.RoundingMode.HALF_UP).toPlainString()+"% of portfolio",13,gray)
            }
            label(row,"${p.units} units · ${p.date}",13,gray)
            label(row,if(p.account==null)"Manual" else accounts.find{it.id==p.account}?.title?:"Linked holding",13,gray)
            p.cost?.let{line(row,"Gain / loss",money(p.value-it),if(p.value<it)coral else teal)}
        }
        action("Add holding",false){edit()}
        action("Sync holdings with Plaid",false){
            header("Sync investments")
            text("Requires Investments access for this connection. Your Plaid project may incur charges. Sync replaces linked holdings and keeps manual entries.")
            if(banks.size<=1)action("Sync now"){authenticate(Task.HOLDINGS)}
            else banks.forEach{bank->action("Sync "+bank.name){selectedBank=bank.key;authenticate(Task.HOLDINGS)}}
            action("Cancel",false,redraw)
        }
    }

    private fun calendar(rows:List<Entry>,redraw:()->Unit){
        val bills=ledger.bills.filterValues{it.currency==currency}
        val periods=linkedMapOf(0 to "Monthly",7 to "Weekly",14 to "Every two weeks",365 to "Yearly")
        fun edit(id:String=java.util.UUID.randomUUID().toString(),old:Bill?=null){
            header("Recurring payment")
            val name=input("Merchant",old?.name.orEmpty())
            val amount=numberInput("Payment",old?.amount)
            val date=input("First due date (YYYY-MM-DD)",old?.first?:month.atDay(1).toString())
            val frequency=selector(periods.values.toList(),periods.keys.indexOf(old?.interval?:0))
            action("Save payment"){
                validate({
                    val item=Bill(name.text.toString().trim(),currency,amount.amount(),java.time.LocalDate.parse(date.text.toString().trim()).toString(),
                        periods.keys.elementAt(frequency.selectedItemPosition))
                    require(item.name.isNotEmpty() && item.amount.signum()>0)
                    item
                }){bill->commit{it.bills[id]=bill}}
            }
            if(id in bills)action("Remove payment",false){commit{it.bills.remove(id)}}
            action("Cancel",false,redraw)
        }
        val dates=bills.flatMap{(id,bill)->bill.dates(month).map{it to id}}.sortedBy{it.first}
        val card=box(card=true)
        label(card,"Scheduled payments",15,gray)
        label(card,money(dates.sumOf{bills.getValue(it.second).amount}),26,ink,true)
        label(card,"Forecast only. Posted transactions determine spending.",13,gray)
        for((date,items) in dates.groupBy{it.first}){
            val day=box(card=true)
            label(day,date.format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d")),14,gray)
            for((_,id) in items){
                val b=bills.getValue(id)
                line(day,b.name,money(b.amount),ink){edit(id,b)}
            }
        }
        action("Add recurring payment"){edit()}
        val candidates=rows.filter{it.status=="Posted" && it.amount.endsWith(" $currency") && it.amount.startsWith("-") &&
            ledger.choice(it)?.excluded!=true && it.name.isNotBlank()}.groupBy{it.name}
        val suggestions=candidates.filter{(name,items)->items.map{it.at.take(7)}.distinct().size>=3 &&
            bills.values.none{it.name.equals(name,true)}}
        if(suggestions.isNotEmpty()){
            val possible=box(card=true)
            label(possible,"Review possible subscriptions",16,ink,true)
            label(possible,"Confirm the schedule before adding a forecast.",13,gray)
            for((name,items) in suggestions.entries.take(limit)){
                val recent=items.maxBy{it.at}
                val amount=recent.amount.substringBefore(" ").toBigDecimalOrNull()?.abs()?:continue
                line(possible,name,money(amount),teal){edit(old=Bill(name,currency,amount,recent.at,0))}
            }
        }
    }

    private fun reports(rows:List<Entry>,redraw:()->Unit){
        val spans=listOf(1,3,6,12,24)
        val options=box(row=true)
        for(n in spans){
            val option=label(options,"${n}M",14,if(reportMonths==n)teal else gray,true,true)
            option.gravity=Gravity.CENTER
            option.isSelected=reportMonths==n
            tap(option){reportMonths=n;redraw()}
        }
        val query=input("Merchant, category, note or account",reportQuery)
        action("Apply filter",false){reportQuery=query.text.toString().trim();redraw()}
        val from=month.minusMonths(reportMonths-1L)
        val report=ledger.report(rows,from,month,currency,reportQuery)
        val totals=report.totals
        val card=box(card=true)
        label(card,"$from – $month · Posted",14,gray)
        label(card,money(totals.income-totals.spent),26,ink,true)
        if(reportMonths>1)chart(card,report.trend.map{it.second},true)
        line(card,"Income",money(totals.income),teal)
        line(card,"Spending",money(totals.spent))
        if(totals.income.signum()>0)line(card,"Savings rate",((totals.income-totals.spent)*100.toBigDecimal()).divide(totals.income,1,java.math.RoundingMode.HALF_UP).toPlainString()+"%")
        label(card,"Only saved transactions count. Missing months can appear empty. Filters match whole transactions, including splits.",13,gray)
        val groups=listOf("Category" to totals.spending,"Merchant" to report.byMerchant,"Account" to report.byAccount)
        val tabs=box(row=true)
        groups.forEachIndexed{i,pair->
            val item=label(tabs,pair.first,14,if(reportGroup==i)teal else gray,true,true)
            item.gravity=Gravity.CENTER
            tap(item){reportGroup=i;redraw()}
        }
        val details=box(card=true)
        val entries=groups[reportGroup].second.entries.sortedByDescending{it.value}
        if(entries.isEmpty())label(details,"No spending in this selection",14,gray)
        entries.take(limit).forEach{(name,value)->
            line(details,name,money(value))
            if(totals.spent.signum()>0)track(details,value,totals.spent)
        }
        if(entries.size>limit)action("Show more",false){limit+=40;redraw()}
    }

    private fun dashboard(accounts:List<Account>,rows:List<Entry>,missing:List<String>,status:String=""){
        armLock();page++
        pane.removeAllViews();scroll.scrollTo(0,0)
        pane.setPadding(dp(14),dp(6),dp(14),dp(26))
        fun redraw()=dashboard(accounts,rows,missing,status)
        nav(::redraw)
        val top=box(row=true)
        label(top,book,14,teal,true).also{it.gravity=Gravity.CENTER;tap(it){home()}}
        label(top,if(tab=="Home")"Dashboard" else tab,18,ink,true,true).gravity=Gravity.CENTER
        top.addView(org.moqui.mobile.IssueReport.menu(this).apply{setTextColor(ink)},dp(48),dp(48))
        if(status.isNotEmpty())label(pane,status,12,gray)
        staleBanks.forEach{label(pane,"Refresh failed · $it",14,coral)}
        missing.forEach{label(pane,it,14,coral)}
        val currencies=(rows.map{it.amount}+accounts.map{it.balance}).map{it.substringAfter(" ","")}.filter{it.isNotBlank()}.plus(ledger.holdings.values.map{it.currency}+ledger.goals.values.map{it.currency}+ledger.bills.values.map{it.currency}+ledger.assets.values.map{it.currency}).distinct()
        if(currencies.isNotEmpty() && currency !in currencies)currency=currencies.first()
        val subset=rows.filter{it.at.startsWith("$month-") && it.amount.endsWith(" $currency")}
        val summary=ledger.calculate(rows,month,currency)
        val key="$month $currency"
        val plan=ledger.plans[key]
        val zero=BigDecimal.ZERO
        val assigned=plan?.limits?.values?.fold(zero,BigDecimal::add)?:zero
        val period=month.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy"))
        fun transactions(category:String="",review:Boolean=false,all:String?=null){
            tab="Transactions";filter=category;reviewOnly=review;merchant=all;limit=40;redraw()
        }
        val dates=box(row=true)
        fun step(symbol:String,desc:String,change:()->Unit){
            label(dates,symbol,24,teal,true).apply{
                gravity=Gravity.CENTER;minimumWidth=dp(48);contentDescription=desc
                tap(this){change();limit=40;redraw()}
            }
        }
        val dated=tab !in listOf("Accounts","Investments","Goals","Review") && merchant==null
        if(dated)step("‹","Previous month"){month=month.minusMonths(1)}
        label(dates,if(dated)period else if(merchant!=null || tab=="Review")"All months" else "Current balances",16,ink,true,true).apply{
            gravity=Gravity.CENTER
            if(dated)tap(this){month=java.time.YearMonth.now();redraw()}
        }
        if(currencies.size>1)label(dates,"$currency ▾",13,teal,true).apply{
            gravity=Gravity.CENTER;tap(this){currency=currencies[(currencies.indexOf(currency)+1)%currencies.size];redraw()}
        }
        if(dated)step("›","Next month"){month=month.plusMonths(1)}
        fun visit(destination:String){
            tab=destination;limit=40;filter="";merchant=null;reviewOnly=false;redraw()
        }
        when(tab){
            "Goals"->goals(accounts,::redraw)
            "Investments"->investments(accounts,::redraw)
            "Recurring"->calendar(rows,::redraw)
            "Reports"->reports(rows,::redraw)
        }
        if(tab=="Home" || tab=="Review"){
            val pairs=ledger.matches(rows,currency)
            if(tab=="Review"){
                if(pairs.isEmpty())label(box(card=true),"No more possible matches",16,teal,true)
                pairs.take(10).forEach{pair->
                    val card=box(card=true)
                    label(card,if(pair.transfer)"Possible transfer" else "Possible duplicate",16,ink,true)
                    for(r in listOf(pair.first,pair.second)){
                        line(card,r.name,r.amount)
                        label(card,r.at+" · "+r.account,13,gray)
                    }
                    fun exclude(items:List<Entry>){
                        commit{next->items.forEach{r->
                            next.edits[r.id!!]=(ledger.choice(r)?:Decision("")).copy(excluded=true)
                        }}
                    }
                    if(pair.transfer)line(card,"Exclude both as transfer","Confirm",teal){exclude(listOf(pair.first,pair.second))}
                    else{
                        line(card,"Exclude first","Confirm",teal){exclude(listOf(pair.first))}
                        line(card,"Exclude second","Confirm",teal){exclude(listOf(pair.second))}
                    }
                    line(card,"Keep both","Dismiss",gray){commit{it.dismissed.add(pair.key)}}
                }
            }else{
                val upcoming=ledger.bills.values.filter{it.currency==currency}.flatMap{b->b.dates(month).map{it to b}}
                    .filter{it.first>=java.time.LocalDate.now()}.minByOrNull{it.first}
                val remaining=assigned+ledger.carry(rows,month,currency).values.sumOf{it}-summary.spent
                if(pairs.isNotEmpty() || upcoming!=null || plan!=null && remaining<zero || staleBanks.isNotEmpty()){
                    val attention=box(card=true)
                    label(attention,"Needs attention",16,ink,true)
                    if(staleBanks.isNotEmpty())line(attention,"Check connections","Accounts",coral){visit("Accounts")}
                    if(pairs.isNotEmpty())line(attention,"Possible matches","Review",teal){visit("Review")}
                    if(plan!=null && remaining<zero)line(attention,"Over budget",money(-remaining),coral){visit("Budget")}
                    if(upcoming!=null)line(attention,upcoming.second.name+" · "+upcoming.first,money(upcoming.second.amount),teal){visit("Recurring")}
                }
            }
        }
        if(tab=="Home" || tab=="Accounts"){
            val hasManual=ledger.assets.values.any{it.currency==currency}
            val linked=Dashboard.net(accounts)
            val net=linked?.let{values->
                (values[currency]?.toBigDecimalOrNull()?:if(hasManual)zero else null)?.plus(ledger.adjustment(currency,java.time.YearMonth.now()))
            }
            val worth=box(card=true)
            line(worth,"Net worth",if(hasManual)"Combined · $currency" else "Linked · $currency",gray){tab="Accounts";redraw()}
            label(worth,net?.let(::money)?:"Unavailable",29,ink,true)
            val series=balances.toSortedMap().mapNotNull{(m,v)->v[currency]?.toBigDecimalOrNull()?.let{m to it+ledger.adjustment(currency,java.time.YearMonth.parse(m))}}.takeLast(12)
            if(series.size>=2){
                val change=series.last().second-series.first().second
                label(worth,"${money(change)}   ·   ${series.first().first} – ${series.last().first}",13,if(change.signum()<0)coral else teal)
                chart(worth,series.map{it.second})
            }else label(worth,"Monthly history starts with two saved balances.",13,gray)
            if(tab=="Home"){
                val shortcuts=box(card=true)
                for(names in listOf(listOf("Goals","Investments"),listOf("Reports","Recurring"))){
                    val row=box(shortcuts,true)
                    names.forEach{name->
                        val item=label(row,name,15,teal,true,true)
                        item.gravity=Gravity.CENTER
                        tap(item){visit(name)}
                    }
                }
            }
            if(tab=="Accounts"){
                line(box(card=true),"Investments","Portfolio",teal){visit("Investments")}
                accounts.filter{it.balance.endsWith(" $currency")}.groupBy{it.type?:"Other"}.forEach{(type,list)->
                    val group=box(card=true)
                    label(group,type.replaceFirstChar{it.uppercase()},17,ink,true)
                    for(a in list)line(group,a.title,a.balance){transactions(a.title)}
                }
                manualAssets(::redraw)
                if(series.isNotEmpty()){
                    val history=box(card=true)
                    label(history,"Monthly balances",17,ink,true)
                    series.reversed().forEach{(m,value)->line(history,m,money(value))}
                }
                val linkedBanks=box(card=true)
                label(linkedBanks,"Connections",17,ink,true)
                for(bank in banks){
                    line(linkedBanks,bank.name,"Manage",teal){
                        header(bank.name)
                        text("Select accounts or sign in again for this connection.")
                        action("Manage accounts"){selectedBank=bank.key;authenticate(Task.LINK)}
                        if(bank.key!=book){
                            action("Disconnect",false){
                                header("Disconnect "+bank.name+"?")
                                text("This revokes the connection and removes its transactions, linked goals and holdings. Historical net worth snapshots remain.")
                                action("Confirm disconnect"){selectedBank=bank.key;authenticate(Task.REMOVE)}
                                action("Cancel",false,::redraw)
                            }
                        }
                        action("Back",false,::redraw)
                    }
                }
                action("Add another bank"){
                    header("Add another bank")
                    text("Connect a different login to $book. Linking the same accounts twice can duplicate balances and consume another Plaid slot.")
                    val name=input("Bank nickname")
                    action("Continue to Plaid"){
                        val value=name.text.toString().trim()
                        if(value.length !in 1..32 || banks.any{it.name.equals(value,true)})name.error="Choose a unique name up to 32 characters."
                        else{
                            selectedBank=book+"/"+java.util.UUID.randomUUID()
                            pendingBankName=value
                            authenticate(Task.LINK)
                        }
                    }
                    action("Cancel",false,::redraw)
                }
            }
        }
        if(tab=="Home" || tab=="Cash flow"){
            if(tab=="Home"){
                val review=box(card=true)
                line(review,"Transactions",if(summary.review>0)"${summary.review} to review" else "View all",teal){transactions(review=summary.review>0)}
                subset.sortedByDescending{it.at}.take(3).forEach{r->line(review,r.name,r.amount.substringBefore(' ').toBigDecimalOrNull()?.let(::money)?:r.amount,gray){transactions(r.name)}}
                if(subset.isEmpty())label(review,"No transactions for $period",14,gray)
            }
            val flow=box(card=true)
            line(flow,"Cash flow",period,gray){tab="Cash flow";redraw()}
            val net=summary.income-summary.spent
            label(flow,money(net),28,if(net.signum()<0)coral else teal,true)
            val history=(5L downTo 0L).map{month.minusMonths(it)}.filter{m->rows.any{it.at.startsWith("$m-") && it.status=="Posted" && it.amount.endsWith(" $currency")}}
                .map{it to ledger.calculate(rows,it,currency)}
            if(tab=="Cash flow" && history.size>1){
                chart(flow,history.map{it.second.income-it.second.spent},true)
                val months=box(flow,true)
                history.forEach{label(months,it.first.format(java.time.format.DateTimeFormatter.ofPattern("MMM")),12,gray,false,true).gravity=Gravity.CENTER}
            }
            line(flow,"Income",money(summary.income),teal)
            line(flow,"Expenses",money(summary.spent),coral)
            label(flow,"Posted only · Pending spend ${money(summary.pending)}",12,gray)
            if(tab=="Home"){
                val b=box(card=true)
                val available=assigned+ledger.carry(rows,month,currency).values.sumOf{it}
                line(b,"Budget",if(plan==null)"Create" else "${money(available-summary.spent)} left",teal){tab="Budget";redraw()}
                if(plan!=null)track(b,summary.spent,available)
            }else{
                label(flow,"Unreviewed credits count as income. Categorize refunds to offset spending.",13,gray)
                val months=box(card=true)
                label(months,"Monthly net",17,ink,true)
                history.reversed().forEach{(m,t)->line(months,m.toString(),money(t.income-t.spent)){month=m;transactions()}}
            }
            if(summary.spending.isNotEmpty()){
                val spending=box(card=true)
                label(spending,"Spending by category",17,ink,true)
                summary.spending.entries.sortedByDescending{it.value}.forEach{(name,amount)->
                    line(spending,name,money(amount)){transactions(name)}
                    track(spending,amount,summary.spent)
                }
            }
            if(tab=="Cash flow")line(box(card=true),"Reports","Explore",teal){visit("Reports")}
            val repeat=rows.filter{it.status=="Posted" && it.amount.endsWith(" $currency") && it.amount.startsWith("-") && ledger.choice(it)?.excluded!=true}
                .groupBy{it.name}.filter{(name,items)->name.isNotBlank() && items.map{it.at.take(7)}.distinct().size>=3}
            if(repeat.isNotEmpty()){
                val recurring=box(card=true)
                label(recurring,"Possible recurring charges",17,ink,true)
                repeat.forEach{(name,items)->line(recurring,name,items.maxBy{it.at}.at,gray){transactions(name,all=name)}}
            }
        }
        if(tab=="Transactions"){
            val query=input("Search merchants, accounts or categories",filter)
            val controls=box(row=true)
            fun search(){
                filter=query.text.toString().trim()
                if (filter.isNotEmpty() || reviewOnly) {
                    AttemptEmitter.start(AttemptEmitter.TASK_FIND_TRANSACTION)
                    AttemptEmitter.input(AttemptEmitter.TASK_FIND_TRANSACTION)
                }
                limit=40;redraw()
            }
            query.imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            query.setOnEditorActionListener{_,id,_->if(id==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH){search();true}else false}
            label(controls,if(reviewOnly)"Show all" else "Needs review",14,teal,true,true).also{it.gravity=Gravity.CENTER_VERTICAL;tap(it){reviewOnly=!reviewOnly;search()}}
            label(controls,"Search",14,teal,true).also{it.gravity=Gravity.CENTER;tap(it){search()}}
            val visible=rows.filter{r->
                val d=ledger.choice(r)
                (merchant!=null || r.at.startsWith("$month-")) && r.amount.endsWith(" $currency") &&
                (!reviewOnly || d==null && r.status=="Posted") &&
                listOf(r.name,r.account,d?.category?:"Uncategorized",d?.split.orEmpty(),d?.note.orEmpty(),r.status).any{it.contains(filter,true)}
            }.sortedByDescending{it.at}
            if (filter.isNotEmpty() || reviewOnly) {
                AttemptEmitter.search("transactions", visible.size, false)
            }
            if(visible.isEmpty())label(box(card=true),"No matching transactions",16,gray)
            visible.take(limit).groupBy{it.at}.forEach{(date,items)->
                val daily=box(card=true)
                val total=items.filter{it.status=="Posted" && ledger.choice(it)?.excluded!=true}.sumOf{it.amount.substringBefore(' ').toBigDecimalOrNull()?:zero}
                val dayLabel=runCatching{java.time.LocalDate.parse(date).format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy"))}.getOrDefault(date)
                line(daily,dayLabel,if(visible.size>limit && date==visible[limit].at)"…" else money(total),gray)
                items.forEach{r->
                    val old=ledger.choice(r)
                    val row=box(daily,true)
                    val badge=label(row,r.name.trim().take(1).uppercase(),14,teal,true)
                    badge.gravity=Gravity.CENTER
                    badge.background=android.graphics.drawable.GradientDrawable().apply{shape=android.graphics.drawable.GradientDrawable.OVAL;setColor(Color.rgb(226,241,236))}
                    badge.layoutParams=LinearLayout.LayoutParams(dp(32),dp(32)).apply{marginEnd=dp(10)}
                    val name=box(row)
                    name.layoutParams=LinearLayout.LayoutParams(0,-2,1f)
                    label(name,r.name,16,ink,true)
                    val tag=if(r.suggested!=null && r.id !in ledger.edits && r.name.lowercase() !in ledger.rules)"Auto · "+r.suggested else if(old?.excluded==true)"Excluded" else if(r.status=="Pending")"Pending" else old?.category?:"Review"
                    label(name,"$tag · ${r.account}",12,gray)
                    val amount=r.amount.substringBefore(' ').toBigDecimalOrNull()
                    label(row,amount?.let(::money)?:r.amount,15,if(amount!=null && amount>zero)teal else ink,true)
                    tap(row) detail@{
                            if (AttemptEmitter.isActive(AttemptEmitter.TASK_FIND_TRANSACTION)) {
                                AttemptEmitter.pointer(AttemptEmitter.TASK_FIND_TRANSACTION)
                                AttemptEmitter.step(AttemptEmitter.TASK_FIND_TRANSACTION)
                                AttemptEmitter.end(AttemptEmitter.TASK_FIND_TRANSACTION, AttemptEmitter.OUTCOME_OK)
                            }
                            val id=r.id ?: return@detail text("Refresh once to enable edits.").let{}
                            AttemptEmitter.start(AttemptEmitter.TASK_CATEGORIZE)
                            AttemptEmitter.pointer(AttemptEmitter.TASK_CATEGORIZE)
                            header(r.name);text(r.amount+" · "+r.at+" · "+r.status)
                            val category=input("Category or Income",old?.category.orEmpty())
                            val note=input("Note",old?.note.orEmpty())
                            val split=input("Second category (optional)",old?.split.orEmpty())
                            val part=input("Amount for second category",old?.portion?.toPlainString().orEmpty())
                            val exclude=CheckBox(this).apply { setText("Transfer or excluded");isChecked=old?.excluded==true }
                            pane.addView(exclude)
                            action("Save decision") save@{
                                val name=category.text.toString().trim()
                                val second=split.text.toString().trim()
                                val amount=part.text.toString().toBigDecimalOrNull()?:zero
                                if((name.isBlank() && !exclude.isChecked) || (second.isNotBlank() &&
                                    (amount<=zero || amount>=r.amount.substringBefore(" ").toBigDecimal().abs() || name=="Income"))){
                                    AttemptEmitter.backtrack(AttemptEmitter.TASK_CATEGORIZE)
                                    text("Check category and split amount.");return@save
                                }
                                AttemptEmitter.pointer(AttemptEmitter.TASK_CATEGORIZE)
                                pendingSaveTask = AttemptEmitter.TASK_CATEGORIZE
                                commit { it.edits[id]=Decision(name,note.text.toString(),exclude.isChecked,second,amount) }
                            }
                            if(r.name.isNotBlank()){
                                val count=rows.count { it.name.equals(r.name,true) && it.id !in ledger.edits }
                                action("Apply category to $count unedited matches and future matches",false){
                                    val name=category.text.toString().trim()
                                    if(name.isNotEmpty()) {
                                        AttemptEmitter.pointer(AttemptEmitter.TASK_CATEGORIZE)
                                        pendingSaveTask = AttemptEmitter.TASK_CATEGORIZE
                                        commit { it.rules[r.name.lowercase()]=name }
                                    }
                                }
                            }
                            action("Back",false){
                                AttemptEmitter.end(AttemptEmitter.TASK_CATEGORIZE, AttemptEmitter.OUTCOME_ABANDONED)
                                redraw()
                            }

                    }
                }
            }
            if(visible.size>limit)action("Show more",false){val y=scroll.scrollY;limit+=40;redraw();scroll.post{scroll.scrollTo(0,y)}}
        }
        if(tab=="Budget"){
            val summaryBox=box(card=true)
            if(plan!=null){
                val left=plan.income-plan.goals-assigned
                line(summaryBox,"Left to budget",money(left),if(left<zero)coral else teal)
                line(summaryBox,"Income",money(plan.income))
                line(summaryBox,"Goals",money(plan.goals))
                val carry=ledger.carry(rows,month,currency)
                val extra=carry.values.sumOf{it}
                val available=assigned+extra
                if(plan.rollover)line(summaryBox,"Carried forward",money(extra))
                track(summaryBox,summary.spent,available)
                line(summaryBox,"Spent ${money(summary.spent)}","${money(available-summary.spent)} left",if(summary.spent>available)coral else teal)
                val categories=box(card=true)
                label(categories,"Category budgets",17,ink,true)
                (plan.limits.keys+summary.spending.keys).forEach{name->
                    val cap=(plan.limits[name]?:zero)+(carry[name]?:zero)
                    val used=summary.spending[name]?:zero
                    line(categories,name,"${money(cap-used)} left",if(used>cap)coral else teal){transactions(name)}
                    track(categories,used,cap)
                    label(categories,"${money(used)} spent of ${money(cap)}",12,gray)
                }
            }else label(summaryBox,"Plan your income, goals and spending for $period.",17,ink,true)
            val target=ledger.goals.values.filter{it.currency==currency}.sumOf{g->
                g.progress(accounts)?.let{g.monthly(it,java.time.YearMonth.now())}?:zero
            }
            line(box(card=true),"Goals","Suggested "+money(target),teal){visit("Goals")}
            fun editBudget(source:Plan?){
                if (!AttemptEmitter.isActive(AttemptEmitter.TASK_SET_BUDGET)) {
                    AttemptEmitter.start(AttemptEmitter.TASK_SET_BUDGET)
                }
                AttemptEmitter.pointer(AttemptEmitter.TASK_SET_BUDGET)
                header("Budget · $period")
                fun numeric(v:EditText):EditText{
                    v.inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                    return v
                }
                label(pane,"Expected income · $currency",14,gray)
                val income=numeric(input("Income",source?.income?.toPlainString()?:summary.income.toPlainString()))
                label(pane,"Goal contributions",14,gray)
                val goals=numeric(input("Goals",source?.goals?.toPlainString()?:target.toPlainString()))
                val rollover=CheckBox(this).apply{
                    setText("Carry remaining category balances and overspending from the previous month")
                    isChecked=source?.rollover==true
                }
                pane.addView(rollover)
                val fields=box(card=true)
                line(fields,"Category","Limit")
                val entries=mutableListOf<Pair<EditText,EditText>>()
                fun add(name:String="",value:String=""){
                    val row=box(fields,true)
                    fun field(h:String,v:String,w:Float)=EditText(this).apply{
                        hint=h;setText(v);textSize=15f;isSingleLine=true;isSaveEnabled=false
                        imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                        row.addView(this,LinearLayout.LayoutParams(0,-2,w))
                    }
                    val title=field("Category",name,1.45f)
                    val amount=numeric(field("Amount",value,1f))
                    val item=title to amount
                    entries.add(item)
                    val remove=label(row,"×",20,gray)
                    remove.minimumWidth=dp(44);remove.gravity=Gravity.CENTER;remove.contentDescription="Remove $name"
                    tap(remove){entries.remove(item);fields.removeView(row)}
                }
                source?.limits?.forEach{(name,cap)->add(name,cap.toPlainString())}
                if(source==null)summary.spending.keys.filter{it!="Uncategorized"}.forEach{add(it)}
                if(entries.isEmpty())add()
                action("Add category",false){add()}
                action("Review budget"){
                    val next=runCatching{
                        val limits=linkedMapOf<String,BigDecimal>()
                        for((title,amount) in entries){
                            val name=title.text.toString().trim()
                            val value=amount.text.toString()
                            if(value.isBlank())continue
                            val n=value.toBigDecimal()
                            require(n>=zero && name.isNotEmpty() && limits.keys.none{it.equals(name,true)})
                            limits[name]=n
                        }
                        Plan(income.text.toString().toBigDecimal(),limits,goals.text.toString().toBigDecimal(),rollover.isChecked).also{require(it.income>=zero && it.goals>=zero)}
                    }.getOrNull()
                    if(next==null){
                        AttemptEmitter.backtrack(AttemptEmitter.TASK_SET_BUDGET)
                        Toast.makeText(this,"Check amounts and duplicate categories.",Toast.LENGTH_LONG).show()
                    }
                    else{
                        AttemptEmitter.step(AttemptEmitter.TASK_SET_BUDGET)
                        AttemptEmitter.pointer(AttemptEmitter.TASK_SET_BUDGET)
                        header("Review · $period")
                        val preview=box(card=true)
                        line(preview,"Income",money(next.income))
                        line(preview,"Goals",money(next.goals))
                        if(next.rollover)label(preview,"Category rollover enabled",14,teal)
                        next.limits.forEach{(name,value)->line(preview,name,money(value))}
                        val left=next.income-next.goals-next.limits.values.fold(zero,BigDecimal::add)
                        line(preview,"Left to budget",money(left),if(left<zero)coral else teal)
                        action("Save budget"){
                            AttemptEmitter.pointer(AttemptEmitter.TASK_SET_BUDGET)
                            pendingSaveTask = AttemptEmitter.TASK_SET_BUDGET
                            commit{it.plans[key]=next}
                        }
                        action("Edit",false){
                            AttemptEmitter.backtrack(AttemptEmitter.TASK_SET_BUDGET)
                            editBudget(next)
                        }
                        action("Cancel",false){
                            AttemptEmitter.end(AttemptEmitter.TASK_SET_BUDGET, AttemptEmitter.OUTCOME_CANCELLED)
                            redraw()
                        }
                    }
                }
                action("Cancel",false){
                    AttemptEmitter.end(AttemptEmitter.TASK_SET_BUDGET, AttemptEmitter.OUTCOME_CANCELLED)
                    redraw()
                }
            }
            action(if(plan==null)"Create budget" else "Edit budget"){editBudget(plan)}
            ledger.plans["${month.minusMonths(1)} $currency"]?.let{prior->action("Copy prior month",false){editBudget(prior)}}
        }
        undoLedger?.let{old->action("Undo last change",false){
            AttemptEmitter.undo(AttemptEmitter.UNDO_CHANGE)
            proposed=old;authenticate(Task.SAVE)
        }}
        if(!status.endsWith("Refreshing…"))action("Refresh",false){authenticate()}
        action("Lock",false){home()}
    }
}
