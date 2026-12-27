package org.moqui.mrfinance

import com.google.gson.Gson
import com.google.gson.JsonObject
import java.text.DateFormat
import java.util.Date

/** This lives only inside the authenticated envelope. Each view keeps its last complete read. */
internal data class Dashboard(val savedAt: Long, val accounts: List<Account>, val rows: List<Entry>, var balances:Map<String,Map<String,String>>?=null,
    val updated:Map<String,Long>?=null,val stale:List<String>?=null) {
    fun label() = "Saved " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(savedAt))
    fun save(state: JsonObject, book: String) {
        require(state.has(book))
        val old=read(state,book)?.balances.orEmpty()
        val month=java.time.Instant.ofEpochMilli(savedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString().take(7)
        val amounts=if(stale.isNullOrEmpty())net(accounts) else null
        balances=if(amounts==null) old else (old+(month to amounts)).toSortedMap().entries.toList().takeLast(120).associate{it.toPair()}
        state.add("dashboard:$book", codec.toJsonTree(this))
    }
    companion object {
        fun net(accounts:List<Account>):Map<String,String>? {
            if(accounts.isEmpty())return null
            val amounts=sortedMapOf<String,java.math.BigDecimal>()
            for(a in accounts){
                val value=a.balance.substringBefore(" ").toBigDecimalOrNull()?:return null
                val currency=a.balance.substringAfter(" ","")
                if(!currency.matches(Regex("[A-Z]{3}")))return null
                val signed=when(a.type){
                    "credit","loan" -> -value
                    "depository","investment","brokerage" -> value
                    else -> return null
                }
                amounts[currency]=(amounts[currency]?:java.math.BigDecimal.ZERO)+signed
            }
            return amounts.mapValues{it.value.toPlainString()}
        }
        private val codec = Gson()
        fun read(state: JsonObject, book: String): Dashboard? {
            if (!state.has(book)) return null
            return runCatching { codec.fromJson(state.get("dashboard:$book"),Dashboard::class.java) }.getOrNull()
        }
        fun clear(state: JsonObject, book: String) { state.remove("dashboard:$book") }
    }
}
