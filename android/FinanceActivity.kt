package org.moqui.mobile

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
import com.plaid.link.OpenPlaidLink
import com.plaid.link.Plaid
import com.plaid.link.configuration.LinkTokenConfiguration
import com.plaid.link.result.LinkSuccess
import org.json.JSONObject
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

class PairScanner : CaptureActivity() {
    override fun onCreate(state: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (android.os.Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(true)
        super.onCreate(state)
    }
}

/** Bank records stay in native views. Only an explicit accounting action opens the hosted client. */
class FinanceActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("finance-link", MODE_PRIVATE) }
    private val ink = Color.rgb(24,45,43)
    private val teal = Color.rgb(0,103,92)
    private val gray = Color.rgb(80,99,96)
    private lateinit var pane: LinearLayout
    private lateinit var scroll: ScrollView
    private var server = ""
    private var invitation = ""
    private var book = "personal"
    private var generation = 0
    private var external = false
    private var pending = ""
    private var institutions = emptySet<String>()
    private var editing = false
    private var guideStep = 0
    private var backAction: () -> Unit = {}
    private val back = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = backAction()
    }
    private val scanner = registerForActivityResult(ScanContract()) { result ->
        external = false
        val value = result.contents
        if (value == null) guide(4)
        else if (!value.startsWith("MRFINANCE1:") || !confirmInvitation(value.removePrefix("MRFINANCE1:"))) {
            guide(4, "Scan the code shown by Mr. Finance Connect on your computer.")
        }
    }
    private fun scan() {
        val options = ScanOptions().setCaptureActivity(PairScanner::class.java)
            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setPrompt("Scan the code on your computer").setBeepEnabled(false)
            .setBarcodeImageEnabled(false).setOrientationLocked(false)
        external = true
        try { scanner.launch(options) }
        catch (_: android.content.ActivityNotFoundException) { external = false; pair() }
    }

    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        external = false
        if (result.resultCode != RESULT_OK) welcome()
        else if (invitation.isEmpty()) refresh()
        else request("pair", JSONObject().put("code", invitation)) {
            invitation = ""
            prefs.edit().putString("origin",server).remove("guide").apply()
            refresh()
        }
    }
    private val link = registerForActivityResult(OpenPlaidLink()) { result ->
        external = false
        val attempt = pending
        pending = ""
        if (result is LinkSuccess && attempt.isNotEmpty()) {
            if (!editing && result.metadata.institution?.id !in institutions) {
                welcome("Select Mercury in Plaid. No connection was saved.")
            } else {
                request("finish", JSONObject().put("attempt", attempt).put("public", result.publicToken)) { refresh() }
            }
        } else welcome("Link closed. Sign in to check your accounts or try again.")
    }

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
        welcome()
        val saved = prefs.getInt("guide",0)
        if (server.isEmpty() && saved in 1..4) guide(saved)
    }
    override fun onStop() {
        super.onStop()
        if (!external && guideStep == 0) {
            generation++
            welcome()
        } else if (!external && guideStep == 5) {
            // Returning from another app to paste the invitation never restores typed secrets.
            pair()
        }
    }
    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(android.Manifest.permission.INTERNET) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            guideStep = 0
            back.isEnabled = false
            header("Allow network access")
            text("Open Permissions → Network → Allow. Return here to continue.")
            action("Open app settings") {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", packageName, null)))
            }
        }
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
    private fun header(title: String, step: Int = 0) {
        pane.removeAllViews()
        scroll.scrollTo(0,0)
        val logo = text("  Mr. Finance",23,ink,true)
        val icon = applicationInfo.loadIcon(packageManager)
        icon.setBounds(0,0,dp(46),dp(46))
        logo.setCompoundDrawables(icon,null,null,null)
        logo.gravity = Gravity.CENTER_VERTICAL
        logo.typeface = Typeface.SERIF
        if (step > 0) {
            text("Step $step of 5",14,teal,true)
            pane.addView(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
                max = 5; progress = step; progressTintList = android.content.res.ColorStateList.valueOf(teal)
            })
        }
        text(title,29,ink,true)
    }
    private fun welcome(message: String = "") {
        guideStep = 0
        back.isEnabled = false
        invitation = ""
        server = prefs.getString("origin","") ?: ""
        book = prefs.getString("book","personal") ?: "personal"
        header(if (server.isEmpty()) "Your accounts in one place" else "Welcome back")
        if (message.isNotEmpty()) text(message,16,Color.rgb(155,59,35))
        if (server.isEmpty()) {
            text("Connect Mercury with Plaid. Review balances and transactions on this device.")
            val next = prefs.getInt("guide",1).coerceIn(1,4)
            action(if (next == 1) "Set up my Plaid Trial" else "Resume setup") { guide(next) }
            action("Scan pairing code",false) { scan() }
            action("Paste invitation",false) { pair() }
        } else {
            text("Unlock your bank accounts with your phone’s screen lock.")
            action("Sign in to accounts") { authenticate() }
            action("Pair another computer",false) { guide(4) }
        }
        action("Sign in to MR Moqui",false) { startActivity(Intent(this, MainActivity::class.java)) }
        text("MR Moqui opens your accounting workspace. Live bank data stays separate.",14)
    }
    // Only a public guide position persists. Pairing secrets and bank data never enter saved state.
    private fun guide(step: Int, message: String = "") {
        invitation = ""
        guideStep = step
        prefs.edit().putInt("guide",step).apply()
        back.isEnabled = true
        backAction = { if (step == 1) welcome() else guide(step-1) }
        when (step) {
            1 -> {
                header("Set up Plaid",1)
                text("Create your own developer account. Verify your email, apply for Trial and complete Plaid’s identity check.")
                text("Trial includes Transactions for eligible US and Canadian developers. You can create 10 lifetime connections.",14)
                action("Create Plaid account",false) { openInfo("https://dashboard.plaid.com/signup") }
                action("Apply for Trial",false) { openInfo("https://dashboard.plaid.com/trial-plan") }
                action("I have production access") { guide(2) }
                action("Already added the package?",false) { guide(3) }
            }
            2 -> {
                header("Register Android",2)
                text("In Build → API, find Allowed Android package names. Choose Configure → Add New Android Package Name.")
                text(packageName,20,ink,true)
                action("Copy package name",false) { copyText("Android package",packageName) }
                action("Open Plaid API settings",false) { openInfo("https://dashboard.plaid.com/developers/api") }
                text("Paste the package name and tap Save Changes.")
                action("I saved the package") { guide(3) }
            }
            3 -> {
                header("Publish your use case",3)
                text("Open your default Link customization. Find Data Transparency or Data Transparency Messaging.")
                action("Open Plaid Link settings",false) { openInfo("https://dashboard.plaid.com/link") }
                text("Choose the use case for managing your finances. Tap Publish.")
                text("To share several accounts, allow multiple selections in Account Select.",14)
                action("Continue to pairing") { guide(4) }
            }
            4 -> {
                header("Scan your computer’s code",4)
                if (message.isNotEmpty()) text(message,15,Color.rgb(155,59,35))
                text("On your Linux computer",17,teal,true)
                text("Open Mr. Finance Connect. If you don’t have it yet, tap Computer setup below.")
                text("Enter your Plaid client ID and production secret there. A QR code will appear.")
                text("On this phone",17,teal,true)
                text("Scan the code, check the computer name and unlock your phone.")
                action("Scan pairing code") { scan() }
                action("Computer setup",false) { computerHelp() }
                action("Paste invitation instead",false) { pair() }
            }
            else -> { welcome(); return }
        }
        action("Back",false) { backAction() }
    }

    private fun computerHelp() {
        header("On your Linux computer",4)
        text("1   Connect both devices to the same Tailscale network. Enable HTTPS.")
        text("2   Download mr-finance.pyz from the latest release on your computer.")
        text("github.com/moqui/mr-finance/releases/latest",14,teal,true).setTextIsSelectable(true)
        text("3   Open Terminal and run:")
        text("python3 ~/Downloads/mr-finance.pyz",16,ink,true).setTextIsSelectable(true)
        text("4   Get your keys from dashboard.plaid.com/developers/keys. Paste each into Terminal when asked. Typing stays hidden.")
        text("Keep the terminal open. The code expires after 10 minutes. Restart the connector to get a new code.",14)
        action("Scan pairing code") { scan() }
        action("Back to pairing") { guide(4) }
        backAction = { guide(4) }
    }

    private fun copyText(label: String, value: String) {
        getSystemService(android.content.ClipboardManager::class.java)
            .setPrimaryClip(android.content.ClipData.newPlainText(label,value))
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(this,"Copied",Toast.LENGTH_SHORT).show()
    }
    private fun openInfo(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url))) }
        catch (_: android.content.ActivityNotFoundException) { text(url) }
    }
    private fun pair() {
        invitation = ""
        guideStep = 5
        back.isEnabled = true
        backAction = { if (prefs.getInt("guide",0)==4) guide(4) else welcome() }
        header("Paste invitation",4)
        text("On your trusted computer, run the Mr. Finance connector. Paste its one-time invitation below.")
        val field = EditText(this).apply {
            hint = "Connection invitation"
            setTextColor(ink)
            setHintTextColor(gray)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            isSaveEnabled = false
            setSingleLine()
        }
        pane.addView(field)
        val note = text("Never paste a bank password or Plaid developer secret.",14)
        action("Continue") {
            val value = field.text.toString().trim()
            field.text.clear()
            if (!confirmInvitation(value)) note.text = "Paste the full invitation from your computer."
        }
        action("Back",false) { backAction() }
    }
    private fun confirmInvitation(value: String): Boolean {
        val code = value.substringAfter('#',"")
        val host = runCatching { FinanceClient.origin(value) }.getOrNull()
        if (host == null || !code.matches(Regex("[A-Za-z0-9_-]{32,90}"))) return false
        guideStep = 0
        server = host
        invitation = code
        header("Is this your computer?",4)
        back.isEnabled = true
        backAction = { guide(4) }
        text(host,17,ink,true)
        text("Match this address to the one on your computer before continuing.")
        action("Pair with screen lock") { authenticate() }
        action("Cancel",false) { guide(4) }
        return true
    }
    private fun authenticate() {
        try {
            val intent = getSystemService(KeyguardManager::class.java)
                .createConfirmDeviceCredentialIntent("Mr. Finance", "Unlock private accounts")
                ?: return welcome("Set a screen lock on this phone first.")
            FinanceClient.prepare()
            external = true
            unlock.launch(intent)
        } catch (_: Exception) { external = false; welcome("Could not open your screen lock. Check device security settings.") }
    }
    private fun request(op: String, args: JSONObject = JSONObject(), done: (JSONObject) -> Unit) {
        back.isEnabled = false
        val id = ++generation
        val target = server
        args.put("book",book)
        header(if (op == "refresh") "Checking your accounts…" else "Connecting…")
        pane.addView(ProgressBar(this))
        Thread {
            val response = runCatching { FinanceClient.call(target,op,args) }.getOrNull()
            runOnUiThread {
                if (id != generation || isDestroyed || isFinishing) return@runOnUiThread
                try {
                    when {
                        response == null -> welcome("Could not reach your connector. Check Tailscale, the computer and your screen lock.")
                        response.has("error") -> welcome(response.getString("error"))
                        else -> done(response)
                    }
                } catch (_: Exception) { external = false; welcome("Could not open this connection. Sign in to try again.") }
            }
        }.start()
    }
    private fun manageAccounts() {
        back.isEnabled = true
        backAction = { refresh() }
        header("Choose accounts")
        text("1   Select Mercury and sign in.",17,ink,true)
        text("2   Choose accounts for your $book book.",17,ink,true)
        text("3   Review balances and transactions here.",17,ink,true)
        text("Read-only access. Mr. Finance cannot move money.")
        action("Continue with Plaid") { startLink(true) }
        action("Cancel",false) { refresh() }
    }
    private fun startLink(update: Boolean) {
        request("start",JSONObject().put("update",update)) { result ->
            pending = result.getString("attempt")
            editing = update
            val allowed = result.getJSONArray("institutions")
            institutions = (0 until allowed.length()).map { allowed.getString(it) }.toSet()
            val config = LinkTokenConfiguration.Builder().token(result.getString("link")).build()
            val session = Plaid.createPlaidLinkSession(applicationContext,config)
            external = true
            link.launch(session)
        }
    }
    private fun refresh(): Unit = request("refresh") { data ->
        header(if (book == "personal") "Personal accounts" else "Company accounts", if (data.has("accounts")) 0 else 5)
        if (data.optBoolean("sandbox")) text("Sandbox · Test accounts only",15,teal,true)
        if (!data.has("accounts")) {
            text("Choose the right book. Select Mercury in Plaid, sign in and approve your accounts. Use each login once.")
            action("Add account with Plaid") { startLink(false) }
        } else {
            val accounts = data.getJSONObject("accounts")
            if (data.optBoolean("reconnect")) text("Mercury needs your permission again. Choose Add or manage accounts.")
            else text("Mercury  ·  "+accounts.length()+" accounts",17,teal,true)
            for (id in accounts.keys()) {
                val a = accounts.getJSONObject(id)
                text(a.getString("name")+"  ••"+a.optString("mask",""),16,ink,true)
                text(a.optString("balance","Unavailable")+" "+a.getString("currency"),23,ink,true)
            }
            action("Add or manage accounts") { manageAccounts() }
            action("Refresh",false) { refresh() }
        }
        action(if (book=="personal") "Switch to company" else "Switch to personal",false) {
            book = if (book=="personal") "company" else "personal"
            prefs.edit().putString("book",book).apply()
            refresh()
        }
        action("Sign out",false) { welcome() }
        if (data.has("rows")) {
            val rows = data.getJSONArray("rows")
            text("Transactions",22,ink,true)
            if (rows.length()==0 && !data.optBoolean("reconnect")) text("No transactions yet. Refresh when Mercury finishes syncing.")
            fun showRows(start: Int) {
                val end = minOf(rows.length(),start+40)
                for (n in start until end) {
                    val row = rows.getJSONObject(n)
                    val account = data.getJSONObject("accounts").getJSONObject(row.getString("account"))
                    text(row.getString("name")+"   "+row.getString("amount")+" "+row.getString("currency"),16,ink,true)
                    text(row.getString("date")+"  ·  "+account.getString("name") + if (row.optBoolean("pending")) "  ·  Pending" else "",13)
                }
                if (end < rows.length()) action("Show more",false) { pane.removeViewAt(pane.childCount-1); showRows(end) }
            }
            showRows(0)
        }
    }
}
