package com.nightstand.clock.faces.gallery

import android.content.Context
import android.net.Uri
import com.nightstand.clock.faces.FacePacks
import com.nightstand.clock.faces.PhotoFace
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.security.MessageDigest

/**
 * The in-app face gallery, driven by one catalog.json: its packs (with links to
 * each zip and preview, relative to the catalog or absolute) are listed with their
 * previews and installed/updated/removed in one tap. A private catalog (e.g. a
 * private GitHub repo) needs a read-only access token, pasted once and kept
 * encrypted. Downloads are checked against the catalog's size and SHA-256.
 */
class FaceGallery(
    private val c: Context,
    private val http: Http = UrlHttp,
    private val tokens: TokenStore = KeystoreTokenStore(c),
    private val catalogUrl: String = DEFAULT_CATALOG,
) {
    data class Entry(
        val id: String, val title: String, val subtitle: String, val version: Int,
        val zipUrl: String, val bytes: Long, val sha256: String, val previewUrl: String?,
    )
    enum class Status { NEW, INSTALLED, UPDATE }
    data class Installed(val faceId: String, val version: Int, val sha256: String?)

    /** The catalog said "not found / not allowed": it's private and needs a token. */
    class NeedsToken : Exception("This catalog is private: paste a read-only access token")

    val hasToken get() = tokens.token != null
    fun setToken(t: String?) { tokens.token = t?.trim()?.takeIf { it.isNotEmpty() } }

    private val sp = c.getSharedPreferences("face_gallery", Context.MODE_PRIVATE)

    private fun get(url: String): Http.Response {
        val h = mutableMapOf("Accept" to "*/*")
        tokens.token?.let { h["Authorization"] = "token $it" }
        return http.request("GET", url, h)
    }

    /** Fetch and parse the catalog (also cached for the offline "new" badge). */
    fun refresh(): List<Entry> {
        val r = get(catalogUrl)
        if (r.code == 401 || r.code == 403 || r.code == 404) throw NeedsToken()
        check(r.code == 200) { "Couldn't read the catalog (${r.code})" }
        val entries = parseCatalog(catalogUrl, r.text)
        sp.edit().putString("catalog", r.text).putLong("checkedAt", System.currentTimeMillis()).apply()
        return entries
    }

    /** Last fetched catalog (no network). */
    fun cached(): List<Entry> = runCatching { parseCatalog(catalogUrl, sp.getString("catalog", null) ?: return emptyList()) }
        .getOrDefault(emptyList())

    fun checkedAt() = sp.getLong("checkedAt", 0)

    /** Packs to badge: new or with an update. */
    fun newCount(entries: List<Entry> = cached()) = entries.count { status(it) != Status.INSTALLED }

    fun status(e: Entry): Status {
        val inst = installed().firstOrNull { it.faceId == PhotoFace.ID_PREFIX + e.id } ?: return Status.NEW
        return if (inst.version < e.version) Status.UPDATE else Status.INSTALLED
    }

    /** Installed photo faces, with the catalog version they came from (0: imported from a file). */
    fun installed(): List<Installed> = FacePacks.installedDirs(c).map { d ->
        val meta = File(d, SOURCE).takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
        Installed(PhotoFace.ID_PREFIX + d.name, meta?.optInt("version", 0) ?: 0, meta?.optString("sha256"))
    }

    /** Preview bytes (cached on disk). */
    fun preview(e: Entry): ByteArray? {
        val url = e.previewUrl ?: return null
        val f = File(c.cacheDir, "face-gallery/${e.id}_${e.version}.png")
        if (f.exists()) return f.readBytes()
        val r = get(url)
        if (r.code != 200) return null
        f.parentFile?.mkdirs(); f.writeBytes(r.body)
        return r.body
    }

    /** Download, verify, install (or update). Returns the face id. */
    fun install(e: Entry): String {
        val r = get(e.zipUrl)
        check(r.code == 200) { "Download failed (${r.code})" }
        check(r.body.size.toLong() == e.bytes && sha256(r.body) == e.sha256) { "Download didn't match the catalog — try again" }
        val tmp = File(c.cacheDir, "face-gallery-${e.id}.zip").apply { writeBytes(r.body) }
        try {
            val faceId = FacePacks.import(c, Uri.fromFile(tmp))
            File(FacePacks.dir(c, faceId), SOURCE).writeText(JSONObject().put("version", e.version).put("sha256", e.sha256).toString())
            return faceId
        } finally { tmp.delete() }
    }

    fun remove(faceId: String) = FacePacks.remove(c, faceId)

    companion object {
        const val SOURCE = "source.json"

        /** The owner's face catalog: catalog.json at the root of the private face repository. */
        const val DEFAULT_CATALOG = "https://raw.githubusercontent.com/isakhnov/nightstand-private/main/catalog.json"

        /** Catalog entries; "zip"/"preview" (or "url"/"previewUrl") are resolved against the catalog's own URL. */
        fun parseCatalog(catalogUrl: String, json: String): List<Entry> {
            val o = JSONObject(json)
            require(o.optString("kind") == "nightstand-facepacks") { "not a face catalog" }
            val a = o.optJSONArray("packs") ?: return emptyList()
            val base = URI(catalogUrl)
            fun abs(p: String) = base.resolve(p).toString()
            return List(a.length()) { a.getJSONObject(it) }.mapNotNull { p ->
                val zip = p.optString("url").ifEmpty { p.optString("zip") }
                if (!zip.endsWith(".zip") || zip.contains("..")) return@mapNotNull null
                val prev = p.optString("previewUrl").ifEmpty { p.optString("preview") }.takeIf { it.isNotEmpty() && !it.contains("..") }
                Entry(p.getString("id"), p.optString("title", p.getString("id")), p.optString("subtitle"), p.optInt("version", 1),
                    abs(zip), p.getLong("bytes"), p.getString("sha256"), prev?.let(::abs))
            }
        }

        fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    }
}
