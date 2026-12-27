package org.moqui.mrfinance

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

class EnvelopeTest {
    private val hardwareStandIn = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private var disk = ByteArray(0)
    private fun open(input: ByteArray? = null): Envelope.Session {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        if (input == null) cipher.init(Cipher.DECRYPT_MODE,hardwareStandIn,GCMParameterSpec(128,disk,0,12))
        else cipher.init(Cipher.ENCRYPT_MODE,hardwareStandIn)
        return Envelope.open(cipher,input,{ disk },{ disk = it })
    }
    @Test fun savedDashboardIsEncryptedAndScoped() {
        val input = Plaid.project("client","secret").toString().toByteArray()
        val copy = Dashboard(1234,listOf(Account("id","private-title","100")),listOf(Entry("date","title","merchant","1","pending")))
        open(input).use {
            it.state.addProperty("Personal","access")
            it.state.addProperty("Company","other")
            copy.save(it.state,"Personal")
            it.persist()
        }
        assertFalse(String(disk).contains("private-title"))
        open().use {
            assertEquals(copy,Dashboard.read(it.state,"Personal"))
            assertNull(Dashboard.read(it.state,"Company"))
            Plaid(it.state) { _,_ -> com.google.gson.JsonObject() }.remove("Personal")
            assertFalse(it.state.has("dashboard:Personal"))
        }
    }
    @Test fun roundTripAndTamper() {
        val input = Plaid.project("client","test-secret").toString().toByteArray()
        open(input).use { it.persist() }
        assertFalse(String(disk).contains("test-secret"))
        val old = disk
        open().use {
            assertEquals("test-secret",it.state["secret"].asString)
            it.state.addProperty("Company","sample-access-token")
            it.persist()
        }
        assertFalse(String(disk).contains("sample-access-token"))
        assertFalse(old.copyOfRange(60,72).contentEquals(disk.copyOfRange(60,72)))
        open().use { assertEquals("sample-access-token",it.state["Company"].asString) }
        for (pos in listOf(0,13,60,disk.lastIndex)) {
            val original = disk[pos]
            disk[pos] = (original.toInt() xor 1).toByte()
            assertThrows(AEADBadTagException::class.java) { open() }
            disk[pos] = original
        }
    }
}
