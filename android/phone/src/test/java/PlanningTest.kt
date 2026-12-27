package org.moqui.mrfinance

import com.google.gson.JsonParser
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class PlanningTest {
    private val month=YearMonth.of(2028,2)
    private val usd=Account("a","Savings","150 USD","depository")
    private val target=Goal("Travel","USD",250.toBigDecimal(),0.toBigDecimal(),"2028-04","a",false)
    @Test fun rolloverIncludesOverspendingAndStopsAtMissingPlan(){
        val l=Ledger()
        val budget=Plan(200.toBigDecimal(),mapOf("Food" to 50.toBigDecimal()),0.toBigDecimal(),true)
        for(i in listOf(0L,1L,2L,4L))l.plans["${month.minusMonths(i)} USD"]=budget
        val r=Entry("2028-01-02","Card","Shop","-110 USD","Posted","a")
        l.edits["a"]=Decision("Food")
        assertEquals("-10",l.carry(listOf(r),month,"USD")["Food"].toString())
        l.plans["2028-01 USD"]=budget.copy(rollover=false)
        assertEquals("-60",l.carry(listOf(r),month,"USD")["Food"].toString())
    }
    @Test fun assetHistoryAndDebt(){
        val l=Ledger()
        l.assets["p"]=ManualAsset("Home","USD",false,mapOf("2028-01" to 200.toBigDecimal(),"2028-03" to 250.toBigDecimal()))
        l.assets["d"]=ManualAsset("Loan","USD",true,mapOf("2028-02" to 75.toBigDecimal()))
        assertEquals("200",l.adjustment("USD",month.minusMonths(1)).toString())
        assertEquals("125",l.adjustment("USD",month).toString())
        assertEquals("175",l.adjustment("USD",month.plusMonths(1)).toString())
        assertEquals("0",l.adjustment("EUR",month).toString())
    }
    @Test fun linkedSavingsAndDebt(){
        assertEquals("150",target.progress(listOf(usd)).toString())
        assertEquals("33.34",target.monthly(150.toBigDecimal(),month).toPlainString())
        assertNull(target.progress(listOf(usd.copy(balance="150 EUR"))))
        assertNull(target.progress(emptyList()))
        assertEquals("100",target.copy(debt=true).progress(listOf(usd.copy(type="loan"))).toString())
        assertEquals("0.00",target.monthly(300.toBigDecimal(),month).toString())
    }
    @Test fun oldVaultAndRestart(){
        val state=JsonParser.parseString("""{"Personal":"one","Company":"two","ledger:Personal":{"edits":{},"rules":{},"plans":{}}}""").asJsonObject
        val original=Ledger.read(state,"Personal")
        val draft=original.draft()
        draft.goals["x"]=target
        draft.bills["b"]=Bill("Gym","USD",15.toBigDecimal(),"2028-01-31",0)
        draft.holdings["z"]=Position("Fund","USD",1.toBigDecimal(),15.toBigDecimal(),null,null,"2028-01-01")
        repeat(2){ draft.save(state,"Personal") }
        assertEquals(draft,Ledger.read(JsonParser.parseString(state.toString()).asJsonObject,"Personal"))
        assertEquals(Ledger(),Ledger.read(state,"Company"))
        assertEquals(Ledger(),original)
        assertEquals("150",Dashboard.net(listOf(usd))!!["USD"])
    }
    @Test fun scheduleAnchorsAfterLeapDay(){
        val bill=Bill("Rent","USD",30.toBigDecimal(),"2028-01-31",0)
        assertEquals("2028-02-29",bill.dates(month).single().toString())
        assertEquals("2028-03-31",bill.dates(month.plusMonths(1)).single().toString())
        assertEquals(4,bill.copy(interval=7).dates(month).size)
        assertEquals(2,bill.copy(interval=14).dates(month).size)
        assertTrue(bill.copy(interval=365).dates(month).isEmpty())
        assertTrue(bill.dates(month.minusMonths(2)).isEmpty())
    }
    @Test fun reportReconcilesSplitRefundAndExclusion(){
        val l=Ledger()
        val r=Entry("2028-02-01","Card","Shop","-70 USD","Posted","a")
        l.edits["a"]=Decision("Food",split="Home",portion=20.toBigDecimal())
        l.edits["b"]=Decision("Food")
        l.edits["c"]=Decision("",excluded=true)
        val rows=listOf(r,r.copy(id="b",amount="10 USD"),r.copy(id="c"),r.copy(status="Pending"),
            r.copy(amount="-20 EUR"),r.copy(id="d",name="Payroll",amount="120 USD",at="2028-01-01"))
        val report=l.report(rows,month.minusMonths(1),month,"USD","")
        assertEquals("120",report.totals.income.toString())
        assertEquals("40",report.totals.spending["Food"].toString())
        assertEquals("60",report.byAccount["Card"].toString())
        assertEquals("60",report.byMerchant["Shop"].toString())
        assertEquals("60",report.trend.sumOf{it.second}.toString())
        assertEquals("0",l.report(rows,month,month,"USD","Payroll").totals.spent.toString())
    }
    @Test fun newLinkVerifiesBankThenFetchesHoldings(){
        val state=Plaid.project("fixture","test")
        val paths=mutableListOf<String>()
        var broken=false
        val api=Plaid(state){path,body->
            paths.add(path)
            JsonParser.parseString(when(path){
                "link/token/create"->{
                    assertEquals(730,body.getAsJsonObject("transactions")["days_requested"].asInt)
                    """{"link_token":"link"}"""
                }
                "item/public_token/exchange"->"""{"access_token":"test"}"""
                "item/get"->"""{"item":{"institution_id":"ins_example"}}"""
                "investments/holdings/get"->if(broken)"""{"securities":[]}""" else
                    """{"securities":[{"security_id":"s","ticker_symbol":"ABC"}],"holdings":[{"account_id":"a","security_id":"s","quantity":1.25,"institution_value":31.25,"cost_basis":null,"iso_currency_code":"USD"}]}"""
                else->error(path)
            }).asJsonObject
        }
        api.link("Personal",true)
        api.exchange("Personal","test","ins_example"){}
        val saved=Ledger()
        saved.holdings.putAll(api.holdings("Personal"))
        saved.save(state,"Personal")
        broken=true
        assertTrue(runCatching{api.holdings("Personal")}.isFailure)
        val last=Ledger.read(state,"Personal").holdings.values.single()
        assertNull(last.cost)
        assertEquals("31.25",last.value.toString())
        assertEquals("ABC",last.name)
        assertEquals(5,paths.size)
    }
}
