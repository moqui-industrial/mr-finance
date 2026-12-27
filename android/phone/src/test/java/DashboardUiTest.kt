package org.moqui.mrfinance
import org.robolectric.util.ReflectionHelpers

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.EditText
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class DashboardUiTest {
    @Test fun savedBookWalk(){
        org.robolectric.Shadows.shadowOf(org.robolectric.RuntimeEnvironment.getApplication()).grantPermissions("android.permission.HIDE_OVERLAY_WINDOWS")
        val controller=Robolectric.buildActivity(FinanceActivity::class.java).setup()
        val a=controller.get()
        val now=YearMonth.now()
        val rows=(1L..3L).map{Entry(now.minusMonths(it).toString()+"-08","Checking","Transit","-30.00 USD","Posted","pass$it","a")}+
            Entry("$now-01","Checking","Bakery","-12.00 USD","Posted","bread","a")
        val accounts=listOf(Account("a","Checking","248.00 USD","depository"))
        val draw=FinanceActivity::class.java.declaredMethods.first{it.name=="dashboard" && it.parameterCount==4}
        draw.isAccessible=true
        ReflectionHelpers.setField(a,"balances",(0L..4L).associate{now.minusMonths(it).toString() to mapOf("USD" to listOf("248","208","218","174","152")[it.toInt()])})
        val ledger=Ledger()
        ledger.plans["$now USD"]=Plan(1000.toBigDecimal(),mapOf("Food" to 200.toBigDecimal(),"Rent" to 500.toBigDecimal()),50.toBigDecimal())
        ReflectionHelpers.setField(a,"ledger",ledger)
        draw.invoke(a,accounts,rows,emptyList<String>(),"Saved locally")
        fun all(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))} else emptyList()
        fun views()=all(a.window.decorView).filterIsInstance<TextView>()
        fun find(s:String)=views().firstOrNull{it.text.toString()==s}?:error("Missing $s in "+views().map{it.text})
        fun click(s:String){
            var v:View=views().lastOrNull{(it.text.toString()==s || it.contentDescription?.toString()==s) && it !is EditText}?:find(s)
            while(!v.isClickable)v=v.parent as View
            assertTrue(v.performClick())
        }
        fun checkLayout(name:String){
            val root=a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            val width=360
            val height=800
            root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            root.layout(0,0,width,height)
            val dock=(root as ViewGroup).getChildAt(1) as ViewGroup
            assertEquals(5,dock.childCount)
            assertTrue(dock.getChildAt(4).right<=width)
            val dir=System.getenv("DASHBOARD_TEST_OUTPUT")?:return
            val bitmap=android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap))
            java.io.File(dir,"$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        }
        checkLayout("home")
        find("Net worth");find("1 to review")
        click("Transit");find("All months");checkLayout("transactions")
        assertEquals(3,views().count{it.text.toString()=="Transit" && it !is EditText})
        click("Transactions");find("Bakery")
        click("Bakery");find("Save decision");click("Back")
        click("Accounts");find("Checking")
        click("Add another bank");find("Continue to Plaid");click("Cancel")
        click("Cash flow");find("Monthly net");checkLayout("flow")
        click("Budget");checkLayout("budget");find("$250.00")
        click("Edit budget");click("Add category")
        val fields=views().filterIsInstance<EditText>()
        fields.first().setText("1000")
        fields.first{it.hint=="Category"}.setText("Food")
        fields.first{it.hint=="Amount"}.setText("200")
        click("Review budget");find("Food");find("$250.00")
        click("Cancel");click("Previous month");find("Create budget");click("Dashboard");find("Net worth")
        click("Goals");click("Add goal");find("Save goal");click("Cancel")
        click("Dashboard");click("Investments");click("Add holding");find("Save holding");click("Cancel")
        click("Sync holdings with Plaid");find("Sync now");click("Cancel")
        click("Dashboard");click("Reports");click("3M");click("Merchant");find("Transit");assertFalse(views().any{it.text.toString()=="Bakery"});click("Next month");find("Bakery");checkLayout("reports")
        click("Dashboard");click("Recurring");click("Add recurring payment");find("Save payment");click("Cancel")
        ledger.goals["a"]=Goal("Vacation","USD",500.toBigDecimal(),0.toBigDecimal(),now.plusMonths(3).toString(),"a",false)
        ledger.bills["b"]=Bill("Rent","USD",100.toBigDecimal(),"$now-01",0)
        ledger.holdings["c"]=Position("Index","USD",2.toBigDecimal(),200.toBigDecimal(),150.toBigDecimal(),null,"$now-01")
        click("Dashboard");click("Goals");find("Vacation");find("$63.00 per month");checkLayout("goals")
        click("Dashboard");click("Investments");find("$50.00");checkLayout("investments")
        click("Dashboard");click("Recurring");find("Rent");checkLayout("recurring")
        click("Dashboard");find("$248.00")
        val card=Account("@bank/Personal/second/a","Second · Card","12 USD","credit")
        val matches=rows+rows.last().copy(id="repeat")+rows.last().copy(id="credit",name="Payment",account=card.title,accountId=card.id,amount="12.00 USD")
        draw.invoke(a,accounts+card,matches,emptyList<String>(),"Saved locally")
        click("Review");find("Possible duplicate");find("Exclude first");find("Possible transfer");find("Exclude both as transfer")
        checkLayout("review")
        assertTrue(ledger.edits.isEmpty())
        click("Lock")
        assertFalse(views().any{it.text.toString()=="Bakery"})
        controller.pause().stop().destroy()
    }
}
