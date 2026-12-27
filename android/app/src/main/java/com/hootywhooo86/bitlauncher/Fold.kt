package com.hootywhooo86.bitlauncher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Drawer categories, from the category each app declares about itself (Android 8+). Nothing is
 * looked up online; an app that doesn't say goes in OTHER.
 */
object AppCategories {
    const val ALL = "ALL"
    const val NEW = "NEW"
    val ORDER = listOf(ALL, NEW, "GAMES", "SOCIAL", "MEDIA", "PHOTOS", "NEWS", "TRAVEL", "WORK", "OTHER")

    private val cache = HashMap<String, String>()

    /** The category for a declared [ApplicationInfo.category] (and whether it calls itself a game). */
    fun forCategory(category: Int, isGame: Boolean): String = when {
        isGame || category == ApplicationInfo.CATEGORY_GAME -> "GAMES"
        category == ApplicationInfo.CATEGORY_SOCIAL -> "SOCIAL"
        category == ApplicationInfo.CATEGORY_AUDIO || category == ApplicationInfo.CATEGORY_VIDEO -> "MEDIA"
        category == ApplicationInfo.CATEGORY_IMAGE -> "PHOTOS"
        category == ApplicationInfo.CATEGORY_NEWS -> "NEWS"
        category == ApplicationInfo.CATEGORY_MAPS -> "TRAVEL"
        category == ApplicationInfo.CATEGORY_PRODUCTIVITY -> "WORK"
        else -> "OTHER"
    }

    fun of(context: Context, pkg: String): String = cache.getOrPut(pkg) {
        try {
            val info = context.packageManager.getApplicationInfo(pkg, 0)
            @Suppress("DEPRECATION")
            forCategory(info.category, info.flags and ApplicationInfo.FLAG_IS_GAME != 0)
        } catch (e: PackageManager.NameNotFoundException) {
            "OTHER"
        }
    }

    /** A name for a new folder holding these: "Games" if that's what they both are, otherwise "Folder". */
    fun folderName(categories: List<String>): String {
        val c = categories.distinct().singleOrNull()?.takeIf { it != "OTHER" && it in ORDER } ?: return "Folder"
        return c.lowercase().replaceFirstChar { it.uppercase() }
    }

    /** Apps reinstalled or updated can change category. */
    fun forget() = cache.clear()
}

/**
 * Watches the hinge of a foldable (the angle between its two halves) while home is on screen.
 * Phones without a hinge sensor simply never report anything.
 */
class HingeWatcher(context: Context, private val onAngle: (Float) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val hinge: Sensor? = if (android.os.Build.VERSION.SDK_INT >= 30) sensors?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE) else null

    val available: Boolean get() = hinge != null

    fun start() {
        hinge?.let { sensors?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    fun stop() {
        sensors?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        event.values.firstOrNull()?.let(onAngle)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    companion object {
        /** Half open, like a laptop or a book standing up: not shut, not flat. */
        fun halfOpen(angle: Float) = angle in 30f..150f
    }
}

/**
 * Home when the Fold stands half-open like a little laptop: a desk clock with the date and
 * weather on the top half, and your apps on the bottom half, within reach of a thumb.
 */
class TabletopView(context: Context) : FrameLayout(context) {
    val clock = PixelClockView(context, blink = true)
    private val date = Pixel.label(context, "", 12f, Pixel.INK).apply { gravity = Gravity.CENTER }
    private val weather = Pixel.label(context, "", 11f, Pixel.MUTED).apply { gravity = Gravity.CENTER }
    private val top = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
    }
    val apps = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
    }
    private val fold = View(context)

    init {
        setBackgroundColor(withAlpha(Pixel.BG, 255))
        isClickable = true
        top.addView(clock, LinearLayout.LayoutParams(0, -2))
        top.addView(date, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(context, 14) })
        top.addView(weather, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(context, 6) })
        addView(top)
        // A dotted line where the screen folds.
        fold.background = object : android.graphics.drawable.Drawable() {
            private val p = android.graphics.Paint().apply { color = withAlpha(Pixel.MUTED, 90) }
            override fun draw(c: android.graphics.Canvas) {
                val d = Pixel.dp(context, 4f)
                var x = 0f
                while (x < bounds.width()) { c.drawRect(x, 0f, x + d, bounds.height().toFloat(), p); x += d * 2 }
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
        addView(fold)
        addView(apps)
    }

    fun setAccent(accent: Int) {
        clock.accent = accent
    }

    fun setText(dateText: String, weatherText: String?) {
        date.text = dateText
        weather.text = weatherText.orEmpty()
        weather.visibility = if (weatherText.isNullOrEmpty()) GONE else VISIBLE
    }

    /** Lay out the halves either side of the fold, in the middle of the screen. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val half = h / 2
        (clock.layoutParams as LinearLayout.LayoutParams).width = (minOf(w, half * 2) * 0.6f).toInt()
        top.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(half - paddingTop, MeasureSpec.EXACTLY))
        fold.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(Pixel.dpi(context, 2), MeasureSpec.EXACTLY))
        apps.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h - half - paddingBottom, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val h = b - t
        val half = h / 2
        top.layout(0, paddingTop, r - l, half)
        fold.layout(0, half - fold.measuredHeight / 2, r - l, half + fold.measuredHeight / 2)
        apps.layout(0, half, r - l, h - paddingBottom)
    }
}
