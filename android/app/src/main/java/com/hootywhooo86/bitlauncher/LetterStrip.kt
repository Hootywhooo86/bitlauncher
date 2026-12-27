package com.hootywhooo86.bitlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.View

/**
 * The A-Z strip down the drawer's right edge: touch or slide and the list jumps to that letter.
 * Only letters some app starts with are there. Short on room, it draws every few and still
 * reaches the rest as you slide.
 */
class LetterStrip(context: Context) : View(context) {
    var letters: List<Char> = emptyList()
        set(v) { if (field != v) { field = v; invalidate() } }
    var accent = Pixel.ACCENTS[0]

    /** The letter under the finger, and null when it lifts. */
    var onLetter: ((Char?) -> Unit)? = null
    private var picked: Char? = null

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Pixel.font(context)
        textAlign = Paint.Align.CENTER
        textSize = Pixel.dp(context, 10f)
    }

    init {
        // A screen reader scrolls the list itself; a strip of tiny letters would only be in the way.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun room() = (height - paddingTop - paddingBottom).coerceAtLeast(1)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // The right edge is also Android's back swipe: ask for it while the strip is there.
        if (Build.VERSION.SDK_INT >= 29) systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
    }

    override fun onDraw(canvas: Canvas) {
        if (letters.isEmpty()) return
        val each = room() / letters.size.toFloat()
        val step = Math.ceil((text.textSize * 1.25f / each).toDouble()).toInt().coerceAtLeast(1)
        for (i in letters.indices step step) {
            val on = picked != null && picked == letters[i]
            text.color = if (on) accent else Pixel.MUTED
            canvas.drawText(letters[i].toString(), width / 2f, paddingTop + each * (i + 0.5f) + text.textSize * 0.36f, text)
        }
    }

    /** The letter at [y] in this view. */
    fun letterAt(y: Float): Char? =
        letters.getOrNull(((y - paddingTop) / room() * letters.size).toInt().coerceIn(0, (letters.size - 1).coerceAtLeast(0)))

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (letters.isEmpty()) return false
                // Sliding down here moves through letters; it doesn't pull the drawer shut.
                parent?.requestDisallowInterceptTouchEvent(true)
                val l = letterAt(e.y)
                if (l != picked) {
                    picked = l
                    Haptics.buzz(context, Haptics.Moment.PAGE)
                    onLetter?.invoke(l)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                picked = null
                onLetter?.invoke(null)
                invalidate()
            }
        }
        return true
    }
}
