package com.nightstand.photos.smart

import android.content.Context

/** [RunMarker] in SharedPreferences, committed synchronously: it must be on disk before a native crash. */
class PrefsRunMarker(c: Context) : RunMarker {
    private val sp = c.getSharedPreferences("model_runs", Context.MODE_PRIVATE)

    override var inFlight: Long?
        get() = if (sp.contains("inFlight")) sp.getLong("inFlight", -1) else null
        set(v) { sp.edit().apply { if (v == null) remove("inFlight") else putLong("inFlight", v) }.commit() }

    override var deaths: Int
        get() = sp.getInt("deaths", 0)
        set(v) { sp.edit().putInt("deaths", v).commit() }

    override val poisoned: Set<Long>
        get() = sp.getStringSet("poisoned", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()

    override fun poison(id: Long) {
        sp.edit().putStringSet("poisoned", sp.getStringSet("poisoned", emptySet())!! + id.toString()).commit()
    }
}
