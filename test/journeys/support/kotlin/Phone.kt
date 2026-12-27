package journeys

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import com.plaid.link.PlaidHandler
import com.plaid.link.result.LinkExit
import com.plaid.link.result.LinkInstitution
import com.plaid.link.result.LinkSuccess
import com.plaid.link.result.LinkSuccessMetadata
import fake.Device
import journeys.Journey.Failed
import org.moqui.mrfinance.FinanceActivity

/**
 * The released FinanceActivity on the fake phone, driven as a person does: read the screen, touch a word, type into a
 * field, answer the screen lock and Plaid Link, leave and come back. Each action ends when the app is idle: the main
 * queue is empty, the check executor is idle and each worker thread has ended. No sleeps and no timeouts.
 */
class Phone {
    val device: Device = Device.now
    lateinit var activity: FinanceActivity
        private set

    /** Opens the app: a new activity, as from the launcher. */
    fun open(): Phone {
        activity = FinanceActivity()
        activity.onCreate(null)
        activity.onStart()
        activity.onResume()
        settle()
        return this
    }

    /** Runs the app until it is idle. */
    fun settle() {
        while (true) {
            var busy = device.drain()
            idleChecks()
            for (t in workers()) { awaitEnd(t); busy = true }
            if (device.drain()) busy = true
            if (!busy) return
        }
    }

    /** Waits until the thread ends or waits in a FakePlaid hold. Both wake its monitor: no timeout. */
    private fun awaitEnd(t: Thread) {
        @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
        synchronized(t as Object) { while (t.isAlive && !FakePlaid.isHeld(t)) t.wait() }
    }

    private fun workers(): List<Thread> {
        val group = Thread.currentThread().threadGroup
        val all = arrayOfNulls<Thread>(group.activeCount() + 8)
        val n = group.enumerate(all, false)
        return all.take(n).filterNotNull().filter { it !== Thread.currentThread() && it.isAlive && !it.name.startsWith("pool-") &&
            !FakePlaid.isHeld(it) }
    }

    private fun idleChecks() {
        if (!::activity.isInitialized) return
        val f = FinanceActivity::class.java.getDeclaredField("checks").apply { isAccessible = true }
        val checks = f.get(activity) as java.util.concurrent.ExecutorService
        if (!checks.isShutdown) checks.submit {}.get()
    }

    /** Runs the main thread until [ready] is true. Waits only for posts and holds: events. */
    fun runUntil(ready: () -> Boolean) {
        while (true) {
            device.drain()
            if (ready()) return
            val live = workers()
            if (live.isEmpty() && !device.drain()) throw Failed("The app is idle and it never happened: ${screen()}")
            for (t in live) awaitEnd(t)
        }
    }

    /** Runs the app until the held request [key] reaches the fake Plaid; fails when the app goes idle first. */
    fun reach(plaid: FakePlaid, key: String) {
        while (!plaid.reached(key)) {
            val live = workers()
            if (live.isEmpty() && !device.drain()) throw Failed("The app is idle and sent no $key: ${screen()}")
            for (t in live) awaitEnd(t)
        }
    }

    // Reading the screen

    private fun all(v: View): List<View> = if (!v.isShown) emptyList() else listOf(v) + if (v is ViewGroup) v.children().flatMap { all(it) } else emptyList()
    fun views(): List<View> = all(activity.content)
    /** Each shown text, button and field, in screen order. Fields show their text, or their hint in brackets. */
    fun texts(): List<String> = views().mapNotNull { v ->
        when (v) {
            is EditText -> if (v.text.isEmpty()) "[" + v.hint + "]" else v.text.toString()
            is TextView -> v.text.toString()
            is Spinner -> v.words()
            else -> null
        }
    }
    fun screen() = texts().joinToString(" | ")
    fun has(text: String) = texts().any { it == text }
    fun hasPart(text: String) = texts().any { it.contains(text) }
    fun see(vararg text: String) = text.forEach { if (!has(it)) throw Failed("Missing \"$it\" on the screen: ${screen()}") }
    fun seePart(vararg text: String) = text.forEach { if (!hasPart(it)) throw Failed("Missing \"…$it…\" on the screen: ${screen()}") }
    fun notSee(vararg text: String) = text.forEach { if (hasPart(it)) throw Failed("Unexpected \"$it\" on the screen: ${screen()}") }
    fun title(): String = texts().getOrElse(2) { "" }
    fun color(text: String): Int = views().filterIsInstance<TextView>().first { it.text.toString() == text }.currentTextColor
    fun field(hint: String): EditText = views().filterIsInstance<EditText>().firstOrNull { it.hint?.toString() == hint }
        ?: throw Failed("No field \"$hint\" on the screen: ${screen()}")
    fun count(text: String) = views().count { it is TextView && it !is EditText && it.text.toString() == text }

    // Acting

    /** Touches the [index]th shown view with this text or description, through the window, as a finger does. */
    /** A touch on the window that hits nothing that responds: Android still calls onUserInteraction. */
    fun touch(): Phone { activity.touched = null; activity.dispatchTouchEvent(MotionEvent(0)); settle(); return this }
    /** [partly]: another window covers part of this one (FLAG_WINDOW_IS_PARTIALLY_OBSCURED), which no view filter checks. */
    fun tap(text: String, index: Int = 0, obscured: Boolean = false, partly: Boolean = false): Phone {
        val matches = views().filter { v ->
            v !is EditText && ((v is TextView && v.text.toString() == text) || v.contentDescription?.toString() == text)
        }
        return tap(matches.getOrNull(index) ?: throw Failed("Nothing to touch named \"$text\": ${screen()}"), obscured, partly)
    }
    fun tap(view: View, obscured: Boolean = false, partly: Boolean = false): Phone {
        var v = view
        while (!v.hasClick()) v = (v.parent as? View) ?: throw Failed("This view does not respond to a touch")
        activity.touched = v
        activity.dispatchTouchEvent(MotionEvent((if (obscured) MotionEvent.FLAG_WINDOW_IS_OBSCURED else 0) or
            (if (partly) MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED else 0)))
        settle()
        return this
    }
    /** Touches a tab of the dock. */
    fun tab(name: String): Phone { Dock.tap(this, name); return this }
    fun type(hint: String, value: String): Phone { field(hint).setText(value); return this }
    fun check(label: String): Phone {
        val box = views().filterIsInstance<CheckBox>().firstOrNull { it.text.toString() == label } ?: throw Failed("No box \"$label\"")
        activity.touched = box
        activity.dispatchTouchEvent(MotionEvent(0))
        return this
    }
    fun choose(spinner: Int, option: String): Phone {
        val s = views().filterIsInstance<Spinner>()[spinner]
        val i = (0 until s.adapter.count).firstOrNull { s.adapter.getItem(it).toString() == option } ?: throw Failed("No option $option")
        s.setSelection(i)
        return this
    }
    /** The screen lock prompt is open. */
    fun prompted() = device.prompt?.open() == true
    /** Enters the PIN in the open screen lock prompt. */
    fun unlock(wait: Boolean = true): Phone {
        val p = device.prompt ?: throw Failed("No screen lock prompt: ${screen()}")
        p.succeed()
        if (wait) settle() else device.drain()
        return this
    }
    /** Android 10: the confirm-credential screen is open. */
    fun confirming() = synchronized(device.launches) { device.launches.any { it[1] is android.app.KeyguardManager.Confirm } }
    /** Android 10: enters the PIN on the confirm-credential screen ([ok] false: Back). */
    @Suppress("UNCHECKED_CAST")
    fun confirm(ok: Boolean = true): Phone {
        val launch = synchronized(device.launches) { device.launches.last { it[1] is android.app.KeyguardManager.Confirm }.also { device.launches.remove(it) } }
        (launch[0] as ActivityResultLauncher<Any?>).answer(androidx.activity.result.ActivityResult(if (ok) -1 else 0, null))
        settle()
        return this
    }
    fun cancelUnlock(message: String = "Authentication canceled by user"): Phone {
        (device.prompt ?: throw Failed("No screen lock prompt")).fail(message)
        settle()
        return this
    }
    fun back(): Phone { if (!activity.onBackPressedDispatcher.onBackPressed()) activity.finish(); settle(); return this }
    /** Home button: the app goes to the background. */
    fun leave(): Phone { activity.onPause(); activity.onStop(); settle(); return this }
    fun comeBack(): Phone { activity.onStart(); activity.onResume(); settle(); return this }
    /** No touch for [ms] milliseconds. */
    fun idle(ms: Long): Phone { device.advance(ms); settle(); return this }
    fun close() { activity.onPause(); activity.onStop(); activity.onDestroy(); settle() }

    // Plaid Link

    @Suppress("UNCHECKED_CAST")
    private fun lastLink(): Pair<ActivityResultLauncher<Any?>, PlaidHandler> {
        val launch = synchronized(device.launches) { device.launches.lastOrNull { it[1] is PlaidHandler } } ?: throw Failed("Plaid Link did not open: ${screen()}")
        synchronized(device.launches) { device.launches.remove(launch) }
        return launch[0] as ActivityResultLauncher<Any?> to launch[1] as PlaidHandler
    }
    fun linkOpen() = synchronized(device.launches) { device.launches.any { it[1] is PlaidHandler } }
    /** The link token that Plaid Link opened with. */
    fun finishLink(publicToken: String, institution: String): Phone {
        val (launcher, _) = lastLink()
        launcher.answer(LinkSuccess(publicToken, LinkSuccessMetadata(LinkInstitution(institution))))
        settle()
        return this
    }
    fun exitLink(): Phone { lastLink().first.answer(LinkExit()); settle(); return this }

    // The released state, read from the activity and the vault

    /** The vault's state as the app reads it after an unlock (Vault.prepare and Vault.open), or null with no vault. */
    fun vault(): com.google.gson.JsonObject? {
        val v = org.moqui.mrfinance.Vault(activity)
        if (!v.exists()) return null
        v.open(v.prepare(false), null).use { return it.state.deepCopy() }
    }
    /** Changes the saved vault state as an older release or another session left it, sealed as the app seals it. */
    fun editVault(change: (com.google.gson.JsonObject) -> Unit) {
        val v = org.moqui.mrfinance.Vault(activity)
        v.open(v.prepare(false), null).use { change(it.state); it.persist() }
    }
    internal fun dashboard(book: String = "Personal") = org.moqui.mrfinance.Dashboard.read(vault()!!, book)
    internal fun ledger(book: String = "Personal") = org.moqui.mrfinance.Ledger.read(vault()!!, book)
    /** The status line under the title of the dashboard. */
    fun status(): String = texts().firstOrNull { it.startsWith("Saved ") } ?: throw Failed("No status line: ${screen()}")

    fun <T> state(name: String): T {
        val f = FinanceActivity::class.java.getDeclaredField(name).apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") return f.get(activity) as T
    }

    companion object {
        const val CLIENT = "client-id-0123456789"
        const val SECRET = "production-secret-0123456789"

        /** A first link: keys, unlock, Plaid Link with [bank], unlock, exchange and the first refresh. */
        fun linked(plaid: FakePlaid, bank: FakePlaid.Bank): Phone {
            val phone = Phone().open()
            phone.tap("Enter Plaid keys")
            phone.type("Client ID", CLIENT).type("Production secret", SECRET)
            phone.tap("Save and open Plaid")
            phone.unlock()
            phone.finishLink(plaid.linkable(bank), bank.institution)
            phone.unlock()
            return phone
        }
    }
}
