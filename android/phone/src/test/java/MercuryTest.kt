package org.moqui.mrfinance

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class MercuryTest {
    @Test fun balancesAndHistory() {
        val uuid = "00000000-1111-2222-3333-444444444444"
        val api = Mercury { path ->
            JsonParser.parseString(when (path) {
                "accounts?limit=1000" -> """{"accounts":[{"id":"$uuid","name":"Test","accountNumber":"12345678","currentBalance":9007199254740993.07}]}"""
                "account/$uuid/transactions?limit=500&order=desc&offset=0" ->
                    """{"total":2,"transactions":[{"id":"a","amount":-0.01,"status":"pending","postedAt":null,"createdAt":"2026-01-01"}]}"""
                "account/$uuid/transactions?limit=500&order=desc&offset=1" ->
                    """{"total":2,"transactions":[{"id":"b","amount":0.001,"status":"sent"}]}"""
                else -> error("Unexpected endpoint")
            }).asJsonObject
        }
        val a = api.accounts().single()
        assertEquals("9007199254740993.07 USD",a.balance)
        assertEquals("Test  ••5678",a.title)
        val rows = api.history(a) { true }
        assertEquals(listOf("-0.01 USD","0.001 USD"), rows.map { it.amount })
        assertEquals("pending",rows.first().status)
        assertEquals("2026-01-01",rows.first().at)
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidAccountId() {
        Mercury { JsonParser.parseString("""{"accounts":[{"id":"../bad"}]}""").asJsonObject }.accounts()
    }
}
