package com.hootywhooo86.bitlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Turns app icons into pixel sprites (32, 64 or 128 across), once. Memory first, then a small PNG on disk;
 * the expensive step only runs when an app is installed or updated.
 */
class IconCache(context: Context) {
    // Each pixel detail keeps its own sprites, so switching back and forth costs nothing twice.
    private val dir = File(context.filesDir, if (SIZE == 32) "icons" else "icons$SIZE").apply { mkdirs() }

    /** Icons you picked yourself for an app; these win over the app's and the icon pack's. */
    private val customDir = File(context.filesDir, "custom-icons").apply { mkdirs() }
    private val stamps = context.getSharedPreferences(if (SIZE == 32) "iconStamps" else "iconStamps$SIZE", Context.MODE_PRIVATE)
    // Safe from any thread without waiting: drawing never stands behind the maker of sprites.
    private val memory = object : android.util.LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 + 1
    }
    private val names = ConcurrentHashMap<String, String>()

    /** File names of the icons you picked, so apps without one don't cost a look at the disk. */
    private val customNames = picked.getOrPut(customDir.path) {
        ConcurrentHashMap.newKeySet<String>().also { s -> customDir.list()?.let(s::addAll) }
    }

    /** The sprite for [key], or null if we have never seen it. Fast enough for the UI thread. */
    fun get(key: AppKey): Bitmap? {
        val id = key.id()
        if (customNames.isNotEmpty() && nameFor(id) in customNames) {
            memory["custom:$id"]?.let { return it }
            BitmapFactory.decodeFile(fileFor(id, customDir).path)?.let { memory.put("custom:$id", it); return it }
        }
        memory[id]?.let { return it }
        val file = fileFor(id)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.path)?.also { memory.put(id, it) }
    }

    /** Any sprite we have for an app's package (for places that only know the package, like notifications). */
    fun getForPackage(pkg: String, user: Long): Bitmap? {
        val id = stamps.all.keys.firstOrNull { it.startsWith("$pkg/") && it.endsWith("/$user") } ?: return null
        val parts = id.split('/')
        if (parts.size < 3) return null
        return get(AppKey(parts[0], parts.subList(1, parts.size - 1).joinToString("/"), user))
    }

    /** Make sure the sprite for [key] matches [stamp] (the package's last update). Call off the UI thread. */
    fun ensure(key: AppKey, stamp: Long, icon: () -> Drawable?): Boolean {
        val id = key.id()
        if (stamps.getLong(id, -1) == stamp && fileFor(id).exists()) return false
        val drawable = icon() ?: return false
        val sprite = pixelate(drawable)
        fileFor(id).outputStream().use { sprite.compress(Bitmap.CompressFormat.PNG, 100, it) }
        memory.put(id, sprite)
        stamps.edit().putLong(id, stamp).apply()
        return true
    }

    /** Forget a package's sprites so they're rebuilt (its icon may have changed). */
    fun invalidate(pkg: String) {
        val ids = stamps.all.keys.filter { it.startsWith("$pkg/") }
        val edit = stamps.edit()
        for (id in ids) {
            memory.remove(id)
            fileFor(id).delete()
            edit.remove(id)
        }
        edit.apply()
    }

    /** Use [drawable] (pixelated) as this app's icon from now on. */
    fun setCustom(key: AppKey, drawable: Drawable) {
        val sprite = pixelate(drawable)
        fileFor(key.id(), customDir).outputStream().use { sprite.compress(Bitmap.CompressFormat.PNG, 100, it) }
        memory.put("custom:${key.id()}", sprite)
        customNames.add(nameFor(key.id()))
    }

    fun clearCustom(key: AppKey) {
        fileFor(key.id(), customDir).delete()
        customNames.remove(nameFor(key.id()))
        memory.remove("custom:${key.id()}")
    }

    fun hasCustom(key: AppKey) = nameFor(key.id()) in customNames

    private fun nameFor(id: String): String = names.getOrPut(id) {
        MessageDigest.getInstance("SHA-1").digest(id.toByteArray()).joinToString("") { "%02x".format(it) } + ".png"
    }

    private fun fileFor(id: String, folder: File = dir): File = File(folder, nameFor(id))

    companion object {
        /** Shared by every IconCache, so an icon picked in one place shows in the others. */
        private val picked = ConcurrentHashMap<String, MutableSet<String>>()

        /** Sprite edge in pixels: 32 (chunky), 64 (fine) or 128 (ultra), from the Pixel detail setting. */
        @Volatile
        var SIZE = 64
        private val INNER get() = SIZE - 2
        private const val SAMPLE = 3

        /**
         * Draw big, average down to 30x30 in 3x3 blocks, snap alpha to on/off, cut the colour to
         * 8 levels per channel, then add a 1-pixel dark outline so icons read on any wallpaper.
         */
        fun pixelate(drawable: Drawable): Bitmap {
            val big = INNER * SAMPLE
            val src = Bitmap.createBitmap(big, big, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, big, big)
            drawable.draw(Canvas(src))
            val pixels = IntArray(big * big)
            src.getPixels(pixels, 0, big, 0, 0, big, big)
            src.recycle()
            return Bitmap.createBitmap(spriteFrom(pixels, big), SIZE, SIZE, Bitmap.Config.ARGB_8888)
        }

        /** The pixel maths, separate from Android graphics so it can be unit tested. [pixels] is big x big ARGB. */
        fun spriteFrom(pixels: IntArray, big: Int): IntArray {
            val inner = big / SAMPLE
            val out = IntArray(SIZE * SIZE)
            for (ty in 0 until inner) for (tx in 0 until inner) {
                var a = 0L
                var r = 0L
                var g = 0L
                var b = 0L
                for (sy in 0 until SAMPLE) for (sx in 0 until SAMPLE) {
                    val p = pixels[(ty * SAMPLE + sy) * big + tx * SAMPLE + sx]
                    val pa = (p ushr 24) and 0xFF
                    a += pa
                    r += ((p shr 16) and 0xFF) * pa
                    g += ((p shr 8) and 0xFF) * pa
                    b += (p and 0xFF) * pa
                }
                val n = SAMPLE * SAMPLE
                if (a / n < 110) continue
                val color = (0xFF shl 24) or (level(r / a) shl 16) or (level(g / a) shl 8) or level(b / a)
                out[(ty + 1) * SIZE + tx + 1] = color
            }
            // Outline: empty pixels touching a filled one.
            val outlined = out.copyOf()
            for (y in 0 until SIZE) for (x in 0 until SIZE) {
                if (out[y * SIZE + x] != 0) continue
                val touches = (x > 0 && out[y * SIZE + x - 1] != 0) || (x < SIZE - 1 && out[y * SIZE + x + 1] != 0) ||
                    (y > 0 && out[(y - 1) * SIZE + x] != 0) || (y < SIZE - 1 && out[(y + 1) * SIZE + x] != 0)
                if (touches) outlined[y * SIZE + x] = Pixel.SHADOW
            }
            return outlined
        }

        private fun level(c: Long): Int {
            val step = Math.round(c.coerceIn(0, 255) * 7 / 255.0).toInt()
            return step * 255 / 7
        }
    }
}
