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
 * GIF search for the keyboard, through GIPHY or KLIPY with your own key. The only part of the
 * keyboard that goes online, and only while the GIF page is open: your search words go to the
 * service you picked.
 */
object Gifs {
    enum class Provider(val key: String, val label: String, val placeholder: String, val credit: String) {
        GIPHY("giphy", "GIPHY", "Search GIPHY", "POWERED BY GIPHY"),
        // KLIPY asks for "Search KLIPY" as the search box's placeholder.
        KLIPY("klipy", "KLIPY", "Search KLIPY", "POWERED BY KLIPY");

        companion object {
            fun of(key: String) = values().firstOrNull { it.key == key } ?: GIPHY
        }
    }

    class Gif(val id: String, val preview: String, val still: String, val full: String, val page: String, val w: Int, val h: Int)

    const val LIMIT = 40

    /**
     * Trending when [query] is blank. Throws with a sentence to show if it can't. [customer] is
     * KLIPY's per-install id: a random code made on this phone, nothing about you.
     */
    fun search(provider: Provider, key: String, query: String, customer: String = ""): List<Gif> {
        val q = query.trim()
        val url = when (provider) {
            Provider.GIPHY ->
                if (q.isEmpty()) "https://api.giphy.com/v1/gifs/trending?api_key=${enc(key)}&limit=$LIMIT&rating=pg-13"
                else "https://api.giphy.com/v1/gifs/search?api_key=${enc(key)}&q=${enc(q)}&limit=$LIMIT&rating=pg-13&lang=en"
            Provider.KLIPY -> {
                val base = "https://api.klipy.com/api/v1/${enc(key)}/gifs"
                val common = "per_page=$LIMIT&page=1&content_filter=medium&format_filter=gif" + (if (customer.isNotEmpty()) "&customer_id=${enc(customer)}" else "")
                if (q.isEmpty()) "$base/trending?$common" else "$base/search?q=${enc(q)}&$common"
            }
        }
        val name = provider.label
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10000
        try {
            when (val code = c.responseCode) {
                200 -> {
                    val body = c.inputStream.bufferedReader().readText()
                    return if (provider == Provider.KLIPY) parseKlipy(body) else parse(body)
                }
                401, 403, 404 -> throw GifError("$name didn't accept the key. Check it in keyboard settings.")
                429 -> throw GifError("$name says too many searches on this key for now. Try again later.")
                else -> throw GifError("$name answered with an error ($code). Try again later.")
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

    /**
     * KLIPY's answer. Its own API lists items under data.data, each with "file" holding sizes
     * (hd, md, sm, xs) and formats (gif, webp, ...); its Tenor-style answers use "results" with
     * "media_formats". Both are read, so either works.
     */
    fun parseKlipy(json: String): List<Gif> {
        val root = JSONObject(json)
        val data = root.opt("data")
        val items = when {
            data is JSONObject -> data.optJSONArray("data") ?: data.optJSONArray("items") ?: data.optJSONArray("results")
            data is org.json.JSONArray -> data
            else -> root.optJSONArray("results")
        } ?: return emptyList()
        val out = ArrayList<Gif>()
        for (i in 0 until items.length()) {
            val g = items.optJSONObject(i) ?: continue
            // Only GIFs: KLIPY also has stickers, clips and ads in some lists.
            val type = g.optString("type")
            if (type.isNotEmpty() && type != "gif") continue
            val id = g.optString("id").ifEmpty { g.optString("slug") }
            val file = g.optJSONObject("file")
            val formats = g.optJSONObject("media_formats")
            fun native(vararg sizes: String): JSONObject? = file?.let { f ->
                sizes.firstNotNullOfOrNull { s -> f.optJSONObject(s)?.optJSONObject("gif")?.takeIf { it.optString("url").isNotEmpty() } }
            }
            fun tenor(vararg names: String): JSONObject? = formats?.let { m ->
                names.firstNotNullOfOrNull { n -> m.optJSONObject(n)?.takeIf { it.optString("url").isNotEmpty() } }
            }
            val preview = native("sm", "xs", "md", "hd") ?: tenor("tinygif", "nanogif", "gif") ?: continue
            val full = native("md", "hd", "sm") ?: tenor("gif", "mediumgif", "tinygif") ?: preview
            val still = file?.optJSONObject("sm")?.optJSONObject("jpg") ?: tenor("gifpreview", "tinygifpreview")
            fun size(o: JSONObject, i: Int): Int = o.optJSONArray("dims")?.optInt(i) ?: o.optInt(if (i == 0) "width" else "height", 100)
            val slug = g.optString("slug")
            val page = g.optString("itemurl").ifEmpty { g.optString("url") }.ifEmpty {
                if (slug.isNotEmpty()) "https://klipy.com/gifs/$slug" else full.optString("url")
            }
            out += Gif(id.ifEmpty { "k$i" }, preview.optString("url"), still?.optString("url") ?: preview.optString("url"),
                full.optString("url"), page, size(preview, 0), size(preview, 1))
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
