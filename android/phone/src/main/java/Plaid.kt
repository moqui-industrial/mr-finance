package org.moqui.mrfinance

import com.google.gson.*
import java.io.IOException
import java.net.Proxy
import java.net.URL
import java.time.LocalDate
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal data class Account(val id: String, val title: String, val balance: String)
internal data class Entry(val at: String, val account: String, val name: String, val amount: String, val status: String)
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
    fun link(book: String): String {
        if (!connected(book)) {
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
                add("transactions",JsonObject().apply { addProperty("days_requested",30) })
            }
        }.get("link_token").asString
    }

    fun exchange(book: String, publicToken: String, institution: String, save: () -> Unit) {
        check(!connected(book))
        val choices = state.getAsJsonArray("institutions").map { it.asString }
        if (institution !in choices) throw PlaidFailure("WRONG_BANK")
        val access = call("item/public_token/exchange") { addProperty("public_token",publicToken) }.get("access_token").asString
        try {
            val item = call("item/get") { addProperty("access_token",access) }.getAsJsonObject("item")
            if (item.field("institution_id") != institution) throw PlaidFailure("WRONG_BANK")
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
    }

    fun accounts(book: String) = call("accounts/get") {
        addProperty("access_token",token(book))
    }.getAsJsonArray("accounts").map {
        val a = it.asJsonObject
        val mask = a.field("mask")
        Account(a.get("account_id").asString, a.field("name") + if (mask.isEmpty()) "" else "  ••" + mask,
            a.getAsJsonObject("balances").money("current"))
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
