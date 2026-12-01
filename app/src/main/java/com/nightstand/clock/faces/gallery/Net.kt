package com.nightstand.clock.faces.gallery

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Minimal HTTP seam (real: HttpURLConnection; tests: a fake). */
interface Http {
    class Response(val code: Int, val body: ByteArray) { val text get() = String(body) }
    fun request(method: String, url: String, headers: Map<String, String>, form: Map<String, String>? = null): Response
}

object UrlHttp : Http {
    override fun request(method: String, url: String, headers: Map<String, String>, form: Map<String, String>?): Http.Response {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 15_000; c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "Nightstand-FaceGallery")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (form != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                val body = form.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val out = ByteArrayOutputStream()
            stream?.use { s -> val b = ByteArray(64 * 1024); while (true) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n) } }
            return Http.Response(code, out.toByteArray())
        } finally { c.disconnect() }
    }
}

/** Where the catalog's access token lives (only needed for a private catalog). */
interface TokenStore {
    var token: String?
}

/**
 * The token, encrypted with an Android Keystore AES key (never leaves the secure
 * hardware); the ciphertext sits in app-private preferences. If the keystore is
 * unavailable the token isn't stored at all (sign in again next time).
 */
class KeystoreTokenStore(c: Context) : TokenStore {
    private val sp = c.getSharedPreferences("face_gallery_auth", Context.MODE_PRIVATE)
    private val alias = "nightstand-face-catalog"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return g.generateKey()
    }

    override var token: String?
        get() = runCatching {
            val blob = Base64.decode(sp.getString("t", null) ?: return null, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, 12))
            String(cipher.doFinal(blob, 12, blob.size - 12))
        }.getOrNull()
        set(v) {
            if (v == null) { sp.edit().remove("t").apply(); return }
            runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key())
                val ct = cipher.doFinal(v.toByteArray())
                sp.edit().putString("t", Base64.encodeToString(cipher.iv + ct, Base64.NO_WRAP)).apply()
            }
        }
}

