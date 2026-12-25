package com.mfawad.swipeclean

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.mfawad.swipeclean.Ui.button
import com.mfawad.swipeclean.Ui.dp
import com.mfawad.swipeclean.Ui.row
import com.mfawad.swipeclean.Ui.screen
import com.mfawad.swipeclean.Ui.text
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Finds identical files (SHA-256) and similar photos (difference hash), all on the phone. */
class DuplicatesActivity : Activity() {
    private class Group(val exact: Boolean, val items: List<Item>)

    private lateinit var store: Store
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private lateinit var send: Button
    private val groups = ArrayList<Group>()
    private val selected = HashSet<Item>()
    private var shown = 0
    private val io = Executors.newSingleThreadExecutor()
    private val thumbs = Executors.newFixedThreadPool(2)
    @Volatile private var cancelled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        status = text("Scanning…", 14f, Ui.MUTED).apply { gravity = Gravity.CENTER }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        send = button("Move selected to bin", Ui.RED) { sendToBin() }

        val root = screen()
        root.addView(text("Duplicates", 20f).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(4)) })
        root.addView(status)
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(row(send))
        setContentView(root)
        send.visibility = View.GONE
        io.execute { scan() }
    }

    override fun onDestroy() {
        cancelled = true
        io.shutdown()
        thumbs.shutdownNow()
        super.onDestroy()
    }

    private fun progress(value: String) = runOnUiThread { status.text = value }

    private fun scan() {
        val bin = store.get(Store.BIN)
        val items = Media.load(contentResolver).filter { it.key !in bin }.sortedBy { it.time }
        val found = ArrayList<Group>()

        // Only files with the same size can be identical, so only those are hashed.
        val candidates = items.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }
        candidates.forEachIndexed { index, sameSize ->
            if (cancelled) return
            progress("Comparing files: ${index + 1} of ${candidates.size}")
            sameSize.mapNotNull { item -> sha256(item)?.let { item to it } }
                .groupBy({ it.second }, { it.first }).values
                .filter { it.size > 1 }.forEach { found.add(Group(true, it)) }
        }

        val exactItems = found.flatMap { it.items }.toHashSet()
        val photos = items.filter { !it.isVideo && it !in exactItems }
        val hashes = ArrayList<Pair<Item, Long>>()
        photos.forEachIndexed { index, item ->
            if (cancelled) return
            if (index % 25 == 0) progress("Looking for similar photos: $index of ${photos.size}")
            val hash = visualHash(item) ?: return@forEachIndexed
            if (!Logic.isTooPlain(hash)) hashes.add(item to hash)
        }
        Logic.groupSimilar(hashes).forEach { found.add(Group(false, it)) }

        runOnUiThread { if (!cancelled) display(found) }
    }

    private fun sha256(item: Item): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        contentResolver.openInputStream(item.uri)!!.use { input ->
            while (!cancelled) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun visualHash(item: Item): Long? = runCatching {
        val thumb = contentResolver.loadThumbnail(item.uri, Size(96, 96), null)
        val small = Bitmap.createScaledBitmap(thumb, 9, 8, true)
        val luma = IntArray(72) {
            val p = small.getPixel(it % 9, it / 9)
            (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
        }
        Logic.dHash(luma)
    }.getOrNull()

    private fun display(found: List<Group>) {
        groups.addAll(found)
        // Extra identical copies are ticked for you; similar photos are your choice.
        groups.filter { it.exact }.forEach { selected.addAll(it.items.drop(1)) }
        status.text = if (groups.isEmpty()) "No duplicates found 🎉" else "${groups.size} groups. Untick anything you want to keep."
        showMore()
        updateButton()
    }

    /** Draws 30 groups at a time to stay light. */
    private fun showMore() {
        (list.findViewWithTag<View>("more"))?.let { list.removeView(it) }
        for (group in groups.drop(shown).take(30)) {
            list.addView(text(if (group.exact) "Identical files" else "Similar photos", 15f, if (group.exact) Ui.RED else Ui.GOLD)
                .apply { setPadding(dp(4), dp(14), 0, dp(4)) })
            group.items.forEach { list.addView(entry(it)) }
        }
        shown = minOf(shown + 30, groups.size)
        if (shown < groups.size) list.addView(button("Show more") { showMore() }.apply { tag = "more" })
    }

    private fun entry(item: Item): View {
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(Ui.SURFACE) }
        thumbs.execute {
            val b = runCatching { contentResolver.loadThumbnail(item.uri, Size(200, 200), null) }.getOrNull()
            runOnUiThread { image.setImageBitmap(b) }
        }
        val box = CheckBox(this).apply {
            text = "${item.name}\n${Logic.formatSize(item.size)}  •  ${item.folder}"
            setTextColor(Color.WHITE)
            isChecked = item in selected
            setOnCheckedChangeListener { _, checked ->
                if (checked) selected.add(item) else selected.remove(item)
                updateButton()
            }
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
            addView(image, LinearLayout.LayoutParams(dp(72), dp(72)).apply { marginEnd = dp(8) })
            addView(box, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun updateButton() {
        send.visibility = if (groups.isEmpty()) View.GONE else View.VISIBLE
        send.text = "Move ${selected.size} to bin (${Logic.formatSize(selected.sumOf { it.size })})"
    }

    private fun sendToBin() {
        val chosen = Logic.keepAtLeastOne(groups.map { it.items }, selected)
        val keys = chosen.map { it.key }
        store.add(Store.BIN, keys)
        store.remove(Store.KEPT, keys)
        store.remove(Store.FAVOURITE, keys)
        finish()
    }
}
