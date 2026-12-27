package com.hootywhooo86.bitlauncher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Locks the screen on a double tap of the home screen. Android only lets an accessibility
 * service do this while keeping fingerprint and face unlock working, so that's what this is:
 * it listens for nothing and reads nothing.
 */
class LockService : AccessibilityService() {
    private var overlay: LockOverlay? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var listening = false
    private val prefs by lazy { Prefs(this) }

    /**
     * The phone locks in more ways than the screen going off: folding the Fold shut, Lockdown,
     * the screen coming back after a call. Each of these brings Google's lock screen up, so on
     * each one, check, and put the pixel one over it.
     */
    private val screen = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) {
            when (i.action) {
                android.content.Intent.ACTION_SCREEN_OFF -> {
                    overlay?.awayUntilLocked = false
                    LockWallpaper.sync(c)
                    // A call or alarm going is checked by the overlay itself (it never covers one).
                    if (Prefs(c).lockScreen) showOverlay()
                }
                android.content.Intent.ACTION_SCREEN_ON -> {
                    overlay?.awake()
                    checkSoon()
                }
                android.content.Intent.ACTION_USER_PRESENT -> overlay?.awayUntilLocked = false
                android.content.Intent.ACTION_POWER_CONNECTED, android.content.Intent.ACTION_POWER_DISCONNECTED -> overlay?.awake()
            }
        }
    }

    private val displays = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) = checkSoon()
    }

    private val check = Runnable { ensureLock() }

    override fun onServiceConnected() = connected()

    internal fun connected() {
        running = this
        if (!listening) {
            registerReceiver(screen, android.content.IntentFilter().apply {
                addAction(android.content.Intent.ACTION_SCREEN_OFF)
                addAction(android.content.Intent.ACTION_SCREEN_ON)
                addAction(android.content.Intent.ACTION_USER_PRESENT)
                addAction(android.content.Intent.ACTION_POWER_CONNECTED)
                addAction(android.content.Intent.ACTION_POWER_DISCONNECTED)
            })
            getSystemService(android.hardware.display.DisplayManager::class.java).registerDisplayListener(displays, main)
            listening = true
        }
        // Turned on (or restarted by Android) while the phone is locked: cover it now.
        checkSoon()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        overlay?.remove()
        overlay = null
        running = null
        if (listening) {
            try { unregisterReceiver(screen) } catch (e: Exception) {}
            getSystemService(android.hardware.display.DisplayManager::class.java).unregisterDisplayListener(displays)
            listening = false
        }
        main.removeCallbacks(check)
        return super.onUnbind(intent)
    }

    /** Put the pixel lock screen up in an overlay window, above the phone's own lock screen. */
    fun showOverlay(): Boolean = try {
        (overlay ?: LockOverlay(this).also { overlay = it }).show()
        true
    } catch (e: Exception) {
        false
    }

    /** Check now and once more a moment later: a fold or a lock can take a beat to settle. */
    private fun checkSoon() {
        if (!prefs.lockScreen) return // Google's lock screen: nothing to put up
        main.removeCallbacks(check)
        main.postDelayed(check, 250)
        main.postDelayed(check, 1200)
    }

    /** If the phone is locked and the pixel lock screen isn't up (and wasn't put away on purpose), put it up. */
    internal fun ensureLock(): Boolean {
        if (!Prefs(this).lockScreen) return false
        val keyguard = getSystemService(android.app.KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) return false
        val o = overlay
        if (o != null && (o.showing || o.awayUntilLocked)) return false
        return showOverlay() && overlay?.showing == true
    }

    /** Only the system's own screens are sent here (see lock_service.xml), and only that they changed. */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName == "com.android.systemui") checkSoon()
    }

    override fun onInterrupt() {}

    companion object {
        @Volatile
        private var running: LockService? = null

        /** Is the service on and handling the screen going off itself? */
        val active: Boolean get() = running != null

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, LockService::class.java).flattenToString()
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return on.split(':').any { it.equals(me, ignoreCase = true) }
        }

        /**
         * Show the pixel lock screen. Android blocks apps from opening screens in the background,
         * and draws ordinary overlays under its own lock screen; an accessibility service's
         * overlay goes on top. So this is the route that works. False if the service isn't on.
         */
        fun showLock(): Boolean = running?.showOverlay() == true

        /** Lock now. False if the service isn't on (or the phone is too old to allow it). */
        fun lock(): Boolean {
            if (Build.VERSION.SDK_INT < 28) return false
            return running?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) == true
        }
    }
}

/**
 * The pixel lock screen as an accessibility overlay window. Swiping up dissolves it to reveal the
 * phone's own lock screen, where your PIN or fingerprint unlocks as usual; a notification you
 * tapped opens once you're in. It gets out of the way for calls and alarms.
 */
class LockOverlay(private val service: LockService) : LockHost {
    private val wm = service.getSystemService(android.view.WindowManager::class.java)
    private val power = service.getSystemService(android.os.PowerManager::class.java)
    private var params: android.view.WindowManager.LayoutParams? = null

    /** Up on screen right now. */
    val showing: Boolean get() = frame != null

    /**
     * Put away on purpose while the phone is still locked (going to the PIN pad, the camera):
     * don't cover that again until the phone is unlocked or the screen goes off.
     */
    var awayUntilLocked = false

    /** Left alone on the lock screen: the screen goes off, as Google's lock screen would. */
    private val sleep = Runnable {
        if (showing && power.isInteractive && !keepAwake() && Build.VERSION.SDK_INT >= 28) {
            service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        }
    }
    private val audio = service.getSystemService(android.media.AudioManager::class.java)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var frame: android.widget.FrameLayout? = null
    private var screen: LockScreen? = null

    /**
     * Unlocked. The unlock screen normally opens the tapped notification itself; if it never
     * got to show (fingerprint before it appeared), open it from here a moment later.
     */
    private val unlocked = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) {
            if (PendingOpen.waiting) main.postDelayed({ PendingOpen.run() }, 400)
        }
    }

    private val playback = object : android.media.AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<android.media.AudioPlaybackConfiguration>) {
            if (busy()) remove() else main.postDelayed({ service.ensureLock() }, 500)
        }
    }

    private val modes = if (Build.VERSION.SDK_INT >= 31) android.media.AudioManager.OnModeChangedListener { mode ->
        main.post { if (busy()) remove() else main.postDelayed({ service.ensureLock() }, 500) }
    } else null

    init {
        service.registerReceiver(unlocked, android.content.IntentFilter(android.content.Intent.ACTION_USER_PRESENT))
        audio.registerAudioPlaybackCallback(playback, main)
        if (Build.VERSION.SDK_INT >= 31) modes?.let { audio.addOnModeChangedListener(service.mainExecutor, it) }
    }

    private fun ringing(usage: Int) = usage == android.media.AudioAttributes.USAGE_ALARM ||
        usage == android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE ||
        usage == android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION

    /**
     * A call or alarm is going: never cover it. (Some apps leave the phone in "communication"
     * mode long after a call; that only counts while a call's audio is really playing.)
     */
    private fun busy(): Boolean {
        val playing = audio.activePlaybackConfigurations
        return audio.mode == android.media.AudioManager.MODE_IN_CALL ||
            audio.mode == android.media.AudioManager.MODE_RINGTONE ||
            playing.any { ringing(it.audioAttributes.usage) }
    }

    private fun plugged(): Boolean = service.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        ?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0)?.let { it != 0 } ?: false

    /** Plugged in, with "stay on while charging" chosen. */
    private fun keepAwake() = Prefs(service).lockAwakeCharging && plugged()

    /** The screen is off (or dimmed to always-on): what's drawn instead of the lock screen. */
    private var aod: android.view.View? = null

    /** Whether the overlay is in its screen-off state right now. */
    var asleep = false
        private set
    private var sleepShown = "awake"

    /**
     * The screen went off. The overlay stays up so it's there the instant the phone wakes, but
     * while the screen is off it must not keep the lock screen lit: on a Pixel with the always-on
     * display, a window drawn now shows on the dimmed screen, notifications and all. So it either
     * turns see-through (the screen looks off, or shows Android's own always-on display if that's
     * on), or, with Pixel always-on chosen, becomes a black-and-white clock that's mostly black.
     */
    fun sleepState(off: Boolean) {
        val p = params ?: return
        val f = frame ?: return
        val want = if (!off) "awake" else if (Prefs(service).lockAod == "pixel") "pixel" else "clear"
        if (want == sleepShown) return
        sleepShown = want
        asleep = off
        aod?.let { f.removeView(it) }
        aod = null
        val touch = android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (off) {
            main.removeCallbacks(sleep)
            if (Prefs(service).lockAod == "pixel") {
                p.alpha = 1f
                aod = AlwaysOnView(service).also { f.addView(it, android.widget.FrameLayout.LayoutParams(-1, -1)) }
            } else {
                p.alpha = 0f
            }
            p.flags = p.flags or touch
        } else {
            p.alpha = 1f
            p.flags = p.flags and touch.inv()
        }
        try { wm.updateViewLayout(f, p) } catch (e: Exception) {}
    }

    /** The screen came on, was touched, or the charger changed: start the quiet countdown again. */
    fun awake() {
        main.removeCallbacks(sleep)
        if (!showing) return
        if (power.isInteractive) sleepState(false) else { sleepState(true); return }
        val p = params
        val f = frame
        if (p != null && f != null) {
            val want = if (keepAwake()) p.flags or android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                else p.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
            if (want != p.flags) {
                p.flags = want
                try { wm.updateViewLayout(f, p) } catch (e: Exception) {}
            }
        }
        if (!keepAwake()) main.postDelayed(sleep, Prefs(service).lockTimeout.coerceIn(5, 600) * 1000L)
    }

    fun show() {
        PendingOpen.set(null)
        awayUntilLocked = false
        if (busy()) return
        frame?.let { f ->
            if (screen?.root?.parent === f) {
                screen?.reshow()
                aod?.bringToFront()
                awake()
                return
            }
            remove()
        }
        Pixel.load(service)
        // Folding or unfolding while it's up re-lays it out (two columns when unfolded).
        val f = object : android.widget.FrameLayout(service) {
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
                super.onConfigurationChanged(newConfig)
                post { relayout() }
            }

            override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
                if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN || ev.actionMasked == android.view.MotionEvent.ACTION_UP) awake()
                return super.dispatchTouchEvent(ev)
            }
        }
        frame = f
        val lp = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.OPAQUE,
        ).apply {
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        params = lp
        wm.addView(f, lp)
        val s = LockScreen(service, this)
        screen = s
        s.create()
        s.start()
        awake()
    }

    private fun relayout() {
        if (frame == null) return
        screen?.let {
            it.stop()
            it.destroy()
        }
        val s = LockScreen(service, this)
        screen = s
        s.create()
        s.start()
    }

    override fun show(view: android.view.View) {
        val f = frame ?: return
        f.removeAllViews()
        f.addView(view, android.widget.FrameLayout.LayoutParams(-1, -1))
        aod?.let { f.addView(it, android.widget.FrameLayout.LayoutParams(-1, -1)) }
    }

    /** Put away by the lock screen itself: unlocked, or off to the PIN pad or camera. */
    override fun close() {
        awayUntilLocked = service.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
        remove()
    }

    /**
     * Straight to the phone's PIN pad (fingerprint works there too), skipping its lock screen:
     * a see-through screen asks Android for it while the pixel one dissolves away. Whatever was
     * tapped opens once unlocked. If Android won't open that screen, its lock screen shows instead.
     */
    override fun dismissKeyguard(done: () -> Unit, failed: () -> Unit) {
        PendingOpen.set(done)
        LockFixes.askedForPinPad(service)
        try {
            service.startActivity(android.content.Intent(service, UnlockActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (e: Exception) {
        }
        screen?.leave()
    }

    fun remove() {
        main.removeCallbacks(sleep)
        screen?.let {
            it.stop()
            it.destroy()
        }
        screen = null
        aod = null
        asleep = false
        sleepShown = "awake"
        val f = frame ?: return
        frame = null
        try {
            wm.removeView(f)
        } catch (e: Exception) {
        }
    }
}

/**
 * Invisible: asks Android for its PIN pad over the lock screen, then gets out of the way. Backing
 * out of the PIN pad brings the pixel lock screen back.
 */
class UnlockActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        LockFixes.pinPadOpened(this)
        val keyguard = getSystemService(android.app.KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) {
            PendingOpen.run()
            done()
            return
        }
        keyguard.requestDismissKeyguard(this, object : android.app.KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                // Still on screen here, so Android lets the notification open its app.
                PendingOpen.run()
                done()
            }
            override fun onDismissCancelled() {
                PendingOpen.set(null)
                done()
                LockService.showLock()
            }
            override fun onDismissError() {
                PendingOpen.set(null)
                done()
            }
        })
    }

    private fun done() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}

/** Small things that keep the phone's own lock screen out of sight behind the pixel one. */
object LockFixes {
    private fun sp(c: Context) = c.getSharedPreferences("lockFixes", Context.MODE_PRIVATE)

    /**
     * Is Android's own always-on display on? Null if the phone won't say. The pixel always-on
     * clock can only show while it is: it's what keeps the screen powered while it's "off".
     */
    fun systemAlwaysOn(c: Context): Boolean? = try {
        android.provider.Settings.Secure.getInt(c.contentResolver, "doze_always_on") != 0
    } catch (e: Exception) {
        null
    }

    /** Is Google's (the system's) lock screen set to show notifications? */
    fun systemShowsLockNotifications(c: Context): Boolean = try {
        android.provider.Settings.Secure.getInt(c.contentResolver, "lock_screen_show_notifications", 1) != 0
    } catch (e: Exception) {
        false
    }

    /** Straight to the phone's lock screen notification settings, or as close as this phone allows. */
    fun openLockNotificationSettings(c: Context) {
        val tries = listOf("android.settings.LOCK_SCREEN_NOTIFICATIONS_SETTINGS", "android.settings.LOCK_SCREEN_SETTINGS", "android.settings.NOTIFICATION_SETTINGS", android.provider.Settings.ACTION_SETTINGS)
        val intent = tries.map { android.content.Intent(it) }.firstOrNull { it.resolveActivity(c.packageManager) != null }
        if (intent == null) {
            Pixel.say(c, "Open Settings, then Notifications, then Notifications on lock screen, and choose Don't show.")
            return
        }
        c.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        Pixel.say(c, "Choose: don't show notifications on the lock screen.")
    }

    /** A swipe up asked for the PIN pad. */
    fun askedForPinPad(c: Context) = sp(c).edit().putLong("asked", System.currentTimeMillis()).apply()

    /** The unlock screen really opened (so the PIN pad came straight up). */
    fun pinPadOpened(c: Context) = sp(c).edit().putLong("opened", System.currentTimeMillis()).apply()

    /** One honest sentence about the last unlock, or null if there's nothing to say yet. */
    fun pinPadReport(c: Context): String? {
        val asked = sp(c).getLong("asked", 0L)
        if (asked == 0L) return null
        val opened = sp(c).getLong("opened", 0L)
        return if (opened >= asked) "Last unlock: swiping up went straight to your PIN pad."
        else "Last unlock: Android didn't let bitlauncher open the PIN pad directly, so Google's lock screen showed first. Turning bitlauncher off and on again in Accessibility usually fixes this."
    }
}


/**
 * The pixel always-on screen, like Google Maps' black-and-white screen while the phone is off:
 * almost all black (an OLED's black pixels are off), a dim grey clock, the date, and how many
 * notifications are waiting, never what they say. It drifts a little each minute so nothing
 * burns into the screen.
 */
class AlwaysOnView(context: Context) : android.widget.FrameLayout(context) {
    private val column = android.widget.LinearLayout(context).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        gravity = android.view.Gravity.CENTER_HORIZONTAL
    }
    val clock = PixelClockView(context, blink = false).apply { accent = DIM; digitColor = DIM }
    private val date = Pixel.label(context, "", 10f, DIM).apply { gravity = android.view.Gravity.CENTER }
    val waiting = Pixel.label(context, "", 9f, DIM).apply { gravity = android.view.Gravity.CENTER }
    private val rnd = java.util.Random()

    init {
        setBackgroundColor(android.graphics.Color.BLACK)
        column.addView(clock, android.widget.LinearLayout.LayoutParams(Pixel.dpi(context, 240), -2))
        column.addView(date, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(context, 12) })
        column.addView(waiting, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = Pixel.dpi(context, 8) })
        addView(column, LayoutParams(-2, -2, android.view.Gravity.CENTER_HORIZONTAL or android.view.Gravity.TOP).apply {
            topMargin = Pixel.dpi(context, 180)
        })
        clock.onTick = { refresh() }
        refresh()
    }

    fun refresh() {
        date.text = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(java.util.Date()).uppercase()
        val n = NotificationHub.snapshot().count(NotePrivacy::countable)
        waiting.text = if (n > 0) "$n NEW" else ""
        // Move a few pixels each minute, so the clock never sits in one place for hours.
        val step = Pixel.dpi(context, 12)
        column.translationX = ((rnd.nextInt(5) - 2) * step).toFloat()
        column.translationY = ((rnd.nextInt(5) - 2) * step).toFloat()
    }

    companion object {
        /** Grey, never colour: dim enough to sip battery and not light up a dark room. */
        val DIM = 0xFF6E6E78.toInt()
    }
}
