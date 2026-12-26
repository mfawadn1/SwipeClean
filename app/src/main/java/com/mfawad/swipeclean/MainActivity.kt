package com.mfawad.swipeclean

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import com.mfawad.swipeclean.Ui.button
import com.mfawad.swipeclean.Ui.dp
import com.mfawad.swipeclean.Ui.row
import com.mfawad.swipeclean.Ui.screen
import com.mfawad.swipeclean.Ui.text
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var card: SwipeCard
    private lateinit var stats: TextView
    private lateinit var message: TextView
    private lateinit var filterButton: Button
    private lateinit var sortButton: Button
    private lateinit var binButton: Button
    private lateinit var soundButton: Button
    private lateinit var shareBar: LinearLayout

    private var all: List<Item> = emptyList()
    private val queue = ArrayList<Item>()
    private val history = ArrayList<Pair<Item, Action>>()
    private var filter = "All"
    private var sort = "Random"
    private val io = Executors.newSingleThreadExecutor()
    private var generation = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)

        stats = text("", 13f, Ui.MUTED)
        filterButton = button("All ▾") { chooseFilter() }
        sortButton = button("Random ▾") { chooseSort() }
        volumeControlStream = AudioManager.STREAM_MUSIC // volume keys change video sound
        soundButton = button("🔇 Sound off") { card.toggleSound() }
        card = SwipeCard(this, onSwipe = { decide(it) }, onSoundChanged = { muted ->
            soundButton.text = if (muted) "🔇 Sound off" else "🔊 Sound on"
        })
        shareBar = LinearLayout(this).apply {
            val space = LinearLayout.LayoutParams(-2, dp(40)).apply { marginStart = dp(6) }
            addView(soundButton, space)
            addView(button("WhatsApp", Ui.GREEN) { share("com.whatsapp") }, LinearLayout.LayoutParams(space))
            addView(button("Share", Ui.BLUE) { share(null) }, LinearLayout.LayoutParams(space))
        }
        message = text("Loading…", 16f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(dp(24), 0, dp(24), 0)
        }
        binButton = button("Review bin", Ui.BLUE) { startActivity(Intent(this, BinActivity::class.java)) }

        val root = screen()
        root.addView(row(
            text("SwipeClean", 20f),
            button("Smart piles") { startActivity(Intent(this, SmartActivity::class.java)) },
            button("Duplicates") { startActivity(Intent(this, DuplicatesActivity::class.java)) },
        ))
        root.addView(stats.apply { gravity = Gravity.CENTER })
        root.addView(row(filterButton, sortButton))
        val stage = FrameLayout(this).apply {
            clipChildren = false
            addView(message, FrameLayout.LayoutParams(-1, -1))
            addView(card, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) })
            addView(shareBar, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
                setMargins(0, dp(14), dp(12), 0)
            })
        }
        root.clipChildren = false
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(row(
            button("✕ Delete", Ui.RED) { card.fling(Action.DELETE) },
            button("↶ Undo") { undo() },
            button("★", Ui.GOLD) { card.fling(Action.FAVOURITE) },
            button("✓ Keep", Ui.GREEN) { card.fling(Action.KEEP) },
        ))
        root.addView(row(binButton))
        setContentView(root)

        if (!hasAccess()) askAccess()
    }

    override fun onResume() {
        super.onResume()
        if (hasAccess()) reload() else showNoAccess()
    }

    override fun onPause() {
        super.onPause()
        card.stop()
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun hasAccess(): Boolean = when {
        Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> true
        Build.VERSION.SDK_INT >= 33 ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) && granted(Manifest.permission.READ_MEDIA_VIDEO)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun askAccess() {
        val wanted = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= 33 ->
                arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        requestPermissions(wanted, 1)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (hasAccess()) reload() else showNoAccess()
    }

    private fun showNoAccess() {
        card.show(null)
        shareBar.visibility = View.GONE
        message.text = "Allow access to photos and videos.\n\nTap here to open settings."
        message.setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun reload() {
        val mine = ++generation
        io.execute {
            val loaded = Media.load(contentResolver)
            runOnUiThread {
                if (mine != generation) return@runOnUiThread
                all = loaded
                rebuild(keepOrder = true)
            }
        }
    }

    private fun matches(item: Item) = when (filter) {
        "All" -> true
        "Photos" -> !item.isVideo
        "Videos" -> item.isVideo
        "Screenshots" -> item.isScreenshot
        "WhatsApp" -> item.isWhatsApp
        else -> item.month == filter
    }

    private fun rebuild(keepOrder: Boolean) {
        val done = store.get(Store.KEPT) + store.get(Store.BIN) +
            store.get(Store.FAVOURITE) + store.get(Store.FAVOURITE_DONE)
        val pending = all.filter { it.key !in done && matches(it) }
        val ordered = when (sort) {
            "Largest" -> pending.sortedByDescending { it.size }
            "Oldest" -> pending.sortedBy { it.time }
            "Newest" -> pending.sortedByDescending { it.time }
            else -> if (keepOrder) {
                val position = queue.withIndex().associate { it.value.id to it.index }
                pending.shuffled().sortedBy { position[it.id] ?: Int.MAX_VALUE }
            } else pending.shuffled()
        }
        queue.clear()
        queue.addAll(ordered)
        next()
    }

    private fun next() {
        val current = queue.firstOrNull()
        card.show(current)
        shareBar.visibility = if (current == null) View.GONE else View.VISIBLE
        soundButton.visibility = if (current?.isVideo == true) View.VISIBLE else View.GONE
        message.setOnClickListener(null)
        message.text = if (queue.isEmpty()) "All done for \"$filter\" 🎉\nCheck the bin below." else ""
        updateStats()
    }

    private fun updateStats() {
        var line = "${queue.size} left  •  ${Logic.formatSize(store.freed)} freed"
        if (store.trashed > 0) line += "  •  ${Logic.formatSize(store.trashed)} sent to trash"
        stats.text = line
        val bin = store.get(Store.BIN)
        val bytes = all.filter { it.key in bin }.sumOf { it.size }
        val favourites = store.get(Store.FAVOURITE).size
        binButton.text = "Review bin: ${bin.size} items, ${Logic.formatSize(bytes)}" +
            if (favourites > 0) "  •  ★ $favourites" else ""
    }

    /** Sends the current item to one app, or opens Android's share sheet when [target] is null. */
    private fun share(target: String?) {
        val item = queue.firstOrNull() ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = if (item.isVideo) "video/*" else "image/*"
            putExtra(Intent.EXTRA_STREAM, item.uri)
            clipData = ClipData.newRawUri(item.name, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "Share with")
        if (target == null) {
            startActivity(chooser)
            return
        }
        try {
            startActivity(Intent(send).setPackage(target))
        } catch (e: ActivityNotFoundException) {
            startActivity(chooser) // WhatsApp is not installed
        }
    }

    private fun setFor(action: Action) = when (action) {
        Action.DELETE -> Store.BIN
        Action.KEEP -> Store.KEPT
        Action.FAVOURITE -> Store.FAVOURITE
    }

    private fun decide(action: Action) {
        val item = queue.removeFirstOrNull() ?: return
        store.add(setFor(action), listOf(item.key))
        history.add(item to action)
        next()
    }

    private fun undo() {
        val (item, action) = history.removeLastOrNull() ?: return
        // Already deleted or saved to the gallery from the bin screen: nothing to undo.
        if (item.key !in store.get(setFor(action)) || all.none { it.id == item.id }) return
        store.remove(setFor(action), listOf(item.key))
        queue.removeAll { it.id == item.id }
        queue.add(0, item)
        next()
    }

    private fun menu(anchor: View, options: List<String>, onPick: (String) -> Unit) {
        PopupMenu(this, anchor).apply {
            options.forEach { menu.add(it) }
            setOnMenuItemClickListener { onPick(it.title.toString()); true }
            show()
        }
    }

    private fun chooseFilter() = menu(filterButton, listOf("All", "Photos", "Videos", "Screenshots", "WhatsApp", "By month…")) {
        if (it == "By month…") chooseMonth() else applyFilter(it)
    }

    private fun chooseMonth() {
        val months = all.sortedByDescending { it.time }.map { it.month }.distinct().toTypedArray()
        AlertDialog.Builder(this).setTitle("Pick a month")
            .setItems(months) { _, i -> applyFilter(months[i]) }.show()
    }

    private fun applyFilter(value: String) {
        filter = value
        filterButton.text = "$value ▾"
        rebuild(keepOrder = false)
    }

    private fun chooseSort() = menu(sortButton, listOf("Random", "Largest", "Newest", "Oldest", "Review kept again")) {
        if (it == "Review kept again") {
            store.clear(Store.KEPT)
            history.clear()
        } else {
            sort = it
            sortButton.text = "$it ▾"
        }
        rebuild(keepOrder = false)
    }
}
