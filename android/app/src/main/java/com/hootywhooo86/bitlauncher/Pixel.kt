package com.hootywhooo86.bitlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.TextView
import android.widget.Toast

/**
 * A palette: background, panel, text and quiet text. The accent is chosen separately, and the
 * dark outline around icons ([Pixel.SHADOW]) never changes, so every theme keeps icons legible.
 */
class PixelTheme(val key: String, val name: String, val bg: Int, val panel: Int, val ink: Int, val muted: Int)

/** The family look: navy, ink, muted grey, one accent the user picks. Colour only for meaning. */
object Pixel {
    /** Every theme is free. Default first; the light ones, for day, last. */
    val THEMES = listOf(
        PixelTheme("default", "128bit", 0xFF0B0B16.toInt(), 0xFF141428.toInt(), 0xFFF4F1FF.toInt(), 0xFF9A97B8.toInt()),
        PixelTheme("gameboy", "Game Boy", 0xFF0F380F.toInt(), 0xFF1F4A1F.toInt(), 0xFFC4DF6B.toInt(), 0xFF8BAC0F.toInt()),
        PixelTheme("nes", "NES", 0xFF0A0A0A.toInt(), 0xFF24245C.toInt(), 0xFFFCFCFC.toInt(), 0xFFA4A4A4.toInt()),
        PixelTheme("pico8", "PICO-8", 0xFF1D2B53.toInt(), 0xFF2E1F47.toInt(), 0xFFFFF1E8.toInt(), 0xFFC2C3C7.toInt()),
        PixelTheme("amber", "CRT Amber", 0xFF120900.toInt(), 0xFF261600.toInt(), 0xFFFFB000.toInt(), 0xFFB37A00.toInt()),
        PixelTheme("paper", "Paper (light)", 0xFFF3ECDC.toInt(), 0xFFFFFAEE.toInt(), 0xFF2A2438.toInt(), 0xFF6B6379.toInt()),
        PixelTheme("cloud", "Cloud (light)", 0xFFDDE8F2.toInt(), 0xFFF7FBFF.toInt(), 0xFF1B2A41.toInt(), 0xFF55667E.toInt()),
        PixelTheme("mint", "Pocket (light)", 0xFFC9D6A3.toInt(), 0xFFDCE7BC.toInt(), 0xFF1E2B16.toInt(), 0xFF4D5E38.toInt()),
    )

    var theme: PixelTheme = THEMES[0]
        private set

    /** Pick up the saved theme; screens call this when they start. */
    fun load(context: Context) {
        val prefs = Prefs(context)
        IconCache.SIZE = when (prefs.pixelDetail) { "chunky" -> 32; "ultra" -> 128; else -> 64 }
        theme = themeFor(prefs, themeKey(context, prefs))
    }

    /** Is the phone in its dark mode? */
    fun isNight(context: Context): Boolean = context.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES

    /** The theme to show now: the one picked, or the day or night one if they follow the phone. */
    fun themeKey(context: Context, prefs: Prefs = Prefs(context)): String =
        if (!prefs.themeAuto) prefs.theme else if (isNight(context)) prefs.themeNight else prefs.themeDay

    /** A light background: dark text, dark status bar icons, deeper accents. */
    fun isLight(bg: Int = BG): Boolean = Colors.contrast(bg, 0xFF000000.toInt()) > Colors.contrast(bg, 0xFFFFFFFF.toInt())

    /** [accent] as it can be read on this theme: on a light one, the same colour but deeper. */
    fun fit(accent: Int): Int {
        if (!isLight()) return accent
        var c = accent
        var i = 0
        while (Colors.contrast(c, BG) < 4.0 && i++ < 20) c = blend(c, 0xFF14101F.toInt(), 0.09f)
        return c
    }

    /** Text straight on the wallpaper, where a light theme's dark ink could vanish. */
    val WALL_INK: Int get() = if (isLight()) 0xFFF4F1FF.toInt() else INK

    /** Dark status bar icons when what's under them is a light theme, white ones otherwise. */
    fun barIcons(window: android.view.Window, onTheme: Boolean = true) {
        val dark = onTheme && isLight()
        val v = window.decorView
        @Suppress("DEPRECATION")
        val flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        @Suppress("DEPRECATION")
        val want = if (dark) v.systemUiVisibility or flags else v.systemUiVisibility and flags.inv()
        @Suppress("DEPRECATION")
        if (v.systemUiVisibility != want) v.systemUiVisibility = want
    }

    /** The user's own theme, from their four colours; starts as a copy of the default. */
    fun custom(prefs: Prefs): PixelTheme {
        val d = THEMES[0]
        return PixelTheme("custom", "My theme", prefs.customColor("bg", d.bg), prefs.customColor("panel", d.panel),
            prefs.customColor("ink", d.ink), prefs.customColor("muted", d.muted))
    }

    /** The theme for [key], the custom one included. */
    fun themeFor(prefs: Prefs, key: String): PixelTheme = if (key == "custom") custom(prefs) else THEMES.firstOrNull { it.key == key } ?: THEMES[0]

    val BG: Int get() = theme.bg
    val PANEL: Int get() = theme.panel
    val INK: Int get() = theme.ink
    val MUTED: Int get() = theme.muted
    const val SHADOW = 0xFF05050B.toInt()

    /** Free accent colours. The first is the family violet. */
    val ACCENTS = intArrayOf(
        0xFFA78BFA.toInt(), // violet
        0xFF2DD4BF.toInt(), // teal
        0xFFFF9F1C.toInt(), // orange
        0xFF60A5FA.toInt(), // blue
        0xFFF472B6.toInt(), // pink
        0xFFF4F1FF.toInt(), // white
    )

    private var font: Typeface? = null

    fun font(context: Context): Typeface =
        font ?: context.resources.getFont(R.font.silkscreen).also { font = it }

    fun dp(context: Context, v: Float): Float = v * context.resources.displayMetrics.density

    /**
     * One art pixel for frames, borders and boxes: 2dp when chunky, 1.25dp when fine (the 128
     * look), so panels and lock screen art get finer along with the icons.
     */
    fun block(context: Context): Float = dp(context, if (IconCache.SIZE > 32) 1.25f else 2f)
    fun dpi(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density + 0.5f).toInt()

    /** A pixel-font label. */
    fun label(context: Context, text: CharSequence, sizeSp: Float = 11f, color: Int = INK): TextView =
        TextView(context).apply {
            this.text = text
            typeface = font(context)
            textSize = sizeSp
            setTextColor(color)
            includeFontPadding = false
            letterSpacing = 0.04f
        }

    /** A chunky button: bordered panel, pixel label. */
    fun button(context: Context, text: CharSequence, accent: Int, onClick: (View) -> Unit): TextView =
        label(context, text, 11f).apply {
            gravity = Gravity.CENTER
            val p = dpi(context, 12)
            setPadding(p, p, p, p)
            background = PanelDrawable(context, PANEL, accent)
            isClickable = true
            isFocusable = true
            setOnClickListener(onClick)
        }

    /**
     * Whether to animate: the user's own switch, and the phone's "remove animations"
     * (developer options and accessibility) both get a say.
     */
    // Asked on every frame of a scroll, so it reads the one setting rather than opening them all.
    fun motion(context: Context): Boolean =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("animations", true) && ValueAnimator.areAnimatorsEnabled()

    /** One honest sentence, never a silent no-op. */
    fun say(context: Context, sentence: String) {
        Toast.makeText(context, sentence, Toast.LENGTH_SHORT).show()
    }
}

/**
 * A pixel panel: square corners notched by one block, a 2-block border and a hard drop shadow.
 * Drawn with plain rects, so it's cheap and stays crisp at any size.
 */
class PanelDrawable(context: Context, var fill: Int, var border: Int, private val shadow: Boolean = true) : Drawable() {
    private val px = Pixel.block(context)
    private val paint = Paint()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val l = b.left.toFloat()
        val t = b.top.toFloat()
        val r = b.right - if (shadow) px else 0f
        val bt = b.bottom - if (shadow) px else 0f
        if (shadow) {
            paint.color = Pixel.SHADOW
            notched(canvas, l + px, t + px, r + px, bt + px)
        }
        paint.color = border
        notched(canvas, l, t, r, bt)
        paint.color = fill
        notched(canvas, l + px, t + px, r - px, bt - px)
    }

    /** A rectangle with each corner block cut out. */
    private fun notched(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        c.drawRect(l + px, t, r - px, b, paint)
        c.drawRect(l, t + px, r, b - px, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Mix [b] into [a] by [t] (0 = all a, 1 = all b). */
fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
    (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
    (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
)

fun withAlpha(color: Int, alpha: Int): Int = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

/**
 * Motion curves. The art is pixel; the movement is smooth. Things arriving start fast and
 * settle gently, things leaving ease out of the way, and anything already moving keeps going.
 */
object Ease {
    /** Arriving on screen: quick start, long soft landing. */
    val enter by lazy { PathInterpolator(0.05f, 0.7f, 0.1f, 1f) }

    /** Leaving: gets out of the way without a jolt. */
    val exit by lazy { PathInterpolator(0.3f, 0f, 0.8f, 0.15f) }

    /** Moving from one place to another, or finishing a gesture the finger started. */
    val move by lazy { PathInterpolator(0.2f, 0f, 0f, 1f) }

    /** How long to finish a gesture: shorter when the finger was fast or there's little left to go. */
    fun finishDuration(remainingPx: Float, totalPx: Float, velocityPxPerSec: Float): Long {
        val byDistance = 300f * (remainingPx / totalPx.coerceAtLeast(1f))
        val byVelocity = if (velocityPxPerSec > 1f) remainingPx / velocityPxPerSec * 1000f * 1.6f else Float.MAX_VALUE
        return minOf(byDistance, byVelocity).coerceIn(120f, 320f).toLong()
    }
}

/** bitlauncher's own 64x64 pixel icons (res/drawable-nodpi/px_icon_*.png), loaded once, never smoothed. */
object PixelIcons {
    private val cache = HashMap<String, android.graphics.Bitmap>()

    fun get(context: Context, name: String): android.graphics.Bitmap? = synchronized(cache) {
        cache[name] ?: run {
            val id = context.resources.getIdentifier("px_icon_$name", "drawable", context.packageName)
            if (id == 0) return null
            android.graphics.BitmapFactory.decodeResource(context.resources, id, android.graphics.BitmapFactory.Options().apply { inScaled = false })
                ?.also { cache[name] = it }
        }
    }

    /** An ImageView showing [name], scaled up with hard pixel edges. */
    fun view(context: Context, name: String): android.widget.ImageView = android.widget.ImageView(context).apply {
        get(context, name)?.let { setImageDrawable(android.graphics.drawable.BitmapDrawable(context.resources, it).apply { paint.isFilterBitmap = false }) }
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
    }
}
