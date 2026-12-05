package com.hootywhooo86.bitlauncher

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.random.Random

/**
 * Uninstalling, as a boss fight: the app's icon gets a health bar, and you tap it down before
 * Android's own "uninstall?" question. RUN backs out. It never uninstalls by itself.
 */
object BossFight {
    const val HP = 6

    fun show(activity: Activity, name: String, icon: Bitmap?, accent: Int, onDefeated: () -> Unit): Dialog {
        val dialog = Dialog(activity)
        val arena = BossView(activity, icon, accent)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = Pixel.dpi(activity, 20)
            setPadding(pad, pad, pad, pad)
            background = PanelDrawable(activity, Pixel.PANEL, accent)
        }
        box.addView(Pixel.label(activity, "BOSS BATTLE", 9f, Pixel.MUTED).apply { gravity = Gravity.CENTER })
        box.addView(Pixel.label(activity, name.uppercase(), 14f, Pixel.INK).apply {
            gravity = Gravity.CENTER
            setPadding(0, Pixel.dpi(activity, 6), 0, Pixel.dpi(activity, 12))
        }, LinearLayout.LayoutParams(-1, -2))
        box.addView(arena, LinearLayout.LayoutParams(Pixel.dpi(activity, 240), Pixel.dpi(activity, 220)))
        val hint = Pixel.label(activity, "TAP TO ATTACK", 10f, accent).apply {
            gravity = Gravity.CENTER
            setPadding(0, Pixel.dpi(activity, 12), 0, Pixel.dpi(activity, 12))
        }
        box.addView(hint, LinearLayout.LayoutParams(-1, -2))
        box.addView(Pixel.button(activity, "RUN AWAY", accent) { dialog.dismiss() }, LinearLayout.LayoutParams(-1, -2))
        arena.onHit = { hp ->
            Sounds.play(activity, if (hp > 0) "sfx_hit" else "sfx_defeat", Toggles.UI_SOUNDS, 0.7f)
            if (hp <= 0) {
                hint.text = "DEFEATED!"
                Trophies.earn(activity, "boss")
                arena.postDelayed({
                    if (dialog.isShowing) dialog.dismiss()
                    onDefeated()
                }, 900)
            } else hint.text = "HP $hp / $HP"
        }
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(FrameLayout(activity).apply {
            addView(box, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        })
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        return dialog
    }
}

/** The arena: the app's icon, big and pixelated, with a health bar; it shakes and flashes when hit. */
class BossView(context: android.content.Context, private val icon: Bitmap?, private val accent: Int) : View(context) {
    var hp = BossFight.HP
        private set
    var onHit: (Int) -> Unit = {}
    private val p = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private var shake = 0
    private var flash = 0
    private var burst = -1
    private val sparks = FloatArray(40) // dx, dy pairs
    // Drawn from a 24 by 24 copy so it reads as pixels, whatever the icon was.
    private val small: Bitmap? by lazy { icon?.let { Bitmap.createScaledBitmap(it, 24, 24, true) } }

    private val anim = object : Runnable {
        override fun run() {
            var more = false
            if (shake > 0) { shake--; more = true }
            if (flash > 0) { flash--; more = true }
            if (burst in 0..13) { burst++; more = true }
            invalidate()
            if (more) postDelayed(this, 40)
        }
    }

    init {
        isClickable = true
        setOnClickListener {
            if (hp <= 0) return@setOnClickListener
            hp--
            shake = 6
            flash = 3
            if (hp == 0) {
                burst = 0
                for (i in sparks.indices step 2) {
                    val a = Random.nextFloat() * 6.28f
                    val sp = 2f + Random.nextFloat() * 4f
                    sparks[i] = kotlin.math.cos(a) * sp
                    sparks[i + 1] = kotlin.math.sin(a) * sp
                }
            }
            removeCallbacks(anim)
            post(anim)
            onHit(hp)
        }
    }

    override fun onDraw(c: Canvas) {
        val u = Pixel.dp(context, 2f)
        // Health bar: one block per hit point.
        val barW = width * 0.8f
        val bx = (width - barW) / 2
        val seg = barW / BossFight.HP
        for (i in 0 until BossFight.HP) {
            p.color = if (i < hp) (if (hp <= 2) 0xFFE5484D.toInt() else accent) else withAlpha(Pixel.INK, 40)
            c.drawRect(bx + i * seg + u / 2, 0f, bx + (i + 1) * seg - u / 2, u * 4, p)
        }
        val size = minOf(width, height) * 0.62f
        val ox = (width - size) / 2 + (if (shake > 0) (if (shake % 2 == 0) u * 3 else -u * 3) else 0f)
        val oy = u * 10 + (height - u * 10 - size) / 2
        if (hp > 0 || burst < 4) {
            val small = small
            if (small != null) {
                p.color = Color.WHITE // full alpha; the health bar left it faded
                c.drawBitmap(small, Rect(0, 0, 24, 24), RectF(ox, oy, ox + size, oy + size), p)
            } else {
                p.color = accent
                c.drawRect(ox, oy, ox + size, oy + size, p)
            }
            if (flash > 0) {
                p.color = Color.argb(170, 255, 255, 255)
                c.drawRect(ox, oy, ox + size, oy + size, p)
            }
        }
        if (burst >= 0) {
            val cx = width / 2f
            val cy = oy + size / 2
            p.color = if (burst % 2 == 0) 0xFFFFD34D.toInt() else 0xFFFF9F1C.toInt()
            for (i in sparks.indices step 2) {
                val x = cx + sparks[i] * burst * u * 1.5f
                val y = cy + sparks[i + 1] * burst * u * 1.5f
                c.drawRect(x, y, x + u * 2, y + u * 2, p)
            }
        }
    }
}
