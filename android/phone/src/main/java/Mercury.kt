package org.moqui.mrfinance

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.Proxy
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal data class Account(val id: String, val title: String, val balance: String)
internal data class Entry(val at: String, val account: String, val name: String, val amount: String, val status: String)
internal class Rejected : IOException()
internal class Mercury(private val read: (String) -> JsonObject) {
    companion object {
        fun direct(token: ByteArray) = Mercury { path ->
            val conn = URL("https://api.mercury.com/api/v1/" + path).openConnection(Proxy.NO_PROXY) as HttpsURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.connectTimeout = 12000
                conn.readTimeout = 20000
                conn.requestMethod = "GET"
                conn.setRequestProperty("Accept","application/json")
                conn.setRequestProperty("Authorization","Bearer " + String(token, Charsets.US_ASCII))
                when (conn.responseCode) {
                    200 -> conn.inputStream.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
                    401,403 -> throw Rejected()
                    else -> throw IOException()
                }
            } finally { conn.disconnect() }
        }
    }

    private fun JsonObject.field(name: String) = get(name)?.takeUnless { it.isJsonNull }?.asString.orEmpty()
    private fun JsonObject.money(name: String) = get(name)?.takeUnless { it.isJsonNull }
        ?.asBigDecimal?.let { it.setScale(maxOf(it.scale(),2)).toPlainString() + " USD" } ?: "Unavailable"

    fun accounts(): List<Account> {
        val accounts = linkedMapOf<String,Account>()
        var cursor = ""
        while (true) {
            val page = read("accounts?limit=1000" + cursor).getAsJsonArray("accounts")
            for (item in page) {
                val a = item.asJsonObject
                val id = UUID.fromString(a.field("id")).toString()
                val name = a.field("nickname").ifBlank { a.field("name") }.ifBlank { a.field("kind") }
                val mask = a.field("accountNumber").takeLast(4)
                check(id !in accounts)
                accounts[id] = Account(id, name + if (mask.isEmpty()) "" else "  ••" + mask, a.money("currentBalance"))
            }
            if (page.size() < 1000) return accounts.values.toList()
            cursor = "&start_after=" + accounts.keys.last()
        }
    }

    fun history(account: Account, active: () -> Boolean): List<Entry> {
        val result = linkedMapOf<String,Entry>()
        var offset = 0
        while (active()) {
            val response = read("account/" + account.id + "/transactions?limit=500&order=desc&offset=" + offset)
            val rows = response.getAsJsonArray("transactions")
            for (item in rows) {
                val t = item.asJsonObject
                val id = t.field("id")
                check(id.isNotEmpty())
                result[id] = Entry(t.field("postedAt").ifBlank { t.field("createdAt") }, account.title,
                    t.field("counterpartyName").ifBlank { t.field("description") }.ifBlank { "Transaction" },
                    t.money("amount"), t.field("status"))
            }
            offset += rows.size()
            if (offset >= response.get("total").asInt) break
            check(rows.size() > 0)
        }
        return result.values.toList()
    }
}
