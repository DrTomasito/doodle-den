package io.github.drtomasito.doodleden

import android.graphics.BitmapFactory
import io.github.artcraftandroid.procraft.AppLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Polish round 3 (B14's leftovers): drawings left blank before polish round 2 still show as blank
// cards. The grown-ups' panel offers "Tidy up blank drawings". A drawing counts as blank only on a
// sure test of its saved files, never a guess from its thumbnail:
// - its artwork.json reads, and it holds nothing drawn outside its layers (a model, a plugin's
//   artwork, paint kept outside the canvas, a reference picture);
// - its layers folder holds nothing but layer pictures (<id>.png) and their thumbnails
//   (<id>.thumb.png): any other kind of file (vector strokes, a plugin's data, a layer store)
//   keeps it;
// - not a flip book (or anything that plays) with more than one layer (frame);
// - every layer picture reads, and has no pixel that is not fully clear. ProCraft saves a clear
//   layer as one clear pixel and a layer with no file is clear (crates/core/src/project.rs
//   write_layer_file, open), so this is exactly "nothing painted in any layer".
// Anything it can't read is kept.

internal object BlankRules {
    private val LAYER_PICTURE = Regex("""\d+\.png""")
    private val LAYER_THUMBNAIL = Regex("""\d+\.thumb\.png""")

    /** artwork.json's keys that hold something shown besides the layers: an artwork with any of them is kept. */
    private val MORE_THAN_LAYERS = listOf("model", "plugin", "plugin_layer", "outside", "reference", "references")

    /**
     * Whether a drawing is blank: its artwork.json's text [json] (none: unreadable), the names of
     * the files in its layers folder [layerFiles] (none: unreadable), whether it [plays] (a flip
     * book), and [clear] telling whether a layer picture (by file name) has no painted pixel (none:
     * unreadable).
     */
    fun blank(json: String?, layerFiles: List<String>?, plays: Boolean, clear: (String) -> Boolean?): Boolean {
        if (json == null || layerFiles == null) return false
        val file = runCatching { JSONObject(json) }.getOrNull() ?: return false
        if (!file.has("document")) return false
        for (key in MORE_THAN_LAYERS) if (holds(file.opt(key))) return false
        if (layerFiles.any { !LAYER_PICTURE.matches(it) && !LAYER_THUMBNAIL.matches(it) }) return false
        val pictures = layerFiles.filter { LAYER_PICTURE.matches(it) }
        if (plays && pictures.size > 1) return false
        return pictures.all { clear(it) == true }
    }

    /** Whether a value of artwork.json holds anything (not missing, null, false, empty or zero). */
    private fun holds(v: Any?): Boolean = when (v) {
        null, JSONObject.NULL -> false
        is JSONArray -> v.length() > 0
        is JSONObject -> v.length() > 0
        is String -> v.isNotEmpty()
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        else -> true
    }

}

/** The sure test of [BlankRules] on a drawing's folder. Slow (each layer read whole): off the main thread. */
internal object BlankDrawings {
    private const val TAG = "kid-tidy"

    /** Whether the drawing in [dir] is blank (see [BlankRules]); one it can't read is not. */
    fun isBlank(dir: File, plays: Boolean): Boolean = try {
        val json = File(dir, "artwork.json").takeIf { it.isFile }?.readText()
        val layers = File(dir, "layers")
        val names = if (layers.isDirectory) layers.list()?.toList() else null
        BlankRules.blank(json, names, plays) { name -> clearPicture(File(layers, name)) }
    } catch (e: Exception) {
        AppLog.w(TAG, "a drawing couldn't be read: kept", e)
        false
    } catch (e: OutOfMemoryError) {
        AppLog.w(TAG, "a drawing's layer was too big to read: kept")
        false
    }

    /** Whether the picture in [file] has no pixel that isn't fully clear; none if it can't be read. */
    private fun clearPicture(file: File): Boolean? {
        val options = BitmapFactory.Options().apply {
            inPremultiplied = false
            inScaled = false
        }
        val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return null
        try {
            if (!bitmap.hasAlpha()) return false
            val row = IntArray(bitmap.width)
            for (y in 0 until bitmap.height) {
                bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                for (p in row) if (p ushr 24 != 0) return false
            }
            return true
        } finally {
            bitmap.recycle()
        }
    }
}
