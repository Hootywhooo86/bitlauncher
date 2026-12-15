package com.hootywhooo86.bitlauncher

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import android.view.MotionEvent
import android.view.View

/**
 * The looks the pixel status bar comes in. The bar replaces Android's own on bitlauncher's home
 * screen only: other apps keep the system bar, which a launcher can't restyle.
 */
object StatusBarLooks {
    const val OFF = "off"

    enum class Battery { BAR, HEARTS, HP }
    enum class Frame { NONE, PANEL, CARTRIDGE, LCD, BOX, NEON, FILL }

    data class Look(val key: String, val name: String, val about: String, val frame: Frame, val battery: Battery, val tintIcons: Boolean = false)

    val ALL = listOf(
        Look("plain", "Plain", "Just the pixels, with a drop shadow so they read on any scene.", Frame.NONE, Battery.BAR),
        Look("panel", "Panel", "A strip in your theme's panel colour.", Frame.PANEL, Battery.BAR),
        Look("cartridge", "Cartridge", "Panel with cut corners and a ridged edge.", Frame.CARTRIDGE, Battery.BAR),
        Look("lcd", "Pocket LCD", "Two-tone green, like an old handheld's screen.", Frame.LCD, Battery.BAR, tintIcons = true),
        Look("hearts", "Hearts", "Battery as three hearts that empty in halves.", Frame.NONE, Battery.HEARTS),
        Look("rpg", "RPG Box", "A dialogue box, with battery as an HP bar.", Frame.BOX, Battery.HP),
        Look("neon", "Neon", "Black, with everything glowing in your accent.", Frame.NEON, Battery.BAR, tintIcons = true),
        Look("accent", "Accent", "A solid bar in your accent colour.", Frame.FILL, Battery.BAR, tintIcons = true),
    )

    fun look(key: String): Look? = ALL.firstOrNull { it.key == key }

    /** Wifi bars from a signal strength in dBm, 0 to 4. */
    fun wifiLevel(rssi: Int): Int = when {
        rssi >= -55 -> 4
        rssi >= -66 -> 3
        rssi >= -77 -> 2
        rssi >= -88 -> 1
        else -> 0
    }

    /** The short label Android shows for a mobile data network, or "" when there's nothing to say. */
    fun networkLabel(type: Int, override: Int = 0): String {
        if (Build.VERSION.SDK_INT >= 30) when (override) {
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> return "5G"
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO -> return "LTE+"
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA -> return "LTE+"
        }
        return when (type) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G"
            TelephonyManager.NETWORK_TYPE_LTE, TelephonyManager.NETWORK_TYPE_IWLAN -> "LTE"
            TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSDPA,
            TelephonyManager.NETWORK_TYPE_HSUPA, TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_EVDO_0,
            TelephonyManager.NETWORK_TYPE_EVDO_A, TelephonyManager.NETWORK_TYPE_EVDO_B, TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "3G"
            TelephonyManager.NETWORK_TYPE_EDGE -> "E"
            TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_CDMA, TelephonyManager.NETWORK_TYPE_1xRTT,
            TelephonyManager.NETWORK_TYPE_GSM -> "G"
            else -> ""
        }
    }

    /** How many half hearts of six are full for a battery percentage. Never zero while there's charge. */
    fun halfHearts(pct: Int): Int = if (pct <= 0) 0 else ((pct * 6 + 50) / 100).coerceIn(1, 6)

    // Sprites, top row first. Digits light up by level: a digit d is bright when level >= d.
    val WIFI = arrayOf(
        ".3333333.",
        "3.......3",
        "..22222..",
        ".2.....2.",
        "...111...",
        "..1...1..",
        "....0....",
        "....0....",
    )
    val CELL = arrayOf(
        "......44",
        "......44",
        "....3344",
        "....3344",
        "..223344",
        "..223344",
        "11223344",
        "11223344",
    )
    val BLUETOOTH = arrayOf(
        "..#...",
        "..##..",
        "#.#.#.",
        ".###..",
        "..#...",
        ".###..",
        "#.#.#.",
        "..##..",
        "..#...",
    )
    val DND = arrayOf(
        "..###..",
        ".#####.",
        "#######",
        "#.....#",
        "#######",
        ".#####.",
        "..###..",
    )
    val PLANE = arrayOf(
        "....#....",
        "...###...",
        "..#####..",
        "#########",
        "....#....",
        "....#....",
        "...###...",
    )
    val BOLT = arrayOf(
        "...##",
        "..##.",
        ".##..",
        "#####",
        "..##.",
        ".##..",
        "##...",
    )
    val HEART = arrayOf(
        ".LL.RR.",
        "LLLLRRR",
        "LLLLRRR",
        ".LLLRR.",
        "..LLR..",
        "...L...",
    )
}

/**
 * bitlauncher's own status bar: the time, which apps have notifications, then do not disturb,
 * Bluetooth, mobile signal and network type, wifi and battery, all drawn as pixel sprites.
 * Listens only while it's on screen. Tap it to open the phone's notification shade.
 */
@SuppressLint("ViewConstructor")
class StatusBarView(context: Context, private val icons: IconCache, private val onTap: () -> Unit) : View(context) {
    var look: StatusBarLooks.Look = StatusBarLooks.ALL[0]
        set(v) { field = v; invalidate() }
    var accent = Pixel.ACCENTS[0]
        set(v) { field = v; invalidate() }
    var showPercent = true
        set(v) { field = v; invalidate() }

    // What's shown. Each is what Android last told us; nothing is guessed.
    private var battery = -1
    private var charging = false
    private var wifi = false
    private var wifiLevel = 4
    private var simReady = false
    private var cellLevel = -1
    private var netType = ""
    private var displayOverride = 0
    private var airplane = false
    private var bluetooth = false
    private var dnd = false
    private var notes: List<Pair<String, Long>> = emptyList()
    private val noteIcons = HashMap<String, Bitmap?>()

    private val paint = Paint().apply { isAntiAlias = false; isFilterBitmap = false }
    private val text = Paint().apply { isAntiAlias = true; typeface = Pixel.font(context) }
    private val rect = RectF()
    private val src = Rect()
    private var listening = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = read(i)
    }
    private val onNotes: () -> Unit = { post { readNotes(); invalidate() } }
    private var network: ConnectivityManager.NetworkCallback? = null
    private var telephony: Any? = null
    private var displayInfo: Any? = null

    init {
        isClickable = true
        contentDescription = "Status bar. Tap for notifications."
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) onTap()
        return true
    }

    override fun onWindowVisibilityChanged(v: Int) {
        super.onWindowVisibilityChanged(v)
        if (v == VISIBLE && visibility == VISIBLE) start() else stop()
    }

    override fun onVisibilityChanged(changed: View, v: Int) {
        super.onVisibilityChanged(changed, v)
        if (changed === this && windowVisibility == VISIBLE) if (v == VISIBLE) start() else stop()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun start() {
        if (listening) return
        listening = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        }
        // Battery is sticky: registering hands back the current reading at once.
        context.registerReceiver(receiver, filter)?.let(::read)
        readQuiet()
        readNotes()
        NotificationHub.listen(onNotes)
        watchNetwork()
        watchSignal()
        invalidate()
    }

    private fun stop() {
        if (!listening) return
        listening = false
        try { context.unregisterReceiver(receiver) } catch (e: Exception) {}
        NotificationHub.unlisten(onNotes)
        network?.let { try { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } catch (e: Exception) {} }
        network = null
        unwatchSignal()
    }

    private fun read(i: Intent) {
        if (i.action == Intent.ACTION_BATTERY_CHANGED) {
            val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            battery = if (level < 0) -1 else level * 100 / scale
            charging = i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
        } else readQuiet()
        invalidate()
    }

    /** Airplane mode, Bluetooth and do not disturb: cheap to read, so read them all together. */
    private fun readQuiet() {
        airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        bluetooth = try {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
        } catch (e: SecurityException) {
            false
        }
        dnd = try {
            context.getSystemService(NotificationManager::class.java).currentInterruptionFilter >= NotificationManager.INTERRUPTION_FILTER_PRIORITY
        } catch (e: Exception) {
            false
        }
        val tm = context.getSystemService(TelephonyManager::class.java)
        simReady = tm?.simState == TelephonyManager.SIM_STATE_READY
        if (simReady && Build.VERSION.SDK_INT >= 28 && cellLevel < 0) cellLevel = try { tm.signalStrength?.level ?: -1 } catch (e: Exception) { -1 }
        readNetType()
    }

    private fun readNetType() {
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return
        val type = if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            try { tm.dataNetworkType } catch (e: SecurityException) { 0 }
        } else 0
        val label = StatusBarLooks.networkLabel(type, displayOverride)
        if (label.isNotEmpty() || type != 0) netType = label
    }

    private fun readNotes() {
        notes = if (!NotificationHub.connected) emptyList() else NotificationHub.snapshot()
            .filter { !it.groupSummary }
            .sortedByDescending { it.posted }
            .map { it.pkg to it.user }
            .distinct()
        noteIcons.keys.retainAll(notes.map { "${it.first}/${it.second}" }.toSet())
    }

    private fun watchNetwork() {
        if (context.checkSelfPermission(android.Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
                val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                val rssi = if (Build.VERSION.SDK_INT >= 29) caps.signalStrength else Int.MIN_VALUE
                post {
                    wifi = isWifi
                    if (isWifi && rssi != Int.MIN_VALUE) wifiLevel = StatusBarLooks.wifiLevel(rssi)
                    invalidate()
                }
            }

            override fun onLost(n: Network) {
                post { wifi = false; invalidate() }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            network = cb
        } catch (e: Exception) {
        }
    }

    private fun watchSignal() {
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 31) {
            val signal = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
                override fun onSignalStrengthsChanged(s: SignalStrength) {
                    cellLevel = s.level
                    invalidate()
                }
            }
            try {
                tm.registerTelephonyCallback(context.mainExecutor, signal)
                telephony = signal
            } catch (e: Exception) {
            }
            // 5G shows as LTE plus an "override" on most networks; this is how Android tells it apart.
            val display = object : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
                override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
                    displayOverride = info.overrideNetworkType
                    netType = StatusBarLooks.networkLabel(info.networkType, info.overrideNetworkType)
                    invalidate()
                }
            }
            try {
                tm.registerTelephonyCallback(context.mainExecutor, display)
                displayInfo = display
            } catch (e: Exception) {
                // Some versions want phone access for this; without it the label is left out.
            }
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onSignalStrengthsChanged(s: SignalStrength) {
                    if (Build.VERSION.SDK_INT >= 28) cellLevel = s.level
                    readNetType()
                    invalidate()
                }
            }
            try {
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
                telephony = listener
            } catch (e: Exception) {
            }
        }
    }

    private fun unwatchSignal() {
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                (telephony as? TelephonyCallback)?.let(tm::unregisterTelephonyCallback)
                (displayInfo as? TelephonyCallback)?.let(tm::unregisterTelephonyCallback)
            } else {
                @Suppress("DEPRECATION")
                (telephony as? PhoneStateListener)?.let { tm.listen(it, PhoneStateListener.LISTEN_NONE) }
            }
        } catch (e: Exception) {
        }
        telephony = null
        displayInfo = null
    }

    /** For tests and screenshots: set what's shown directly. */
    internal fun show(battery: Int, charging: Boolean, wifi: Int?, cell: Int?, net: String, bluetooth: Boolean, dnd: Boolean, airplane: Boolean = false) {
        this.battery = battery
        this.charging = charging
        this.wifi = wifi != null
        wifiLevel = wifi ?: 0
        simReady = cell != null
        cellLevel = cell ?: -1
        netType = net
        this.bluetooth = bluetooth
        this.dnd = dnd
        this.airplane = airplane
        invalidate()
    }

    // ------------------------------------------------------------------ drawing

    private var u = 1
    private var fg = 0
    private var dim = 0
    private var shadow = 0
    private var glow = 0
    private var cutouts: List<Rect> = emptyList()

    override fun onDraw(canvas: Canvas) {
        val h = height
        if (h <= 0) return
        u = maxOf(1, (h * 0.5f / 9).toInt())
        val l = look
        colours(l)
        cutouts = if (Build.VERSION.SDK_INT >= 28) rootWindowInsets?.displayCutout?.boundingRects?.filter { it.top < h } ?: emptyList() else emptyList()
        drawFrame(canvas, l)

        val cy = h / 2
        val pad = maxOf(u * 3, Pixel.dpi(context, 14))
        // Right side first, right to left, so the left side knows where to stop.
        var x = width - pad
        x = place(x, batteryWidth(l)) { left -> drawBattery(canvas, l, left, cy) }
        if (charging) x = place(x - u * 2, 5 * u) { left -> sprite(canvas, StatusBarLooks.BOLT, left, cy, 99) }
        if (showPercent && battery >= 0) {
            val label = "$battery%"
            x = place(x - u * 2, textWidth(label)) { left -> label(canvas, label, left, cy) }
        }
        if (wifi) x = place(x - u * 3, 9 * u) { left -> sprite(canvas, StatusBarLooks.WIFI, left, cy, wifiLevel) }
        if (airplane) x = place(x - u * 3, 9 * u) { left -> sprite(canvas, StatusBarLooks.PLANE, left, cy, 99) }
        else if (simReady && cellLevel >= 0) {
            x = place(x - u * 3, 8 * u) { left -> sprite(canvas, StatusBarLooks.CELL, left, cy, cellLevel) }
            if (netType.isNotEmpty()) x = place(x - u * 2, textWidth(netType)) { left -> label(canvas, netType, left, cy) }
        }
        if (bluetooth) x = place(x - u * 3, 6 * u) { left -> sprite(canvas, StatusBarLooks.BLUETOOTH, left, cy, 99) }
        if (dnd) x = place(x - u * 3, 7 * u) { left -> sprite(canvas, StatusBarLooks.DND, left, cy, 99) }
        val stop = x - u * 4

        // Left side: the time, then an icon for each app with notifications.
        var lx = pad
        val time = clock()
        lx = placeLeft(lx, textWidth(time)) { left -> label(canvas, time, left, cy) } + u * 4
        val size = 9 * u
        var shown = 0
        for ((pkg, user) in notes) {
            val more = notes.size - shown - 1
            val room = if (more > 0) size + u * 2 + 3 * u else size
            if (lx + room > stop) {
                if (shown < notes.size) placeLeft(lx, 3 * u) { left -> moreDot(canvas, left, cy) }
                break
            }
            lx = placeLeft(lx, size) { left -> noteIcon(canvas, pkg, user, left, cy - size / 2, size) } + u * 2
            shown++
        }
    }

    /** Puts something [w] wide with its right edge at [right], stepping left past any camera cutout. */
    private inline fun place(right: Int, w: Int, draw: (Int) -> Unit): Int {
        var r = right
        for (c in cutouts) if (r - w < c.right && r > c.left) r = c.left - u * 2
        draw(r - w)
        return r - w
    }

    private inline fun placeLeft(left: Int, w: Int, draw: (Int) -> Unit): Int {
        var l = left
        for (c in cutouts) if (l < c.right && l + w > c.left) l = c.right + u * 2
        draw(l)
        return l + w
    }

    private fun colours(l: StatusBarLooks.Look) {
        when (l.frame) {
            StatusBarLooks.Frame.LCD -> { fg = 0xFF26331C.toInt(); dim = 0xFF8C9C6E.toInt() }
            StatusBarLooks.Frame.NEON -> { fg = accent; dim = withAlpha(accent, 70) }
            StatusBarLooks.Frame.FILL -> { fg = if (luminance(accent) > 0.5f) 0xFF101018.toInt() else 0xFFF4F1FF.toInt(); dim = withAlpha(fg, 80) }
            else -> { fg = Pixel.INK; dim = withAlpha(Pixel.INK, 70) }
        }
        shadow = if (l.frame == StatusBarLooks.Frame.NONE) withAlpha(Pixel.SHADOW, 190) else 0
        glow = if (l.frame == StatusBarLooks.Frame.NEON) withAlpha(accent, 60) else 0
    }

    private fun drawFrame(canvas: Canvas, l: StatusBarLooks.Look) {
        val w = width.toFloat()
        val h = height.toFloat()
        val p = u.toFloat()
        fun fill(c: Int, l0: Float, t: Float, r: Float, b: Float) {
            paint.color = c
            canvas.drawRect(l0, t, r, b, paint)
        }
        when (l.frame) {
            StatusBarLooks.Frame.NONE -> {}
            StatusBarLooks.Frame.PANEL -> {
                fill(Pixel.PANEL, 0f, 0f, w, h - p)
                fill(Pixel.SHADOW, 0f, h - p, w, h)
            }
            StatusBarLooks.Frame.CARTRIDGE -> {
                fill(Pixel.PANEL, 0f, 0f, w, h - p * 2)
                // A ridged lower edge: teeth every four pixels.
                var x = 0f
                while (x < w) {
                    fill(Pixel.PANEL, x, h - p * 2, x + p * 2, h - p)
                    x += p * 4
                }
                fill(Pixel.MUTED, 0f, h - p * 2 - p, w, h - p * 2)
            }
            StatusBarLooks.Frame.LCD -> {
                fill(0xFFB6C795.toInt(), 0f, 0f, w, h)
                fill(0xFF26331C.toInt(), 0f, h - p, w, h)
            }
            StatusBarLooks.Frame.BOX -> {
                fill(0xFF1C2050.toInt(), 0f, 0f, w, h)
                fill(Pixel.INK, 0f, h - p * 2, w, h - p)
                fill(Pixel.SHADOW, 0f, h - p, w, h)
                fill(withAlpha(Pixel.INK, 120), 0f, h - p * 4, w, h - p * 3)
            }
            StatusBarLooks.Frame.NEON -> {
                fill(0xFF000000.toInt(), 0f, 0f, w, h)
                fill(withAlpha(accent, 90), 0f, h - p * 2, w, h - p)
                fill(accent, 0f, h - p, w, h)
            }
            StatusBarLooks.Frame.FILL -> {
                fill(accent, 0f, 0f, w, h - p)
                fill(Pixel.SHADOW, 0f, h - p, w, h)
            }
        }
    }

    /** One art pixel, with this look's shadow or glow. */
    private fun dot(canvas: Canvas, x: Int, y: Int, color: Int) {
        if (glow != 0) {
            paint.color = glow
            canvas.drawRect((x - u / 2).toFloat(), (y - u / 2).toFloat(), (x + u + u / 2).toFloat(), (y + u + u / 2).toFloat(), paint)
        }
        if (shadow != 0) {
            val s = maxOf(1, u / 2)
            paint.color = shadow
            canvas.drawRect((x + s).toFloat(), (y + s).toFloat(), (x + u + s).toFloat(), (y + u + s).toFloat(), paint)
        }
        paint.color = color
        canvas.drawRect(x.toFloat(), y.toFloat(), (x + u).toFloat(), (y + u).toFloat(), paint)
    }

    /** Draws [rows] centred on [cy]. Digits are lit when [level] reaches them; '#' always is. */
    private fun sprite(canvas: Canvas, rows: Array<String>, left: Int, cy: Int, level: Int) {
        val top = cy - rows.size * u / 2
        for ((r, row) in rows.withIndex()) for ((c, ch) in row.withIndex()) {
            if (ch == '.') continue
            val lit = ch == '#' || (ch.isDigit() && level >= ch - '0')
            dot(canvas, left + c * u, top + r * u, if (lit) fg else dim)
        }
    }

    private fun batteryWidth(l: StatusBarLooks.Look) = when (l.battery) {
        StatusBarLooks.Battery.BAR -> 13 * u
        StatusBarLooks.Battery.HEARTS -> 23 * u
        StatusBarLooks.Battery.HP -> textWidth("HP") + u * 2 + 18 * u
    }

    private fun drawBattery(canvas: Canvas, l: StatusBarLooks.Look, left: Int, cy: Int) {
        val pct = battery
        val low = pct in 0..15 && !charging
        val red = 0xFFE5484D.toInt()
        when (l.battery) {
            StatusBarLooks.Battery.BAR -> {
                val top = cy - 7 * u / 2
                // Outline 12 x 7, a 1 x 3 nub, inside 10 x 5 filled a column per tenth.
                for (c in 0 until 12) { dot(canvas, left + c * u, top, fg); dot(canvas, left + c * u, top + 6 * u, fg) }
                for (r in 1 until 6) { dot(canvas, left, top + r * u, fg); dot(canvas, left + 11 * u, top + r * u, fg) }
                for (r in 2 until 5) dot(canvas, left + 12 * u, top + r * u, fg)
                val cols = if (pct < 0) 0 else ((pct + 9) / 10).coerceIn(0, 10)
                val color = if (low && l.frame != StatusBarLooks.Frame.LCD) red else fg
                for (c in 0 until cols) for (r in 0 until 5) dot(canvas, left + u + c * u, top + u + r * u, color)
            }
            StatusBarLooks.Battery.HEARTS -> {
                val halves = StatusBarLooks.halfHearts(pct)
                val full = if (l.frame == StatusBarLooks.Frame.NONE) red else fg
                for (h in 0 until 3) {
                    val x0 = left + h * 8 * u
                    val top = cy - 3 * u
                    for ((r, row) in StatusBarLooks.HEART.withIndex()) for ((c, ch) in row.withIndex()) {
                        if (ch == '.') continue
                        val half = h * 2 + if (ch == 'L') 1 else 2
                        dot(canvas, x0 + c * u, top + r * u, if (half <= halves) full else dim)
                    }
                }
            }
            StatusBarLooks.Battery.HP -> {
                label(canvas, "HP", left, cy)
                val bx = left + textWidth("HP") + u * 2
                val top = cy - 5 * u / 2
                for (c in 0 until 18) { dot(canvas, bx + c * u, top, fg); dot(canvas, bx + c * u, top + 4 * u, fg) }
                for (r in 1 until 4) { dot(canvas, bx, top + r * u, fg); dot(canvas, bx + 17 * u, top + r * u, fg) }
                val cols = if (pct < 0) 0 else (pct * 16 / 100).coerceIn(if (pct > 0) 1 else 0, 16)
                val color = when {
                    low -> red
                    pct in 0..40 -> 0xFFF5C542.toInt()
                    else -> 0xFF5BD46A.toInt()
                }
                for (c in 0 until cols) for (r in 1 until 4) dot(canvas, bx + u + c * u, top + r * u, color)
            }
        }
    }

    private fun textSize() = u * 8f

    private fun textWidth(s: String): Int {
        text.textSize = textSize()
        return text.measureText(s).toInt()
    }

    private fun label(canvas: Canvas, s: String, left: Int, cy: Int) {
        text.textSize = textSize()
        val base = cy + (text.textSize * 0.36f)
        if (glow != 0) {
            text.color = glow
            canvas.drawText(s, left.toFloat() - u / 2, base, text)
            canvas.drawText(s, left.toFloat() + u / 2, base, text)
        }
        if (shadow != 0) {
            text.color = shadow
            val s2 = maxOf(1, u / 2)
            canvas.drawText(s, (left + s2).toFloat(), base + s2, text)
        }
        text.color = fg
        canvas.drawText(s, left.toFloat(), base, text)
    }

    private fun moreDot(canvas: Canvas, left: Int, cy: Int) {
        for (r in 0 until 2) for (c in 0 until 2) dot(canvas, left + c * u, cy - u + r * u, fg)
    }

    private fun noteIcon(canvas: Canvas, pkg: String, user: Long, left: Int, top: Int, size: Int) {
        val key = "$pkg/$user"
        val bmp = if (noteIcons.containsKey(key)) noteIcons[key] else icons.getForPackage(pkg, user).also { noteIcons[key] = it }
        rect.set(left.toFloat(), top.toFloat(), (left + size).toFloat(), (top + size).toFloat())
        if (bmp == null) {
            // No sprite for that app yet: a plain pixel square stands in.
            paint.color = fg
            canvas.drawRect(rect.left + u, rect.top + u, rect.right - u, rect.bottom - u, paint)
            return
        }
        src.set(0, 0, bmp.width, bmp.height)
        if (shadow != 0) {
            paint.colorFilter = PorterDuffColorFilter(shadow, PorterDuff.Mode.SRC_IN)
            val s = maxOf(1, u / 2).toFloat()
            canvas.drawBitmap(bmp, src, RectF(rect.left + s, rect.top + s, rect.right + s, rect.bottom + s), paint)
        }
        paint.colorFilter = if (look.tintIcons) PorterDuffColorFilter(fg, PorterDuff.Mode.SRC_IN) else null
        canvas.drawBitmap(bmp, src, rect, paint)
        paint.colorFilter = null
    }

    private fun clock(): String {
        val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        return android.text.format.DateFormat.format(pattern, System.currentTimeMillis()).toString()
    }

    private fun luminance(c: Int): Float = (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f
}
