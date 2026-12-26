package com.mfawad.swipeclean

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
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
import android.widget.Toast
import com.mfawad.swipeclean.Ui.dp
import com.mfawad.swipeclean.Ui.rounded
import com.mfawad.swipeclean.Ui.text
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class Action { DELETE, KEEP, FAVOURITE }

/** One card: shows a photo or a muted looping video and reports the swipe direction. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class SwipeCard(
    context: Context,
    private val onSwipe: (Action) -> Unit,
    private val onSoundChanged: (muted: Boolean) -> Unit,
) : FrameLayout(context) {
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
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var span = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var multiTouch = false
    private var lastTap = 0L
    private var sharpId = -1L
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sound = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
        .build()
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(sound)
        .setOnAudioFocusChangeListener { }
        .build()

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
        sharpId = -1L
        resetZoom()
        image.setImageDrawable(null)
        video.alpha = 0f // hides the last frame of a previous video
        image.visibility = VISIBLE
        visibility = if (next == null) INVISIBLE else VISIBLE
        if (next == null) return
        val kind = if (next.isVideo) "Video (tap for sound)" else "Photo (pinch to zoom)"
        info.text = "$kind  •  ${Logic.formatSize(next.size)}  •  ${next.month}\n${next.folder}"
        loader.execute {
            val bitmap = runCatching { context.contentResolver.loadThumbnail(next.uri, Size(1440, 1920), null) }.getOrNull()
            post { if (item?.id == next.id && sharpId != next.id && player?.isPlaying != true) image.setImageBitmap(bitmap) }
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
            mp.setAudioAttributes(sound)
            mp.setDataSource(context, current.uri)
            mp.setSurface(target)
            mp.isLooping = true
            mp.setOnPreparedListener {
                fit(it.videoWidth, it.videoHeight)
                applySound()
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
        audio.abandonAudioFocusRequest(focusRequest)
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
        val current = item
        if (busy || current == null) return true
        val zoomable = !current.isVideo
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                lastX = e.x
                lastY = e.y
                dragging = false
                multiTouch = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger cancels any swipe in progress, so zooming never deletes by accident.
                multiTouch = true
                dragging = false
                snapBack()
                startPinch(e, -1)
                if (zoomable) loadSharp(current)
            }
            MotionEvent.ACTION_POINTER_UP -> startPinch(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> when {
                e.pointerCount > 1 -> if (zoomable) pinch(e)
                zoom > 1f -> {
                    panBy(e.x - lastX, e.y - lastY)
                    lastX = e.x
                    lastY = e.y
                    if (moved(e)) dragging = true
                }
                !multiTouch -> drag(e)
            }
            MotionEvent.ACTION_UP -> release(e)
            MotionEvent.ACTION_CANCEL -> snapBack()
        }
        return true
    }

    private fun moved(e: MotionEvent) =
        hypot(e.rawX - downX, e.rawY - downY) > ViewConfiguration.get(context).scaledTouchSlop * 2

    private fun drag(e: MotionEvent) {
        val dx = e.rawX - downX
        val dy = e.rawY - downY
        if (moved(e)) dragging = true
        if (!dragging) return
        val up = -dy > abs(dx)
        translationX = dx
        translationY = min(dy, 0f)
        rotation = dx / width * 12f
        val action = if (up) Action.FAVOURITE else if (dx < 0) Action.DELETE else Action.KEEP
        label(action, min(1f, if (up) -dy / (height * 0.22f) else abs(dx) / (width * 0.3f)))
    }

    private fun release(e: MotionEvent) {
        if (multiTouch) {
            if (zoom < 1.05f) resetZoom()
            return
        }
        if (!dragging) {
            tap()
            return
        }
        if (zoom > 1f) return
        val dx = e.rawX - downX
        val dy = e.rawY - downY
        val up = -dy > abs(dx)
        when {
            up && -dy > height * 0.22f -> fling(Action.FAVOURITE)
            !up && dx < -width * 0.3f -> fling(Action.DELETE)
            !up && dx > width * 0.3f -> fling(Action.KEEP)
            else -> snapBack()
        }
    }

    private fun tap() {
        val current = item ?: return
        if (current.isVideo) {
            toggleSound()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastTap < ViewConfiguration.getDoubleTapTimeout()) {
            if (zoom > 1f) resetZoom() else {
                loadSharp(current)
                zoom = 2.5f
                applyZoom()
            }
            lastTap = 0L
        } else lastTap = now
    }

    /** Remembers where the fingers are; [lifted] is the index of a finger being raised, or -1. */
    private fun startPinch(e: MotionEvent, lifted: Int) {
        val fingers = (0 until e.pointerCount).filter { it != lifted }
        if (fingers.isEmpty()) return
        val a = fingers.first()
        if (fingers.size == 1) {
            lastX = e.getX(a)
            lastY = e.getY(a)
            return
        }
        val b = fingers[1]
        span = hypot(e.getX(a) - e.getX(b), e.getY(a) - e.getY(b))
        lastX = (e.getX(a) + e.getX(b)) / 2f
        lastY = (e.getY(a) + e.getY(b)) / 2f
    }

    private fun pinch(e: MotionEvent) {
        val newSpan = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
        if (span <= 0f || newSpan <= 0f) return
        val focusX = (e.getX(0) + e.getX(1)) / 2f
        val focusY = (e.getY(0) + e.getY(1)) / 2f
        val next = (zoom * newSpan / span).coerceIn(1f, MAX_ZOOM)
        panX = Logic.zoomPan(panX, focusX - width / 2f, focusX - lastX, zoom, next, width.toFloat())
        panY = Logic.zoomPan(panY, focusY - height / 2f, focusY - lastY, zoom, next, height.toFloat())
        zoom = next
        span = newSpan
        lastX = focusX
        lastY = focusY
        applyZoom()
    }

    private fun panBy(dx: Float, dy: Float) {
        panX = Logic.zoomPan(panX + dx, 0f, 0f, zoom, zoom, width.toFloat())
        panY = Logic.zoomPan(panY + dy, 0f, 0f, zoom, zoom, height.toFloat())
        applyZoom()
    }

    private fun applyZoom() {
        image.scaleX = zoom
        image.scaleY = zoom
        image.translationX = panX
        image.translationY = panY
        info.visibility = if (zoom > 1f) INVISIBLE else VISIBLE
    }

    private fun resetZoom() {
        zoom = 1f
        panX = 0f
        panY = 0f
        applyZoom()
    }

    /** The card preview is small, so a sharper copy is decoded the first time a photo is zoomed. */
    private fun loadSharp(target: Item) {
        if (sharpId == target.id) return
        sharpId = target.id
        loader.execute {
            val bitmap = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, target.uri)) { decoder, info, _ ->
                    val longest = max(info.size.width, info.size.height)
                    if (longest > MAX_PIXELS) {
                        val scale = MAX_PIXELS.toFloat() / longest
                        decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                    }
                }
            }.getOrNull() ?: return@execute
            post { if (item?.id == target.id) image.setImageBitmap(bitmap) }
        }
    }

    private fun snapBack() {
        animate().translationX(0f).translationY(0f).rotation(0f).setDuration(150).start()
        stamp.alpha = 0f
    }

    fun toggleSound() {
        muted = !muted
        applySound()
        if (!muted && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
            Toast.makeText(context, "Media volume is 0. Press volume up.", Toast.LENGTH_SHORT).show()
        }
        onSoundChanged(muted)
    }

    private fun applySound() {
        val v = if (muted) 0f else 1f
        runCatching { player?.setVolume(v, v) }
        if (muted || player == null) audio.abandonAudioFocusRequest(focusRequest)
        else audio.requestAudioFocus(focusRequest)
    }

    private companion object {
        const val MAX_ZOOM = 5f
        const val MAX_PIXELS = 4096
    }
}
