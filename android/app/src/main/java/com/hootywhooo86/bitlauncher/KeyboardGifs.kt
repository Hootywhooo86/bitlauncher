package com.hootywhooo86.bitlauncher

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * GIF search for the keyboard, through GIPHY with your own key. The only part of the keyboard
 * that goes online, and only while the GIF page is open: your search words go to GIPHY.
 */
object Gifs {
    class Gif(val id: String, val preview: String, val still: String, val full: String, val page: String, val w: Int, val h: Int)

    const val LIMIT = 40

    /** Trending when [query] is blank. Throws with a sentence to show if it can't. */
    fun search(key: String, query: String, offset: Int = 0): List<Gif> {
        val q = query.trim()
        val url = if (q.isEmpty()) "https://api.giphy.com/v1/gifs/trending?api_key=${enc(key)}&limit=$LIMIT&offset=$offset&rating=pg-13"
        else "https://api.giphy.com/v1/gifs/search?api_key=${enc(key)}&q=${enc(q)}&limit=$LIMIT&offset=$offset&rating=pg-13&lang=en"
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        try {
            when (val code = c.responseCode) {
                200 -> return parse(c.inputStream.bufferedReader().readText())
                401, 403 -> throw GifError("GIPHY didn't accept the key. Check it in keyboard settings.")
                429 -> throw GifError("GIPHY says too many searches on this key for now. Try again later.")
                else -> throw GifError("GIPHY answered with an error ($code). Try again later.")
            }
        } finally {
            c.disconnect()
        }
    }

    class GifError(msg: String) : Exception(msg)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun parse(json: String): List<Gif> {
        val data = JSONObject(json).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Gif>()
        for (i in 0 until data.length()) {
            val g = data.optJSONObject(i) ?: continue
            val img = g.optJSONObject("images") ?: continue
            fun pick(vararg names: String): JSONObject? = names.firstNotNullOfOrNull { n -> img.optJSONObject(n)?.takeIf { it.optString("url").isNotEmpty() } }
            val preview = pick("fixed_width_small", "fixed_width", "fixed_height_small", "downsized") ?: continue
            val still = pick("fixed_width_small_still", "fixed_width_still", "downsized_still")
            val full = pick("downsized", "fixed_height", "original") ?: preview
            out += Gif(
                g.optString("id"), preview.optString("url"), still?.optString("url") ?: preview.optString("url"),
                full.optString("url"), g.optString("url").ifEmpty { full.optString("url") },
                preview.optString("width").toIntOrNull() ?: 100, preview.optString("height").toIntOrNull() ?: 100,
            )
        }
        return out
    }

    fun fetch(url: String, limit: Int = 8 shl 20): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 15000
        try {
            if (c.responseCode != 200) throw GifError("Couldn't download that GIF (${c.responseCode}).")
            val bytes = c.inputStream.use { it.readBytes() }
            if (bytes.size > limit) throw GifError("That GIF is too big to send.")
            return bytes
        } finally {
            c.disconnect()
        }
    }

    /** A picture to draw: moving on Android 9 and up, the first frame before that. */
    fun drawable(context: Context, bytes: ByteArray): Drawable? = try {
        if (Build.VERSION.SDK_INT >= 28) {
            val d = android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes)))
            if (d is android.graphics.drawable.AnimatedImageDrawable) d.start()
            d
        } else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { BitmapDrawable(context.resources, it) }
    } catch (e: Exception) {
        null
    }

    /** Does the box take GIFs as pictures? Otherwise the link goes in. */
    fun accepted(types: Array<String>?): Boolean =
        types?.any { it == "image/gif" || it == "image/*" || it == "*/*" } == true

    fun dir(context: Context) = File(context.cacheDir, "gifs").apply { mkdirs() }

    /** Keep the folder small: only the last few sent GIFs stay. */
    fun tidy(context: Context, keep: Int = 12) {
        val files = dir(context).listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(keep).forEach { it.delete() }
    }

    fun uri(context: Context, file: File): Uri = Uri.parse("content://${context.packageName}.gifs/${file.name}")
}

/**
 * Hands a sent GIF to the app you're typing in, read only, for that one GIF. Not exported: apps
 * only get in through the one-time permission the keyboard grants with each GIF.
 */
class GifProvider : ContentProvider() {
    override fun onCreate() = true

    private fun file(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException()
        val name = uri.lastPathSegment ?: throw FileNotFoundException()
        if (!name.matches(Regex("[A-Za-z0-9_-]+\\.gif"))) throw FileNotFoundException()
        return File(Gifs.dir(ctx), name).takeIf { it.exists() } ?: throw FileNotFoundException()
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read only")
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/gif"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = file(uri)
        return android.database.MatrixCursor(arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE)).apply {
            addRow(arrayOf<Any>(f.name, f.length()))
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
