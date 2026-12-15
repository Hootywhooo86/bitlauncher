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
