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

    /** Smart pile categories. Each is one bit, so a photo can be in several. */
    enum class Pile(val title: String, val labels: Set<String> = emptySet()) {
        DOCUMENT("📄 Documents and receipts"),
        BLURRY("🌫 Blurry photos"),
        FOOD("🍔 Food", setOf("Food", "Fast food", "Cuisine", "Fruit", "Vegetable", "Cake", "Bread", "Pizza", "Juice")),
        ANIMAL("🐾 Pets and animals", setOf("Pet", "Dog", "Cat", "Bird", "Horse", "Insect", "Butterfly")),
        VEHICLE("🚗 Vehicles", setOf("Car", "Vehicle", "Motorcycle", "Bicycle", "Bus", "Airplane", "Boat")),
        SCENERY("🌄 Scenery and plants", setOf("Sky", "Mountain", "Beach", "Sunset", "Forest", "Garden", "Flower", "Plant", "Lake", "River"));

        val bit: Int get() = 1 shl ordinal
    }

    const val DOCUMENT_CHARS = 120
    const val BLUR_LIMIT = 60.0

    fun classify(textChars: Int, labels: Collection<String>, sharpness: Double): Int {
        var mask = 0
        if (textChars >= DOCUMENT_CHARS) mask = mask or Pile.DOCUMENT.bit
        if (sharpness < BLUR_LIMIT) mask = mask or Pile.BLURRY.bit
        for (pile in Pile.values()) if (labels.any { it in pile.labels }) mask = mask or pile.bit
        return mask
    }

    /** Variance of the Laplacian: sharp photos have strong edges, so a low value means blur. */
    fun sharpness(luma: IntArray, width: Int, height: Int): Double {
        require(luma.size == width * height)
        var sum = 0.0
        var squares = 0.0
        var count = 0
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val i = y * width + x
            val v = (4 * luma[i] - luma[i - 1] - luma[i + 1] - luma[i - width] - luma[i + width]).toDouble()
            sum += v
            squares += v * v
            count++
        }
        if (count == 0) return 0.0
        val mean = sum / count
        return squares / count - mean * mean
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
