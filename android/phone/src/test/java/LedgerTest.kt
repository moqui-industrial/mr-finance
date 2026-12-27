package org.moqui.mrfinance

import com.google.gson.JsonParser
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class LedgerTest {
    private fun row(id:String,amount:String,status:String="Posted")=Entry("2026-12-02","A","merchant","$amount USD",status,id,"a")
    @Test fun refundTransferSplitAndPending() {
        val ledger=Ledger()
        ledger.edits["transfer"]=Decision("",excluded=true)
        ledger.edits["buy"]=Decision("Meals",split="Gifts",portion=40.toBigDecimal())
        ledger.edits["refund"]=Decision("Meals")
        val s=ledger.calculate(listOf(row("pay","3000"),row("buy","-120"),row("refund","20"),row("transfer","-500"),row("hold","-25","Pending")),YearMonth.of(2026,12),"USD")
        assertEquals("60",s.spending["Meals"].toString())
        assertEquals("40",s.spending["Gifts"].toString())
        assertEquals("100",s.spent.toString())
        assertEquals("2900",(s.income-s.spent).toString())
        assertEquals("25",s.pending.toString())
    }
    @Test fun retryMovesEditsAndIsolatesBooks() {
        val state=Plaid.project("a","b")
        state.addProperty("Personal","one")
        state.addProperty("Company","two")
        state.addProperty("cursor:Personal","original")
        val old=Ledger()
        old.edits["p"]=Decision("Meals")
        old.save(state,"Personal")
        val a=listOf(Account("a","Checking","100 USD"))
        var attempt=0
        val api=Plaid(state){ _,body ->
            assertEquals("original",state["cursor:Personal"].asString)
            if(attempt++==1)throw PlaidFailure("TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION")
            assertEquals("original",body["cursor"].asString)
            JsonParser.parseString("""{"added":[{"date":"2026-12-02","account_id":"a","transaction_id":"s","pending_transaction_id":"p","amount":27,"iso_currency_code":"USD","pending":false}],"modified":[],"removed":[{"transaction_id":"p"}],"next_cursor":"new","has_more":${attempt==1}}""").asJsonObject
        }
        val result=api.sync("Personal",a,Dashboard(1,a,listOf(row("p","-25","Pending"))))
        assertEquals("-27.00 USD",result.single().amount)
        assertEquals("Meals",Ledger.read(state,"Personal").choice(result.single())?.category)
        assertNull(Ledger.read(state,"Company").choice(result.single()))
        assertEquals("new",state["cursor:Personal"].asString)
        val deleted=Plaid(state){_,_->JsonParser.parseString("""{"added":[],"modified":[],"removed":[{"transaction_id":"s"}],"next_cursor":"final","has_more":false}""").asJsonObject}
        assertTrue(deleted.sync("Personal",a,Dashboard(2,a,result)).isEmpty())
        assertTrue(state.getAsJsonObject("removed:Personal").has("s"))
    }

    @Test fun cursorCycleStopsWithoutMovingCheckpoint() {
        val state=Plaid.project("a","b")
        state.addProperty("Personal","one")
        state.addProperty("cursor:Personal","start")
        val before=state.toString()
        var calls=0
        val api=Plaid(state){_,_ ->
            val next=if(++calls==1)"another" else "start"
            JsonParser.parseString("""{"added":[],"modified":[],"removed":[],"next_cursor":"$next","has_more":true}""").asJsonObject
        }
        val result=runCatching { api.sync("Personal",emptyList(),Dashboard(1,emptyList(),emptyList())) }
        assertTrue(result.isFailure)
        assertEquals(2,calls)
        assertEquals(before,state.toString())
    }

    @Test fun separateAssetsAndDebts() {
        val rows=listOf(Account("a","Checking","100 USD","depository"),Account("b","Loan","40 USD","loan"),Account("c","Credit","-1 EUR","credit"))
        assertEquals(mapOf("USD" to "60","EUR" to "1"),Dashboard.net(rows))
        assertNull(Dashboard.net(rows+Account("d","Unknown","1 USD")))
        val state=Plaid.project("a","b")
        state.addProperty("Personal","one")
        for(t in listOf(1000000000000L,1000000000010L,1006000000000L))Dashboard(t,rows,emptyList()).save(state,"Personal")
        assertEquals(2,Dashboard.read(state,"Personal")!!.balances!!.size)
        Dashboard.clear(state,"Personal")
        assertNull(Dashboard.read(state,"Personal"))
    }
}
