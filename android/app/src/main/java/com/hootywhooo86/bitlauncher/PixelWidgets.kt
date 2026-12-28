package com.hootywhooo86.bitlauncher

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The clock, weather, battery and pet widgets, for any home screen. Each is one crisp bitmap in
 * your theme and accent. They're redrawn by a quiet alarm that never wakes the phone: every
 * minute with a clock placed, every quarter of an hour without, and not at all with none placed.
 */
object PixelWidgets {
    const val TICK = "com.hootywhooo86.bitlauncher.WIDGET_TICK"
    const val PAT = "com.hootywhooo86.bitlauncher.WIDGET_PAT"
    const val WEATHER = "com.hootywhooo86.bitlauncher.WIDGET_WEATHER"
    private const val SLOW = 15 * 60_000L

    /** (kind, provider). */
    val KINDS = listOf(
        "clock" to ClockWidget::class.java,
        "weather" to WeatherWidget::class.java,
        "battery" to BatteryWidget::class.java,
        "pet" to PetWidget::class.java,
    )

    /** The pet shows a heart until then. */
    private var heartUntil = 0L
    private var slowAt = 0L
    private var drawnBattery: Pair<Int, Boolean>? = null

    private fun ids(c: Context, kind: String): IntArray = try {
        AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, KINDS.first { it.first == kind }.second))
    } catch (e: Exception) {
        IntArray(0) // no widget service on this phone, or it's still starting
    }

    // ---------------------------------------------------------------- when to redraw

    /** While bitlauncher is running, plugging in shows on the battery at once. */
    fun watch(app: Context) {
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (ids(app, "battery").isNotEmpty()) update(app, "battery")
            }
        }, IntentFilter().apply { addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED) })
    }

    fun refreshAll(c: Context) {
        for ((kind, _) in KINDS) if (ids(c, kind).isNotEmpty()) update(c, kind)
    }

    /** The alarm went off: redraw what may have changed, then set the next one. */
    fun tick(c: Context, done: () -> Unit) {
        val now = System.currentTimeMillis()
        if (ids(c, "clock").isNotEmpty()) update(c, "clock")
        if (ids(c, "battery").isNotEmpty() && battery(c) != drawnBattery) update(c, "battery")
        schedule(c)
        if (now - slowAt in 0 until SLOW) return done()
        slowAt = now
        if (ids(c, "pet").isNotEmpty()) update(c, "pet")
        freshWeather(c, done)
    }

    fun freshWeather(c: Context, done: () -> Unit) {
        if (ids(c, "weather").isEmpty()) return done()
        WeatherClient(c.applicationContext).refreshIfStale(background = true) {
            update(c, "weather")
            done()
        }
    }

    private fun tickIntent(c: Context) = PendingIntent.getBroadcast(c, 20, Intent(c, WidgetTick::class.java).setAction(TICK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun schedule(c: Context) {
        val alarms = c.getSystemService(AlarmManager::class.java) ?: return
        val clock = ids(c, "clock").isNotEmpty()
        if (!clock && KINDS.none { ids(c, it.first).isNotEmpty() }) {
            alarms.cancel(tickIntent(c))
            return
        }
        val now = System.currentTimeMillis()
        val next = if (clock) (now / 60_000 + 1) * 60_000 + 50 else now + SLOW
        // RTC, not RTC_WAKEUP: with the screen off it waits, and catches up as the screen comes on.
        try {
            if (clock && (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())) alarms.setExact(AlarmManager.RTC, next, tickIntent(c))
            else alarms.set(AlarmManager.RTC, next, tickIntent(c))
        } catch (e: SecurityException) {
            alarms.set(AlarmManager.RTC, next, tickIntent(c))
        }
    }

    fun pat(c: Context, done: () -> Unit) {
        heartUntil = System.currentTimeMillis() + 1600
        update(c, "pet")
        Handler(Looper.getMainLooper()).postDelayed({ update(c, "pet"); done() }, 1700)
    }

    // ---------------------------------------------------------------- putting them on screen

    fun update(c: Context, kind: String, only: IntArray? = null) {
        val m = AppWidgetManager.getInstance(c) ?: return
        Pixel.load(c)
        for (id in only ?: ids(c, kind)) {
            val o = m.getAppWidgetOptions(id)
            @Suppress("DEPRECATION")
            val sizes = if (Build.VERSION.SDK_INT >= 31) o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().distinct().take(3) else emptyList()
            // The system keeps the picture that fits, so folding and turning need no redraw.
            val views = if (Build.VERSION.SDK_INT >= 31 && sizes.isNotEmpty()) RemoteViews(sizes.associateWith { views(c, kind, it.width, it.height) })
            else {
                val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).takeIf { it > 0 } ?: 180
                val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).takeIf { it > 0 } ?: 90
                views(c, kind, w.toFloat(), h.toFloat())
            }
            m.updateAppWidget(id, views)
        }
        if (kind == "battery") drawnBattery = battery(c)
    }

    private fun views(c: Context, kind: String, wDp: Float, hDp: Float): RemoteViews {
        val d = c.resources.displayMetrics.density
        // Bigger pictures than this are refused by some home screens.
        val shrink = minOf(1f, 1100f / (wDp * d), 1100f / (hDp * d))
        val bmp = render(c, kind, (wDp * d * shrink).toInt(), (hDp * d * shrink).toInt())
        return RemoteViews(c.packageName, R.layout.widget_image).apply {
            setImageViewBitmap(R.id.widget_image, bmp)
            setContentDescription(R.id.widget_image, spoken(c, kind))
            setOnClickPendingIntent(R.id.widget_image, tap(c, kind))
        }
    }

    private fun tap(c: Context, kind: String): PendingIntent {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        fun screen(code: Int, i: Intent) = PendingIntent.getActivity(c, code, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
        fun quiet(code: Int, action: String) = PendingIntent.getBroadcast(c, code, Intent(c, WidgetTick::class.java).setAction(action), flags)
        return when (kind) {
            "clock" -> screen(21, Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
            "battery" -> screen(22, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            "pet" -> quiet(23, PAT)
            else -> if (reading(c) != null) quiet(24, WEATHER) else screen(25, Intent(c, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_PAGE, "SCENE, PET & WEATHER").putExtra(SettingsActivity.EXTRA_SECTION, "WEATHER"))
        }
    }

    private fun spoken(c: Context, kind: String): String = when (kind) {
        "clock" -> android.text.format.DateFormat.getTimeFormat(c).format(Date())
        "battery" -> battery(c).let { "Battery ${it.first} percent" + if (it.second) ", charging" else "" }
        "pet" -> "Your ${Pets.kind(Prefs(c).petKind).name}. Tap to pat"
        else -> reading(c)?.let { "${WeatherCodes.temp(it.tempC, Prefs(c).fahrenheit)}, ${WeatherCodes.describe(it.code)}" } ?: "Weather is off. Tap to turn it on"
    }

    // ---------------------------------------------------------------- drawing

    /** Level 0 to 100, and whether it's plugged in. */
    fun battery(c: Context): Pair<Int, Boolean> {
        val i = c.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0 to false
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale to (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
    }

    private fun reading(c: Context): WeatherNow? = WeatherClient(c).takeIf { it.enabled() }?.cached()

    fun render(c: Context, kind: String, wPx: Int, hPx: Int): Bitmap {
        val w = wPx.coerceAtLeast(48)
        val h = hPx.coerceAtLeast(48)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        PanelDrawable(c, withAlpha(Pixel.PANEL, 240), Prefs(c).accent).apply { setBounds(0, 0, w, h) }.draw(canvas)
        val art = Art(c, canvas, w, h)
        when (kind) {
            "clock" -> clock(c, art)
            "weather" -> weather(c, art)
            "battery" -> battery(c, art)
            else -> pet(c, art)
        }
        return bmp
    }

    /** Somewhere to draw inside a widget's frame: text that fits, and the launcher's own pixel views. */
    private class Art(val c: Context, val canvas: Canvas, w: Int, h: Int) {
        val pad = minOf(Pixel.dp(c, 10f), h * 0.12f)
        val left = pad
        val top = pad
        val width = w - pad * 2
        val height = h - pad * 2
        val accent = Prefs(c).accent
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Pixel.font(c); letterSpacing = 0.04f }

        /** One line centred at [x], its capitals [size] tall at most, shrunk to [room]. */
        fun text(s: String, x: Float, y: Float, size: Float, color: Int, room: Float = width, align: Paint.Align = Paint.Align.CENTER) {
            paint.textSize = size
            val wide = paint.measureText(s)
            if (wide > room) paint.textSize = size * room / wide
            paint.color = color
            paint.textAlign = align
            canvas.drawText(s, x, y + paint.textSize * 0.36f, paint) // y is the middle of the letters
        }

        fun view(v: View, x: Float, y: Float, w: Float, h: Float) {
            v.measure(View.MeasureSpec.makeMeasureSpec(w.toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h.toInt(), View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w.toInt(), h.toInt())
            canvas.save()
            canvas.translate(x.toInt().toFloat(), y.toInt().toFloat())
            v.draw(canvas)
            canvas.restore()
        }
    }

    private fun clock(c: Context, a: Art) {
        val prefs = Prefs(c)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        // "8:35" needs less room than "12:35", so it can be drawn bigger.
        val short = !android.text.format.DateFormat.is24HourFormat(c) && hour % 12 in 1..9
        val cols = PixelGlyphs.CLOCK_W + 1 - if (short) PixelGlyphs.W + 1 else 0
        val dateFits = a.height > Pixel.dp(c, 44f)
        val date = if (dateFits) minOf(a.height * 0.15f, Pixel.dp(c, 16f)) else 0f
        // Whole blocks only, whichever of width and height runs out first.
        val block = minOf(a.width / cols, (a.height - date * 1.9f) / (PixelGlyphs.H + 1)).toInt().coerceAtLeast(1)
        val w = block * (PixelGlyphs.CLOCK_W + 1f)
        val h = block * (PixelGlyphs.H + 1f)
        val face = PixelClockView(c, blink = false).apply { accent = a.accent; font = prefs.clockFont; update(animate = false) }
        val y = a.top + (a.height - h - date * 1.9f) / 2
        a.view(face, a.left + (a.width - w) / 2, y, w, h)
        if (dateFits) a.text(SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date()).uppercase(), a.left + a.width / 2, y + h + date * 1.2f, date, Pixel.MUTED)
    }

    private fun weather(c: Context, a: Art) {
        val prefs = Prefs(c)
        val mid = a.left + a.width / 2
        val w = reading(c)
        if (w == null) {
            val on = prefs.weather
            a.text(if (on) "NO READING YET" else "WEATHER IS OFF", mid, a.top + a.height * 0.36f, minOf(a.height * 0.2f, Pixel.dp(c, 15f)), Pixel.INK)
            a.text(if (on) "OPEN BITLAUNCHER ONCE" else "TAP TO TURN IT ON", mid, a.top + a.height * 0.68f, minOf(a.height * 0.16f, Pixel.dp(c, 11f)), Pixel.MUTED)
            return
        }
        val now = System.currentTimeMillis()
        val dark = now.let { it < w.sunrise || it > w.sunset } && now - w.fetchedAt < 12 * 3600_000L
        val temp = WeatherCodes.temp(w.tempC, prefs.fahrenheit)
        val words = WeatherCodes.describe(w.code).uppercase()
        // An old reading says when it's from instead of passing for now.
        val old = now - w.fetchedAt > 2 * 3600_000L
        val line = if (old) "FROM " + SimpleDateFormat("EEE ", Locale.getDefault()).format(Date(w.fetchedAt)).uppercase() + android.text.format.DateFormat.getTimeFormat(c).format(Date(w.fetchedAt)).uppercase()
            else "H ${WeatherCodes.temp(w.highC, prefs.fahrenheit)}  L ${WeatherCodes.temp(w.lowC, prefs.fahrenheit)}"
        // Whole pixels, edge to edge: a size up, with a little of each side out of view, if it's close.
        val fit = a.width / 128
        val u = (fit + 0.65f).toInt().coerceAtLeast(1)
        val sceneH = u * 36f
        if (a.height - sceneH > Pixel.dp(c, 30f)) {
            // Room for the little landscape, with the numbers under it.
            a.view(WeatherArtView(c).apply { sky = w.sky; windKmh = w.windKmh; night = dark; overcast = w.code == 3; accent = a.accent; advance(20) }.also { a.canvas.save(); a.canvas.clipRect(a.left, a.top, a.left + a.width, a.top + sceneH) },
                a.left + (a.width - u * 128) / 2, a.top, u * 128f, sceneH)
            a.canvas.restore()
            val y = a.top + sceneH
            val left = a.height - sceneH
            a.text(temp, a.left + a.width * 0.02f, y + left * 0.52f, minOf(left * 0.62f, Pixel.dp(c, 40f)), Pixel.INK, a.width * 0.36f, Paint.Align.LEFT)
            a.text(words, a.left + a.width * 0.98f, y + left * 0.36f, minOf(left * 0.24f, Pixel.dp(c, 13f)), Pixel.INK, a.width * 0.56f, Paint.Align.RIGHT)
            a.text(line, a.left + a.width * 0.98f, y + left * 0.7f, minOf(left * 0.2f, Pixel.dp(c, 11f)), Pixel.MUTED, a.width * 0.56f, Paint.Align.RIGHT)
            return
        }
        val icon = minOf(a.height, a.width * 0.34f)
        a.view(MiniWeatherView(c, w.code, dark), a.left, a.top + (a.height - icon * 0.8f) / 2, icon, icon * 0.8f)
        val x = a.left + icon + a.pad
        val room = a.width - icon - a.pad
        a.text(temp, x, a.top + a.height * 0.32f, a.height * 0.5f, Pixel.INK, room, Paint.Align.LEFT)
        a.text(if (old) line else words, x, a.top + a.height * 0.8f, minOf(a.height * 0.22f, Pixel.dp(c, 12f)), Pixel.MUTED, room, Paint.Align.LEFT)
    }

    private fun battery(c: Context, a: Art) {
        val (level, plugged) = battery(c)
        val state = if (!plugged) "" else if (level >= 100) "FULL" else "CHARGING"
        val gauge = ChargeView(c).apply { style = Prefs(c).chargeStyle.takeIf { it != "train" } ?: "battery"; accent = a.accent; this.level = level; charging = plugged }
        /** The gauge you chose for charging, drawn on its own 80 by 26 grid and stretched to fit. */
        fun art(x: Float, y: Float, w: Float) {
            a.canvas.save()
            a.canvas.translate(x, y)
            a.canvas.scale(w / 160, w / 160)
            a.view(gauge, 0f, 0f, 160f, 52f)
            a.canvas.restore()
        }
        if (a.width > a.height * 2.4f) {
            // Wide and short: the gauge, then the number beside it.
            val w = minOf(a.width * 0.6f, a.height * 160 / 52)
            art(a.left, a.top + (a.height - w * 52 / 160) / 2, w)
            val x = a.left + w + (a.width - w) / 2
            val y = a.top + a.height * if (plugged) 0.36f else 0.5f
            a.text("$level%", x, y, minOf(a.height * 0.5f, Pixel.dp(c, 30f)), Pixel.INK, a.width - w - a.pad)
            if (plugged) a.text(state, x, a.top + a.height * 0.8f, minOf(a.height * 0.2f, Pixel.dp(c, 10f)), Pixel.MUTED, a.width - w - a.pad)
            return
        }
        val textH = minOf(a.height * 0.3f, Pixel.dp(c, 34f))
        val w = minOf(a.width, (a.height - textH * 1.3f) * 160 / 52)
        val h = w * 52 / 160
        val y = a.top + (a.height - h - textH * 1.3f) / 2
        art(a.left + (a.width - w) / 2, y, w)
        a.text(if (state.isEmpty()) "$level%" else "$level%  $state", a.left + a.width / 2, y + h + textH * 0.8f, textH * 0.8f, Pixel.INK)
    }

    private val HEART = arrayOf(".xx.xx.", "xxxxxxx", "xxxxxxx", ".xxxxx.", "..xxx..", "...x...")

    private fun pet(c: Context, a: Art) {
        val prefs = Prefs(c)
        val kind = Pets.kind(prefs.petKind)
        val coat = Pets.coat(kind, prefs.petCoat)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val happy = System.currentTimeMillis() < heartUntil
        val asleep = !happy && (hour >= 22 || hour < 7)
        val pose = when {
            asleep -> kind.sleep
            happy -> kind.act
            // Something different each quarter of an hour.
            else -> listOf(kind.sit, kind.act, kind.moveA, kind.sit)[(System.currentTimeMillis() / SLOW % 4).toInt()]
        }
        val rows = maxOf(kind.sit.size, pose.size)
        val u = minOf(a.width / (kind.cols + 6f), a.height / (rows + 5f)).toInt().coerceAtLeast(1).toFloat()
        val ground = a.top + a.height - u * 2
        val p = Paint().apply { color = blend(Pixel.PANEL, a.accent, 0.35f) }
        canvasGround(a, p, ground, u)
        val petW = pose.maxOf { it.length } * u
        val x = (a.left + (a.width - petW) / 2).toInt().toFloat()
        Pets.draw(a.canvas, Paint(), pose, coat, x, ground, u)
        if (happy) {
            p.color = 0xFFE5484D.toInt()
            val hx = x + petW
            val hy = (ground - rows * u).coerceAtLeast(a.top)
            for (r in HEART.indices) for (col in HEART[r].indices) if (HEART[r][col] == 'x') a.canvas.drawRect(hx + col * u, hy + r * u, hx + (col + 1) * u, hy + (r + 1) * u, p)
        } else if (asleep) a.text("Z z", x + petW + u * 2, ground - rows * u * 0.8f, u * 6, Pixel.MUTED, align = Paint.Align.LEFT)
    }

    /** A strip of ground with a few tufts. */
    private fun canvasGround(a: Art, p: Paint, y: Float, u: Float) {
        a.canvas.drawRect(a.left, y, a.left + a.width, y + u, p)
        var x = a.left + u * 3
        var i = 0
        while (x < a.left + a.width - u) {
            a.canvas.drawRect(x, y - u * (1 + i % 2), x + u, y, p)
            x += u * (7 + i * 5 % 9)
            i++
        }
    }
}

/** The widgets' alarm, taps that redraw, and the clock being changed by hand or by travel. */
class WidgetTick : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val wait = goAsync()
        val done = { try { wait?.finish() } catch (e: Exception) { } }
        val app = context.applicationContext
        when (intent.action) {
            PixelWidgets.PAT -> PixelWidgets.pat(app) { done() }
            PixelWidgets.WEATHER -> PixelWidgets.freshWeather(app) { done() }
            else -> PixelWidgets.tick(app) { done() }
        }
    }
}

abstract class PixelWidget(private val kind: String) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        PixelWidgets.update(context, kind, ids)
        PixelWidgets.schedule(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) =
        PixelWidgets.update(context, kind, intArrayOf(id))

    override fun onDisabled(context: Context) = PixelWidgets.schedule(context)
}

class ClockWidget : PixelWidget("clock")
class WeatherWidget : PixelWidget("weather")
class BatteryWidget : PixelWidget("battery")
class PetWidget : PixelWidget("pet")
