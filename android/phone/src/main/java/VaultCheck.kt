package org.moqui.mrfinance

import android.content.Context
import android.os.Build.VERSION.SDK_INT
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/** Exercises only random, disposable data. The real vault and network are never used. */
internal class VaultCheck(context: Context) {
    val store = Vault(context,"finance.check.auth.v1")
    private val challenge = UUID.randomUUID().toString()

    fun hardware(): String {
        val alias = "finance.check.hardware.v1"
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build()
            val key = KeyGenerator.getInstance("AES","AndroidKeyStore").apply { init(spec) }.generateKey()
            val info = SecretKeyFactory.getInstance("AES","AndroidKeyStore").getKeySpec(key,KeyInfo::class.java) as KeyInfo
            check(info.isInsideSecureHardware && key.encoded == null)
            val encrypt = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE,key) }
            val sealed = encrypt.doFinal(challenge.toByteArray())
            val decrypt = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,encrypt.iv))
            }
            check(String(decrypt.doFinal(sealed)) == challenge)
            return "Hardware AES-256 encryption and decryption passed."
        } finally { keys.deleteEntry(alias) }
    }

    fun unauthorized() {
        store.remove()
        check(SDK_INT >= 30)
        val cipher = store.prepare(true)
        try {
            cipher.doFinal(ByteArray(32))
            error("Operation succeeded without authorization")
        } catch (e: javax.crypto.IllegalBlockSizeException) {
            // Older Android releases expose only the platform exception text for Keymaster -26.
            val cause = e.cause ?: throw e
            if (SDK_INT >= 33 && cause is android.security.KeyStoreException) {
                check(cause.requiresUserAuthentication())
            } else {
                check(cause.javaClass.name == "android.security.KeyStoreException" &&
                    cause.message.orEmpty().contains("not authenticated",ignoreCase = true))
            }
        } catch (_: android.security.keystore.UserNotAuthenticatedException) {
            // A provider can also report the authentication requirement directly.
        } finally { store.remove() }
    }

    fun write(cipher: Cipher) {
        store.open(cipher,"""{"probe":"$challenge"}""".toByteArray()).use { it.persist() }
    }

    fun read(cipher: Cipher) {
        store.open(cipher,null).use { check(it.state["probe"].asString == challenge) }
    }
}
