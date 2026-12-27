package journeys

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.io.UncheckedIOException
import java.util.concurrent.CountDownLatch

/**
 * A fake Plaid production API with test banks, in memory. fake.PlaidWire sends it each https request of the app.
 * No network and no keys. Each bank (an Item) has an access token, accounts and a transaction log. A sync answers
 * the changes after its cursor; a cursor that Plaid gave before answers the same changes again, as Plaid does.
 * A step can make a path fail with a Plaid error code, fail on the network, lose a response, or hold a request
 * until the step releases it.
 */
class FakePlaid {
    class Bank(val token: String, val institution: String) {
        val accounts = mutableListOf<JsonObject>()
        /** Changes not yet given to a sync: each is "added", "modified" or "removed" with its transaction. */
        val pending = mutableListOf<Pair<String, JsonObject>>()
        /** cursor → the page answered from it. */
        val history = linkedMapOf<String?, JsonObject>()
        var cursor: String? = null
        var pages = 0
        var removed = false
        val holdings = mutableListOf<JsonObject>()
        val securities = mutableListOf<JsonObject>()
        fun holding(account: String, security: String, ticker: String, quantity: String, value: String) = apply {
            securities.add(json("""{"security_id":"$security","ticker_symbol":"$ticker","name":"$ticker fund"}"""))
            holdings.add(json("""{"account_id":"$account","security_id":"$security","quantity":$quantity,"institution_value":$value,
                "cost_basis":null,"iso_currency_code":"USD","institution_price_as_of":"${Books.day(1)}"}"""))
        }
        fun account(id: String, name: String, current: String, type: String = "depository", currency: String = "USD", mask: String = "") = apply {
            accounts.removeIf { it["account_id"].asString == id }
            accounts.add(json("""{"account_id":"$id","name":"$name","mask":"$mask","type":"$type",
                "balances":{"current":$current,"iso_currency_code":"$currency"}}"""))
        }
        /** A charge is a positive Plaid amount; the app shows it as a negative amount. */
        fun add(id: String, account: String, date: String, amount: String, name: String, pending: Boolean = false,
                pendingId: String = "", category: String = "", confidence: String = "HIGH", currency: String = "USD") = apply {
            val pfc = if (category.isEmpty()) "null" else """{"primary":"$category","confidence_level":"$confidence"}"""
            this.pending.add("added" to json("""{"transaction_id":"$id","account_id":"$account","date":"$date","pending":$pending,
                "pending_transaction_id":${if (pendingId.isEmpty()) "null" else "\"$pendingId\""},"name":"$name","merchant_name":"$name",
                "amount":$amount,"iso_currency_code":"$currency","personal_finance_category":$pfc}"""))
        }
        fun modify(id: String, account: String, date: String, amount: String, name: String, pending: Boolean = false, currency: String = "USD") = apply {
            add(id, account, date, amount, name, pending = pending, currency = currency)
            this.pending.add("modified" to this.pending.removeAt(this.pending.lastIndex).second)
        }
        /** The page that a sync from [from] answers, as given. */
        fun page(from: String?, page: JsonObject) = apply { history[from] = page }
        /** A sync from [from] fails once with this code. */
        val failAt = mutableMapOf<String?, String>()
        /** Pages hold at most this many changes; the rest go to the next pages, with has_more. */
        var pageSize = 500
        fun remove(id: String) = apply { pending.add("removed" to json("""{"transaction_id":"$id"}""")) }
        fun sync(from: String?): JsonObject {
            failAt.remove(from)?.let { throw PlaidError(it) }
            history[from]?.let { return it }
            if (from != cursor) throw PlaidError("INVALID_CURSOR")
            var at = from
            val chunks = if (pending.isEmpty()) listOf(emptyList()) else pending.chunked(pageSize)
            chunks.forEachIndexed { i, chunk ->
                val page = json("""{"added":[],"modified":[],"removed":[],"has_more":${i < chunks.lastIndex}}""")
                for ((kind, t) in chunk) page.getAsJsonArray(kind).add(t)
                val next = "$token-c${++pages}"
                page.addProperty("next_cursor", next)
                history[at] = page
                at = next
            }
            pending.clear()
            cursor = at
            return history.getValue(from)
        }
    }
    class PlaidError(val code: String) : RuntimeException(code)

    val banks = linkedMapOf<String, Bank>()
    /** public token → access token, as Plaid Link gives them. */
    private val publicTokens = mutableMapOf<String, String>()
    /** Every request: path and body, with the client secret removed. */
    val requests = mutableListOf<Pair<String, JsonObject>>()
    /** path or "path token" → the error codes to answer, in order, before the normal answer. */
    val errors = mutableMapOf<String, ArrayDeque<String>>()
    /** path or "path token" → requests that fail on the network (no answer). */
    val down = mutableMapOf<String, Int>()
    /** path or "path token" → requests whose answer is lost after Plaid did the work. */
    val lost = mutableMapOf<String, Int>()
    /** "path token" → a hold: the request waits until the step opens it. */
    private val holds = mutableMapOf<String, Pair<CountDownLatch, CountDownLatch>>()
    private var links = 0
    /** link/token/create answers an empty token, which Plaid Link cannot open. */
    var blankLinkToken = false

    init { System.getProperties()["journey.plaid"] = java.util.function.BiFunction<String, String, Array<String>> { p, b -> answer(p, b) } }

    fun bank(token: String, institution: String = "ins_$token"): Bank = banks.getOrPut(token) { Bank(token, institution) }
    /** Plaid Link finished for this bank: the public token that Link gives the app. */
    fun linkable(bank: Bank, publicToken: String = "public-" + bank.token): String { publicTokens[publicToken] = bank.token; return publicToken }
    fun fail(key: String, vararg codes: String) { errors.getOrPut(key) { ArrayDeque() }.addAll(codes) }
    /** The next request of [key] waits. [reached] blocks until it arrives; [release] lets it go on. */
    private val armed = mutableSetOf<String>()
    fun hold(key: String) = synchronized(this) { holds[key] = CountDownLatch(1) to CountDownLatch(1); armed.add(key) }
    fun reached(key: String) = holds.getValue(key).first.count == 0L
    fun release(key: String) = holds.getValue(key).second.countDown()
    fun paths(): List<String> = synchronized(requests) { requests.map { it.first } }
    fun calls(path: String): List<JsonObject> = synchronized(requests) { requests.filter { it.first == path }.map { it.second } }

    private fun take(map: MutableMap<String, Int>, keys: List<String>): Boolean = synchronized(this) {
        for (k in keys) { val n = map[k] ?: 0; if (n > 0) { map[k] = n - 1; return true } }
        false
    }

    private fun answer(path: String, body: String): Array<String> {
        val request = JsonParser.parseString(body).asJsonObject
        val token = request["access_token"]?.asString.orEmpty()
        val keys = listOf("$path $token", path)
        synchronized(requests) { requests.add(path to request.deepCopy().apply { remove("secret") }) }
        val key = synchronized(this) { keys.firstOrNull { armed.remove(it) } }
        if (key != null) {
            val hold = holds.getValue(key)
            val me = Thread.currentThread()
            // Reached first, then held: Phone.reach never sees a held request that has not reached
            hold.first.countDown()
            @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
            synchronized(me as Object) {
                synchronized(held) { held[me] = hold.second }
                (me as Object).notifyAll()
            }
            hold.second.await()
            synchronized(held) { held.remove(me) }
        }
        if (take(down, keys)) throw UncheckedIOException(IOException("Network unreachable"))
        val code = synchronized(this) { keys.firstNotNullOfOrNull { k -> errors[k]?.removeFirstOrNull() } }
        if (code != null) return error(code)
        if (request["client_id"]?.asString.isNullOrEmpty() || request["secret"]?.asString.isNullOrEmpty()) return error("INVALID_API_KEYS")
        val result = try { synchronized(this) { handle(path, request, token) } } catch (e: PlaidError) { return error(e.code) }
        if (take(lost, keys)) throw UncheckedIOException(IOException("Connection reset"))
        return arrayOf("200", result.toString())
    }

    private fun error(code: String) = arrayOf("400", """{"error_type":"API_ERROR","error_code":"$code","error_message":"$code"}""")

    private fun item(token: String) = banks[token]?.takeUnless { it.removed } ?: throw PlaidError("INVALID_ACCESS_TOKEN")

    private fun handle(path: String, r: JsonObject, token: String): JsonObject = when (path) {
        "link/token/create" -> json("""{"link_token":"${if (blankLinkToken) "" else "link-sandbox-" + ++links}"}""")
        "item/public_token/exchange" -> {
            val access = publicTokens.remove(r["public_token"].asString) ?: throw PlaidError("INVALID_PUBLIC_TOKEN")
            json("""{"access_token":"$access","item_id":"item-$access"}""")
        }
        "item/get" -> json("""{"item":{"institution_id":"${item(token).institution}"}}""")
        "item/remove" -> { item(token).removed = true; json("{}") }
        "accounts/get" -> JsonObject().apply { add("accounts", JsonArray().apply { item(token).accounts.forEach { add(it.deepCopy()) } }) }
        "transactions/sync" -> item(token).sync(r["cursor"]?.asString).deepCopy()
        "investments/holdings/get" -> json("""{"holdings":[],"securities":[]}""").apply {
            item(token).holdings.forEach { getAsJsonArray("holdings").add(it) }
            item(token).securities.forEach { getAsJsonArray("securities").add(it) }
        }
        else -> throw PlaidError("NOT_FOUND")
    }

    companion object {
        /** Threads in a hold, with the latch that releases them. Phone.settle does not wait for a thread that is held. */
        val held: MutableMap<Thread, CountDownLatch> = mutableMapOf()
        fun isHeld(t: Thread) = synchronized(held) { (held[t]?.count ?: 0L) > 0L }
        fun json(s: String): JsonObject = JsonParser.parseString(s).asJsonObject
    }
}
