package com.mfawad.swipeclean

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Size
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** Looks at one photo with ML Kit's bundled models. Call from a background thread. */
class Tagger(private val context: Context) : AutoCloseable {
    private val text = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val labeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder().setConfidenceThreshold(0.65f).build()
    )

    /** Returns the pile bits for a photo, or null if it could not be read. */
    fun tag(item: Item): Int? = runCatching {
        var bitmap = context.contentResolver.loadThumbnail(item.uri, Size(1024, 1024), null)
        if (bitmap.config != Bitmap.Config.ARGB_8888) bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val image = InputImage.fromBitmap(bitmap, 0)
        val chars = Tasks.await(text.process(image)).text.count { it.isLetterOrDigit() }
        val labels = Tasks.await(labeler.process(image)).map { it.text }
        Logic.classify(chars, labels, sharpness(bitmap))
    }.getOrNull()

    private fun sharpness(source: Bitmap): Double {
        val scale = minOf(1f, 512f / maxOf(source.width, source.height))
        val w = maxOf(3, (source.width * scale).toInt())
        val h = maxOf(3, (source.height * scale).toInt())
        val small = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        val luma = IntArray(w * h) {
            val p = pixels[it]
            (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
        }
        return Logic.sharpness(luma, w, h)
    }

    override fun close() {
        text.close()
        labeler.close()
    }
}
