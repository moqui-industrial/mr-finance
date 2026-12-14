package org.moqui.mrfinance

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class PlaidTest {
    private val state = Plaid.project("my-client","fixture-secret")
    private val paths = mutableListOf<String>()
    private var institution = "ins_fixture"
    private val api = Plaid(state) { path, body ->
        paths.add(path)
        assertEquals("my-client", body["client_id"].asString)
        assertEquals("fixture-secret", body["secret"].asString)
        JsonParser.parseString(when(path) {
            "institutions/search" -> """{"institutions":[{"name":"Mercury","institution_id":"ins_fixture","products":["transactions"]}]}"""
            "link/token/create" -> {
                assertEquals("org.moqui.mrfinance",body["android_package_name"].asString)
                if (body.has("access_token")) {
                    assertTrue(body.getAsJsonObject("update")["account_selection_enabled"].asBoolean)
                    assertFalse(body.has("products"))
                } else assertEquals("""["transactions"]""",body["products"].toString())
                """{"link_token":"link"}"""
            }
            "item/public_token/exchange" -> {
                assertEquals("temporary",body["public_token"].asString)
                """{"access_token":"long-lived"}"""
            }
            "item/get" -> """{"item":{"institution_id":"$institution"}}"""
            "item/remove" -> "{}"
            "accounts/get" -> """{"accounts":[{"account_id":"a","name":"Checking","mask":"0123","balances":{"current":9007199254740993.07,"iso_currency_code":"USD"}}]}"""
            "transactions/get" -> when(body.getAsJsonObject("options")["offset"].asInt) {
                0 -> """{"total_transactions":2,"transactions":[{"transaction_id":"1","account_id":"a","date":"2026-01-02","amount":0.01,"pending":true,"iso_currency_code":"USD"}]}"""
                1 -> """{"total_transactions":2,"transactions":[{"transaction_id":"2","account_id":"a","date":"2026-01-01","amount":-0.001,"pending":false,"iso_currency_code":"USD"}]}"""
                else -> error("Unexpected page")
            }
            else -> error("Unexpected endpoint")
        }).asJsonObject
    }

    @Test fun linkReadUpdateAndRevoke() {
        assertEquals("link",api.link("Personal"))
        var saved = false
        api.exchange("Personal","temporary","ins_fixture") { saved = true }
        assertTrue(saved)
        assertFalse(api.connected("Company"))
        val accounts = api.accounts("Personal")
        assertEquals("9007199254740993.07 USD",accounts.single().balance)
        val rows = api.history("Personal",accounts) { true }
        assertEquals(listOf("-0.01 USD","0.001 USD"),rows.map { it.amount })
        assertEquals("Pending",rows.first().status)
        api.link("Personal")
        assertEquals(1,paths.count { it == "item/public_token/exchange" })
        api.remove("Personal")
        assertFalse(api.connected("Personal"))
    }

    @Test fun rejectOtherBankBeforeExchange() {
        api.link("Company")
        assertThrows(PlaidFailure::class.java) {
            api.exchange("Company","temporary","other") { fail() }
        }
        assertFalse(paths.contains("item/public_token/exchange"))
    }

    @Test fun verifyBankAfterExchange() {
        api.link("Company")
        institution = "other"
        assertThrows(PlaidFailure::class.java) {
            api.exchange("Company","temporary","ins_fixture") { fail() }
        }
        assertEquals("item/remove",paths.last())
        assertFalse(api.connected("Company"))
    }

    @Test fun revokeOnStorageFailure() {
        api.link("Personal")
        assertThrows(IllegalStateException::class.java) {
            api.exchange("Personal","temporary","ins_fixture") { error("storage full") }
        }
        assertEquals("item/remove",paths.last())
        assertFalse(api.connected("Personal"))
    }

    @Test fun lockedSessionCannotReadOrDisconnect() {
        state.addProperty("Company","fixture")
        val locked = Plaid(state,active = { false }) { _,_ -> error("Network access while locked") }
        assertThrows(PlaidFailure::class.java) { locked.accounts("Company") }
        assertThrows(PlaidFailure::class.java) { locked.remove("Company") }
        assertTrue(locked.connected("Company"))
    }

    @Test fun lockedDuringExchangeRevokesOnlyTheNewItem() {
        api.link("Personal")
        var active = true
        val requests = mutableListOf<String>()
        val attempt = Plaid(state,active = { active }) { path, body ->
            requests.add(path)
            if (path == "item/remove") assertEquals("just-issued",body["access_token"].asString)
            active = false
            JsonParser.parseString("""{"access_token":"just-issued"}""").asJsonObject
        }
        assertThrows(PlaidFailure::class.java) {
            attempt.exchange("Personal","temporary","ins_fixture") { fail() }
        }
        assertEquals(listOf("item/public_token/exchange","item/remove"),requests)
        assertFalse(attempt.connected("Personal"))
    }
}
