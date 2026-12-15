package com.hootywhooo86.bitlauncher

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Release31Test {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private fun texts(v: View, out: MutableList<String> = mutableListOf()): List<String> {
        if (v is android.widget.TextView && v.visibility == View.VISIBLE) out.add(v.text.toString())
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    private fun settings(page: String? = null): Activity {
        val intent = Intent().apply { if (page != null) putExtra(SettingsActivity.EXTRA_PAGE, page) }
        return Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().get().also { shadowOf(Looper.getMainLooper()).idle() }
    }

    @Test
    fun eightHapticStylesEachWithItsOwnRhythm() {
        assertEquals(8, Haptics.ALL.size)
        assertEquals(8, Haptics.ALL.map { it.key }.toSet().size)
        assertEquals(8, Haptics.ALL.map { it.timings.toList() to it.strengths.toList() }.toSet().size)
        for (s in Haptics.ALL) {
            assertEquals(s.name, s.timings.size, s.strengths.size)
            assertTrue(s.name, s.strengths.all { it in 0..255 } && s.strengths.any { it > 0 })
            assertTrue(s.name, s.timings.sum() in 1..400) // short: a buzz, never a ring
        }
        assertNull(Haptics.style(Haptics.OFF))
    }

    @Test
    fun eightStatusBarLooks() {
        assertEquals(8, StatusBarLooks.ALL.size)
        assertEquals(8, StatusBarLooks.ALL.map { it.key }.toSet().size)
        assertNull(StatusBarLooks.look(StatusBarLooks.OFF))
        assertEquals(4, StatusBarLooks.wifiLevel(-50))
        assertEquals(0, StatusBarLooks.wifiLevel(-95))
        assertEquals(0, StatusBarLooks.halfHearts(0))
        assertEquals(1, StatusBarLooks.halfHearts(2)) // any charge shows half a heart
        assertEquals(6, StatusBarLooks.halfHearts(100))
        assertEquals("5G", StatusBarLooks.networkLabel(android.telephony.TelephonyManager.NETWORK_TYPE_NR))
        assertEquals("5G", StatusBarLooks.networkLabel(android.telephony.TelephonyManager.NETWORK_TYPE_LTE, android.telephony.TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA))
        assertEquals("LTE", StatusBarLooks.networkLabel(android.telephony.TelephonyManager.NETWORK_TYPE_LTE))
        assertEquals("", StatusBarLooks.networkLabel(android.telephony.TelephonyManager.NETWORK_TYPE_UNKNOWN))
        // Sprites are rectangles.
        for (s in listOf(StatusBarLooks.WIFI, StatusBarLooks.CELL, StatusBarLooks.BLUETOOTH, StatusBarLooks.DND, StatusBarLooks.PLANE, StatusBarLooks.BOLT, StatusBarLooks.HEART))
            assertEquals(1, s.map { it.length }.toSet().size)
    }

    @Test
    fun everyLookDrawsAndTheSheetIsSaved() {
        val w = 1080
        val h = 84
        val sheet = Bitmap.createBitmap(w, (h + 12) * StatusBarLooks.ALL.size, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)
        c.drawColor(0xFF3A5A8C.toInt())
        StatusBarLooks.ALL.forEachIndexed { i, look ->
            val v = StatusBarView(ctx, IconCache(ctx)) {}
            v.look = look
            v.show(battery = if (i % 2 == 0) 72 else 12, charging = i == 2, wifi = 3, cell = 2, net = "5G", bluetooth = true, dnd = i % 3 == 0)
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            val one = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(one))
            // Something was drawn on the right (battery and friends) and the left (the time).
            fun inked(x0: Int, x1: Int) = (x0 until x1 step 2).any { x -> (0 until h step 2).any { y -> one.getPixel(x, y) ushr 24 != 0 } }
            assertTrue(look.name, inked(w - 300, w))
            assertTrue(look.name, inked(0, 200))
            c.drawBitmap(one, 0f, (i * (h + 12)).toFloat(), null)
        }
        System.getenv("SHOT_DIR")?.let { dir -> File(dir, "status-bars.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test
    fun homeGetsThePixelStatusBarAndItCanBeTurnedOff() {
        val prefs = Prefs(ctx)
        prefs.statusBar = "rpg"
        val home = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        fun find(v: View): StatusBarView? = (v as? StatusBarView) ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        assertNotNull(find(home.window.decorView))
        prefs.statusBar = StatusBarLooks.OFF
        prefs.touch()
        val off = Robolectric.buildActivity(LauncherActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(find(off.window.decorView)?.visibility != View.VISIBLE)
    }

    @Test
    fun settingsIsAMenuOfPages() {
        val menu = texts(settings().window.decorView)
        for (p in listOf("HOME SCREEN", "LOOK", "DRAWER & SEARCH", "SCENE, PET & WEATHER", "SOUNDS & HAPTICS", "ALL SWITCHES", "LOCK & NOTIFICATIONS", "ACCOUNT & BACKUP"))
            assertTrue(p, p in menu)
        // The menu is short: no section of settings is on it.
        assertTrue("GRID" !in menu && "THEME" !in menu)
        val sound = texts(settings("SOUNDS & HAPTICS").window.decorView)
        assertTrue("HAPTICS" in sound)
        for (h in Haptics.ALL) assertTrue(h.name, h.name.uppercase() in sound)
        assertTrue("< SETTINGS" in sound)
        val look = texts(settings("LOOK").window.decorView)
        assertTrue("STATUS BAR" in look)
        for (l in StatusBarLooks.ALL) assertTrue(l.name, l.name.uppercase() in look)
    }

    @Test
    fun backFromAPageGoesToTheMenu() {
        val a = settings("LOOK")
        @Suppress("DEPRECATION")
        a.onBackPressed()
        assertTrue("HOME SCREEN" in texts(a.window.decorView))
        assertTrue(!a.isFinishing)
    }

    @Test
    fun moreQuickAnswers() {
        assertEquals("2000 MB", Search.convert("2 gb to mb"))
        assertEquals("90 min", Search.convert("1.5 hours to min"))
        assertEquals("2.47 acres", Search.convert("1 ha to acres"))
        assertEquals("418.4 kJ", Search.convert("100 kcal to kj"))
        assertEquals("2.2 bar", Search.convert("31.9 psi to bar"))
        assertEquals("709.76 ml", Search.convert("3 cups to ml"))
        assertNull(Search.convert("2 gb to kg"))
        val tokyo = Search.worldTime("time in tokyo", now = 0L, is24 = true)
        assertEquals("Thu 09:00 in Tokyo", tokyo)
        assertNotNull(Search.worldTime("what time is it in new york?"))
        assertNull(Search.worldTime("time in narnia"))
        assertNull(Search.worldTime("tokyo"))
    }
}
