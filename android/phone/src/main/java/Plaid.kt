package org.moqui.mrfinance

import com.google.gson.*
import java.io.IOException
import java.net.Proxy
import java.net.URL
import java.time.LocalDate
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal data class Account(val id: String, val title: String, val balance: String, val type:String?=null)
internal data class Entry(val at: String, val account: String, val name: String, val amount: String, val status: String, val id:String?=null, val accountId:String?=null,val suggested:String?=null)
internal class PlaidFailure(val reason: String) : IOException()

internal class Plaid(private val state: JsonObject, private val active: () -> Boolean = { true }, private val send: (String,JsonObject) -> JsonObject = ::post) {
    companion object {
        fun project(client: String, secret: String) = JsonObject().apply {
            addProperty("client_id",client)
            addProperty("secret",secret)
            addProperty("user", UUID.randomUUID().toString())
        }

        private fun post(path: String, payload: JsonObject): JsonObject {
            val conn = URL("https://production.plaid.com/" + path).openConnection(Proxy.NO_PROXY) as HttpsURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.connectTimeout = 12000
                conn.readTimeout = 45000
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type","application/json")
                conn.setRequestProperty("Plaid-Version","2020-09-14")
                conn.doOutput = true
                conn.outputStream.bufferedWriter().use { it.write(payload.toString()) }
                val stream = if (conn.responseCode == 200) conn.inputStream else conn.errorStream ?: throw IOException()
                val response = stream.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
                if (conn.responseCode != 200) throw PlaidFailure(response.field("error_code"))
                return response
            } finally { conn.disconnect() }
        }

        private fun JsonObject.field(name: String) = get(name)?.takeUnless { it.isJsonNull }?.asString.orEmpty()
        private fun JsonObject.money(name: String, invert: Boolean = false): String {
            val amount = get(name)?.takeUnless { it.isJsonNull }?.asBigDecimal ?: return "Unavailable"
            val value = if (invert) amount.negate() else amount
            return value.setScale(maxOf(value.scale(),2)).toPlainString() + " " +
                field("iso_currency_code").ifBlank { field("unofficial_currency_code") }
        }
    }

    private fun call(path: String, cleanup: Boolean = false, body: JsonObject.() -> Unit): JsonObject {
        if (!cleanup && !active()) throw PlaidFailure("LOCKED")
        return send(path, JsonObject().apply {
            add("client_id",state.get("client_id"))
            add("secret",state.get("secret"))
            body()
        })
    }
    private fun token(book: String) = state.get(book).asString
    fun connected(book: String) = state.has(book)
    fun link(book: String, anyBank:Boolean=false): String {
        if(!connected(book) && anyBank){
            state.addProperty("select:$book",true)
        } else if (!connected(book)) {
            state.remove("select:$book")
            val choices = call("institutions/search") {
                addProperty("query","Mercury")
                add("products",JsonArray().apply { add("transactions") })
                add("country_codes",JsonArray().apply { add("US") })
            }.getAsJsonArray("institutions").map { it.asJsonObject }.filter {
                Regex("\\bMercury\\b",RegexOption.IGNORE_CASE).containsMatchIn(it.field("name")) &&
                    it.getAsJsonArray("products").any { p -> p.asString == "transactions" }
            }.map { it.get("institution_id").asString }
            if (choices.isEmpty()) throw PlaidFailure("MERCURY_UNAVAILABLE")
            state.add("institutions",JsonArray().apply { choices.forEach { add(it) } })
        }
        return call("link/token/create") {
            addProperty("client_name","Mr. Finance")
            addProperty("android_package_name","org.moqui.mrfinance")
            addProperty("language","en")
            add("country_codes",JsonArray().apply { add("US") })
            add("user",JsonObject().apply { add("client_user_id",state.get("user")) })
            if (connected(book)) {
                addProperty("access_token",token(book))
                add("update",JsonObject().apply { addProperty("account_selection_enabled",true) })
            } else {
                add("products",JsonArray().apply { add("transactions") })
                add("transactions",JsonObject().apply { addProperty("days_requested",730) })
            }
        }.get("link_token").asString
    }

    fun exchange(book: String, publicToken: String, institution: String, save: () -> Unit) {
        check(!connected(book))
        val choices = state.getAsJsonArray("institutions")?.map { it.asString }.orEmpty()
        if (institution.isBlank() || (state.get("select:$book")?.asBoolean!=true && institution !in choices)) throw PlaidFailure("WRONG_BANK")
        val access = call("item/public_token/exchange") { addProperty("public_token",publicToken) }.get("access_token").asString
        try {
            val item = call("item/get") { addProperty("access_token",access) }.getAsJsonObject("item")
            if (item.field("institution_id") != institution) throw PlaidFailure("WRONG_BANK")
            state.remove("select:$book")
            state.addProperty(book,access)
            save()
        } catch (e: Exception) {
            state.remove(book)
            try { call("item/remove",cleanup = true) { addProperty("access_token",access) } }
            catch (_: Exception) { throw PlaidFailure("CHECK_CONNECTION") }
            throw e
        }
    }

    fun remove(book: String) {
        try { call("item/remove") { addProperty("access_token",token(book)) } }
        catch (e: PlaidFailure) { if (e.reason != "INVALID_ACCESS_TOKEN") throw e }
        state.remove(book)
        Dashboard.clear(state,book)
        for(prefix in listOf("ledger","removed","cursor"))state.remove("$prefix:$book")
    }

    fun holdings(book:String):Map<String,Position>{
        val result=call("investments/holdings/get"){addProperty("access_token",token(book))}
        val securities=result.getAsJsonArray("securities").associate{v->
            val s=v.asJsonObject
            s["security_id"].asString to s.field("ticker_symbol").ifBlank{s.field("name")}
        }
        val positions=linkedMapOf<String,Position>()
        for(v in result.getAsJsonArray("holdings")){
            val h=v.asJsonObject
            val account=h["account_id"].asString
            val security=h["security_id"].asString
            val key="linked:$account:$security"
            check(key !in positions)
            val currency=h.field("iso_currency_code").ifBlank{h.field("unofficial_currency_code")}
            check(currency.isNotBlank())
            positions[key]=Position(securities[security]?.takeIf{it.isNotBlank()}?:"Other security",currency,
                h["quantity"].asBigDecimal,h["institution_value"].asBigDecimal,
                h.field("cost_basis").toBigDecimalOrNull(),account,h.field("institution_price_as_of").ifBlank{"Date unknown"})
        }
        return positions
    }

    fun accounts(book: String) = call("accounts/get") {
        addProperty("access_token",token(book))
    }.getAsJsonArray("accounts").map {
        val a = it.asJsonObject
        val mask = a.field("mask")
        Account(a.get("account_id").asString, a.field("name") + if (mask.isEmpty()) "" else "  ••" + mask,
            a.getAsJsonObject("balances").money("current"), a.field("type"))
    }

    // Stage all pages together. The caller seals state and its corresponding Dashboard in one vault write.
    fun sync(book:String,accounts:List<Account>,previous:Dashboard?,owner:String=book,prefix:String=""):List<Entry> {
        val checkpoint=state.get("cursor:$book")?.asString
        val titles=accounts.associate { it.id to it.title }
        for (attempt in 0..2) {
            val result=linkedMapOf<String,Entry>()
            if (checkpoint!=null) {
                check(previous!=null)
                previous.rows.forEach { result[requireNotNull(it.id)]=it }
            }
            val ledger=Ledger.read(state,owner)
            val removed=state.getAsJsonObject("removed:$book")?.deepCopy() ?: JsonObject()
            var cursor=checkpoint
            val visited=setOfNotNull(checkpoint).toMutableSet()
            try {
                var pages=0
                do {
                    check(active() && ++pages<=500)
                    val response=call("transactions/sync") {
                        addProperty("access_token",token(book))
                        addProperty("count",500)
                        cursor?.let { addProperty("cursor",it) }
                    }
                    for (item in response.getAsJsonArray("removed")) {
                        val id=prefix+item.asJsonObject["transaction_id"].asString
                        result.remove(id)
                        removed.addProperty(id,true)
                    }
                    for (kind in listOf("added","modified")) for (item in response.getAsJsonArray(kind)) {
                        val t=item.asJsonObject
                        val id=prefix+t["transaction_id"].asString.also{require(it.isNotBlank() && !it.startsWith("@bank/"))}
                        val account=prefix+t["account_id"].asString
                        val title=checkNotNull(titles[account])
                        val pending=t.field("pending_transaction_id").let{if(it.isBlank())"" else prefix+it}
                        if (pending.isNotEmpty() && pending!=id) {
                            result.remove(pending)
                            ledger.edits.remove(pending)?.let { ledger.edits.putIfAbsent(id,it) }
                        }
                        removed.remove(id)
                        val category=t.get("personal_finance_category")?.takeIf{it.isJsonObject}?.asJsonObject
                        val suggested=category?.takeIf{it.field("confidence_level") in setOf("HIGH","VERY_HIGH")}?.let{
                            val primary=it.field("primary")
                            when {
                                primary=="INCOME" && t["amount"].asBigDecimal.signum()<0->"Income"
                                primary in setOf("TRANSPORTATION","FOOD_AND_DRINK","RENT_AND_UTILITIES","MEDICAL","ENTERTAINMENT",
                                    "GENERAL_MERCHANDISE","PERSONAL_CARE","TRAVEL","HOME_IMPROVEMENT","BANK_FEES","GENERAL_SERVICES")
                                    && t["amount"].asBigDecimal.signum()>0 ->
                                    primary.replace('_',' ').lowercase().replaceFirstChar{c->c.uppercase()}
                                else->null
                            }
                        }
                        result[id]=Entry(t.field("date"),title,t.field("merchant_name").ifBlank{t.field("name")},
                            t.money("amount",true),if(t["pending"].asBoolean)"Pending" else "Posted",id,account,suggested)
                    }
                    val next=response["next_cursor"].asString
                    val more=response["has_more"].asBoolean
                    check(next.isNotBlank() && (!more || visited.add(next))) { "Invalid sync cursor" }
                    cursor=next
                } while(more)
                check(active())
                if(checkpoint==null && result.isEmpty() && !previous?.rows.isNullOrEmpty())throw PlaidFailure("PRODUCT_NOT_READY")
                ledger.save(state,owner)
                state.addProperty("cursor:$book",cursor)
                state.add("removed:$book",removed)
                return result.values.sortedByDescending { it.at }
            } catch(e:PlaidFailure) {
                if (e.reason!="TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION" || attempt==2)throw e
            }
        }
        error("Incomplete sync")
    }

    fun history(book: String, accounts: List<Account>, active: () -> Boolean): List<Entry> {
        val result = linkedMapOf<String,Entry>()
        val titles = accounts.associate { it.id to it.title }
        val today = LocalDate.now()
        var offset = 0
        while (active()) {
            val response = call("transactions/get") {
                addProperty("access_token",token(book))
                addProperty("start_date",today.minusDays(29).toString())
                addProperty("end_date",today.toString())
                add("options",JsonObject().apply { addProperty("count",500); addProperty("offset",offset) })
            }
            val rows = response.getAsJsonArray("transactions")
            for (item in rows) {
                val t = item.asJsonObject
                val title = titles[t.field("account_id")] ?: continue
                result[t.get("transaction_id").asString] = Entry(t.field("date"), title,
                    t.field("merchant_name").ifBlank { t.field("name") },t.money("amount",true),
                    if (t.get("pending").asBoolean) "Pending" else "Posted")
            }
            offset += rows.size()
            if (offset >= response.get("total_transactions").asInt) break
            check(rows.size() > 0)
        }
        return result.values.sortedByDescending { it.at }
    }
}
