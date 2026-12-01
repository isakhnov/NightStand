package com.nightstand.clock.faces.gallery

import android.content.Context
import android.net.Uri
import com.nightstand.WatcherService
import com.nightstand.clock.faces.FacePacks
import com.nightstand.clock.faces.PhotoFace
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * The in-app face gallery: every repository the "Nightstand Faces" GitHub App can
 * read is checked for a catalog.json (kind "nightstand-facepacks"); its packs are
 * listed with their previews, and installed/updated/removed in one tap — no URLs.
 * Downloads are checked against the catalog's size and SHA-256 before installing.
 */
class FaceGallery(
    private val c: Context,
    private val http: Http = UrlHttp,
    private val tokens: TokenStore = KeystoreTokenStore(c),
) {
    data class Entry(
        val repo: String, val id: String, val title: String, val subtitle: String, val version: Int,
        val zip: String, val bytes: Long, val sha256: String, val preview: String?,
    )
    enum class Status { NEW, INSTALLED, UPDATE }
    data class Installed(val faceId: String, val repo: String?, val version: Int, val sha256: String?)

    val connected get() = tokens.token != null
    fun disconnect() { tokens.token = null; sp.edit().clear().apply() }
    fun signedIn(token: String) { tokens.token = token }

    private val sp = c.getSharedPreferences("face_gallery", Context.MODE_PRIVATE)
    private val api = "https://api.github.com"
    private fun auth() = mapOf("Authorization" to "Bearer ${tokens.token}", "Accept" to "application/vnd.github+json",
        "X-GitHub-Api-Version" to "2022-11-28")

    private fun get(url: String, raw: Boolean = false): Http.Response {
        val h = auth().toMutableMap(); if (raw) h["Accept"] = "application/vnd.github.raw"
        val r = http.request("GET", url, h)
        if (r.code == 401) { tokens.token = null; error("GitHub sign-in expired — connect again") }
        return r
    }

    /** Repositories the GitHub App is installed on and this user can read ("owner/name"). */
    fun repositories(): List<String> {
        val inst = JSONObject(get("$api/user/installations?per_page=100").also { check(it.code == 200) { "GitHub said ${it.code}" } }.text)
            .optJSONArray("installations") ?: JSONArray()
        val out = mutableListOf<String>()
        for (i in 0 until inst.length()) {
            val id = inst.getJSONObject(i).getLong("id")
            val r = get("$api/user/installations/$id/repositories?per_page=100")
            if (r.code != 200) continue
            val repos = JSONObject(r.text).optJSONArray("repositories") ?: continue
            for (k in 0 until repos.length()) out += repos.getJSONObject(k).getString("full_name")
        }
        return out.distinct().sorted()
    }

    /** All packs from all reachable catalogs (also cached for the offline badge). */
    fun refresh(): List<Entry> {
        val entries = repositories().flatMap { repo ->
            val r = get("$api/repos/$repo/contents/catalog.json", raw = true)
            if (r.code != 200) emptyList() else runCatching { parseCatalog(repo, r.text) }
                .onFailure { WatcherService.log("face gallery: $repo catalog: $it") }.getOrDefault(emptyList())
        }
        sp.edit().putString("catalog", JSONArray(entries.map { toJson(it) }).toString())
            .putLong("checkedAt", System.currentTimeMillis()).apply()
        return entries
    }

    /** Last fetched catalog (no network). */
    fun cached(): List<Entry> = runCatching {
        val a = JSONArray(sp.getString("catalog", "[]")); List(a.length()) { fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun checkedAt() = sp.getLong("checkedAt", 0)

    /** Packs to badge: new or with an update. */
    fun newCount(entries: List<Entry> = cached()) = entries.count { status(it) != Status.INSTALLED }

    fun status(e: Entry): Status {
        val inst = installed().firstOrNull { it.faceId == PhotoFace.ID_PREFIX + e.id } ?: return Status.NEW
        return if (inst.version < e.version || (inst.sha256 != null && inst.sha256 != e.sha256 && inst.version <= e.version)) Status.UPDATE else Status.INSTALLED
    }

    /** Installed photo faces with where they came from (null repo: imported from a file). */
    fun installed(): List<Installed> = FacePacks.installedDirs(c).map { d ->
        val meta = File(d, SOURCE).takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
        Installed(PhotoFace.ID_PREFIX + d.name, meta?.optString("repo"), meta?.optInt("version", 0) ?: 0, meta?.optString("sha256"))
    }

    /** Preview bytes (cached on disk). */
    fun preview(e: Entry): ByteArray? {
        val path = e.preview ?: return null
        val f = File(c.cacheDir, "face-gallery/${e.repo.replace('/', '_')}_${e.id}_${e.version}.png")
        if (f.exists()) return f.readBytes()
        val r = get("$api/repos/${e.repo}/contents/${path}", raw = true)
        if (r.code != 200) return null
        f.parentFile?.mkdirs(); f.writeBytes(r.body)
        return r.body
    }

    /** Download, verify, install (or update). Returns the face id. */
    fun install(e: Entry): String {
        val r = get("$api/repos/${e.repo}/contents/${e.zip}", raw = true)
        check(r.code == 200) { "Download failed (${r.code})" }
        check(r.body.size.toLong() == e.bytes && sha256(r.body) == e.sha256) { "Download didn't match the catalog — try again" }
        val tmp = File(c.cacheDir, "face-gallery-${e.id}.zip").apply { writeBytes(r.body) }
        try {
            val faceId = FacePacks.import(c, Uri.fromFile(tmp))
            File(FacePacks.dir(c, faceId), SOURCE).writeText(
                JSONObject().put("repo", e.repo).put("version", e.version).put("sha256", e.sha256).toString())
            return faceId
        } finally { tmp.delete() }
    }

    fun remove(faceId: String) = FacePacks.remove(c, faceId)

    companion object {
        const val SOURCE = "source.json"

        fun parseCatalog(repo: String, json: String): List<Entry> {
            val o = JSONObject(json)
            require(o.optString("kind") == "nightstand-facepacks") { "not a face catalog" }
            val a = o.optJSONArray("packs") ?: return emptyList()
            return List(a.length()) { i ->
                val p = a.getJSONObject(i)
                Entry(repo, p.getString("id"), p.optString("title", p.getString("id")), p.optString("subtitle"),
                    p.optInt("version", 1), p.getString("zip"), p.getLong("bytes"), p.getString("sha256"),
                    p.optString("preview").takeIf { it.isNotEmpty() })
            }.filter { it.zip.endsWith(".zip") && !it.zip.contains("..") }
        }

        private fun toJson(e: Entry) = JSONObject().put("repo", e.repo).put("id", e.id).put("title", e.title)
            .put("subtitle", e.subtitle).put("version", e.version).put("zip", e.zip).put("bytes", e.bytes)
            .put("sha256", e.sha256).put("preview", e.preview ?: "")
        private fun fromJson(o: JSONObject) = Entry(o.getString("repo"), o.getString("id"), o.getString("title"),
            o.optString("subtitle"), o.getInt("version"), o.getString("zip"), o.getLong("bytes"), o.getString("sha256"),
            o.optString("preview").takeIf { it.isNotEmpty() })

        fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    }
}
