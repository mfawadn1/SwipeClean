package com.mfawad.swipeclean

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.mfawad.swipeclean.Ui.dp
import com.mfawad.swipeclean.Ui.rounded
import com.mfawad.swipeclean.Ui.text
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class Action { DELETE, KEEP, FAVOURITE }

/** One card: shows a photo or a muted looping video and reports the swipe direction. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class SwipeCard(context: Context, private val onSwipe: (Action) -> Unit) : FrameLayout(context) {
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val video = TextureView(context)
    private val info = context.text("", 13f).apply {
        background = context.rounded(Color.parseColor("#CC000000"), 10)
        setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
    }
    private val stamp: TextView = context.text("", 30f).apply {
        setPadding(context.dp(18), context.dp(8), context.dp(18), context.dp(8))
        alpha = 0f
    }
    private val loader = Executors.newSingleThreadExecutor()
    private var item: Item? = null
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var muted = true
    private var busy = false
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    init {
        background = context.rounded(Ui.SURFACE, 20)
        clipToOutline = true
        val full = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        addView(video, LayoutParams(full))
        addView(image, LayoutParams(full))
        addView(info, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(context.dp(12), 0, context.dp(12), context.dp(12)) })
        addView(stamp, LayoutParams(-2, -2, Gravity.CENTER))

        video.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                surface = Surface(st)
                play()
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                stop()
                surface?.release()
                surface = null
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    fun show(next: Item?) {
        stop()
        item = next
        busy = false
        dragging = false
        translationX = 0f
        translationY = 0f
        rotation = 0f
        stamp.alpha = 0f
        image.setImageDrawable(null)
        video.alpha = 0f // hides the last frame of a previous video
        image.visibility = VISIBLE
        visibility = if (next == null) INVISIBLE else VISIBLE
        if (next == null) return
        val kind = if (next.isVideo) "Video (tap for sound)" else "Photo"
        info.text = "$kind  •  ${Logic.formatSize(next.size)}  •  ${next.month}\n${next.folder}"
        loader.execute {
            val bitmap = runCatching { context.contentResolver.loadThumbnail(next.uri, Size(1440, 1920), null) }.getOrNull()
            post { if (item?.id == next.id && player?.isPlaying != true) image.setImageBitmap(bitmap) }
        }
        if (next.isVideo) play()
    }

    private fun play() {
        val current = item ?: return
        val target = surface ?: return
        if (!current.isVideo || player != null) return
        val mp = MediaPlayer()
        player = mp
        runCatching {
            mp.setDataSource(context, current.uri)
            mp.setSurface(target)
            mp.isLooping = true
            mp.setOnPreparedListener {
                fit(it.videoWidth, it.videoHeight)
                val v = if (muted) 0f else 1f
                it.setVolume(v, v)
                it.start()
                video.alpha = 1f
                image.visibility = INVISIBLE
            }
            mp.prepareAsync()
        }.onFailure { stop() }
    }

    private fun fit(w: Int, h: Int) {
        if (w == 0 || h == 0 || width == 0 || height == 0) return
        val scale = min(width.toFloat() / w, height.toFloat() / h)
        video.setTransform(Matrix().apply {
            setScale(w * scale / width, h * scale / height, width / 2f, height / 2f)
        })
    }

    fun stop() {
        player?.release()
        player = null
    }

    /** Animates the card away, then reports the action. Also used by the buttons. */
    fun fling(action: Action) {
        if (busy || item == null) return
        busy = true
        label(action, 1f)
        val x = when (action) { Action.DELETE -> -width * 1.5f; Action.KEEP -> width * 1.5f; else -> 0f }
        val y = if (action == Action.FAVOURITE) -height * 1.3f else translationY
        animate().translationX(x).translationY(y).setDuration(180).withEndAction { onSwipe(action) }.start()
    }

    private fun label(action: Action, strength: Float) {
        val (word, color) = when (action) {
            Action.DELETE -> "DELETE" to Ui.RED
            Action.KEEP -> "KEEP" to Ui.GREEN
            Action.FAVOURITE -> "★ FAVOURITE" to Ui.GOLD
        }
        stamp.text = word
        stamp.background = context.rounded(color)
        stamp.alpha = strength
    }

    override fun onInterceptTouchEvent(ev: MotionEvent) = true

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (busy || item == null) return true
        val dx = e.rawX - downX
        val dy = e.rawY - downY
        val up = -dy > abs(dx)
        val farX = width * 0.3f
        val farY = height * 0.22f
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (max(abs(dx), abs(dy)) > ViewConfiguration.get(context).scaledTouchSlop) dragging = true
                if (dragging) {
                    translationX = dx
                    translationY = min(dy, 0f)
                    rotation = dx / width * 12f
                    val action = if (up) Action.FAVOURITE else if (dx < 0) Action.DELETE else Action.KEEP
                    label(action, min(1f, if (up) -dy / farY else abs(dx) / farX))
                }
            }
            MotionEvent.ACTION_UP -> when {
                !dragging -> toggleSound()
                up && -dy > farY -> fling(Action.FAVOURITE)
                !up && dx < -farX -> fling(Action.DELETE)
                !up && dx > farX -> fling(Action.KEEP)
                else -> snapBack()
            }
            MotionEvent.ACTION_CANCEL -> snapBack()
        }
        return true
    }

    private fun snapBack() {
        animate().translationX(0f).translationY(0f).rotation(0f).setDuration(150).start()
        stamp.alpha = 0f
    }

    private fun toggleSound() {
        muted = !muted
        val v = if (muted) 0f else 1f
        runCatching { player?.setVolume(v, v) }
    }
}
