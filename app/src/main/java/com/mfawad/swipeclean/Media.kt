package com.mfawad.swipeclean

import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Item(
    val id: Long,
    val volume: String,
    val isVideo: Boolean,
    val size: Long,
    val time: Long,
    val name: String,
    val folder: String,
    val path: String,
) {
    val key: String get() = id.toString()

    /** Typed collection URI, required by the delete, trash and favourite requests. */
    val uri: Uri
        get() = if (isVideo) MediaStore.Video.Media.getContentUri(volume, id)
        else MediaStore.Images.Media.getContentUri(volume, id)

    val month: String get() = SimpleDateFormat("MMM yyyy", Locale.US).format(Date(time))

    val isScreenshot: Boolean get() = path.contains("Screenshot", true) || folder.contains("Screenshot", true)
    val isWhatsApp: Boolean get() = path.contains("WhatsApp", true) || folder.contains("WhatsApp", true)
}

object Media {
    fun load(resolver: ContentResolver): List<Item> {
        val c = MediaStore.Files.FileColumns.MEDIA_TYPE
        val columns = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.VOLUME_NAME, c,
            MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH,
        )
        val where = "$c IN (${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, " +
            "${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})"
        val items = ArrayList<Item>()
        resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), columns, where, null, null)?.use { q ->
            while (q.moveToNext()) {
                val taken = q.getLong(4)
                items.add(
                    Item(
                        id = q.getLong(0),
                        volume = q.getString(1) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY,
                        isVideo = q.getInt(2) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                        size = q.getLong(3),
                        time = if (taken > 0) taken else q.getLong(5) * 1000,
                        name = q.getString(6) ?: "",
                        folder = q.getString(7) ?: "",
                        path = q.getString(8) ?: "",
                    )
                )
            }
        }
        return items
    }
}
