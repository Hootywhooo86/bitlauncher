package com.hootywhooo86.bitlauncher

import org.json.JSONArray
import org.json.JSONObject

/**
 * Where your thumbs actually land on each letter key, so the keys' touch areas can follow them.
 * Kept per board shape ("one piece 400dp", "split 840dp"): the Fold folded and open aim differently.
 * Offsets are fractions of a key, averaged over your last ~60 taps of that key and never more
 * than a third of a key, so a key can lean but never move onto its neighbour.
 */
class KeyAim {
    private val shapes = HashMap<String, HashMap<Char, FloatArray>>()
    var changed = false

    /** A tap on [key] landed [dx], [dy] (fractions of the key) from its middle. */
    fun record(shape: String, key: Char, dx: Float, dy: Float) {
        // Way off the middle is a slip onto the wrong key, not your aim.
        if (kotlin.math.abs(dx) > 0.6f || kotlin.math.abs(dy) > 0.6f) return
        val m = shapes.getOrPut(shape) { HashMap() }
        val a = m.getOrPut(key) { FloatArray(3) }
        val n = a[2] + 1f
        val w = 1f / minOf(n, WINDOW)
        a[0] += (dx - a[0]) * w
        a[1] += (dy - a[1]) * w
        a[2] = minOf(n, 999f)
        changed = true
    }

    /** How far [key]'s middle should lean, as fractions of a key; null until there's enough to go on. */
    fun offset(shape: String, key: Char): Pair<Float, Float>? {
        val a = shapes[shape]?.get(key) ?: return null
        if (a[2] < MIN_TAPS) return null
        return a[0].coerceIn(-MAX, MAX) to a[1].coerceIn(-MAX, MAX)
    }

    fun taps(): Int = shapes.values.sumOf { m -> m.values.sumOf { it[2].toInt() } }

    fun clear() { shapes.clear(); changed = true }

    fun toJson(): String = JSONObject().apply {
        for ((shape, m) in shapes) put(shape, JSONObject().apply {
            for ((k, a) in m) put(k.toString(), JSONArray().put(a[0].toDouble()).put(a[1].toDouble()).put(a[2].toDouble()))
        })
    }.toString()

    companion object {
        const val MIN_TAPS = 15f
        const val WINDOW = 60f
        const val MAX = 0.33f

        fun fromJson(s: String?): KeyAim = KeyAim().also { aim ->
            if (s.isNullOrEmpty()) return@also
            try {
                val o = JSONObject(s)
                for (shape in o.keys()) {
                    val m = HashMap<Char, FloatArray>()
                    val keys = o.getJSONObject(shape)
                    for (k in keys.keys()) {
                        val a = keys.getJSONArray(k)
                        if (k.length == 1) m[k[0]] = floatArrayOf(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat())
                    }
                    aim.shapes[shape] = m
                }
            } catch (e: Exception) {
                // A damaged save just starts over.
            }
        }
    }
}
