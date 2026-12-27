package org.moqui.mrfinance

import com.google.gson.Gson
import com.google.gson.JsonObject
import java.math.BigDecimal
import java.time.YearMonth

internal data class Decision(val category:String, val note:String="", val excluded:Boolean=false,
    val split:String="", val portion:BigDecimal=BigDecimal.ZERO)
internal data class Plan(val income:BigDecimal, val limits:Map<String,BigDecimal>, val goals:BigDecimal,val rollover:Boolean=false)
internal data class Ledger(val edits:MutableMap<String,Decision> = mutableMapOf(),
    val plans:MutableMap<String,Plan> = mutableMapOf(), val rules:MutableMap<String,String> = mutableMapOf(),
    val dismissed:MutableSet<String> = mutableSetOf(),
    val goals:MutableMap<String,Goal> = mutableMapOf(),
    val holdings:MutableMap<String,Position> = mutableMapOf(),
    val assets:MutableMap<String,ManualAsset> = mutableMapOf(),
    val bills:MutableMap<String,Bill> = mutableMapOf()) {
    fun draft()=copy(dismissed=dismissed.toMutableSet(),edits=edits.toMutableMap(),plans=plans.toMutableMap(),rules=rules.toMutableMap(),
        assets=assets.toMutableMap(),goals=goals.toMutableMap(),holdings=holdings.toMutableMap(),bills=bills.toMutableMap())
    companion object {
        private val gson=Gson()
        fun read(state:JsonObject,book:String) = state.get("ledger:$book")?.let { gson.fromJson(it,Ledger::class.java) } ?: Ledger()
    }
    fun save(state:JsonObject,book:String) {
        require(state.has(book))
        state.add("ledger:$book",gson.toJsonTree(this))
    }
    fun choice(e:Entry) = edits[e.id] ?: rules[e.name.lowercase()]?.let { Decision(it) } ?: e.suggested?.let{Decision(it)}
    fun calculate(rows:List<Entry>, month:YearMonth, currency:String): Summary {
        val result=Summary()
        for (row in rows) {
            if (!row.at.startsWith("$month-") || row.amount.substringAfter(" ","")!=currency) continue
            val value=row.amount.substringBefore(' ').toBigDecimalOrNull() ?: continue
            val decision=choice(row)
            if (decision?.excluded==true) continue
            if (row.status=="Pending") { result.pending-=value;continue }
            if (decision==null) result.review++
            if (value.signum()>0 && (decision==null || decision.category=="Income")) { result.income+=value;continue }
            val category=decision?.category?:"Uncategorized"
            val part=if (decision!=null && decision.split.isNotBlank() && decision.portion.signum()>0 &&
                decision.portion<value.abs()) decision.portion*value.signum().toBigDecimal() else BigDecimal.ZERO
            result.add(category,part-value)
            if (part.signum()!=0) result.add(decision!!.split,part.negate())
        }
        return result
    }
}
internal class Summary {
    var income=BigDecimal.ZERO
    var pending=BigDecimal.ZERO
    var review=0
    val spending=sortedMapOf<String,BigDecimal>()
    val spent get()=spending.values.fold(BigDecimal.ZERO,BigDecimal::add)
    fun add(key:String,value:BigDecimal){spending[key]=(spending[key]?:BigDecimal.ZERO)+value}
}
