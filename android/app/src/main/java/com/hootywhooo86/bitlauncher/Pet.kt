package com.hootywhooo86.bitlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import kotlin.random.Random

/**
 * A little cat that lives along the top of the dock. It wanders, sits, naps at night, hops when
 * something arrives, watches trains and chases shooting stars. Tap it for a meow.
 *
 * Only the cat itself takes touches; the rest of this strip lets them through to home. It ticks
 * only while it's moving, so a sitting or sleeping cat costs nothing.
 */
class PetView(context: Context) : View(context) {
    companion object {
        // o outline, b body, h lit fur, s shaded fur, w white, e eye, p nose, z closed eye
        val SIT = arrayOf(
            "...........o...o",
            "..........oho.oho",
            "..........obbbbbo",
            "..........obebebo",
            "..o.......obbpbbo",
            ".obo.......owwwo.",
            ".obo......obbbbo.",
            "..obo....obhbbbo.",
            "...obo..obhbbbbo.",
            "....oobbbhbbbsbo.",
            ".....obbbbbbssso.",
            ".....oooooooooo..",
        )
        val WALK_A = arrayOf(
            "...........o...o.",
            "o.........oho.oho",
            "so........obbbbbo",
            ".so.......obebebo",
            "..sooooooobbbpbbo",
            "..obhhhhbbbbbwwo.",
            "..obhbbbbbbbbbbo.",
            "..obbbbbbbbbbsbo.",
            "...osssssssssso..",
            "...ob.ob..ob.ob..",
            "...oo.oo..oo.oo..",
        )
        val WALK_B = arrayOf(
            "...........o...o.",
            "o.........oho.oho",
            "so........obbbbbo",
            ".so.......obebebo",
            "..sooooooobbbpbbo",
            "..obhhhhbbbbbwwo.",
            "..obhbbbbbbbbbbo.",
            "..obbbbbbbbbbsbo.",
            "...osssssssssso..",
            "..ob.ob....ob.ob.",
            "..oo.oo....oo.oo.",
        )
        val SLEEP = arrayOf(
            ".....oooooo.....",
            "...oobbbbbboo...",
            "..obhhbbbbbbbo..",
            ".obhbbbbbbo.o.o.",
            ".obbbbbbbbohoho.",
            "osbbbbbbbbbzbzbo",
            "osbbbbbbbbbbpbbo",
            ".ossssssssssssso",
            "..ooooooooooooo.",
        )

        fun ink(ch: Char): Int = when (ch) {
            'o' -> 0xFF2A1F4A.toInt()
            'b' -> 0xFFE8A55A.toInt()
            'h' -> 0xFFFFD39A.toInt()
            's' -> 0xFFB06A3A.toInt()
            'w' -> 0xFFF4F1FF.toInt()
            'e' -> 0xFF1B2A3A.toInt()
            'z' -> 0xFF2A1F4A.toInt()
            'p' -> 0xFFF4A3B8.toInt()
            else -> 0
        }
    }

    enum class Mood { SIT, WALK, SLEEP, HOP, WATCH }

    var mood = Mood.SIT
        private set
    /** Where the cat is, in this view's pixels (its left edge). */
    var catX = -1f
        private set
    private var target = 0f
    private var facingRight = true
    private var frame = 0
    private var hopT = 0
    private val unit get() = Pixel.dp(context, 1.6f)
    private val p = Paint()
    private val main = Handler(Looper.getMainLooper())
    private var ticking = false
    var night = false
        set(v) { if (field != v) { field = v; if (v && mood != Mood.WALK) settle(Mood.SLEEP) else if (!v && mood == Mood.SLEEP) settle(Mood.SIT) } }

    /** Patted: count it (for the trophy) and meow. */
    var onPat: () -> Unit = {}

    private val tick = object : Runnable {
        override fun run() {
            step()
            invalidate()
            if (ticking) main.postDelayed(this, 90)
        }
    }

    private val idle = Runnable { decide() }

    private fun catW() = 17 * unit
    private fun catH() = 12 * unit

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (catX < 0 || catX > w - catW()) catX = (w * 0.7f).coerceAtMost(w - catW())
        target = catX
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        main.postDelayed(idle, 4000)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopTicking()
        main.removeCallbacks(idle)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) {
            stopTicking()
            main.removeCallbacks(idle)
        } else {
            main.removeCallbacks(idle)
            main.postDelayed(idle, 3000)
        }
    }

    private fun startTicking() {
        if (ticking || !Pixel.motion(context)) return
        ticking = true
        main.post(tick)
    }

    private fun stopTicking() {
        ticking = false
        main.removeCallbacks(tick)
    }

    private fun settle(m: Mood) {
        mood = m
        stopTicking()
        invalidate()
        main.removeCallbacks(idle)
        main.postDelayed(idle, if (m == Mood.SLEEP) 60_000L else 6000L + Random.nextLong(10_000L))
    }

    /** What next: wander somewhere, or stay put. */
    private fun decide() {
        if (width == 0) return
        if (night && mood != Mood.HOP) { settle(Mood.SLEEP); return }
        if (Random.nextInt(3) == 0) { settle(Mood.SIT); return }
        walkTo(Random.nextFloat() * (width - catW()))
    }

    fun walkTo(x: Float, fast: Boolean = false) {
        target = x.coerceIn(0f, (width - catW()).coerceAtLeast(0f))
        facingRight = target > catX
        mood = Mood.WALK
        speed = if (fast) 3.2f else 1.2f
        startTicking()
    }

    private var speed = 1.2f

    /** Something arrived: a hop. */
    fun hop() {
        if (width == 0) return
        mood = Mood.HOP
        hopT = 0
        startTicking()
    }

    /** A train is coming: sit and watch it. */
    fun watch() {
        if (mood == Mood.SLEEP) return
        settle(Mood.WATCH)
        facingRight = false
    }

    /** A shooting star: dash after it. */
    fun chase() {
        if (width == 0) return
        walkTo(if (catX < width / 2) width - catW() else 0f, fast = true)
    }

    private fun step() {
        frame++
        when (mood) {
            Mood.WALK -> {
                val dx = target - catX
                val s = speed * unit
                if (kotlin.math.abs(dx) <= s) {
                    catX = target
                    settle(Mood.SIT)
                } else catX += if (dx > 0) s else -s
            }
            Mood.HOP -> if (++hopT > 8) settle(if (night) Mood.SLEEP else Mood.SIT)
            else -> stopTicking()
        }
    }

    private fun sprite(): Array<String> = when (mood) {
        Mood.WALK -> if ((frame / 3) % 2 == 0) WALK_A else WALK_B
        Mood.SLEEP -> SLEEP
        else -> SIT
    }

    override fun onDraw(c: Canvas) {
        if (catX < 0) return
        val map = sprite()
        val u = unit
        val rows = map.size
        val hopY = if (mood == Mood.HOP) -kotlin.math.sin(hopT / 8f * Math.PI).toFloat() * 6 * u else 0f
        val top = height - rows * u + hopY
        val cols = map.maxOf { it.length }
        // A soft shadow under the cat.
        p.color = withAlpha(Pixel.SHADOW, 90)
        c.drawRect(catX + u * 2, height - u, catX + (cols - 2) * u, height.toFloat(), p)
        for (r in map.indices) for (col in map[r].indices) {
            val color = ink(map[r][col])
            if (color == 0) continue
            p.color = color
            val x = if (facingRight) catX + col * u else catX + (cols - 1 - col) * u
            c.drawRect(x, top + r * u, x + u, top + (r + 1) * u, p)
        }
        if (mood == Mood.SLEEP) {
            // Zzz, drifting up.
            p.color = withAlpha(Pixel.INK, 200)
            val zx = catX + (if (facingRight) cols + 1 else -4) * u
            val zy = top - 3 * u
            for ((i, z) in listOf(0, 1).withIndex()) {
                val s = u * (1 + z)
                val ox = zx + i * 4 * u
                val oy = zy - i * 5 * u
                c.drawRect(ox, oy, ox + 3 * s, oy + s, p)
                c.drawRect(ox + s, oy + s, ox + 2 * s, oy + 2 * s, p)
                c.drawRect(ox, oy + 2 * s, ox + 3 * s, oy + 3 * s, p)
            }
        }
    }

    private fun onCat(x: Float, y: Float): Boolean {
        val pad = unit * 4
        return x >= catX - pad && x <= catX + catW() + pad && y >= height - catH() - pad * 3
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) return onCat(e.x, e.y)
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            if (mood == Mood.SLEEP) mood = Mood.SIT
            hop()
            onPat()
        }
        return true
    }
}
