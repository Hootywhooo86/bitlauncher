package com.hootywhooo86.bitlauncher

import android.graphics.Bitmap
import android.util.LruCache

/**
 * Pixel art at any size with every pixel the same width. Stretching 64 pixels over 105 the plain
 * way makes some of them two wide and some one. Here the sprite is first blown up by a whole
 * number, then brought down to size, so each pixel gets an equal share. Exact multiples need
 * none of this and come straight back.
 */
object Crisp {
    private val cache = object : LruCache<Pair<Bitmap, Int>, Bitmap>(12 * 1024) {
        override fun sizeOf(key: Pair<Bitmap, Int>, value: Bitmap) = value.byteCount / 1024 + 1
    }

    /** [sprite] ready to draw [px] wide. */
    fun at(sprite: Bitmap, px: Int): Bitmap {
        val w = sprite.width
        if (px <= 0 || w != sprite.height || px % w == 0) return sprite
        val key = sprite to px
        cache.get(key)?.let { return it }
        return scale(sprite, px).also { cache.put(key, it) }
    }

    private fun scale(sprite: Bitmap, px: Int): Bitmap {
        val w = sprite.width
        if (px > w) {
            val whole = (px + w - 1) / w
            return Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(sprite, w * whole, w * whole, false), px, px, true)
        }
        // Smaller: average, never drop pixels.
        var b = sprite
        while (b.width >= px * 2) b = Bitmap.createScaledBitmap(b, b.width / 2, b.width / 2, true)
        return if (b.width == px) b else Bitmap.createScaledBitmap(b, px, px, true)
    }

    /**
     * The icon size to use when [want] is asked for and [room] is the most there is: the nearest
     * whole multiple of the sprite if it's close, otherwise what was asked.
     */
    fun size(want: Int, room: Int, sprite: Int): Int {
        val near = Math.round(want / sprite.toFloat()) * sprite
        return if (near > 0 && near <= room && kotlin.math.abs(near - want) <= want * 0.07f) near else want
    }
}
