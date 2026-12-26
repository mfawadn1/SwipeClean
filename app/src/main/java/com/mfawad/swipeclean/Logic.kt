package com.mfawad.swipeclean

import java.util.Locale

/** Pure Kotlin, no Android imports, so it can be tested on any JVM. */
object Logic {
    fun formatSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> "${bytes shr 10} KB"
        else -> "$bytes B"
    }

    /**
     * New pan offset for one axis while zooming, so the point between the fingers stays under them.
     * [focus] is measured from the centre of the view; [move] is how far the fingers travelled.
     */
    fun zoomPan(pan: Float, focus: Float, move: Float, oldScale: Float, newScale: Float, size: Float): Float {
        val previous = focus - move
        val next = focus - (previous - pan) * (newScale / oldScale)
        val limit = size * (newScale - 1f) / 2f
        return next.coerceIn(-limit, limit)
    }

    /** Difference hash of a 9x8 grayscale image (72 values, row by row). */
    fun dHash(luma: IntArray): Long {
        require(luma.size == 72)
        var hash = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            hash = hash shl 1
            if (luma[y * 9 + x] > luma[y * 9 + x + 1]) hash = hash or 1L
        }
        return hash
    }

    /** Flat images (blank, solid black) all hash alike, so they are not compared. */
    fun isTooPlain(hash: Long): Boolean {
        val bits = java.lang.Long.bitCount(hash)
        return bits < 6 || bits > 58
    }

    /** Groups items whose hash is close to the first item of the group (no chaining). */
    fun <T> groupSimilar(items: List<Pair<T, Long>>, maxDistance: Int = 4): List<List<T>> {
        val used = BooleanArray(items.size)
        val groups = ArrayList<List<T>>()
        for (i in items.indices) {
            if (used[i]) continue
            val group = arrayListOf(items[i].first)
            for (j in i + 1 until items.size) {
                if (!used[j] && java.lang.Long.bitCount(items[i].second xor items[j].second) <= maxDistance) {
                    used[j] = true
                    group.add(items[j].first)
                }
            }
            if (group.size > 1) groups.add(group)
        }
        return groups
    }

    /** If every copy in a group is selected, unselect the first one so it survives. */
    fun <T> keepAtLeastOne(groups: List<List<T>>, selected: Set<T>): Set<T> {
        val result = HashSet(selected)
        for (g in groups) if (g.isNotEmpty() && g.all { it in result }) result.remove(g.first())
        return result
    }
}
