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
    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        external = false
        if (result.resultCode != RESULT_OK) welcome()
        else if (invitation.isEmpty()) refresh()
        else request("pair", JSONObject().put("code", invitation)) {
            invitation = ""
            prefs.edit().putString("origin",server).apply()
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
        welcome()
    }
    override fun onStop() {
        super.onStop()
        if (!external) { generation++; welcome() }
    }
    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(android.Manifest.permission.INTERNET) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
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
            text("Step $step of 3",14,teal,true)
            pane.addView(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
                max = 3; progress = step; progressTintList = android.content.res.ColorStateList.valueOf(teal)
            })
        }
        text(title,29,ink,true)
    }
    private fun welcome(message: String = "") {
        invitation = ""
        server = prefs.getString("origin","") ?: ""
        book = prefs.getString("book","personal") ?: "personal"
        header(if (server.isEmpty()) "Your accounts in one place" else "Welcome back")
        if (message.isNotEmpty()) text(message,16,Color.rgb(155,59,35))
        if (server.isEmpty()) {
            text("Connect Mercury with Plaid. Review balances and transactions on this device.")
            action("Set up my Plaid Trial") { setup() }
            action("I have an invitation",false) { pair() }
        } else {
            text("Unlock your bank accounts with your phone’s screen lock.")
            action("Sign in to accounts") { authenticate() }
            action("Pair another computer",false) { pair() }
        }
        action("Sign in to MR Moqui",false) { startActivity(Intent(this, MainActivity::class.java)) }
        text("MR Moqui opens your accounting workspace. Live bank data stays separate.",14)
    }
    private fun setup() {
        header("Use your own Plaid Trial",1)
        text("1   Create a Plaid developer account",17,ink,true)
        text("Eligible US and Canadian developers can use real accounts for free. Trial has a lifetime limit of 10 connections.")
        text("2   Enable Transactions",17,ink,true)
        text("In Build → API, add org.moqui.mrfinance as an allowed Android package. Choose your use case in Customize → Link.")
        text("3   Start your connector",17,ink,true)
        text("Follow the setup guide on your trusted Linux computer. Enter developer keys only in its terminal. Keep it online.")
        action("I have an invitation") { pair() }
        action("Open Plaid signup",false) { openInfo("https://dashboard.plaid.com/signup") }
        action("Setup guide",false) { openInfo("https://github.com/moqui/mr-finance#connect-mercury") }
        action("Back",false) { welcome() }
    }
    private fun openInfo(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url))) }
        catch (_: android.content.ActivityNotFoundException) { text(url) }
    }
    private fun pair() {
        header("Pair your device",1)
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
            val code = value.substringAfter('#',"")
            val host = runCatching { FinanceClient.origin(value) }.getOrNull()
            if (host == null || !code.matches(Regex("[A-Za-z0-9_-]{32,90}"))) {
                note.text = "Paste the full invitation from your computer."
            } else {
                field.text.clear()
                server = host
                invitation = code
                header("Confirm your computer",1)
                text(host,17,ink,true)
                text("Continue only if this address matches your trusted computer.")
                action("Pair with screen lock") { authenticate() }
                action("Cancel",false) { welcome() }
            }
        }
        action("Back",false) { welcome() }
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
    private fun add(update: Boolean) {
        header(if (update) "Choose accounts" else "Connect Mercury",3)
        text("1   Sign in through Plaid or Mercury.",17,ink,true)
        text("2   Choose accounts for your $book book.",17,ink,true)
        text("3   Review balances and transactions here.",17,ink,true)
        text("Read-only access. Mr. Finance cannot move money.")
        action("Continue with Plaid") {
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
        action("Cancel",false) { refresh() }
    }
    private fun refresh(): Unit = request("refresh") { data ->
        header(if (book == "personal") "Personal accounts" else "Company accounts", if (data.has("accounts")) 0 else 2)
        if (data.optBoolean("sandbox")) text("Sandbox · Test accounts only",15,teal,true)
        if (!data.has("accounts")) {
            text("Choose where these accounts belong. Use one login per book. Adding the same login twice consumes another Trial connection.")
            action("Add account") { add(false) }
        } else {
            val accounts = data.getJSONObject("accounts")
            if (data.optBoolean("reconnect")) text("Mercury needs your permission again. Choose Add or manage accounts.")
            else text("Mercury  ·  "+accounts.length()+" accounts",17,teal,true)
            for (id in accounts.keys()) {
                val a = accounts.getJSONObject(id)
                text(a.getString("name")+"  ••"+a.optString("mask",""),16,ink,true)
                text(a.optString("balance","Unavailable")+" "+a.getString("currency"),23,ink,true)
            }
            action("Add or manage accounts") { add(true) }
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
