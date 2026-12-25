package com.mfawad.swipeclean

import android.content.Context

/** Small on-device record of what has been reviewed. Nothing leaves the phone. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("swipeclean", Context.MODE_PRIVATE)

    fun get(set: String): Set<String> = HashSet(prefs.getStringSet(set, emptySet()) ?: emptySet())

    fun add(set: String, keys: Collection<String>) = prefs.edit().putStringSet(set, get(set) + keys).apply()

    fun remove(set: String, keys: Collection<String>) =
        prefs.edit().putStringSet(set, get(set) - keys.toSet()).apply()

    fun clear(set: String) = prefs.edit().remove(set).apply()

    var freed: Long
        get() = prefs.getLong("freed", 0)
        set(v) = prefs.edit().putLong("freed", v).apply()

    var trashed: Long
        get() = prefs.getLong("trashed", 0)
        set(v) = prefs.edit().putLong("trashed", v).apply()

    companion object {
        const val KEPT = "kept"
        const val BIN = "bin"
        const val FAVOURITE = "favourite"          // waiting to be written to the gallery
        const val FAVOURITE_DONE = "favouriteDone" // already written, stays reviewed
    }
}
