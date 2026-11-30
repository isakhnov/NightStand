package com.nightstand.photos.smart

import android.app.PendingIntent
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/**
 * Hearts → the phone's gallery favourites (MediaStore IS_FAVORITE, which the
 * Favorites photo source and gallery apps read). Android only lets an app mark
 * other apps' photos as favourite through a system request the user confirms —
 * which can't appear over the lock screen — so likes made on the stand are
 * queued here and sent in one request (one tap) the next time Nightstand's
 * settings open. With "Media management" special access the request goes
 * through without asking.
 */
object FavoritesSync {
    private fun sp(c: Context) = c.getSharedPreferences("favorites_sync", Context.MODE_PRIVATE)

    /** Latest wish per photo wins (like then unlike = unlike). */
    fun enqueue(c: Context, uri: Uri, favorite: Boolean) {
        sp(c).edit().putBoolean(uri.toString(), favorite).apply()
    }

    fun pending(c: Context): Map<Uri, Boolean> =
        sp(c).all.mapNotNull { (k, v) -> (v as? Boolean)?.let { Uri.parse(k) to it } }.toMap()

    /** Pure: split pending wishes into the two system requests (add, remove). */
    fun split(p: Map<Uri, Boolean>): Pair<List<Uri>, List<Uri>> =
        p.filterValues { it }.keys.toList() to p.filterValues { !it }.keys.toList()

    /** The user said no this session: don't ask again until they tap "Sync now". */
    @Volatile var declined = false

    fun done(c: Context, uris: Collection<Uri>) {
        sp(c).edit().apply { uris.forEach { remove(it.toString()) } }.apply()
    }

    /** The system request for [uris] (favourite = [value]); null if empty or refused. */
    fun request(c: Context, uris: List<Uri>, value: Boolean): PendingIntent? =
        if (uris.isEmpty()) null
        else runCatching { MediaStore.createFavoriteRequest(c.contentResolver, uris, value) }.getOrNull()
}
