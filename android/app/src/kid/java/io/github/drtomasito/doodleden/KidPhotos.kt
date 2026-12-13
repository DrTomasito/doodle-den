package io.github.drtomasito.doodleden

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Pictures saved where the tablet's photo apps (and Google Photos' backup) find them: the shared
// Pictures folder, in a folder named after the app, through the media store (Android 10 and later,
// which needs no permission for an app's own pictures).

/** The names a saved picture and its folder get. */
object PhotoNames {
    /** The folder's name: the app's label, anything but letters, digits, `-` and `_` made a space. */
    fun folderName(label: String): String {
        val kept = label.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else ' ' }.joinToString("")
            .trim()
            .replace(Regex(" +"), " ")
        return kept.ifEmpty { FALLBACK_FOLDER }
    }

    /** Where in the shared storage the pictures go (the media store's relative path). */
    fun relativePath(label: String): String = "Pictures/${folderName(label)}"

    /** A picture's file name, by when it was saved: "Drawing 2026-12-24 09.30.05.png". */
    fun fileName(timeMillis: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val format = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).apply { timeZone = zone }
        return "Drawing ${format.format(Date(timeMillis))}.png"
    }

    const val FALLBACK_FOLDER = "Doodle Den"
}

object KidPhotos {
    /** Whether this tablet can save to Photos without asking for storage permission. */
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /**
     * [png] copied into the shared pictures as [name] under [relativePath]: kept hidden until it is
     * whole, taken out again if it can't be written. Its media store link, or null.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun insertPng(context: Context, png: File, name: String, relativePath: String, takenAt: Long): Uri? {
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.DATE_TAKEN, takenAt)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        val written = runCatching {
            val out = resolver.openOutputStream(uri, "w") ?: error("no stream to write to")
            out.use { o -> png.inputStream().use { it.copyTo(o) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) > 0
        }.getOrDefault(false)
        if (!written) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        return uri
    }

    /** The picture behind [uri] taken out of the shared pictures, if it is still there and ours. */
    fun delete(context: Context, uri: Uri): Boolean =
        runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
}
