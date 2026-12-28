package com.hootywhooo86.bitlauncher

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** A small pixel card above the dock: one line of news and a row of buttons. */
class HomeBar(context: Context) : LinearLayout(context) {
    val words: TextView = Pixel.label(context, "", 10f, Pixel.INK)
    private val buttons = LinearLayout(context)

    /** What it's showing now, so the same thing isn't drawn twice. */
    var showing = ""
        private set

    init {
        orientation = VERTICAL
        visibility = GONE
        isClickable = true // taps on the card don't fall through to home
        val p = Pixel.dpi(context, 12)
        setPadding(p, p, p + Pixel.dpi(context, 2), p + Pixel.dpi(context, 2))
        words.setLineSpacing(Pixel.dp(context, 3f), 1f)
        addView(words, LayoutParams(-1, -2).apply { bottomMargin = Pixel.dpi(context, 10) })
        addView(buttons, LayoutParams(-1, -2))
    }

    fun show(key: String, text: String, bottom: Int, accent: Int, actions: List<Pair<String, () -> Unit>>) {
        words.text = text.uppercase()
        if (showing == key && visibility == VISIBLE) return
        showing = key
        background = PanelDrawable(context, Pixel.PANEL, accent)
        buttons.removeAllViews()
        actions.forEachIndexed { i, (name, run) ->
            buttons.addView(Pixel.button(context, name, if (i == 0) accent else Pixel.MUTED) { run() }.apply {
                textSize = 10f
                maxLines = 1
                setPadding(Pixel.dpi(context, 4), paddingTop, Pixel.dpi(context, 4), paddingBottom)
            }, LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = Pixel.dpi(context, 6) })
        }
        place(bottom)
        visibility = View.VISIBLE
        if (Pixel.motion(context)) {
            alpha = 0f
            translationY = Pixel.dp(context, 16f)
            animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(Ease.enter).start()
        }
    }

    /** Sit [bottom] pixels up, above the dock. No wider than reads well on an unfolded screen. */
    fun place(bottom: Int) {
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        val gap = Pixel.dpi(context, 8)
        lp.width = minOf(resources.displayMetrics.widthPixels - gap * 2, Pixel.dpi(context, 520))
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.bottomMargin = bottom
        layoutParams = lp
    }

    fun hide() {
        showing = ""
        animate().cancel()
        alpha = 1f
        translationY = 0f
        visibility = GONE
    }
}
