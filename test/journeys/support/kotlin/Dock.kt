package journeys

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import journeys.Journey.Failed

/** The dock of five tabs under the dashboard (FinanceActivity.nav). */
object Dock {
    fun view(phone: Phone): LinearLayout = phone.state("dock")
    fun cells(phone: Phone): List<LinearLayout> = view(phone).let { d -> (0 until d.childCount).map { d.getChildAt(it) as LinearLayout } }
    fun tabs(phone: Phone): List<String> = if (view(phone).visibility != View.VISIBLE) emptyList()
        else cells(phone).map { c -> (0 until c.childCount).map { c.getChildAt(it) }.filterIsInstance<TextView>().single().text.toString() }
    fun tap(phone: Phone, name: String) {
        val i = tabs(phone).indexOf(name)
        if (i < 0) throw Failed("No tab $name in the dock: ${tabs(phone)}")
        phone.tap(cells(phone)[i])
    }
}
