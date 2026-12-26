package com.mfawad.swipeclean

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.mfawad.swipeclean.Ui.button
import com.mfawad.swipeclean.Ui.dp
import com.mfawad.swipeclean.Ui.row
import com.mfawad.swipeclean.Ui.screen
import com.mfawad.swipeclean.Ui.text
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Groups photos into piles. Results are saved, so each photo is only analysed once. */
class SmartActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var piles: LinearLayout
    private lateinit var pileView: ScrollView
    private lateinit var grid: GridView
    private lateinit var actions: LinearLayout
    private lateinit var sendButton: android.widget.Button

    private var photos: List<Item> = emptyList()
    private val tags = ConcurrentHashMap<Long, Int>()
    private val shown = ArrayList<Item>()
    private val selected = HashSet<Long>()
    private var open: Logic.Pile? = null
    private val scanner = Executors.newSingleThreadExecutor()
    private val loader = Executors.newFixedThreadPool(2)
    private val thumbs = LruCache<Long, Bitmap>(80)
    @Volatile private var cancelled = false

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = shown[position].id

        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            val cell = recycled as? FrameLayout ?: FrameLayout(this@SmartActivity).apply {
                layoutParams = AbsListView.LayoutParams(-1, dp(120))
                setBackgroundColor(Ui.SURFACE)
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1, -1))
                addView(text("✓", 22f).apply { gravity = Gravity.CENTER; setBackgroundColor(0x99E5484D.toInt()) },
                    FrameLayout.LayoutParams(-1, -1))
            }
            val image = cell.getChildAt(0) as ImageView
            val item = shown[position]
            cell.getChildAt(1).visibility = if (item.id in selected) View.VISIBLE else View.GONE
            image.tag = item.id
            image.setImageBitmap(thumbs[item.id])
            if (thumbs[item.id] == null) loader.execute {
                val b = runCatching { contentResolver.loadThumbnail(item.uri, Size(300, 300), null) }.getOrNull()
                    ?: return@execute
                runOnUiThread {
                    thumbs.put(item.id, b)
                    if (image.tag == item.id) image.setImageBitmap(b)
                }
            }
            return cell
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) // long first scan
        status = text("Loading…", 13f, Ui.MUTED).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(8)) }
        piles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pileView = ScrollView(this).apply { addView(piles) }
        grid = GridView(this).apply {
            numColumns = 3
            horizontalSpacing = dp(3)
            verticalSpacing = dp(3)
            adapter = this@SmartActivity.adapter
            visibility = View.GONE
            setOnItemClickListener { _, _, position, _ ->
                val id = shown[position].id
                if (!selected.remove(id)) selected.add(id)
                refreshSelection()
            }
        }
        sendButton = button("", Ui.RED) { sendToBin() }
        actions = row(button("Select all / none") {
            if (selected.size == shown.size) selected.clear() else selected.addAll(shown.map { it.id })
            refreshSelection()
        }, sendButton).apply { visibility = View.GONE }

        val root = screen()
        root.addView(text("Smart piles", 20f).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(4)) })
        root.addView(status)
        root.addView(pileView, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(actions)
        setContentView(root)
        scanner.execute { scan() }
    }

    private fun scan() {
        val bin = Store(this).get(Store.BIN)
        val found = Media.load(contentResolver)
            .filter { !it.isVideo && it.key !in bin }
            .sortedByDescending { it.time }
        val cache = getSharedPreferences("tags", Context.MODE_PRIVATE)
        fun key(item: Item) = "${item.id}:${item.size}" // an edited file is analysed again
        found.forEach { if (cache.contains(key(it))) tags[it.id] = cache.getInt(key(it), 0) }
        val pending = found.filter { !tags.containsKey(it.id) }
        runOnUiThread { photos = found; showPiles() }

        var failed = 0
        if (pending.isNotEmpty()) Tagger(this).use { tagger ->
            var editor = cache.edit()
            for ((index, item) in pending.withIndex()) {
                if (cancelled) break
                val mask = tagger.tag(item)
                if (mask == null) failed++ else {
                    tags[item.id] = mask
                    editor.putInt(key(item), mask)
                }
                if ((index + 1) % 20 == 0) {
                    editor.apply()
                    editor = cache.edit()
                    runOnUiThread { status.text = "Analysing: ${index + 1} of ${pending.size}"; showPiles() }
                }
            }
            editor.apply()
        }
        runOnUiThread {
            if (cancelled) return@runOnUiThread
            status.text = "${tags.size} of ${photos.size} photos analysed" +
                if (failed > 0) "  •  $failed could not be read" else ""
            showPiles()
        }
    }

    private fun showPiles() {
        piles.removeAllViews()
        for (pile in Logic.Pile.values()) {
            val items = photos.filter { (tags[it.id] ?: 0) and pile.bit != 0 }
            val label = "${pile.title}\n${items.size} photos  •  ${Logic.formatSize(items.sumOf { it.size })}"
            piles.addView(button(label) { if (items.isNotEmpty()) openPile(pile, items) },
                LinearLayout.LayoutParams(-1, dp(68)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
    }

    private fun openPile(pile: Logic.Pile, items: List<Item>) {
        open = pile
        shown.clear()
        shown.addAll(items)
        selected.clear()
        pileView.visibility = View.GONE
        grid.visibility = View.VISIBLE
        actions.visibility = View.VISIBLE
        Toast.makeText(this, "${pile.title}: tap the photos you want to delete", Toast.LENGTH_SHORT).show()
        refreshSelection()
    }

    private fun closePile() {
        open = null
        grid.visibility = View.GONE
        actions.visibility = View.GONE
        pileView.visibility = View.VISIBLE
        showPiles()
    }

    private fun refreshSelection() {
        adapter.notifyDataSetChanged()
        val bytes = shown.filter { it.id in selected }.sumOf { it.size }
        sendButton.text = "Bin ${selected.size} (${Logic.formatSize(bytes)})"
    }

    private fun sendToBin() {
        if (selected.isEmpty()) return
        val keys = selected.map { it.toString() }
        val store = Store(this)
        store.add(Store.BIN, keys)
        store.remove(Store.KEPT, keys)
        store.remove(Store.FAVOURITE, keys)
        photos = photos.filter { it.id !in selected }
        Toast.makeText(this, "Moved to bin. Confirm from Review bin.", Toast.LENGTH_SHORT).show()
        closePile()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (open != null) closePile() else super.onBackPressed()
    }

    override fun onDestroy() {
        cancelled = true
        scanner.shutdown()
        loader.shutdownNow()
        super.onDestroy()
    }
}
