package org.moqui.mobile

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URL
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

/** All requests originate in the native activity. No web content can read a response or ask for a signature. */
internal object FinanceClient {
    private const val alias = "finance.plaid.device.v1"
    private val originPattern = Regex("https://[a-z0-9.-]+[.]ts[.]net:[0-9]{1,5}")
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    fun forget() = keys().deleteEntry(alias)
    fun prepare() {
        if (keys().containsAlias(alias)) return
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationValidityDurationSeconds(300)
            .build()
        KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
    }
    fun origin(value: String) = value.substringBefore('#').trimEnd('/').also {
        require(originPattern.matches(it))
    }

    private fun send(server: String, route: String, body: JSONObject): JSONObject {
        val conn = URL(origin(server) + route).openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = 12000
            conn.readTimeout = 90000
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode != 200) throw java.io.IOException("Request failed")
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
    }

    fun call(server: String, action: String, args: JSONObject): JSONObject {
        val store = keys()
        val challenge = send(server, "/challenge", JSONObject()).getString("nonce")
        val body = JSONObject().put("action", action).put("nonce", challenge).put("origin", server)
            .put("args", args).put("device", encode(store.getCertificate(alias).publicKey.encoded))
        val bytes = body.toString().toByteArray()
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(store.getKey(alias, null) as PrivateKey)
        sig.update(bytes)
        return send(server, "/bank", JSONObject().put("body", encode(bytes)).put("signature", encode(sig.sign())))
    }
}
