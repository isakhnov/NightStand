package com.nightstand.clock.faces.gallery

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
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

/**
 * Sign-in with GitHub's device flow for the "Nightstand Faces" GitHub App: the app
 * shows a short code, GitHub opens in the browser (already signed in), the user
 * confirms. The app only ever gets what the GitHub App allows: read-only contents of
 * the repositories it's installed on. No client secret (it's a public app); the
 * GitHub App is set to issue non-expiring user tokens, so there's no refresh step.
 */
class DeviceFlow(private val http: Http, private val clientId: String) {
    data class Code(val deviceCode: String, val userCode: String, val verificationUri: String, val intervalS: Int, val expiresInS: Int)
    sealed class Poll {
        object Pending : Poll()
        data class SlowDown(val intervalS: Int) : Poll()
        data class Token(val token: String) : Poll()
        data class Failed(val reason: String) : Poll()
    }

    fun start(): Code {
        val r = http.request("POST", "https://github.com/login/device/code", mapOf("Accept" to "application/json"), mapOf("client_id" to clientId))
        val j = JSONObject(r.text)
        require(r.code == 200 && j.has("device_code")) { j.optString("error_description", "GitHub said ${r.code}") }
        return Code(j.getString("device_code"), j.getString("user_code"), j.getString("verification_uri"),
            j.optInt("interval", 5), j.optInt("expires_in", 900))
    }

    fun poll(code: Code): Poll {
        val r = http.request("POST", "https://github.com/login/oauth/access_token", mapOf("Accept" to "application/json"),
            mapOf("client_id" to clientId, "device_code" to code.deviceCode, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"))
        val j = runCatching { JSONObject(r.text) }.getOrElse { return Poll.Failed("GitHub said ${r.code}") }
        j.optString("access_token").takeIf { it.isNotEmpty() }?.let { return Poll.Token(it) }
        return when (j.optString("error")) {
            "authorization_pending" -> Poll.Pending
            "slow_down" -> Poll.SlowDown(j.optInt("interval", code.intervalS + 5))
            "expired_token" -> Poll.Failed("The code expired — start again")
            "access_denied" -> Poll.Failed("Cancelled on GitHub")
            else -> Poll.Failed(j.optString("error_description", j.optString("error", "GitHub said ${r.code}")))
        }
    }
}

/** Where the GitHub token lives. */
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
    private val alias = "nightstand-face-gallery"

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

/**
 * The "Nightstand Faces" GitHub App (public client: no secret). Created by the owner
 * with read-only Contents permission, device flow enabled and user-token expiry off;
 * installed only on the face repositories. Blank until it exists: the gallery then
 * says so instead of signing in.
 */
object GitHubApp {
    const val CLIENT_ID = ""
}
