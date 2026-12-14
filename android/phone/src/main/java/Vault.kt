package org.moqui.mrfinance

import android.content.Context
import android.os.Build.VERSION.SDK_INT
import android.security.keystore.*
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

/** Hardware key wraps a random data key for this installation. No software key or plaintext fallback. */
internal class Vault(context: Context, private val alias: String = "finance.plaid.v2") {
    var protection = ""
        private set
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
        if (SDK_INT >= 35) spec.setUnlockedDeviceRequired(true)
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
        check(info.isUserAuthenticationRequired && info.isUserAuthenticationRequirementEnforcedBySecureHardware)
        check(info.keySize == 256 && key.encoded == null)
        if (SDK_INT >= 30) check(info.userAuthenticationValidityDurationSeconds <= 0)
        protection = when {
            SDK_INT < 31 -> "Hardware Keystore"
            info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX -> "StrongBox"
            else -> "Trusted execution environment"
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            if (saving) init(Cipher.ENCRYPT_MODE, key)
            else init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, file.readFully().copyOfRange(0,12)))
        }
    }

    private fun save(sealed: ByteArray) {
        val out = file.startWrite()
        try {
            out.write(sealed)
            file.finishWrite(out)
            check(file.readFully().contentEquals(sealed))
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    fun open(cipher: Cipher, input: ByteArray?) = Envelope.open(cipher,input,file::readFully,::save)
}
