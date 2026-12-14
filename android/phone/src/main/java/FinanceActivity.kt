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

class FinanceActivity : ComponentActivity() {
    private var book = "Personal"
    private val vault get() = Vault(this, book)
    @Volatile private var generation = 0
    private var setup = false
    private var token: ByteArray? = null
    private var prompt: CancellationSignal? = null
    private var legacy = false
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
        setContentView(scroll)
        onBackPressedDispatcher.addCallback(this,back)
        if (!vault.exists() && Vault(this,"Company").exists()) book = "Company"
        home()
    }
    override fun onStop() {
        super.onStop()
        if (!legacy) {
            if (setup) connect() else home()
        }
    }
    override fun onDestroy() {
        token?.fill(0)
        prompt?.cancel()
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
        prompt?.cancel()
        prompt = null
        token?.fill(0)
        token = null
        back.isEnabled = false
        val saved = vault.exists()
        header(if (saved) "Unlock your accounts" else "Connect Mercury")
        if (error.isNotEmpty()) text(error,16,Color.rgb(155,59,35))
        text(book + "  ·  Mercury",17,teal,true)
        if (saved) {
            action("Unlock accounts") { authenticate() }
            action("Remove connection",false) {
                back.isEnabled = true
                header("Remove " + book + " access?")
                text("Revoke the token in Mercury first. Removing it here only deletes your phone’s copy.")
                action("Open Mercury tokens") { openTokens() }
                action("Delete from this phone",false) {
                    try { vault.remove(); home() } catch (_: Exception) { failed() }
                }
                action("Cancel",false) { home() }
            }
        } else {
            text("See checking and savings balances and 30 days of transactions. Your phone connects directly to Mercury.")
            action("Connect Mercury") { connect() }
        }
        val next = if (book == "Personal") "Company" else "Personal"
        action("Switch to " + next,false) { book = next; home() }
        text("Your phone’s hardware protects the encryption key. Unlock each time you check your accounts.",14)
        if (getSharedPreferences("finance-link",MODE_PRIVATE).contains("origin"))
            text("Previous Plaid connection detected. Disconnect it separately. This update cannot revoke it.",14)
    }
    private fun openTokens() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://app.mercury.com/settings/tokens")))
        } catch (_: Exception) { Toast.makeText(this,"Open Mercury → Settings → API Tokens",Toast.LENGTH_LONG).show() }
    }
    private fun connect() {
        setup = true
        back.isEnabled = true
        header("Connect " + book)
        text("1   In Mercury, tap Create an API Token. Choose Read Only. Copy the token.")
        action("Open Mercury tokens",false) { openTokens() }
        text("2   Return here and paste the token. Never use a payment token or password.")
        val field = EditText(this).apply {
            hint = "Read-only API token"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            filterTouchesWhenObscured = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setSingleLine()
        }
        pane.addView(field)
        val check = CheckBox(this).apply {
            text = "I selected Read Only in Mercury"
            isSaveEnabled = false
            filterTouchesWhenObscured = true
        }
        pane.addView(check)
        text("This token can read your financial data. Clear it from clipboard history after pasting.",14)
        action("Verify and save") {
            val value = field.text.toString().trim()
            if (!check.isChecked) check.error = "Confirm the token permission first."
            else if (value.length !in 16..4096 || value.any { it.code !in 33..126 }) field.error = "Paste the complete token."
            else {
                field.text.clear()
                token = value.toByteArray()
                setup = false
                authenticate()
            }
        }
        action("Cancel",false) { home() }
    }
    private fun failed() = home("Could not access the hardware vault. Check your screen lock. If your key changed, remove and reconnect.")
    private fun authenticate() {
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
                            if (generation == id) access(result.cryptoObject?.cipher ?: return failed())
                        }
                    })
        } catch (_: Exception) { legacy = false; failed() }
    }
    private fun access(cipher: Cipher) {
        val id = ++generation
        val store = vault
        val raw = token
        token = null
        val key: ByteArray
        val sealed: ByteArray?
        try {
            key = raw ?: store.unlock(cipher)
            sealed = if (raw != null) store.seal(cipher,raw) else null
        } catch (_: Exception) { raw?.fill(0); return failed() }
        header("Checking Mercury…")
        pane.addView(ProgressBar(this))
        Thread {
            try {
                val api = Mercury.direct(key)
                val accounts = api.accounts()
                if (accounts.isEmpty()) {
                    runOnUiThread { if (id == generation) home("No checking or savings accounts available with this token.") }
                    return@Thread
                }
                val entries = mutableListOf<Entry>()
                val missing = mutableListOf<String>()
                for (a in accounts) {
                    if (id != generation) return@Thread
                    try { entries += api.history(a) { id == generation } }
                    catch (_: Exception) { missing += a.title }
                }
                entries.sortByDescending { it.at }
                runOnUiThread {
                    if (id != generation) return@runOnUiThread
                    if (sealed != null) try { store.save(sealed) } catch (_: Exception) { return@runOnUiThread failed() }
                    dashboard(accounts,entries,missing)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (id == generation) home(if (e is Rejected) "Mercury denied access. Check the token and its permissions."
                        else "Could not load Mercury accounts. Check network access and try again.")
                }
            } finally { key.fill(0) }
        }.start()
    }
    private fun dashboard(accounts: List<Account>, rows: List<Entry>, missing: List<String>) {
        header(book + " accounts")
        for (a in accounts) {
            text(a.title,15,teal,true)
            text(a.balance,23,ink,true)
        }
        action("Refresh") { authenticate() }
        action("Lock",false) { home() }
        text("Transactions · Last 30 days",20,ink,true)
        for (name in missing) text("Could not load activity for " + name + ". Refresh to retry.")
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
