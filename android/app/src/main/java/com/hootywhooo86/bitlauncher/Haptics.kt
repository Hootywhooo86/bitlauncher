package com.hootywhooo86.bitlauncher

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Pixel-feel vibrations: eight little patterns to pick from, each played for three moments
 * (a page snapping into place, the drawer opening, a long-press), and each moment with its own
 * switch. Off (the default) leaves everything as Android does it.
 */
object Haptics {
    /** A pattern: how long each pulse or gap lasts (ms), and how strong (0 = a gap, 1..255). */
    data class Style(val key: String, val name: String, val about: String, val timings: LongArray, val strengths: IntArray)

    const val OFF = "off"

    val ALL = listOf(
        Style("tick", "Tick", "One crisp click, like a menu cursor.", longArrayOf(12), intArrayOf(200)),
        Style("coin", "Coin", "Two quick taps, a coin dropping in.", longArrayOf(10, 45, 14), intArrayOf(170, 0, 255)),
        Style("jump", "Jump", "A soft tap that rises into a firm one.", longArrayOf(14, 14, 18), intArrayOf(70, 150, 255)),
        Style("bump", "Bump", "One solid thud, a block hit from below.", longArrayOf(32), intArrayOf(255)),
        Style("heart", "Heartbeat", "Lub-dub: a strong beat and a softer one.", longArrayOf(22, 90, 16), intArrayOf(255, 0, 140)),
        Style("rumble", "Rumble", "A short low buzz, like a controller rumbling.", longArrayOf(70), intArrayOf(80)),
        Style("arcade", "Arcade", "Three rapid ticks, a high score counting up.", longArrayOf(8, 32, 8, 32, 8), intArrayOf(220, 0, 220, 0, 220)),
        Style("powerup", "Power Up", "Four taps getting stronger.", longArrayOf(10, 25, 10, 25, 12, 25, 16), intArrayOf(60, 0, 120, 0, 180, 0, 255)),
    )

    /** The moments that can buzz, each with its own switch (on once a style is picked). */
    enum class Moment(val key: String, val title: String, val about: String) {
        PAGE("hapticPage", "Page snaps", "A buzz as each home page lands."),
        DRAWER("hapticDrawer", "Drawer opens", "A buzz as the app drawer comes up."),
        PRESS("hapticPress", "Long-press", "Holding an app, widget or page uses your pattern instead of Android's."),
    }

    fun style(key: String): Style? = ALL.firstOrNull { it.key == key }

    fun momentOn(prefs: Prefs, m: Moment) = prefs.toggle(m.key, true)

    /** The style to play for this moment, or null to stay still (or leave it to Android). */
    fun chosen(prefs: Prefs, m: Moment): Style? =
        if (!momentOn(prefs, m)) null else style(prefs.hapticStyle)

    private fun vibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)

    /** The effect for a style; on phones that can't vary strength, just the pulses. */
    fun effect(style: Style, amplitudes: Boolean): VibrationEffect =
        if (amplitudes) VibrationEffect.createWaveform(longArrayOf(0) + style.timings, intArrayOf(0) + style.strengths, -1)
        else {
            // No strength control: the timings alone alternate still/buzz, starting still.
            VibrationEffect.createWaveform(longArrayOf(0) + style.timings, -1)
        }

    /**
     * A lighter version of a style for fast typing: just its first pulse, shorter and softer, so a
     * burst of keys feels like a patter rather than a rattle.
     */
    fun light(style: Style): Style {
        val i = style.strengths.indexOfFirst { it > 0 }.coerceAtLeast(0)
        return Style(style.key + "-light", style.name, style.about,
            longArrayOf(minOf(style.timings[i], 10L)), intArrayOf(maxOf(40, style.strengths.max() * 45 / 100)))
    }

    /** Play a style. False if the phone can't vibrate. */
    fun play(context: Context, style: Style): Boolean {
        val v = vibrator(context) ?: return false
        if (!v.hasVibrator()) return false
        return try {
            v.vibrate(effect(style, v.hasAmplitudeControl()))
            true
        } catch (e: SecurityException) {
            false
        }
    }

    /** A moment happened: buzz if a style is picked and this moment's switch is on. */
    fun buzz(context: Context, m: Moment) {
        val s = chosen(Prefs(context), m) ?: return
        play(context, s)
    }

    /** A long-press: your pattern if you picked one, else Android's own. */
    fun press(view: View) {
        val s = chosen(Prefs(view.context), Moment.PRESS)
        if (s == null || !play(view.context, s)) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}
