package org.moqui.mrfinance

import android.content.Context
import android.os.Build.VERSION.SDK_INT
import android.security.keystore.*
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

/** One hardware key per book. No software key or plaintext fallback. */
internal class Vault(context: Context, book: String) {
    private val alias = "finance.mercury.v1." + book
    private val file = AtomicFile(File(context.noBackupFilesDir, alias))
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    fun exists() = file.baseFile.exists()
    fun remove() {
        store.deleteEntry(alias)
        file.delete()
    }

    private fun generate(strong: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
        if (SDK_INT >= 30) {
            spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
        } else {
            spec.setUserAuthenticationValidityDurationSeconds(20)
        }
        if (SDK_INT >= 28) spec.setIsStrongBoxBacked(strong)
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply { init(spec.build()) }.generateKey()
    }

    fun prepare(saving: Boolean): Cipher {
        val key = if (saving) {
            check(!exists())
            if (SDK_INT >= 28) {
                try { generate(true) } catch (_: StrongBoxUnavailableException) { generate(false) }
            } else generate(false)
        } else store.getKey(alias, null) as SecretKey
        val info = SecretKeyFactory.getInstance("AES", "AndroidKeyStore")
            .getKeySpec(key, KeyInfo::class.java) as KeyInfo
        if (SDK_INT >= 31) {
            check(info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX ||
                info.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT)
        } else check(info.isInsideSecureHardware)
        check(info.isUserAuthenticationRequired)
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            if (saving) init(Cipher.ENCRYPT_MODE, key)
            else init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, file.readFully().copyOfRange(0,12)))
        }
    }

    fun seal(cipher: Cipher, bytes: ByteArray): ByteArray {
        check(cipher.iv.size == 12)
        return cipher.iv + cipher.doFinal(bytes)
    }

    fun save(sealed: ByteArray) {
        val out = file.startWrite()
        try {
            out.write(sealed)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    fun unlock(cipher: Cipher): ByteArray {
        val bytes = file.readFully()
        return cipher.doFinal(bytes, 12, bytes.size-12)
    }
}
