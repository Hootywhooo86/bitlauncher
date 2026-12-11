package com.hootywhooo86.bitlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup

/**
 * What plays when the launcher starts up fresh (after the phone restarts or the launcher
 * updates), over home, then gets out of the way. Never on an ordinary trip home.
 */
object Startup {
    /** (key, name, what it does). */
    val ALL = listOf(
        Triple("boot", "Console boot", "The name drops in from the top and chimes, like an old handheld switching on."),
        Triple("crt", "CRT power-on", "A bright line in the dark opens up into the screen, like an old TV."),
        Triple("dissolve", "Pixel dissolve", "The screen breaks into blocks that fall away to show home."),
        Triple("loading", "Cartridge load", "LOADING, a bar of blocks fills up, READY!, and it slides away."),
        Triple("train", "Train arrival", "The little train runs across and leaves home behind it."),
    )
    const val OFF = "off"

    /** Once per process: the first home after a restart or an update. */
    @Volatile
    var played = false

    fun duration(style: String): Float = when (style) {
        "crt" -> 900f
        "dissolve" -> 1000f
        "loading" -> 1500f
        "train" -> 1400f
        else -> 1500f
    }

    /** Puts the animation over [parent] and removes it when done. Returns it, or null if there's nothing to play. */
    fun play(parent: ViewGroup, style: String, accent: Int, onDone: () -> Unit = {}): StartupView? {
        if (style == OFF || ALL.none { it.first == style } || !Pixel.motion(parent.context)) { onDone(); return null }
        val v = StartupView(parent.context, style, accent)
        v.onDone = {
            parent.removeView(v)
            onDone()
        }
        parent.addView(v, ViewGroup.LayoutParams(-1, -1))
        if (style == "boot") v.postDelayed({ Sounds.play(parent.context, "chime_coin", Toggles.UI_SOUNDS, 0.6f) }, 700)
        v.start()
        return v
    }
}

/** One of the [Startup] animations, drawn at time [t] ms. Takes no touches once it ends. */
class StartupView(context: Context, val style: String, private val accent: Int) : View(context) {
    var onDone: () -> Unit = {}
    var t = 0f
        set(v) { field = v; invalidate() }
    private val total = Startup.duration(style)
    private val p = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Pixel.font(context) }
    private val u = Pixel.dp(context, 3f)
    private val rank by lazy { PageTransitions.dissolveOrder(COLS, ROWS) }
    private val loop = FrameLoop { dt ->
        t += dt
        if (t >= total) {
            onDone()
            false
        } else true
    }

    init {
        isClickable = true // home underneath waits until it's done
    }

    fun start() = loop.start()

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        loop.stop()
    }

    private fun ease(x: Float) = 1f - (1f - x.coerceIn(0f, 1f)).let { it * it * it }
    private fun fade(from: Float, to: Float) = 1f - ((t - from) / (to - from)).coerceIn(0f, 1f)

    /** Snap to the pixel grid so motion stays crisp. */
    private fun snap(v: Float) = (v / u).toInt() * u

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        when (style) {
            "boot" -> {
                // Drops in (0-600 ms) with a small bounce, holds, then everything fades (1100-1500).
                val a = (255 * fade(1100f, 1500f)).toInt()
                p.color = Pixel.BG; p.alpha = a
                c.drawRect(0f, 0f, w, h, p)
                text.textSize = Pixel.dp(context, 22f)
                val label = "BITLAUNCHER"
                // Fits any width, folded or not.
                text.textSize *= minOf(1f, w * 0.8f / text.measureText(label))
                text.color = Pixel.INK; text.alpha = a
                val tw = text.measureText(label)
                val drop = ease(t / 600f)
                val bounce = if (t in 600f..760f) -kotlin.math.sin((t - 600f) / 160f * Math.PI).toFloat() * u * 3 else 0f
                val y = snap(-text.textSize + (h / 2 + text.textSize) * drop + bounce)
                c.drawText(label, (w - tw) / 2, y, text)
                // A shine passes over it once it lands.
                if (t > 700f) {
                    text.color = accent; text.alpha = a
                    text.textSize = Pixel.dp(context, 9f)
                    val sub = "128 BIT"
                    c.drawText(sub, (w - text.measureText(sub)) / 2, y + Pixel.dp(context, 22f), text)
                }
            }
            "crt" -> {
                // A line grows across (0-250), opens to the full screen (250-600), the glow fades (600-900).
                p.color = Color.BLACK; p.alpha = 255
                val open = ease((t - 250f) / 350f)
                val half = (h / 2) * open
                c.drawRect(0f, 0f, w, h / 2 - half, p)
                c.drawRect(0f, h / 2 + half, w, h, p)
                val line = ease(t / 250f) * w
                val glow = (255 * fade(450f, 900f)).toInt()
                p.color = Color.WHITE; p.alpha = if (t < 250f) 255 else (glow * 0.8f).toInt()
                val lh = maxOf(u, half * 2)
                c.drawRect((w - line) / 2, h / 2 - lh / 2, (w + line) / 2, h / 2 + lh / 2, p)
            }
            "dissolve" -> {
                // Blocks fall away in a fixed shuffle, all gone by 900 ms.
                val gone = (t / 900f * COLS * ROWS).toInt()
                val bw = w / COLS
                val bh = h / ROWS
                p.color = Pixel.BG; p.alpha = 255
                for (r in 0 until ROWS) for (col in 0 until COLS) {
                    if (rank[r * COLS + col] < gone) continue
                    c.drawRect(col * bw, r * bh, (col + 1) * bw + 1, (r + 1) * bh + 1, p)
                }
            }
            "loading" -> {
                // LOADING and a bar (0-900), READY! (900-1150), then the whole card slides up (1150-1500).
                val lift = ease((t - 1150f) / 350f) * h
                c.save()
                c.translate(0f, -snap(lift))
                p.color = Pixel.BG; p.alpha = 255
                c.drawRect(0f, 0f, w, h, p)
                text.textSize = Pixel.dp(context, 14f)
                val ready = t >= 900f
                text.color = if (ready) accent else Pixel.INK; text.alpha = 255
                val label = if (ready) "READY!" else "LOADING" + ".".repeat(((t / 200f).toInt() % 4))
                c.drawText(label, (w - text.measureText(if (ready) label else "LOADING...")) / 2, h / 2 - Pixel.dp(context, 16f), text)
                val segs = 12
                val bw = Pixel.dp(context, 14f)
                val gap = Pixel.dp(context, 3f)
                val left = (w - segs * bw - (segs - 1) * gap) / 2
                val filled = (t / 850f * segs).toInt().coerceAtMost(segs)
                for (i in 0 until segs) {
                    p.color = if (i < filled) accent else Pixel.PANEL
                    val x = left + i * (bw + gap)
                    c.drawRect(x, h / 2, x + bw, h / 2 + bw, p)
                }
                c.restore()
            }
            "train" -> {
                // The train crosses (0-1300); home shows behind it, the cover ahead of it.
                val trainW = u * 48
                val x = snap(-trainW + (w + trainW * 2) * (t / 1300f).coerceAtMost(1f))
                p.color = Pixel.BG; p.alpha = 255
                c.drawRect(x, 0f, w, h, p)
                val base = snap(h * 0.62f)
                drawTrain(c, x - trainW, base)
            }
        }
    }

    private fun drawTrain(c: Canvas, left: Float, bottom: Float) {
        // Engine and two cars in blocks of u, wheels bobbing.
        fun box(x: Int, y: Int, bw: Int, bh: Int, color: Int) {
            p.color = color; p.alpha = 255
            c.drawRect(left + x * u, bottom - (y + bh) * u, left + (x + bw) * u, bottom - y * u, p)
        }
        val bob = if ((t / 80f).toInt() % 2 == 0) 0 else 1
        for (car in 0..1) {
            val x0 = car * 15
            box(x0, 2 + bob, 13, 8, Pixel.PANEL)
            box(x0 + 1, 5 + bob, 11, 3, accent)
            box(x0 + 2, 0, 3, 2, Pixel.INK)
            box(x0 + 8, 0, 3, 2, Pixel.INK)
        }
        box(30, 2 + bob, 16, 7, accent) // engine
        box(30, 9 + bob, 6, 5, accent) // cab
        box(31, 10 + bob, 4, 3, Pixel.BG)
        box(41, 9 + bob, 2, 4, Pixel.INK) // chimney
        box(46, 2 + bob, 2, 3, Pixel.INK) // buffer
        box(32, 0, 3, 2, Pixel.INK)
        box(38, 0, 3, 2, Pixel.INK)
        box(43, 0, 3, 2, Pixel.INK)
        // Puffs of steam behind the chimney.
        for (i in 0..2) {
            val age = ((t / 120f) + i) % 3
            val s = 2 + age.toInt()
            p.color = Pixel.MUTED; p.alpha = (200 - age * 60).toInt().coerceIn(0, 255)
            c.drawRect(left + (40 - age * 5) * u, bottom - (15 + age * 3 + s) * u, left + (40 - age * 5 + s) * u, bottom - (15 + age * 3) * u, p)
        }
    }

    companion object {
        const val COLS = 12
        const val ROWS = 20
    }
}
