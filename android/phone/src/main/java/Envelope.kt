package org.moqui.mrfinance

import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/** The authenticated hardware cipher wraps the data key. Each update uses a fresh GCM nonce. */
internal object Envelope {
    private fun seal(cipher: Cipher, bytes: ByteArray): ByteArray {
        check(cipher.iv.size == 12)
        return cipher.iv + cipher.doFinal(bytes)
    }

    fun open(cipher: Cipher, input: ByteArray?, read: () -> ByteArray, save: (ByteArray) -> Unit): Session {
        if (input != null) {
            val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            return try { Session(key,seal(cipher,key),decode(input),save) }
            catch (e: Exception) { key.fill(0); throw e }
        }
        val bytes = read()
        // 12-byte IV + wrapped 32-byte key + 16-byte tag, then a second IV and sealed JSON.
        require(bytes.size >= 88)
        val key = cipher.doFinal(bytes,12,48)
        try {
            val aes = Cipher.getInstance("AES/GCM/NoPadding")
            aes.init(Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(key,"AES"), GCMParameterSpec(128,bytes,60,12))
            val plain = aes.doFinal(bytes,72,bytes.size-72)
            try { return Session(key,bytes.copyOfRange(0,60),decode(plain),save) }
            finally { plain.fill(0) }
        } catch (e: Exception) { key.fill(0); throw e }
    }

    private fun decode(bytes: ByteArray) = com.google.gson.JsonParser.parseString(String(bytes,Charsets.UTF_8)).asJsonObject

    class Session(private val key: ByteArray, private val wrapped: ByteArray,
                        val state: com.google.gson.JsonObject, private val save: (ByteArray) -> Unit): AutoCloseable {
        fun persist() {
            val aes = Cipher.getInstance("AES/GCM/NoPadding")
            aes.init(Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key,"AES"))
            val plain = state.toString().toByteArray()
            try { save(wrapped + seal(aes,plain)) } finally { plain.fill(0) }
        }
        override fun close() {
            key.fill(0)
            state.entrySet().clear()
        }
    }
}
