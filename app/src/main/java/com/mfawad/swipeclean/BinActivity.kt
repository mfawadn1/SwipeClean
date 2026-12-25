package com.mfawad.swipeclean

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.mfawad.swipeclean.Ui.button
import com.mfawad.swipeclean.Ui.dp
import com.mfawad.swipeclean.Ui.row
import com.mfawad.swipeclean.Ui.screen
import com.mfawad.swipeclean.Ui.text
import java.util.concurrent.Executors

/** Last check before anything is removed. Android shows its own confirmation too. */
class BinActivity : Activity() {
    private enum class Job { TRASH, DELETE, FAVOURITE }

    private lateinit var store: Store
    private lateinit var title: TextView
    private lateinit var favouriteButton: Button
    private val items = ArrayList<Item>()
    private var favourites: List<Item> = emptyList()
    private var job: Job? = null
    private var batchKeys: List<String> = emptyList()
    private var batchBytes = 0L
    private val io = Executors.newFixedThreadPool(2)
    private val thumbs = LruCache<Long, android.graphics.Bitmap>(80)

    private val adapter = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = items[position].id

        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            val view = recycled as? ImageView ?: ImageView(this@BinActivity).apply {
                layoutParams = android.widget.AbsListView.LayoutParams(-1, dp(120))
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Ui.SURFACE)
            }
            val item = items[position]
            view.tag = item.id
            view.setImageBitmap(thumbs[item.id])
            if (thumbs[item.id] == null) io.execute {
                val b = runCatching { contentResolver.loadThumbnail(item.uri, Size(300, 300), null) }.getOrNull()
                    ?: return@execute
                runOnUiThread {
                    thumbs.put(item.id, b)
                    if (view.tag == item.id) view.setImageBitmap(b)
                }
            }
            return view
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        job = savedInstanceState?.getString("job")?.let { Job.valueOf(it) }
        batchKeys = savedInstanceState?.getStringArrayList("keys") ?: emptyList()
        batchBytes = savedInstanceState?.getLong("bytes") ?: 0L
        title = text("Bin", 20f)
        favouriteButton = button("", Ui.GOLD) { start(Job.FAVOURITE) }

        val grid = GridView(this).apply {
            numColumns = 3
            horizontalSpacing = dp(3)
            verticalSpacing = dp(3)
            adapter = this@BinActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                store.remove(Store.BIN, listOf(items[position].key))
                Toast.makeText(context, "Restored", Toast.LENGTH_SHORT).show()
                load()
            }
        }

        val root = screen()
        root.addView(title.apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(2)) })
        root.addView(text("Tap an item to restore it", 13f, Ui.MUTED).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(8)) })
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(row(favouriteButton))
        root.addView(row(
            button("Move to trash\n(recoverable)", Ui.BLUE) { start(Job.TRASH) },
            button("Delete forever\n(free space now)", Ui.RED) { start(Job.DELETE) },
        ))
        setContentView(root)
        load()
    }

    private fun load() {
        io.execute {
            val all = Media.load(contentResolver)
            val bin = store.get(Store.BIN)
            val fav = store.get(Store.FAVOURITE)
            runOnUiThread {
                items.clear()
                items.addAll(all.filter { it.key in bin })
                favourites = all.filter { it.key in fav }
                adapter.notifyDataSetChanged()
                title.text = "Bin: ${items.size} items, ${Logic.formatSize(items.sumOf { it.size })}"
                favouriteButton.text = "★ Add ${favourites.size} to gallery favourites"
                favouriteButton.visibility = if (favourites.isEmpty()) View.GONE else View.VISIBLE
            }
        }
    }

    /** Large selections go in groups of 500, each with its own system confirmation. */
    private fun start(next: Job) {
        if (job != null) return
        val batch = (if (next == Job.FAVOURITE) favourites else items).take(500)
        if (batch.isEmpty()) return
        val uris = batch.map { it.uri }
        val request: PendingIntent = when (next) {
            Job.TRASH -> MediaStore.createTrashRequest(contentResolver, uris, true)
            Job.DELETE -> MediaStore.createDeleteRequest(contentResolver, uris)
            Job.FAVOURITE -> MediaStore.createFavoriteRequest(contentResolver, uris, true)
        }
        job = next
        batchKeys = batch.map { it.key }
        batchBytes = batch.sumOf { it.size }
        startIntentSenderForResult(request.intentSender, 2, null, 0, 0, 0)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val finished = job ?: return
        job = null
        if (resultCode != RESULT_OK) return
        val keys = batchKeys
        val bytes = batchBytes
        when (finished) {
            Job.TRASH -> { store.trashed += bytes; store.remove(Store.BIN, keys) }
            Job.DELETE -> { store.freed += bytes; store.remove(Store.BIN, keys) }
            Job.FAVOURITE -> { store.add(Store.FAVOURITE_DONE, keys); store.remove(Store.FAVOURITE, keys) }
        }
        load()
    }

    // If Android recreates the screen behind the system dialog, keep track of the pending job.
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("job", job?.name)
        outState.putStringArrayList("keys", ArrayList(batchKeys))
        outState.putLong("bytes", batchBytes)
    }
}
