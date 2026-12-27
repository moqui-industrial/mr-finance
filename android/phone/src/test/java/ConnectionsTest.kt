package org.moqui.mrfinance

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test
import java.time.YearMonth

class ConnectionsTest{
    private val book="Personal"
    private val extra="Personal/other"
    private val state=Plaid.project("test","test").apply{
        addProperty(book,"one")
        addProperty(extra,"two")
        addProperty("name:$extra","Second")
        addProperty("Company","business")
    }
    @Test fun independentCheckpointsSurviveFailureRestartReplayAndDisconnect(){
        val calls=mutableListOf<String>()
        var step=1
        val api=Plaid(state){path,body->
            val token=body["access_token"].asString
            calls.add(token+":"+path)
            assertNotEquals("business",token)
            val amount=if(token=="one")10 else 20
            JsonParser.parseString(when(path){
                "accounts/get"->"""{"accounts":[{"account_id":"a","name":"Checking","type":"depository","balances":{"current":$amount,"iso_currency_code":"USD"}}]}"""
                "transactions/sync"->{
                    if(step==2 && token=="two")throw java.io.IOException("lost response")
                    if(step==3)assertEquals(if(token=="two")"two1" else "one2",body["cursor"].asString)
                    val pending=step==1 || step==2 && token=="two"
                    val id=if(pending)"pending" else "settled"
                    """{"added":[{"transaction_id":"$id","account_id":"a","date":"2026-12-01","pending":$pending,"pending_transaction_id":"pending","name":"Store","amount":$amount,"iso_currency_code":"USD","personal_finance_category":{"primary":"FOOD_AND_DRINK","confidence_level":"HIGH"}}],"removed":[],"modified":[],"has_more":false,"next_cursor":"$token$step"}"""
                }
                "item/remove"->"{}"
                else->error(path)
            }).asJsonObject
        }
        fun refresh():Dashboard{
            val snapshot=Connections(state,book).refresh(api,step.toLong(),Dashboard.read(state,book))
            snapshot.save(state,book)
            val copy=JsonParser.parseString(state.toString()).asJsonObject
            state.entrySet().clear()
            copy.entrySet().forEach{state.add(it.key,it.value)}
            return Dashboard.read(state,book)!!
        }
        val initial=refresh()
        assertEquals(2,initial.rows.distinctBy{it.id}.size)
        assertEquals(2,initial.accounts.distinctBy{it.id}.size)
        val id=initial.rows.single{it.account.contains("Second")}.id!!
        Ledger.read(state,book).apply{edits[id]=Decision("Travel");save(state,book)}
        step=2
        val partial=refresh()
        assertEquals(1,partial.stale!!.size)
        assertEquals(1L,partial.updated!![extra])
        assertEquals(2,partial.rows.size)
        assertEquals("two1",state["cursor:$extra"].asString)
        step=3
        val complete=refresh()
        assertTrue(complete.stale!!.isEmpty())
        assertEquals("30.00",Dashboard.net(complete.accounts)!!["USD"])
        val summary=Ledger.read(state,book).calculate(complete.rows,YearMonth.of(2026,12),"USD")
        assertEquals("20.00",summary.spending["Travel"].toString())
        assertEquals("10.00",summary.spending["Food and drink"].toString())
        step=4
        assertEquals(2,refresh().rows.size)
        assertEquals(16,calls.size)
        assertTrue(runCatching{Connections(state,book).disconnect(api,book)}.isFailure)
        Connections(state,book).disconnect(api,extra)
        assertEquals("two:item/remove",calls.last())
        assertEquals("settled",Dashboard.read(state,book)!!.rows.single().id)
        assertFalse(state.has(extra))
        assertFalse(state.has("cursor:$extra"))
        assertTrue(Ledger.read(state,book).edits.isEmpty())
        assertEquals("business",state["Company"].asString)
    }

    @Test fun correctionsOverrideMerchantRulesAndAutomaticCategoriesAfterRestart(){
        val r=Entry("2026-12-01","Bank","Shop","-10 USD","Posted","a","card","Travel")
        val ledger=Ledger()
        assertEquals("Travel",ledger.choice(r)?.category)
        ledger.rules["shop"]="Food"
        ledger.edits["a"]=Decision("Gifts")
        ledger.save(state,book)
        val saved=Ledger.read(JsonParser.parseString(state.toString()).asJsonObject,book)
        assertEquals("Gifts",saved.choice(r)?.category)
        assertEquals("Food",saved.choice(r.copy(id="next"))?.category)
        assertEquals("Travel",Ledger.read(state,"Company").choice(r)?.category)
    }

    @Test fun reviewNeverSilentlyExcludesAndDismissalSurvivesRestart(){
        val a=Entry("2026-12-01","Card","Shop","-50 USD","Posted","a","card")
        val b=a.copy(id="b",amount="50.00 USD",accountId="other",at="2026-12-04")
        val ledger=Ledger()
        val pair=ledger.matches(listOf(a,b),"USD").single()
        assertTrue(pair.transfer)
        assertTrue(ledger.edits.isEmpty())
        assertTrue(ledger.matches(listOf(a,b.copy(at="2026-12-05")),"USD").isEmpty())
        assertTrue(ledger.matches(listOf(a,b.copy(status="Pending")),"USD").isEmpty())
        assertTrue(ledger.matches(listOf(a,b.copy(amount="50 EUR")),"USD").isEmpty())
        assertFalse(ledger.matches(listOf(a,a.copy(id="x")),"USD").single().transfer)
        ledger.dismissed.add(pair.key)
        ledger.save(state,book)
        assertTrue(Ledger.read(state,book).matches(listOf(b,a),"USD").isEmpty())
    }
}
